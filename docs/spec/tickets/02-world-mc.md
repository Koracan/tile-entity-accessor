# 02: Minecraft world gateway, container/multiblock adapters, NBT codec, debug commands

**What to build:** package `com.koracan.bea.mc` implementing `WorldGateway` for real Minecraft worlds, plus the
containers/machines that existing GTNH saves contain. Read `docs/spec/v1.md` sections World gateway semantics and
Environment first. Inspect GT5u classes from the dev jar in the Gradle cache or from
`https://raw.githubusercontent.com/GTNewHorizons/GT5-Unofficial/5.09.54.279/src/main/java/...`.

- `McItemCodec` + `NbtJson` (package `mc`): ItemStack <-> ItemStackData. Registry name via
  `Item.itemRegistry.getNameForObject`, display via `stack.getDisplayName()`, nbt JSON = typed lossless representation
  supporting all NBT tag types (byte, short, int, long, float, double, string, byte[], int[], list, compound; include
  type tags so localStorage -> ItemStack round-trips exactly). nbtDigest = lowercase sha1 hex of canonical JSON
  (object keys sorted, compact), empty string when no NBT. Reverse conversion builds a fresh ItemStack with copied
  NBT. Unit-test roundtrip with nested compound/list/arrays and float/double/byte/short types.
- `McHandleRegistry`: deterministic handles: `c-<16 hex>` from (dim,x,y,z) for physical containers; `m-<16 hex>` for
  logical machines (controller pos). Stable across restarts. Maps handle -> Pos/kind; can be rebuilt via scan.
- `McWorldGateway implements WorldGateway`:
  - `gameTime()`: server world total time.
  - `listLoaded()`: iterate all dimensions/worlds of the running server and their loaded tile entity list
    (`World.loadedTileEntityList`; verify the MCP name), select top-level containers as described in the spec:
    - vanilla `IInventory` tile entities -> `chest` (BlockChest) or `container`
    - GT `IGregTechTileEntity`: if `getMetaTileEntity() instanceof MTEMultiBlockBase` -> kind `multiblock` with logical
      handle for the controller and aggregated slots (see below); other GT meta tile entities with an inventory ->
      kind `machine`.
    - excludes GT pipes/cables, hatches/buses (they appear as parts of their multiblock), AE tiles.
    - fill `machine` state for machines in the returned `ContainerRef`s (cheap field reads; no slot snapshot).
  - `open(handle)` / `openIfPresent(handle)`: resolve via registry (rescan once if unknown), check that the block/tile
    is still loaded, and return a live `ContainerAccess` whose `SlotAccess.get/set` read/write the real inventory
    (`setInventorySlotContents`). Slot `capacity`: min(inventory stack limit, 64, max stack size of current item).
    Modules that hold `SlotAccess` may keep them for one tick only - fine.
  - Error mapping: unknown handle -> `BeaException(ErrorCodes.UNKNOWN_HANDLE, ...)`; known pos but chunk unloaded or
    block entity gone -> `BeaException(ErrorCodes.NOT_LOADED, ...)`.
  - Multiblock logical slots: generic: item slots of `mInputBusses` -> role input, `mOutputBusses` -> role output
    (use the bus's base tile `IInventory`, label e.g. "input bus 0 slot 0", owner handle = bus pos physical `c-...`).
    `MTECokeOven` adapter: controller slots 0 and 1 -> input/output roles; its `MTEHatchCokeOven` hatches (access via
    the public nested getter or reflection on the private `hatches` list): item slot role = isInput() ? input :
    output; fluids in `machine().extra` as `{fluids:[{fluid,amount,capacity}]}` from controller `getFluid()` and the
    hatch tank if easy. `MachineState`: formed=`mMachine`, running=`mMaxProgresstime > 0`, active=base tile
    `isActive()`, progress=`mProgresstime`, maxProgress=`mMaxProgresstime`, error from `getErrorDisplayID()`/structure
    state when not formed (`structure incomplete`), reason: `running` / `idle` / `structure incomplete`.
    `recipeMapIds()`: for multiblocks use `getRecipeMap()` and return a stable id (e.g. `getUnlocalizedName()` or class
    name - check the RecipeMap API) for item recipes; empty list if null.
  - Single-block GT machines: roles from `MTEBasicMachine`/`MTEBasicMachineWithRecipe` slot layout (input slots, output
    slots, circuit/battery as other). Populate `recipeMapIds()` from the machine's recipe map if it has one. If a
    specific class is too hard, support the common `MTEBasicMachine` family and leave others as plain containers with
    role storage/other; report what is unsupported.
  - Part handles: for each physical part (controller/hatch/bus) a physical `c-<...>` handle derived from its pos (used
    as `SlotAccess.ownerHandle()` and in `parts()`). A part of a multiblock is not listed top-level.
- `BeaDebugCommand implements ICommand` (registered by the lead under name `bea`; do not touch BeaMod):
  - Only active when `BeaConfig.enableTestCommands`. Subcommands under `bea debug`:
    - `cokeoven <x> <y> <z> <facing>`: build a valid 3x3x3 coke oven at controller position with facing
      north/south/east/west. Blocks: CokeOvenBricks = `GregTechAPI.sBlockCasings12` meta 0; controller item =
      `ItemList.CokeOvenController`; hatch item = `ItemList.CokeOvenHatch`. Place the multiblock using GT's own block
      placement path so the meta tile entities are created correctly (e.g. set block meta + create/initialize the tile entity
      the way `BlockMachines` expects, or simulate item placement), then verify `((MTECokeOven) mte)` passes structure
      check and log the controller/hatch coordinates + facing. Structure shape from `MTECokeOven` (3x3x3, controller
      front center, one hatch replacing a brick).
    - `chest <x> <y> <z> <item registry name> <count>`: place a chest at x,y,z (replace air) and put `count` of the
      item in it (resolve item via `Item.itemRegistry.getObject` / GameRegistry, default meta 0).
    - `fill <x> <y> <z> <item> <count>`: insert into first compatible slot(s) of the container at x,y,z.
    - `dump <x> <y> <z>`: debug-print the container/machine at that position (helps verify structure).
  - Reply via `CommandBase.getCommandName() = "bea"`; return human-readable success/error messages; log details too.
  - The lead will run this on the real GTNH server, so test what you can in unit tests and make failures explicit
    (don't silently do nothing).
- Unit tests: `NbtJson`/`McItemCodec` roundtrip (pure, JUnit), handle hashing determinism, and a fake `IInventory`
  based container test if feasible without launching Minecraft. Do not start the GTNH server.

**Blocked by:** None.

**Status:** ready-for-agent

- [ ] `scripts/gradle test` passes and `scripts/gradle build` succeeds after `spotlessApply`
- [ ] Only new files under `src/main/java/com/koracan/bea/mc/` and tests under `src/test/java/com/koracan/bea/mc/`
- [ ] `BeaDebugCommand` implements `net.minecraft.command.ICommand` and is public so the lead can register it
