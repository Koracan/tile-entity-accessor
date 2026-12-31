package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants.NBT;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ae.AeHandles;
import com.koracan.tea.ae.AeItemConverter;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeNodeRef;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.AeSystem;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.core.TransferService;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.helpers.IInterfaceHost;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;

/**
 * Live AE2 adapter for {@link AePatternAccess}. Reads and writes provider pattern inventories through
 * {@link IInterfaceHost#getPatterns()} and the interface save hook; consumes and stores pattern items through the
 * network item {@link IMEMonitor} with the unrestricted system action source.
 */
public final class Ae2PatternAccess implements AePatternAccess {

    private final AeNetworkIndex index;
    private final WorldGateway gateway;
    private final ItemLookup lookup;

    public Ae2PatternAccess(AeNetworkIndex index, WorldGateway gateway, ItemLookup lookup) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        this.index = index;
        this.gateway = gateway;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    // ---------------------------------------------------------------------
    // Providers / snapshots
    // ---------------------------------------------------------------------

    @Override
    public List<PatternProviderSnapshot> listProviders(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        String resolvedHandle = networkHandleOf(grid, networkHandle);
        List<PatternProviderSnapshot> out = new ArrayList<PatternProviderSnapshot>();
        for (AeNodeRef ref : index.nodes(grid)) {
            if (ref == null || !(ref.machine instanceof IInterfaceHost)) continue;
            try {
                out.add(snapshot(new Resolved(ref, (IInterfaceHost) ref.machine, grid, resolvedHandle)));
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae patterns: failed to snapshot provider node " + ref.handle, e);
            }
        }
        return out;
    }

    @Override
    public PatternProviderSnapshot providerInNetwork(String networkHandle, String providerNode) {
        IGrid networkGrid = index.resolveGrid(networkHandle);
        Resolved resolved = resolveProviderInternal(providerNode);
        UUID networkId = gridId(networkGrid);
        UUID providerId = gridId(resolved.grid);
        if (networkId == null || providerId == null || !networkId.equals(providerId)) {
            throw new TeaException(
                ErrorCodes.UNKNOWN_HANDLE,
                "AE node " + providerNode + " is not a pattern provider of network " + networkHandle);
        }
        return snapshot(resolved);
    }

    @Override
    public PatternProviderSnapshot resolveProvider(String providerNode) {
        return snapshot(resolveProviderInternal(providerNode));
    }

    private Resolved resolveProviderInternal(String providerNode) {
        AeNodeRef ref = index.resolveNode(providerNode);
        if (!(ref.machine instanceof IInterfaceHost)) {
            throw new TeaException(
                ErrorCodes.UNSUPPORTED,
                "AE node " + providerNode + " is not an interface pattern provider");
        }
        IGrid grid = ref.grid;
        if (grid == null) {
            throw new TeaException(
                ErrorCodes.NOT_LOADED,
                "AE provider node is not connected to a grid: " + providerNode);
        }
        return new Resolved(ref, (IInterfaceHost) ref.machine, grid, networkHandleOf(grid, ""));
    }

