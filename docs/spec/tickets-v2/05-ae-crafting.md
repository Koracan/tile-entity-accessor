# 05: AE crafting: plan, order, status, list, cancel, events

**What to build:** the crafting methods from `docs/spec/v2.md` "AE crafting" plus `ae.craft.state` events. Blocked
by 01 and 02. Work only in new files under `com.koracan.tea.ae.craft` and tests under
`src/test/java/com/koracan/tea/ae/craft`. Do not edit `TeaRuntime`, other ae packages, core, or events; report
wiring (ApiModule + tick task + EventSink/gameTime deps) to lead.

Requirements:

- New `AeCraftApi implements ApiModule` registering `ae.craft.plan`, `ae.craft.order`, `ae.craft.list`,
  `ae.craft.status`, `ae.craft.cancel`. Service + access seam + AE2 adapter. `plan`/`order` return
  `CompletionStage<Object>` completed on the tick thread from `ICraftingCallback` (AE2 CraftingJobV2 is tick-scheduled
  — never block). Parse target resource via `AeResourceJson.parseStack` (identity) and count long>0.
- `plan`: beginCraftingJob(world, grid, source, stack, callback); expose feasible/bytes/error/plan via
  `ICraftingJob` APIs. Distinguish failure/cancel from success (inspect CraftingJobV2 state/error message; test on
  server).
- `order`: same simulation then submit on tick thread using a **non-null `ICraftingRequester`** implementation:
  getActionableNode() returns node on grid (e.g. grid.getPivot()); injectCraftedItems injects final output into same
  network's IMEMonitor for its stack type with system BaseActionSource and returns leftover; getRequestedJobs() tracks
  active links; jobStateChange(link) updates state and publishes event. Do not use requester=null standalone path.
  CPU selection: optional `cpu` handle (`k-<16hex>` from CPU cluster identity e.g. tile bounds/core coords) resolved
  on network else -32000; null lets AE choose; submitJob returns null -> -32003 / no eligible CPU; plan infeasible ->
  -32006. Job id = link.getCraftingID(). Response includes chosen cpu {id,name}, resource, count.
- Registry/list/status/cancel: track in-memory jobs with state running/done/cancelled/failed, timestamps, progress
  from ICraftingCPU APIs when still current; `ae.craft.list {handle}` returns CpuView[] (id, name, busy,
  coProcessors, availableBytes, usedBytes, startCount, remainingCount, finalOutput, elapsedTicks) and JobView[];
  `status {jobId}`; `cancel {jobId}` calls link.cancel() and returns cancelled bool; unknown job -> -32004.
  Handle callback lifecycle safely; jobs must not call world/AE off tick thread.
- Publish `ae.craft.state` events via injected EventSink on running and transitions: data per spec
  ({jobId, handle, state, resource:{kind,...}, count, cpu?, error?}, handles [networkHandle]). Provide an `onTick()`
  method/tick-task hook if needed for stale jobs/CPU GC; report to lead for wiring.
- Unit tests with fake craft access: parse/validation, job registry transitions, cancel/done/cancelled events, CPU
  resolution/paging list; adapter compile against AE2 APIs. Keep pure service logic testable without live AE.

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle build` passes.
- [ ] Unit tests pass; report module class/constructor, tick wiring, and any AE2 API caveats discovered (esp.
  CraftingJobV2 failure detection, requester output injection, CPU id derivation).
