package com.koracan.tea.ae.config;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.ae.AeHandles;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeNodeRef;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.mc.McItemCodec;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

import appeng.api.config.Settings;
import appeng.api.config.Upgrades;
import appeng.api.implementations.IUpgradeableHost;
import appeng.api.implementations.tiles.ISegmentedInventory;
import appeng.api.networking.IGrid;
import appeng.api.parts.IAdvancedLevelEmitter;
import appeng.api.parts.ILevelEmitter;
import appeng.api.storage.StorageName;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.util.IConfigManager;
import appeng.api.util.IConfigurableObject;
import appeng.helpers.IInterfaceHost;
import appeng.helpers.IOreFilterable;
import appeng.helpers.IPriorityHost;
import appeng.tile.inventory.IAEAppEngInventory;
import appeng.tile.inventory.IAEStackInventory;
import appeng.tile.inventory.IIAEStackInventory;
import appeng.util.ConfigManager;
import appeng.util.IConfigManagerHost;

/**
 * AE2 adapter for {@link AePartConfigAccess}, generic over AE2 host interfaces: {@code IConfigurableObject} settings,
 * {@code IPriorityHost}, config inventories via {@code IIAEStackInventory}/{@code ISegmentedInventory},
 * {@code IOreFilterable}, level emitters, upgrade counts and {@code IInterfaceHost} pattern providers. All access is
 * tick-thread only through the shared {@link AeNetworkIndex}.
 */
public final class Ae2PartConfigAccess implements AePartConfigAccess {

    private static final ThrottledLog HOST_WARN = new ThrottledLog();
    private final AeNetworkIndex index;
    private final ItemLookup lookup;

    public Ae2PartConfigAccess(AeNetworkIndex index, ItemLookup lookup) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public List<AePartSummary> listParts(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        List<AeNodeRef> refs = index.nodes(grid);
        List<AePartSummary> result = new ArrayList<AePartSummary>();
        for (AeNodeRef ref : refs) {
            if (ref == null || ref.machine == null) continue;
            try {
                AePartCapabilities capabilities = detectCapabilities(ref.machine);
                if (!capabilities.any()) continue;
                result.add(new AePartSummary(identity(ref), capabilities));
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.list: failed to inspect AE node " + ref.handle, e);
            }
        }
        return result;
    }