    private PatternProviderSnapshot snapshot(Resolved resolved) {
        IInterfaceHost host = resolved.host;
        IInventory patterns = null;
        try {
            patterns = host.getPatterns();
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: provider " + resolved.ref.handle + " pattern inventory failed", e);
        }
        int slotCount = 0;
        if (patterns != null) {
            int inventorySize = Math.max(0, patterns.getSizeInventory());
            int logical = inventorySize;
            try {
                logical = host.numSlots();
            } catch (RuntimeException e) {
                TeaMod.LOG
                    .debug("ae patterns: failed to read provider logical slot count for " + resolved.ref.handle, e);
                logical = inventorySize;
            }
            if (logical < 0) logical = 0;
            if (logical > inventorySize) logical = inventorySize;
            slotCount = logical;
        }
        World world = worldOf(resolved);
        List<PatternSlotSnapshot> slots = new ArrayList<PatternSlotSnapshot>(slotCount);
        for (int i = 0; i < slotCount; i++) {
            ItemStack stack = null;
            try {
                stack = patterns.getStackInSlot(i);
            } catch (RuntimeException e) {
                stack = null;
            }
            if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
                slots.add(PatternSlotSnapshot.empty(i));
                continue;
            }
            PatternViewData view = decodeStack(stack, world);
            slots.add(new PatternSlotSnapshot(i, true, new AeToken(stack.copy()), view));
        }
        return new PatternProviderSnapshot(
            resolved.networkHandle,
            resolved.ref.handle,
            resolved.ref.pos,
            resolved.ref.side,
            resolved.ref.type,
            resolved.ref.name,
            slotCount,
            slots);
    }

    private static World worldOf(Resolved resolved) {
        TileEntity tile = null;
        try {
            tile = resolved.host.getTileEntity();
        } catch (RuntimeException e) {
            tile = null;
        }
        World world = tile == null ? null : tile.getWorldObj();
        if (world == null && resolved.ref.pos != null) {
            world = findWorld(resolved.ref.pos.dim);
        }
        return world;
    }

    private static World findWorld(int dim) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers == null) return null;
        for (WorldServer world : server.worldServers) {
            if (world != null && world.provider != null && world.provider.dimensionId == dim) return world;
        }
        return null;
    }

    private static UUID gridId(IGrid grid) {
        if (grid == null) return null;
        try {
            return grid.getId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String networkHandleOf(IGrid grid, String fallback) {
        UUID id = gridId(grid);
        return id == null ? fallback : AeHandles.networkHandle(id);
    }

    // ---------------------------------------------------------------------
    // Pattern decoding
    // ---------------------------------------------------------------------

    private static PatternViewData decodeStack(ItemStack original, World world) {
        ItemStack stack = original.copy();
        NBTTagCompound nbt = stack.getTagCompound();
        String type = nbt != null && nbt.getBoolean("crafting") ? "crafting" : "processing";
        boolean substitutes = nbt != null && nbt.getBoolean("substitute");
        boolean beSubstitute = nbt != null && nbt.getBoolean("beSubstitute");
        Item item = stack.getItem();
        if (item instanceof ICraftingPatternItem) {
            ICraftingPatternDetails details = null;
            try {
                details = ((ICraftingPatternItem) item).getPatternForItem(stack, world);
            } catch (RuntimeException | LinkageError e) {
                TeaMod.LOG.debug("ae patterns: failed to decode pattern item", e);
                details = null;
            }
            if (details != null) {
                String decodedType = details.isCraftable() ? "crafting" : "processing";
                List<AeStoredResource> inputs = convertStacks(details.getCondensedAEInputs());
                List<AeStoredResource> outputs = convertStacks(details.getCondensedAEOutputs());
                return new PatternViewData(
                    decodedType,
                    inputs,
                    outputs,
                    details.canSubstitute(),
                    details.canBeSubstitute(),
                    true);
            }
        }
        List<AeStoredResource> inputs = decodeRawList(nbt, "in");
        List<AeStoredResource> outputs = decodeRawList(nbt, "out");
        return new PatternViewData(type, inputs, outputs, substitutes, beSubstitute, false);
    }

    private static List<AeStoredResource> convertStacks(IAEStack<?>[] stacks) {
        List<AeStoredResource> out = new ArrayList<AeStoredResource>();
        if (stacks == null) return out;
        for (IAEStack<?> stack : stacks) {
            AeStoredResource converted = convertStack(stack);
            if (converted != null) out.add(converted);
        }
        return out;
    }

    private static AeStoredResource convertStack(IAEStack<?> stack) {
        if (stack == null) return null;
        long count;
        try {
            count = stack.getStackSize();
        } catch (RuntimeException e) {
            return null;
        }
        if (count <= 0L) return null;
        try {
            if (stack.isItem()) {
                ItemStackData data = AeResourceJson.itemData(stack);
                return data == null ? null : AeStoredResource.item(data, count, false);
            }
            if (stack.isFluid()) {
                FluidStackData data = AeResourceJson.fluidData(stack);
                return data == null ? null : AeStoredResource.fluid(data, count, false);
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    private static List<AeStoredResource> decodeRawList(NBTTagCompound nbt, String key) {
        List<AeStoredResource> out = new ArrayList<AeStoredResource>();
        if (nbt == null) return out;
        NBTTagList list;
        try {
            list = nbt.getTagList(key, NBT.TAG_COMPOUND);
        } catch (RuntimeException e) {
            return out;
        }
        if (list == null) return out;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            if (tag == null || tag.hasNoTags()) continue;
            try {
                IAEStack<?> stack = Platform.readStackNBT(tag, true);
                AeStoredResource converted = convertStack(stack);
                if (converted != null) out.add(converted);
            } catch (RuntimeException | LinkageError e) {
                TeaMod.LOG.debug("ae patterns: failed to decode raw pattern stack", e);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------
    // Encoding
    // ---------------------------------------------------------------------

    @Override
    public PatternItemToken encodePattern(String providerNode, PatternSpecData spec) {
        if (spec == null) throw com.koracan.tea.model.ErrorCodes.invalidParams("parameter 'spec' must be an object");
        Resolved resolved = resolveProviderInternal(providerNode);
        World world = worldOf(resolved);
        if (spec.isCrafting()) return encodeCrafting(spec, world);
        return encodeProcessing(spec, world);
    }

    private PatternItemToken encodeCrafting(PatternSpecData spec, World world) {
        if (world == null) {
            throw new TeaException(
                ErrorCodes.NOT_LOADED,
                "Provider world is not loaded; cannot validate a crafting pattern");
        }
        final InventoryCrafting grid = new InventoryCrafting(new Container() {

            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return false;
            }
        }, 3, 3);
        List<IAEStack<?>> inputs = new ArrayList<IAEStack<?>>(9);
        for (int i = 0; i < 9; i++) {
            ResourceStack inputSpec = spec.inputs == null || i >= spec.inputs.size() ? null : spec.inputs.get(i);
            if (inputSpec == null) {
                inputs.add(null);
                continue;
            }
            String path = "spec.inputs[" + i + "]";
            IAEStack<?> stack = AeResourceJson.toAeStack(inputSpec, path);
            if (!stack.isItem()) {
                throw com.koracan.tea.model.ErrorCodes
                    .invalidParams("parameter '" + path + "' must be an item ResourceSpec");
            }
            inputs.add(stack);
            ItemStack mcStack = ((IAEItemStack) stack).getItemStack();
            if (mcStack != null) grid.setInventorySlotContents(i, mcStack);
        }
        IRecipe recipe;
        try {
            recipe = Platform.findMatchingRecipe(grid, world);
        } catch (RuntimeException e) {
            recipe = null;
        }
        if (recipe == null) {
            throw com.koracan.tea.model.ErrorCodes
                .invalidParams("parameter 'spec.inputs' does not match any crafting recipe");
        }
        ItemStack result;
        try {
            result = recipe.getCraftingResult(grid);
        } catch (RuntimeException e) {
            result = null;
        }
        if (result == null || result.getItem() == null || result.stackSize <= 0) {
            throw com.koracan.tea.model.ErrorCodes
                .invalidParams("crafting recipe for 'spec.inputs' produced no result");
        }
        IAEItemStack recipeResult = AEItemStack.create(result.copy());
        if (recipeResult == null) {
            throw com.koracan.tea.model.ErrorCodes
                .invalidParams("crafting recipe result could not be converted to an AE stack");
        }
        if (spec.outputs != null) {
            if (spec.outputs.size() != 1) {
                throw com.koracan.tea.model.ErrorCodes
                    .invalidParams("parameter 'spec.outputs' must match the crafting recipe result");
            }
            String path = "spec.outputs[0]";
            IAEStack<?> provided = AeResourceJson.toAeStack(spec.outputs.get(0), path);
            if (!provided.isItem()) {
                throw com.koracan.tea.model.ErrorCodes
                    .invalidParams("parameter '" + path + "' must be an item ResourceSpec");
            }
            if (provided.getStackSize() != recipeResult.getStackSize() || !AeResourceJson.key(recipeResult)
                .equals(AeResourceJson.key(provided))) {
                throw com.koracan.tea.model.ErrorCodes
                    .invalidParams("parameter '" + path + "' does not match the crafting recipe result");
            }
        }
        NBTTagList tagIn = new NBTTagList();
        for (IAEStack<?> input : inputs) {
            tagIn.appendTag(input == null ? new NBTTagCompound() : input.toNBTGeneric());
        }
        NBTTagList tagOut = new NBTTagList();
        tagOut.appendTag(recipeResult.toNBTGeneric());
        ItemStack encoded = encodedItemStack(true);
        completeEncoding(encoded, tagIn, tagOut, true, spec);
        AeToken token = new AeToken(encoded);
        validateEncoded(token, world, true);
        return token;
    }

    private PatternItemToken encodeProcessing(PatternSpecData spec, World world) {
        NBTTagList tagIn = new NBTTagList();
        if (spec.inputs != null) {
            for (int i = 0; i < spec.inputs.size(); i++) {
                ResourceStack inputSpec = spec.inputs.get(i);
                if (inputSpec == null) continue;
                IAEStack<?> stack = AeResourceJson.toAeStack(inputSpec, "spec.inputs[" + i + "]");
                tagIn.appendTag(stack.toNBTGeneric());
            }
        }
        NBTTagList tagOut = new NBTTagList();
        if (spec.outputs != null) {
            for (int i = 0; i < spec.outputs.size(); i++) {
                ResourceStack outputSpec = spec.outputs.get(i);
                if (outputSpec == null) continue;
                IAEStack<?> stack = AeResourceJson.toAeStack(outputSpec, "spec.outputs[" + i + "]");
                tagOut.appendTag(stack.toNBTGeneric());
            }
        }
        ItemStack encoded = encodedItemStack(false);
        completeEncoding(encoded, tagIn, tagOut, false, spec);
        AeToken token = new AeToken(encoded);
        validateEncoded(token, world, false);
        return token;
    }

    private static ItemStack encodedItemStack(boolean crafting) {
        ItemStack stack = null;
        try {
            stack = (crafting ? AEApi.instance()
                .definitions()
                .items()
                .encodedPattern()
                : AEApi.instance()
                    .definitions()
                    .items()
                    .encodedUltimatePattern()).maybeStack(1)
                        .orNull();
        } catch (RuntimeException | LinkageError e) {
            stack = null;
        }
        if (stack == null || stack.getItem() == null) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE2 encoded pattern item is not available");
        }
        stack.stackSize = 1;
        return stack;
    }

    private static void completeEncoding(ItemStack encoded, NBTTagList tagIn, NBTTagList tagOut, boolean crafting,
        PatternSpecData spec) {
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setTag("in", tagIn);
        nbt.setTag("out", tagOut);
        if (crafting) nbt.setBoolean("crafting", true);
        nbt.setBoolean("substitute", spec.substitutes);
        nbt.setBoolean("beSubstitute", spec.beSubstitute);
        nbt.setString("author", spec.author == null ? "tea" : spec.author);
        nbt.setLong("encodedAt", spec.encodedAt == null ? System.currentTimeMillis() : spec.encodedAt.longValue());
        encoded.setTagCompound(nbt);
    }

    private static void validateEncoded(AeToken token, World world, boolean crafting) {
        ItemStack stack = token.copyStack();
        Item item = stack.getItem();
        if (!(item instanceof ICraftingPatternItem)) {
            throw new TeaException(ErrorCodes.INTERNAL, "Encoded pattern item is not an ICraftingPatternItem");
        }
        ICraftingPatternDetails details = null;
        try {
            details = ((ICraftingPatternItem) item).getPatternForItem(stack, world);
        } catch (RuntimeException | LinkageError e) {
            TeaMod.LOG.debug("ae patterns: failed to validate encoded pattern", e);
            details = null;
        }
        if (details == null) {
            throw com.koracan.tea.model.ErrorCodes
                .invalidParams("Encoded pattern failed AE validation (no matching recipe or invalid pattern data)");
        }
        if (crafting && !details.isCraftable()) {
            throw com.koracan.tea.model.ErrorCodes
                .invalidParams("Crafting pattern did not decode as a crafting pattern");
        }
        if (!crafting && details.isCraftable()) {
            throw com.koracan.tea.model.ErrorCodes.invalidParams("Processing pattern decoded as a crafting pattern");
        }
    }

    // ---------------------------------------------------------------------
    // Network item storage
    // ---------------------------------------------------------------------

    @Override
    public boolean hasBlankPattern(String networkHandle) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        IAEItemStack request = blankPatternRequest();
        if (monitor == null || request == null) return false;
        try {
            IAEItemStack extracted = monitor.extractItems(request, Actionable.SIMULATE, AeSystem.source());
            return extracted != null && extracted.getStackSize() >= 1L;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to simulate blank pattern extraction", e);
            return false;
        }
    }

    @Override
    public boolean consumeBlankPattern(String networkHandle) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        IAEItemStack request = blankPatternRequest();
        if (monitor == null || request == null) return false;
        try {
            IAEItemStack extracted = monitor.extractItems(request, Actionable.MODULATE, AeSystem.source());
            return extracted != null && extracted.getStackSize() >= 1L;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to extract a blank pattern", e);
            return false;
        }
    }

    @Override
    public boolean restoreBlankPattern(String networkHandle) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        IAEItemStack request = blankPatternRequest();
        if (monitor == null || request == null) return false;
        try {
            IAEItemStack remain = monitor.injectItems(request, Actionable.MODULATE, AeSystem.source());
            return remain == null || remain.getStackSize() <= 0L;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to restore a blank pattern", e);
            return false;
        }
    }

    @Override
    public boolean networkCanAccept(String networkHandle, PatternItemToken item) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        ItemStack stack = stackOf(item);
        if (monitor == null || stack == null) return false;
        try {
            IAEItemStack aeStack = AEItemStack.create(stack.copy());
            if (aeStack == null || aeStack.getStackSize() <= 0L) return false;
            IAEItemStack remain = monitor.injectItems(aeStack, Actionable.SIMULATE, AeSystem.source());
            return remain == null || remain.getStackSize() <= 0L;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to simulate pattern injection", e);
            return false;
        }
    }

    @Override
    public boolean networkAccept(String networkHandle, PatternItemToken item) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        ItemStack stack = stackOf(item);
        if (monitor == null || stack == null) return false;
        try {
            IAEItemStack aeStack = AEItemStack.create(stack.copy());
            if (aeStack == null || aeStack.getStackSize() <= 0L) return false;
            long requested = aeStack.getStackSize();
            IAEItemStack remain = monitor.injectItems(aeStack, Actionable.MODULATE, AeSystem.source());
            if (remain == null || remain.getStackSize() <= 0L) return true;
            long accepted = requested - remain.getStackSize();
            if (accepted > 0L) {
                try {
                    IAEItemStack undo = AEItemStack.create(stack.copy());
                    if (undo != null) {
                        undo.setStackSize(accepted);
                        monitor.extractItems(undo, Actionable.MODULATE, AeSystem.source());
                    }
                } catch (RuntimeException e) {
                    TeaMod.LOG.warn("ae patterns: failed to undo partial pattern injection", e);
                }
            }
            return false;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to inject a pattern item", e);
            return false;
        }
    }

    @Override
    public boolean networkRemove(String networkHandle, PatternItemToken item) {
        IMEMonitor<IAEItemStack> monitor = itemMonitor(networkHandle);
        ItemStack stack = stackOf(item);
        if (monitor == null || stack == null) return false;
        try {
            IAEItemStack aeStack = AEItemStack.create(stack.copy());
            if (aeStack == null || aeStack.getStackSize() <= 0L) return false;
            long requested = aeStack.getStackSize();
            IAEItemStack extracted = monitor.extractItems(aeStack, Actionable.MODULATE, AeSystem.source());
            return extracted != null && extracted.getStackSize() >= requested;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: failed to remove a pattern item", e);
            return false;
        }
    }

    private IMEMonitor<IAEItemStack> itemMonitor(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        IStorageGrid storage;
        try {
            storage = grid.getCache(IStorageGrid.class);
        } catch (RuntimeException e) {
            storage = null;
        }
        if (storage == null) return null;
        try {
            return storage.getItemInventory();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static IAEItemStack blankPatternRequest() {
        try {
            ItemStack blank = AEApi.instance()
                .definitions()
                .materials()
                .blankPattern()
                .maybeStack(1)
                .orNull();
            if (blank == null || blank.getItem() == null) return null;
            IAEItemStack request = AEItemStack.create(blank.copy());
            if (request == null) return null;
            request.setStackSize(1L);
            return request;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // Provider slot writes and verification
    // ---------------------------------------------------------------------

    @Override
    public void setSlot(String providerNode, int slot, PatternItemToken item) {
        Resolved resolved = resolveProviderInternal(providerNode);
        IInventory patterns = resolved.host.getPatterns();
        if (patterns == null) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE provider has no pattern inventory: " + providerNode);
        }
        if (slot < 0 || slot >= patterns.getSizeInventory()) {
            throw new TeaException(ErrorCodes.BAD_STATE, "Pattern slot out of range: " + slot);
        }
        ItemStack stack = item == null ? null : stackOf(item);
        if (item != null && stack == null) {
            throw new IllegalArgumentException("Unsupported pattern item token");
        }
        patterns.setInventorySlotContents(slot, stack == null ? null : stack.copy());
        try {
            resolved.host.saveChanges();
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae patterns: provider saveChanges failed for " + providerNode, e);
        }
    }

    @Override
    public boolean isRecognized(String providerNode, int slot, PatternItemToken item) {
        if (item == null) return false;
        Resolved resolved = resolveProviderInternal(providerNode);
        IInventory patterns = resolved.host.getPatterns();
        if (patterns == null || slot < 0 || slot >= patterns.getSizeInventory()) return false;
        ItemStack expected = stackOf(item);
        ItemStack current = patterns.getStackInSlot(slot);
        if (expected == null || current == null) return false;
        if (!Platform.isItemStackIdentical(current, expected)) return false;
        List<ICraftingPatternDetails> craftingList = craftingList(resolved);
        if (craftingList == null) return false;
        for (ICraftingPatternDetails details : craftingList) {
            if (details == null) continue;
            ItemStack pattern = null;
            try {
                pattern = details.getPattern();
            } catch (RuntimeException e) {
                pattern = null;
            }
            if (pattern != null && Platform.isItemStackIdentical(pattern, expected)) return true;
        }
        return false;
    }

    @Override
    public boolean isCleared(String providerNode, int slot, PatternItemToken removed) {
        Resolved resolved = resolveProviderInternal(providerNode);
        IInventory patterns = resolved.host.getPatterns();
        if (patterns == null || slot < 0 || slot >= patterns.getSizeInventory()) return false;
        ItemStack current = patterns.getStackInSlot(slot);
        if (current != null && current.getItem() != null && current.stackSize > 0) return false;
        List<ICraftingPatternDetails> craftingList = craftingList(resolved);
        if (craftingList == null) return true;
        for (ICraftingPatternDetails details : craftingList) {
            if (details == null) continue;
            ItemStack pattern = null;
            try {
                pattern = details.getPattern();
            } catch (RuntimeException e) {
                pattern = null;
            }
            if (pattern == null) return false;
            boolean live = false;
            for (int i = 0; i < patterns.getSizeInventory(); i++) {
                if (patterns.getStackInSlot(i) == pattern) {
                    live = true;
                    break;
                }
            }
            if (!live) return false;
        }
        return true;
    }

    private static List<ICraftingPatternDetails> craftingList(Resolved resolved) {
        try {
            return resolved.host.getInterfaceDuality().craftingList;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // World delivery
    // ---------------------------------------------------------------------

    @Override
    public boolean worldCanAccept(SlotSelector selector, PatternItemToken item) {
        ItemStackData data = tokenData(item);
        if (data == null || data.count <= 0) return false;
        ContainerAccess target = gateway.open(selector.handle);
        List<SlotAccess> slots = TransferService.selectSlots(target, selector);
        return TransferService.insertIntoSlots(slots, data, true) >= data.count;
    }

    @Override
    public boolean worldAccept(SlotSelector selector, PatternItemToken item) {
        ItemStackData data = tokenData(item);
        if (data == null || data.count <= 0) return false;
        ContainerAccess target = gateway.open(selector.handle);
        List<SlotAccess> slots = TransferService.selectSlots(target, selector);
        return TransferService.insertIntoSlots(slots, data, false) >= data.count;
    }

    private static ItemStackData tokenData(PatternItemToken item) {
        ItemStack stack = stackOf(item);
        if (stack == null) return null;
        return AeItemConverter.fromItemStack(stack, stack.stackSize);
    }

    private static ItemStack stackOf(PatternItemToken item) {
        if (!(item instanceof AeToken)) return null;
        return ((AeToken) item).copyStack();
    }

    private static final class Resolved {

        final AeNodeRef ref;
        final IInterfaceHost host;
        final IGrid grid;
        final String networkHandle;

        Resolved(AeNodeRef ref, IInterfaceHost host, IGrid grid, String networkHandle) {
            this.ref = ref;
            this.host = host;
            this.grid = grid;
            this.networkHandle = networkHandle == null ? "" : networkHandle;
        }
    }

    private static final class AeToken implements PatternItemToken {

        final ItemStack stack;

        AeToken(ItemStack stack) {
            this.stack = stack.copy();
        }

        ItemStack copyStack() {
            return stack.copy();
        }
    }
}
