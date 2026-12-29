# 03: Transfer / search / inspect services and container API module

**What to build:** pure services in package `com.koracan.tea.core` that operate only on `WorldGateway` /
`ContainerAccess` / `SlotAccess` abstractions (from `com.koracan.tea.model`), plus an `ApiModule` exposing
`search`, `inspect`, `transfer`. Read `docs/spec/v1.md` sections Protocol (methods) and World gateway semantics.
Everything runs on the server tick thread; no Minecraft classes needed (tests use fakes).

- `TransferService`: implement atomic slot-level transfer exactly as specified for `transfer`:
  - resolve source/target `ContainerAccess` via gateway; select slots by explicit slot index or role (`all` default
    for plain containers; machines require `input`/`output`). `slot` index refers to the slot's own `index()` within
    the selected part: for machine handles, slots are flattened across parts, so address a slot by
    `{handle, slot, owner?}`? -> KEEP IT SIMPLE: slot selector only works on plain containers; for machines require
    `role` input/output; for machine part handles (handles not returned by search) the API only uses role too
    (`slotsByRole`). Explicit slot on a machine handle: reject with -32602.
  - match items with `ItemQuery.matches`; move up to `count` (default/max = everything transferable); preserve
    sameItem stacking and capacities; never exceed source `canExtract` or target `canInsert`; handle same-handle
    source+target without duplicating items; dryRun simulates only; all-or-nothing apply with rollback snapshot if a
    `set` throws.
  - return moved total and per-item moved stack views.
  - Make the algorithm reusable by crafting (later ticket): expose a public method that withdraws a specific
    `ItemStackData` prototype/count from a priority list of containers, and one that inserts stacks into a given
    ContainerAccess. At minimum keep the core move logic in small public static methods/classes, not private to the
    RPC handler.
- `ContainerService` (or SearchService): `search(JsonObject params)` and `inspect(handle, nbt)` using gateway:
  - search: iterate `gateway.listLoaded()` (cache within the request), apply filters (kind, dim, box inclusive, name
    substring case-insensitive, item filter by opening containers and checking slots via ItemQuery), build results
    with machine state JSON, sort by dim,x,y,z,handle, paginate with numeric offset cursor string (`limit` default 50
    max 200), include `matches` when item filter used, include aggregated `items` when summary=true.
  - inspect: open handle, serialize parts and slots with StackView (nbt only when `nbt:true`).
  - `summary` aggregation: combine identical item types (`sameItem`) summing counts.
- `ContainerApi implements ApiModule`: registers `search`, `inspect`, `transfer`. Parse/validate params strictly:
  missing required fields or wrong types -> `RpcException(-32602, ...)`. Map `TeaException` to `RpcException` with the
  same code (the dispatcher also maps it; both fine).
- Unit tests with a `FakeWorldGateway` + in-memory slots covering: move multiple stacks and partial stack merge; item
  filter; count limit; capacity limits; source slot roles output vs input; machine role requirements; dryRun;
  all-or-nothing rollback on a throwing slot; same-container consolidation; zero-match returns moved 0; search filters
  (box/dim/kind/item/name/summary/pagination); inspect JSON shape.

**Blocked by:** None (works against interfaces; lead wires the real gateway).

**Status:** ready-for-agent

- [ ] `scripts/gradle test --tests 'com.koracan.tea.core.*'` passes
- [ ] `scripts/gradle build` succeeds after `spotlessApply`
- [ ] Only new files under `com.koracan.tea.core` and tests; no edits to `model/` or `TeaMod`
