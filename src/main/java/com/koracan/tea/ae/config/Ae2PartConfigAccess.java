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

import com.google.gson.JsonObject;
import com.koracan.tea.TeaMod;
import com.koracan.tea.ae.AeHandles;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeNodeRef;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.mc.McItemCodec;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;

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

        List<JsonObject> filterSlots = null;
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
        List<IAEStack<?>> filterStacks = null;
        if (patch.hasFilterSlots) {
            filterInventory = resolveFilterInventory(host);
            if (filterInventory == null) throw unsupported(patch.node, "filterSlots");
            int size = filterInventory.size();
            int provided = patch.filterSlots == null ? 0 : patch.filterSlots.size();
            if (provided != size) {
                throw JsonParams
                    .invalid("parameter 'filterSlots' must have exactly " + size + " entries (live config size)");
            }
            filterStacks = new ArrayList<IAEStack<?>>(size);
            for (int i = 0; i < provided; i++) {
                AePartConfigPatch.FilterSlotSpec spec = patch.filterSlots.get(i);
                if (spec == null || spec.spec == null) {
                    filterStacks.add(null);
                    continue;
                }
                IAEStack<?> stack = AeResourceJson.parseStack(spec.spec, 1L, spec.path, lookup);
                if (stack == null) {
                    throw JsonParams.invalid("parameter '" + spec.path + "' is not a valid resource stack");
                }
                if (filterInventory.itemOnly() && !stack.isItem()) {
                    throw JsonParams.invalid(
                        "parameter '" + spec.path + "' must be an item: this node's filter slots do not hold fluids");
                }
                filterStacks.add(stack);
            }
        }
        if (patch.priority != null && !(host instanceof IPriorityHost)) {
            throw unsupported(patch.node, "priority");
        }
        if (patch.hasOreFilter && !(host instanceof IOreFilterable)) {
            throw unsupported(patch.node, "oreFilter");
        }
        if (patch.levelEmitter != null) {
            if (patch.levelEmitter.advanced && !(host instanceof IAdvancedLevelEmitter)) {
                throw unsupported(patch.node, "advanced levelEmitter");
            }
            if (!patch.levelEmitter.advanced && !(host instanceof ILevelEmitter)) {
                throw unsupported(patch.node, "levelEmitter");
            }
        }

        // Phase 2: apply validated changes and let the host persist/refresh its state.
        if (!settingChanges.isEmpty()) {
            IConfigManager manager = configManager(host);
            if (manager == null) throw unsupported(patch.node, "settings");
            for (SettingChange change : settingChanges) {
                manager.putSetting(change.setting, change.value);
                if (host instanceof IConfigManagerHost && !(manager instanceof ConfigManager)) {
                    ((IConfigManagerHost) host).updateSetting(manager, change.setting, change.value);
                }
            }
            saveHost(host);
        }
        if (patch.priority != null) {
            ((IPriorityHost) host).setPriority(patch.priority.intValue());
            saveHost(host);
        }
        if (patch.hasFilterSlots) {
            applyFilterSlots(host, filterInventory, filterStacks);
        }
        if (patch.hasOreFilter) {
            ((IOreFilterable) host).setFilter(patch.oreFilter);
            saveHost(host);
        }
        if (patch.levelEmitter != null) {
            if (patch.levelEmitter.advanced) {
                IAdvancedLevelEmitter emitter = (IAdvancedLevelEmitter) host;
                for (AeLevelEmitterPatch.Slot slot : patch.levelEmitter.slots) {
                    if (slot == null) continue;
                    if (slot.threshold != null) emitter.setReportingValue(slot.index, slot.threshold.longValue());
                    if (slot.active != null) emitter.setSlotActive(slot.index, slot.active.booleanValue());
                    if (slot.inverted != null) emitter.setSlotInverted(slot.index, slot.inverted.booleanValue());
                }
            } else if (patch.levelEmitter.threshold != null) {
                ((ILevelEmitter) host).setReportingValue(patch.levelEmitter.threshold.longValue());
            }
            saveHost(host);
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
                // leave empty options; the setting is still reported
            }
            optionsOut.put(name, values);
        }
    }

    private static List<JsonObject> readFilterSlots(Object host, ItemLookup lookup) {
        List<JsonObject> out = new ArrayList<JsonObject>();
        FilterInventory inventory = resolveFilterInventory(host);
        if (inventory == null) return out;
        int size;
        try {
            size = inventory.size();
        } catch (RuntimeException e) {
            return out;
        }
        for (int i = 0; i < size; i++) {
            JsonObject slotJson = null;
            try {
                if (inventory.aeInventory != null) {
                    IAEStack<?> stack = inventory.aeInventory.getAEStackInSlot(i);
                    if (stack != null && stack.getStackSize() > 0) {
                        slotJson = AeResourceJson.stackToJson(stack, false, lookup);
                    }
                } else if (inventory.itemInventory != null) {
                    ItemStack stack = inventory.itemInventory.getStackInSlot(i);
                    if (stack != null && stack.stackSize > 0 && stack.getItem() != null) {
                        ItemStackData data = McItemCodec.toData(stack);
                        if (data != null) slotJson = AeResourceJson.itemToJson(data, data.count, false, lookup);
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.part.get: failed to read filter slot " + i + " of AE host", e);
                slotJson = null;
            }
            out.add(slotJson);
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
                throw JsonParams.invalid("unknown setting '" + name + "'");
            }
            Enum<?> current;
            try {
                current = manager.getSetting(setting);
            } catch (RuntimeException e) {
                throw JsonParams.invalid("setting '" + name + "' is not available on this node");
            }
            if (current == null) {
                throw JsonParams.invalid("setting '" + name + "' is not available on this node");
            }
            Enum newValue;
            try {
                newValue = Enum.valueOf((Class<? extends Enum>) current.getClass(), valueName);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw JsonParams.invalid("invalid value '" + valueName + "' for setting '" + name + "'");
            }
            out.add(new SettingChange(setting, newValue));
        }
        return out;
    }

    private static void applyFilterSlots(Object host, FilterInventory inventory, List<IAEStack<?>> stacks) {
        if (inventory.aeInventory != null) {
            for (int i = 0; i < stacks.size(); i++) {
                inventory.aeInventory.putAEStackInSlot(i, stacks.get(i));
            }
        } else if (inventory.itemInventory != null) {
            for (int i = 0; i < stacks.size(); i++) {
                IAEStack<?> stack = stacks.get(i);
                ItemStack mcStack = null;
                if (stack != null) {
                    if (!(stack instanceof IAEItemStack)) {
                        throw JsonParams.invalid(
                            "filter slot " + i + " must be an item: this node's filter slots do not hold fluids");
                    }
                    mcStack = ((IAEItemStack) stack).getItemStack();
                    if (mcStack == null) {
                        throw JsonParams.invalid("filter slot " + i + " item could not be reconstructed");
                    }
                }
                inventory.itemInventory.setInventorySlotContents(i, mcStack);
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
            } catch (NoSuchMethodException ignored) {
                // host has no explicit save hook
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
                // fall through to segmented inventory
            }
        }
        if (host instanceof ISegmentedInventory) {
            try {
                IInventory inventory = ((ISegmentedInventory) host).getInventoryByName("config");
                if (inventory != null) return FilterInventory.ofItem(inventory);
            } catch (RuntimeException e) {
                // no config inventory
            }
        }
        return null;
    }

    private static TeaException unsupported(String nodeHandle, String field) {
        return new TeaException(ErrorCodes.UNSUPPORTED, "AE node " + nodeHandle + " does not support " + field);
    }

    private static final class SettingChange {

        final Settings setting;
        final Enum<?> value;

        SettingChange(Settings setting, Enum<?> value) {
            this.setting = setting;
            this.value = value;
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
