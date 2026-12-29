# 02: AE shared infrastructure, topology view, storage read

**What to build:** implement the v2 AE infrastructure and read-only methods from `docs/spec/v2.md`: sections
"Ae topology", "AE storage" (list/get only), and "Shared Java seams" (`AeHandles`, `AeNodeRef`, `AeNetworkIndex`,
`AeResourceJson`). Depends on ticket 01 merged (FluidStackData/Core JsonParams). Work only under
`com.koracan.tea.ae` (root package/core files), `TeaRuntime` wiring for your modules, and tests; do not implement
pattern/storage-move/craft/config features or touch `model/mc/core` (unless a tiny bugfix is required, report it).

Requirements:

- Replace the v1 read-only `AeService` with new modules: a shared `AeNetworkIndex` (cached discovery of grids/nodes
  across all loaded worlds, including cable-bus parts and GT `IGridProxyable` tiles; dedupe grids by UUID; deterministic
  node handles `p-<16hex>` from (dim,x,y,z,side) where side is ForgeDirection ordinal for parts or -1 for block
  tiles; resolve unknown handles with refresh; no full world rescan on every operation; nodes(IGrid) uses grid nodes).
- Shared `AeResourceJson` with exact signatures from spec, built on existing `AeItemConverter/AeNbtJson` and
  `McItemCodec/NbtJson` (verify NBT digest consistency between mc and ae conversion with a test). Must convert
  item and fluid `IAEStack` <-> JSON views/ResourceKeys, parse `ResourceSpec` (item nbt typed JSON or fluid),
  query matching (item/fluid).
- API module(s) registering:
  - `ae.list {}` new summary shape (itemTypes, fluidTypes, ...; drop old storageTypes or keep extra if harmless).
  - `ae.network.get` with scope box/around/from (BFS hops or Chebyshev radius), filter, paging (default 200 max 1000),
    boundary link stubs, deterministic ordering, energy/count summary. Implement pure scope/filter/paging logic in a
    testable class (unit test without live AE world) using `AeResourceJson`/`AeNetworkIndex` as needed.
  - `ae.network.resolve` by pos (+optional side).
  - `ae.storage.list` (both item and fluid monitors via `IStorageGrid`/`getMEMonitor` per type; channel, query,
    sort, paging, nbt flag, craftable flag, totalTypes) and `ae.storage.get` (exact ResourceKey, stored long,
    craftable).
- Update `session.info` protocolVersion to 2 (in `SessionApi`; report if this file is touched).
- Update `TeaRuntime` to register your new API module(s) and remove old `AeService` registration. Existing old AE
  unit tests may be replaced/updated to cover new logic; keep full test suite green.
- Keep all AE code tick-thread-only; catch per-node failures defensively; hover huge networks must stay bounded by
  paging and avoid unbounded payloads.

Acceptance:
- [ ] Full build/tests pass: `scripts/gradle spotlessApply && scripts/gradle build`.
- [ ] Unit tests for handles, scope (box/radius/hops incl. boundary stubs), paging/cursor, filters, resource
  key/query/parse, storage list/get pure logic (fake adapter or mock) pass.
- [ ] Compiles against AE2 rv3-beta-1104-GTNH APIs; report public seam classes/method signatures as implemented (must
  match spec unless a deviation is reported), and any e2e caveats.
