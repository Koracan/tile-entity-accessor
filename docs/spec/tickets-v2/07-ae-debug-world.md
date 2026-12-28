# 07: Extended debug world setup and debug commands for v2 e2e

**What to build:** test-only world setup needed by the v2 acceptance scenario. Independent of 01/02 (can run in
parallel). Work in `src/main/java/com/koracan/bea/ae/AeTestSetup.java`, `AeDebugCommand.java`,
`src/main/java/com/koracan/bea/mc/BeaDebugCommand.java` (and small helper classes in those packages if needed),
plus `tools` only if needed for command docs. Do not change production AE logic, model/core, or BeaRuntime.

Requirements:

- Extend `AeTestSetup.setup(world, x, y, z)` (keep deterministic, repeatable/idempotent, logging all placed
  coordinates and success flags) to build a network that supports all v2 e2e scenarios:
  - existing minimal network: controller (0,0,0), creative energy cell (1,0,0), drive (-1,0,0) with 1k item cell,
    cable bus (0,1,0) with glass cable + storage bus on UP face + chest at (0,2,0) with items;
  - a crafting CPU: place an AE2 crafting storage 1k block adjacent/connected to the network (choose placement that
    forms a CPU cluster; verify via logs/markers; e.g. (1,1,0) east of cable bus) — ensure coordinates don't overlap;
  - an ME Interface pattern provider + a Molecular Assembler adjacent to it and connected to the network (e.g.
    interface part on WEST face of cable bus, assembler at (-1,1,0), or a TileInterface block if more reliable —
    inspect AE2 code/jar and pick a setup that actually registers a crafting pattern provider and assembler);
  - seed the storage-bus chest with some blank patterns (AE2 blank pattern item) in addition to coal, or add a
    debug command to insert them; the e2e needs blank patterns visible in network storage. Log exact item
    registry/meta/count. (If chest has 16 coal keep that; add blank patterns in another slot; ensure storage bus
    still exposes them.)
  - Optional: add a second cable face free for a fluid storage bus (south face) so e2e can place a tank at
    (0,1,1) and add a storage bus there via debug command.
- Add debug commands (gated by `enableTestCommands`, reachable via `debug.command` `/beadebug ...` or
  `/bea debug ...`):
  - `/bea debug fill` and `/bea debug chest` support `item@meta` optional metadata syntax (existing name-only still
    works) and/or a helper to place AE2 blank patterns; document exact usage in command help/error.
  - `/beadebug addpart <x> <y> <z> <side> <storage_bus|import_bus|export_bus|interface|level_emitter|advanced_level_emitter>`:
    add an AE2 part to the cable bus at pos on side (up/down/north/south/east/west) using existing test setup
    approach (fake player), log result; used by e2e to add a fluid storage bus / emitter on existing cable. Must be
    repeatable (if part exists, report or replace cleanly).
  - `/bea debug tank <x> <y> <z> <fluid> <amount>`: place a GT fluid tank/container (e.g. Super_Tank_LV or
    Debug_Fluid_Tank / MTEBasicTank item from ItemList; pick one that places cleanly as top-level tile and exposes
    IFluidHandler/tank) at pos and fill it with `amount` mB of fluid (FluidRegistry.getFluid(name) or GT fluid
    lookup; support `water` etc.); log actual placed MTE/class/capacity/fluid. Reuse placeMetaTile helper pattern
    in BeaDebugCommand (make it accessible/shared).
  - Extend `/beadebug setup` usage messages/tab completion as needed.
- Keep existing v1 debug commands working (oven/chest/fill/dump/clear/finish, beadebug setup). Build must pass.
- Tests: unit-test any pure helpers if added; live server verification is done by lead. Provide a clear report of
  coordinates placed, command syntax, item registry/meta for blank pattern, and any setup that could not be built
  programmatically (best effort, but aim for a working crafting CPU + interface + assembler + fluid tank).

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle build` passes.
- [ ] Report exact `AeTestSetup` layout, debug command syntax/help, AE test network log lines to look for, and
  caveats for lead's live e2e test.
