# 01: Fluid container model, world fluid access, inspect and transfer

**What to build:** implement the v2 fluid foundation described in `docs/spec/v2.md` (sections "World containers and
fluids" and "Shared Java seams" for `FluidStackData`, `FluidPortAccess`, `FluidSelector`, `JsonParams`).
Read the spec first and follow it exactly; also read existing `model/`, `mc/`, `core/` code.

Scope (files under `com.koracan.tea.model`, `mc`, `core` and their tests only; do not touch `ae`, `TeaRuntime`,
`docs`, or debug commands):

- `model.FluidStackData`, `model.FluidPortAccess`; extend `ContainerAccess` with `fluidPorts()` and
  `fluidPortsByRole(role)` default methods.
- `core.FluidSelector`; promote `core.JsonParams` to public (keep existing behavior, may add `optionalLong`,
  `requireLong`, `asLong`).
- `mc`: fluid port implementations over Forge `IFluidHandler`/`IFluidTank`:
  - standalone tiles (including GT `IGregTechTileEntity` MTEs such as tanks/super tank/debug tank and any modded
    `IFluidHandler`) expose one or more fluid ports with role `storage` (or logical roles where known);
  - GT multiblock logical handles aggregate fluid ports from input/output hatches (and coke oven hatches), with
    `input`/`output` roles and owner part handles; controller/hatch standalone handles expose their fluid port too;
  - fluid-only tiles (implement `IFluidHandler` without `IInventory`) are discoverable/listed with kind `fluid`;
    CT chests/containers/machines that also expose fluid keep their existing kind and add fluid ports;
  - fill/drain use the real handler with `simulate`, respect `canInsert`/`canExtract`, capacity, existing fluid
    type; multi-tank info: expose deterministic ports (at minimum one port per handler with capacity=sum or first
    tank; document limitations) and never crash on broken handlers/hatches.
- `core`: `ContainerService.inspect` adds `fluidPorts` per spec; `search` supports kind `fluid` (and `any`
  includes them); `ContainerApi` parses `Select.port` (and existing slot/role), rejects slot+port conflicts.
- `core`: `transfer` adds fluid mode (`fluid` param present): select fluid ports via
  `TransferService.selectFluidPorts`, simulate source drain + target fill, apply max transferable amount, respect
  dryRun, return spec-shaped result; item mode unchanged. Add a reusable public static
  `TransferService.moveFluid(List<FluidPortAccess> sources, List<FluidPortAccess> targets, String fluidQuery,
  int maxAmount, boolean dryRun)` (or equivalent public API documented in code) returning moved amount / result so
  later tickets can reuse it.
- Unit tests: fake `FluidHandler`/`FluidPortAccess` tests for fill/drain/role/port selection, dryRun, matching,
  capacity limits, atomic no-op when incompatible fluid, inspect JSON shape with fake `WorldGateway` if practical.
- Do not depend on AE classes in these packages.

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle test` passes (all existing tests still pass).
- [ ] New fluid model/core tests cover the above.
- [ ] Report changed files, public method signatures added, any limitations (e.g. multi-tank handler mapping), and
  caveats for e2e.