    @Override
    public AePartSnapshot readPart(String nodeHandle) {
        AeNodeRef ref = index.resolveNode(nodeHandle);
        Object host = ref.machine;
        AePartIdentity identity = identity(ref);
        AePartCapabilities capabilities = host == null
            ? new AePartCapabilities(false, false, false, false, false, false)
            : detectCapabilities(host);

        Map<String, String> settings = null;
        Map<String, List<String>> settingOptions = null;
        if (capabilities.settings) {
            settings = new LinkedHashMap<String, String>();
            settingOptions = new LinkedHashMap<String, List<String>>();
            readSettings(host, settings, settingOptions);
        }

        Integer priority = null;
        if (capabilities.priority) {
            try {
                priority = Integer.valueOf(((IPriorityHost) host).getPriority());
            } catch (RuntimeException e) {
                priority = Integer.valueOf(0);
            }
        }

        List<ResourceStack> filterSlots = null;
        if (capabilities.filter) {
            filterSlots = readFilterSlots(host, lookup);
        }

        String oreFilter = null;
        if (capabilities.oreFilter) {
            try {
                String value = ((IOreFilterable) host).getFilter();
                oreFilter = value == null ? "" : value;
            } catch (RuntimeException e) {
                oreFilter = "";
            }
        }

        Map<String, Integer> upgrades = null;
        if (host instanceof IUpgradeableHost) {
            upgrades = new LinkedHashMap<String, Integer>();
            try {
                IUpgradeableHost upgradeable = (IUpgradeableHost) host;
                for (Upgrades upgrade : Upgrades.values()) {
                    int installed = upgradeable.getInstalledUpgrades(upgrade);
                    if (installed > 0) upgrades.put(upgrade.name(), Integer.valueOf(installed));
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.get: failed to read installed upgrades of " + ref.handle, e);
            }
        }

        AeLevelEmitterView levelEmitter = null;
        if (capabilities.levelEmitter) {
            levelEmitter = readLevelEmitter(host);
        }
        return new AePartSnapshot(
            identity,
            capabilities,
            settings,
            settingOptions,
            priority,
            filterSlots,
            oreFilter,
            upgrades,
            levelEmitter);
    }

    @Override
    public void applyPatch(AePartConfigPatch patch) {
        if (patch == null) throw new IllegalArgumentException("patch must not be null");
        AeNodeRef ref = index.resolveNode(patch.node);
        Object host = ref.machine;
        if (host == null) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE node " + patch.node + " has no configurable host");
        }

        // Phase 1: resolve and validate every requested change before mutating anything.
        List<SettingChange> settingChanges = prepareSettings(host, patch.node, patch);
        FilterInventory filterInventory = null;
        List<IAEStack<?>> newAeFilterStacks = null;
        List<IAEStack<?>> oldAeFilterStacks = null;
        List<ItemStack> newItemFilterStacks = null;
        List<ItemStack> oldItemFilterStacks = null;
        if (patch.hasFilterSlots) {
            filterInventory = resolveFilterInventory(host);
            if (filterInventory == null) throw unsupported(patch.node, "filterSlots");
            int size = filterInventory.size();
            int provided = patch.filterSlots == null ? 0 : patch.filterSlots.size();
            if (provided != size) {
                throw ErrorCodes
                    .invalidParams("parameter 'filterSlots' must have exactly " + size + " entries (live config size)");
            }
            newAeFilterStacks = new ArrayList<IAEStack<?>>(size);
            for (int i = 0; i < provided; i++) {
                AePartConfigPatch.FilterSlotSpec spec = patch.filterSlots.get(i);
                if (spec == null || spec.spec == null) {
                    newAeFilterStacks.add(null);
                    continue;
                }
                IAEStack<?> stack = AeResourceJson.toAeStack(spec.spec, spec.path);
                if (stack == null) {
                    throw ErrorCodes.invalidParams("parameter '" + spec.path + "' is not a valid resource stack");
                }
                if (filterInventory.itemOnly() && !stack.isItem()) {
                    throw ErrorCodes.invalidParams(
                        "parameter '" + spec.path + "' must be an item: this node's filter slots do not hold fluids");
                }
                newAeFilterStacks.add(stack);
            }
            if (filterInventory.aeInventory != null) {
                oldAeFilterStacks = new ArrayList<IAEStack<?>>(size);
                for (int i = 0; i < size; i++) {
                    IAEStack<?> old = null;
                    try {
                        old = filterInventory.aeInventory.getAEStackInSlot(i);
                    } catch (RuntimeException e) {
                        old = null;
                    }
                    oldAeFilterStacks.add(old == null ? null : old.copy());
                }
            } else if (filterInventory.itemInventory != null) {
                oldItemFilterStacks = new ArrayList<ItemStack>(size);
                newItemFilterStacks = new ArrayList<ItemStack>(size);
                for (int i = 0; i < size; i++) {
                    ItemStack oldStack;
                    try {
                        oldStack = filterInventory.itemInventory.getStackInSlot(i);
                    } catch (RuntimeException e) {
                        oldStack = null;
                    }
                    oldItemFilterStacks.add(oldStack == null ? null : oldStack.copy());
                    IAEStack<?> stack = newAeFilterStacks.get(i);
                    if (stack == null) {
                        newItemFilterStacks.add(null);
                        continue;
                    }
                    if (!(stack instanceof IAEItemStack)) {
                        throw ErrorCodes.invalidParams(
                            "filter slot " + i + " must be an item: this node's filter slots do not hold fluids");
                    }
                    ItemStack mcStack = ((IAEItemStack) stack).getItemStack();
                    if (mcStack == null) {
                        throw ErrorCodes.invalidParams("filter slot " + i + " item could not be reconstructed");
                    }
                    newItemFilterStacks.add(mcStack.copy());
                }
            }
        }
        Integer oldPriority = null;
        if (patch.priority != null && !(host instanceof IPriorityHost)) {
            throw unsupported(patch.node, "priority");
        }
        if (patch.priority != null) {
            try {
                oldPriority = Integer.valueOf(((IPriorityHost) host).getPriority());
            } catch (RuntimeException e) {
                oldPriority = Integer.valueOf(0);
            }
        }
        String oldOreFilter = null;
        if (patch.hasOreFilter && !(host instanceof IOreFilterable)) {
            throw unsupported(patch.node, "oreFilter");
        }
        if (patch.hasOreFilter) {
            try {
                oldOreFilter = ((IOreFilterable) host).getFilter();
            } catch (RuntimeException e) {
                oldOreFilter = null;
            }
        }
        List<EmitterSlotChange> emitterSlotChanges = null;
        Long oldBasicThreshold = null;
        if (patch.levelEmitter != null) {
            if (patch.levelEmitter.advanced && !(host instanceof IAdvancedLevelEmitter)) {
                throw unsupported(patch.node, "advanced levelEmitter");
            }
            if (!patch.levelEmitter.advanced && !(host instanceof ILevelEmitter)) {
                throw unsupported(patch.node, "levelEmitter");
            }
            if (patch.levelEmitter.advanced) {
                IAdvancedLevelEmitter emitter = (IAdvancedLevelEmitter) host;
                emitterSlotChanges = new ArrayList<EmitterSlotChange>();
                for (AeLevelEmitterPatch.Slot slot : patch.levelEmitter.slots) {
                    if (slot == null) continue;
                    if (slot.index < 0 || slot.index >= IAdvancedLevelEmitter.SLOT_COUNT) {
                        throw ErrorCodes.invalidParams("level emitter slot index out of range: " + slot.index);
                    }
                    long oldThreshold = 0L;
                    boolean oldActive = false;
                    boolean oldInverted = false;
                    try {
                        oldThreshold = emitter.getReportingValue(slot.index);
                    } catch (RuntimeException e) {
                        oldThreshold = 0L;
                    }
                    try {
                        oldActive = emitter.isSlotActive(slot.index);
                    } catch (RuntimeException e) {
                        oldActive = false;
                    }
                    try {
                        oldInverted = emitter.isSlotInverted(slot.index);
                    } catch (RuntimeException e) {
                        oldInverted = false;
                    }
                    emitterSlotChanges.add(new EmitterSlotChange(slot, oldThreshold, oldActive, oldInverted));
                }
            } else if (patch.levelEmitter.threshold != null) {
                try {
                    oldBasicThreshold = Long.valueOf(((ILevelEmitter) host).getReportingValue());
                } catch (RuntimeException e) {
                    oldBasicThreshold = Long.valueOf(0L);
                }
            }
        }

        final Object targetHost = host;
        final FilterInventory filterInv = filterInventory;
        final List<IAEStack<?>> newAeFilter = newAeFilterStacks;
        final List<IAEStack<?>> oldAeFilter = oldAeFilterStacks;
        final List<ItemStack> newItemFilter = newItemFilterStacks;
        final List<ItemStack> oldItemFilter = oldItemFilterStacks;
        final Integer previousPriority = oldPriority;
        final String previousOreFilter = oldOreFilter;
        final List<EmitterSlotChange> emitterChanges = emitterSlotChanges;
        final Long previousBasicThreshold = oldBasicThreshold;
        WriteTransaction transaction = new WriteTransaction();
        try {
            if (!settingChanges.isEmpty()) {
                final IConfigManager manager = configManager(targetHost);
                if (manager == null) throw unsupported(patch.node, "settings");
                final List<SettingChange> changes = settingChanges;
                transaction.apply("update part settings", () -> {
                    for (SettingChange change : changes) {
                        manager.putSetting(change.setting, change.value);
                        if (targetHost instanceof IConfigManagerHost && !(manager instanceof ConfigManager)) {
                            ((IConfigManagerHost) targetHost).updateSetting(manager, change.setting, change.value);
                        }
                    }
                    saveHost(targetHost);
                }, () -> {
                    for (SettingChange change : changes) {
                        manager.putSetting(change.setting, change.oldValue);
                        if (targetHost instanceof IConfigManagerHost && !(manager instanceof ConfigManager)) {
                            ((IConfigManagerHost) targetHost).updateSetting(manager, change.setting, change.oldValue);
                        }
                    }
                    saveHost(targetHost);
                });
            }
            if (patch.priority != null) {
                final int newPriority = patch.priority.intValue();
                final int oldPriorityValue = previousPriority == null ? 0 : previousPriority.intValue();
                transaction.apply("update part priority", () -> {
                    ((IPriorityHost) targetHost).setPriority(newPriority);
                    saveHost(targetHost);
                }, () -> {
                    ((IPriorityHost) targetHost).setPriority(oldPriorityValue);
                    saveHost(targetHost);
                });
            }
            if (patch.hasFilterSlots) {
                transaction.apply(
                    "update part filter slots",
                    () -> { writeFilterSlots(targetHost, filterInv, newAeFilter, newItemFilter); },
                    () -> { writeFilterSlots(targetHost, filterInv, oldAeFilter, oldItemFilter); });
            }
            if (patch.hasOreFilter) {
                final String newOreFilter = patch.oreFilter;
                transaction.apply("update part ore filter", () -> {
                    ((IOreFilterable) targetHost).setFilter(newOreFilter);
                    saveHost(targetHost);
                }, () -> {
                    ((IOreFilterable) targetHost).setFilter(previousOreFilter);
                    saveHost(targetHost);
                });
            }
            if (patch.levelEmitter != null && patch.levelEmitter.advanced) {
                transaction.apply("update advanced level emitter", () -> {
                    IAdvancedLevelEmitter emitter = (IAdvancedLevelEmitter) targetHost;
                    for (EmitterSlotChange change : emitterChanges) {
                        if (change.change.threshold != null) {
                            emitter.setReportingValue(change.change.index, change.change.threshold.longValue());
                        }
                        if (change.change.active != null) {
                            emitter.setSlotActive(change.change.index, change.change.active.booleanValue());
                        }
                        if (change.change.inverted != null) {
                            emitter.setSlotInverted(change.change.index, change.change.inverted.booleanValue());
                        }
                    }
                    saveHost(targetHost);
                }, () -> {
                    IAdvancedLevelEmitter emitter = (IAdvancedLevelEmitter) targetHost;
                    for (EmitterSlotChange change : emitterChanges) {
                        emitter.setReportingValue(change.change.index, change.oldThreshold);
                        emitter.setSlotActive(change.change.index, change.oldActive);
                        emitter.setSlotInverted(change.change.index, change.oldInverted);
                    }
                    saveHost(targetHost);
                });
            } else if (patch.levelEmitter != null && patch.levelEmitter.threshold != null) {
                final long newThreshold = patch.levelEmitter.threshold.longValue();
                final long oldThresholdValue = previousBasicThreshold == null ? 0L : previousBasicThreshold.longValue();
                transaction.apply("update level emitter threshold", () -> {
                    ((ILevelEmitter) targetHost).setReportingValue(newThreshold);
                    saveHost(targetHost);
                }, () -> {
                    ((ILevelEmitter) targetHost).setReportingValue(oldThresholdValue);
                    saveHost(targetHost);
                });
            }
            transaction.commit();
        } catch (WriteTransactionException failure) {
            throw failure.toApplicationError("ae.part.update failed");
        }
    }

    // ---------------------------------------------------------------------
    // Read helpers
    // ---------------------------------------------------------------------

    private static AePartIdentity identity(AeNodeRef ref) {
        String network = "";
        if (ref.grid != null) {
            try {
                network = AeHandles.networkHandle(ref.grid.getId());
            } catch (RuntimeException e) {
                network = "";
            }
        }
        return new AePartIdentity(ref.handle, network, ref.pos, ref.side, ref.type, ref.name);
    }

    private static AePartCapabilities detectCapabilities(Object host) {
        boolean settings = configManager(host) != null;
        boolean priority = host instanceof IPriorityHost;
        boolean filter = resolveFilterInventory(host) != null;
        boolean oreFilter = host instanceof IOreFilterable;
        boolean levelEmitter = host instanceof ILevelEmitter || host instanceof IAdvancedLevelEmitter;
        boolean patternProvider = host instanceof IInterfaceHost;
        return new AePartCapabilities(settings, priority, filter, oreFilter, levelEmitter, patternProvider);
    }

    private static IConfigManager configManager(Object host) {
        if (!(host instanceof IConfigurableObject)) return null;
        try {
            return ((IConfigurableObject) host).getConfigManager();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void readSettings(Object host, Map<String, String> out, Map<String, List<String>> optionsOut) {
        IConfigManager manager = configManager(host);
        if (manager == null) return;
        Set<Settings> registered;
        try {
            registered = manager.getSettings();
        } catch (RuntimeException e) {
            return;
        }
        if (registered == null) return;
        List<Settings> ordered = new ArrayList<Settings>();
        for (Settings setting : registered) {
            if (setting != null) ordered.add(setting);
        }
        Collections.sort(ordered, new Comparator<Settings>() {

            @Override
            public int compare(Settings a, Settings b) {
                return a.name()
                    .compareTo(b.name());
            }
        });
        for (Settings setting : ordered) {
            String name = setting.name();
            String valueName = "";
            try {
                Enum<?> value = manager.getSetting(setting);
                if (value != null) valueName = value.name();
            } catch (RuntimeException e) {
                valueName = "";
            }
            out.put(name, valueName);
            List<String> values = new ArrayList<String>();
            try {
                Set<? extends Enum<?>> possible = setting.getPossibleValues();
                if (possible != null) {
                    for (Enum<?> value : possible) {
                        if (value != null) values.add(value.name());
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae.part.get: failed to read possible values of setting " + name, e);
            }
            optionsOut.put(name, values);
        }
    }

    private static List<ResourceStack> readFilterSlots(Object host, ItemLookup lookup) {
        List<ResourceStack> out = new ArrayList<ResourceStack>();
        FilterInventory inventory = resolveFilterInventory(host);
        if (inventory == null) return out;
        int size;
        try {
            size = inventory.size();
        } catch (RuntimeException e) {
            return out;
        }
        for (int i = 0; i < size; i++) {
            ResourceStack slotStack = null;
            try {
                if (inventory.aeInventory != null) {
                    IAEStack<?> stack = inventory.aeInventory.getAEStackInSlot(i);
                    if (stack != null && stack.getStackSize() > 0) {
                        slotStack = AeResourceJson.toResourceStack(stack, false, lookup);
                    }
                } else if (inventory.itemInventory != null) {
                    ItemStack stack = inventory.itemInventory.getStackInSlot(i);
                    if (stack != null && stack.stackSize > 0 && stack.getItem() != null) {
                        ItemStackData data = McItemCodec.toData(stack);
                        if (data != null) slotStack = ResourceStack.from(data, data.count);
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.get: failed to read filter slot " + i + " of AE host", e);
                slotStack = null;
            }
            out.add(slotStack);
        }
        return out;
    }

    private static AeLevelEmitterView readLevelEmitter(Object host) {
        if (host instanceof IAdvancedLevelEmitter) {
            IAdvancedLevelEmitter emitter = (IAdvancedLevelEmitter) host;
            List<AeLevelEmitterView.Slot> slots = new ArrayList<AeLevelEmitterView.Slot>();
            for (int i = 0; i < IAdvancedLevelEmitter.SLOT_COUNT; i++) {
                long threshold = 0L;
                long stored = 0L;
                boolean active = false;
                boolean inverted = false;
                try {
                    threshold = emitter.getReportingValue(i);
                } catch (RuntimeException e) {
                    threshold = 0L;
                }
                try {
                    stored = emitter.getStoredAmount(i);
                } catch (RuntimeException e) {
                    stored = 0L;
                }
                try {
                    active = emitter.isSlotActive(i);
                } catch (RuntimeException e) {
                    active = false;
                }
                try {
                    inverted = emitter.isSlotInverted(i);
                } catch (RuntimeException e) {
                    inverted = false;
                }
                slots.add(new AeLevelEmitterView.Slot(i, threshold, active, inverted, stored));
            }
            return AeLevelEmitterView.advancedSlots(slots);
        }
        if (host instanceof ILevelEmitter) {
            ILevelEmitter emitter = (ILevelEmitter) host;
            long threshold = 0L;
            long stored = 0L;
            try {
                threshold = emitter.getReportingValue();
            } catch (RuntimeException e) {
                threshold = 0L;
            }
            try {
                stored = emitter.getStoredAmount();
            } catch (RuntimeException e) {
                stored = 0L;
            }
            return AeLevelEmitterView.basic(threshold, stored);
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Write helpers
    // ---------------------------------------------------------------------

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static List<SettingChange> prepareSettings(Object host, String nodeHandle, AePartConfigPatch patch) {
        List<SettingChange> out = new ArrayList<SettingChange>();
        if (patch.settings == null || patch.settings.isEmpty()) return out;
        IConfigManager manager = configManager(host);
        if (manager == null) throw unsupported(nodeHandle, "settings");
        for (Map.Entry<String, String> entry : patch.settings.entrySet()) {
            String name = entry.getKey();
            String valueName = entry.getValue();
            Settings setting;
            try {
                setting = Settings.valueOf(name);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw ErrorCodes.invalidParams("unknown setting '" + name + "'");
            }
            Enum<?> current;
            try {
                current = manager.getSetting(setting);
            } catch (RuntimeException e) {
                throw ErrorCodes.invalidParams("setting '" + name + "' is not available on this node");
            }
            if (current == null) {
                throw ErrorCodes.invalidParams("setting '" + name + "' is not available on this node");
            }
            Enum newValue;
            try {
                newValue = Enum.valueOf((Class<? extends Enum>) current.getClass(), valueName);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw ErrorCodes.invalidParams("invalid value '" + valueName + "' for setting '" + name + "'");
            }
            out.add(new SettingChange(setting, current, newValue));
        }
        return out;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void writeFilterSlots(Object host, FilterInventory inventory, List<IAEStack<?>> aeStacks,
        List<ItemStack> itemStacks) {
        if (inventory.aeInventory != null) {
            for (int i = 0; i < aeStacks.size(); i++) {
                inventory.aeInventory.putAEStackInSlot(i, aeStacks.get(i));
            }
        } else if (inventory.itemInventory != null) {
            for (int i = 0; i < itemStacks.size(); i++) {
                inventory.itemInventory.setInventorySlotContents(i, itemStacks.get(i));
            }
            try {
                inventory.itemInventory.markDirty();
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.update: failed to mark filter inventory dirty", e);
            }
        }
        if (host instanceof IIAEStackInventory) {
            try {
                ((IIAEStackInventory) host).saveAEStackInv();
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.update: failed to save AE stack inventory", e);
            }
        }
        saveHost(host);
    }

    private static void saveHost(Object host) {
        if (host == null) return;
        boolean saved = false;
        try {
            if (host instanceof IInterfaceHost) {
                ((IInterfaceHost) host).saveChanges();
                saved = true;
            } else if (host instanceof IAEAppEngInventory) {
                ((IAEAppEngInventory) host).saveChanges();
                saved = true;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae.part.update: failed to save AE host changes", e);
            saved = true;
        }
        if (host instanceof TileEntity) {
            try {
                ((TileEntity) host).markDirty();
                saved = true;
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.update: failed to mark AE tile dirty", e);
            }
        }
        if (!saved) {
            try {
                Method save = host.getClass()
                    .getMethod("saveChanges");
                if (save.getParameterTypes().length == 0) {
                    save.invoke(host);
                }
            } catch (NoSuchMethodException e) {
                HOST_WARN.warn("ae.part.update: AE host has no saveChanges method", e);
            } catch (Exception e) {
                TeaMod.LOG.warn("ae.part.update: failed to invoke host saveChanges", e);
            }
        }
    }

    private static FilterInventory resolveFilterInventory(Object host) {
        if (host instanceof IIAEStackInventory) {
            try {
                IAEStackInventory inventory = ((IIAEStackInventory) host).getAEInventoryByName(StorageName.CONFIG);
                if (inventory != null) return FilterInventory.ofAe(inventory);
            } catch (RuntimeException e) {
                HOST_WARN.warn("ae.part.get: failed to read AE stack config inventory", e);
            }
        }
        if (host instanceof ISegmentedInventory) {
            try {
                IInventory inventory = ((ISegmentedInventory) host).getInventoryByName("config");
                if (inventory != null) return FilterInventory.ofItem(inventory);
            } catch (RuntimeException e) {
                HOST_WARN.warn("ae.part.get: failed to read segmented config inventory", e);
            }
        }
        return null;
    }

    private static TeaException unsupported(String nodeHandle, String field) {
        return new TeaException(ErrorCodes.UNSUPPORTED, "AE node " + nodeHandle + " does not support " + field);
    }

    private static final class SettingChange {

        final Settings setting;
        final Enum<?> oldValue;
        final Enum<?> value;

        SettingChange(Settings setting, Enum<?> oldValue, Enum<?> value) {
            this.setting = setting;
            this.oldValue = oldValue;
            this.value = value;
        }
    }

    private static final class EmitterSlotChange {

        final AeLevelEmitterPatch.Slot change;
        final long oldThreshold;
        final boolean oldActive;
        final boolean oldInverted;

        EmitterSlotChange(AeLevelEmitterPatch.Slot change, long oldThreshold, boolean oldActive, boolean oldInverted) {
            this.change = change;
            this.oldThreshold = oldThreshold;
            this.oldActive = oldActive;
            this.oldInverted = oldInverted;
        }
    }

    private static final class FilterInventory {

        final IAEStackInventory aeInventory;
        final IInventory itemInventory;

        private FilterInventory(IAEStackInventory aeInventory, IInventory itemInventory) {
            this.aeInventory = aeInventory;
            this.itemInventory = itemInventory;
        }

        static FilterInventory ofAe(IAEStackInventory inventory) {
            return new FilterInventory(inventory, null);
        }

        static FilterInventory ofItem(IInventory inventory) {
            return new FilterInventory(null, inventory);
        }

        boolean itemOnly() {
            return itemInventory != null;
        }

        int size() {
            if (aeInventory != null) return aeInventory.getSizeInventory();
            return itemInventory == null ? 0 : itemInventory.getSizeInventory();
        }
    }
}
