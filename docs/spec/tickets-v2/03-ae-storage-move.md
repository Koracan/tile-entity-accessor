# 03: AE storage extract/inject (items and fluids)

**What to build:** the two write methods from `docs/spec/v2.md` "AE storage": `ae.storage.extract` and
`ae.storage.inject`, including item and fluid channels and dryRun. Blocked by 01 and 02. Work only in new files under
`com.koracan.bea.ae.storage` (plus tests in `src/test/java/com/koracan/bea/ae/storage`). Do not edit
`BeaRuntime`, `AeNetworkIndex`, `AeResourceJson`, core, or other AE packages; report needed wiring to lead.

Requirements:

- New `AeStorageApi implements ApiModule` registering only `ae.storage.extract` and `ae.storage.inject` (ticket 02
  owns list/get). New service + access seam (e.g. `AeStorageAccess`) + AE2 adapter using `AeNetworkIndex`,
  `AeResourceJson`, `IStorageGrid.getMEMonitor(type)`, `IMEInventory.injectItems/extractItems` with
  `Actionable.SIMULATE/MODULATE`, and system `new BaseActionSource()`. Unit-test the service with a fake access and
  fake world containers/fluid ports.
- Extract: parse ResourceKey + count (long or "max"), open network, resolve world destination via `WorldGateway`
  (item selection via existing `TransferService.selectSlots` or fluid selection via ticket 01's
  `TransferService.selectFluidPorts`), simulate AE availability and world capacity, apply only the transferable
  amount, compensate/rollback on apply failure. Return `{moved, dryRun}` (long moved). DryRun never mutates.
- Inject: source world selection (slots or fluid ports), optional ResourceKey filter, count; simulate world source
  availability and AE accept (SIMULATE), apply, compensate leftovers if needed; return `{moved, dryRun}`.
- Item conversion must be lossless (use `AeResourceJson.parseStack` / `McItemCodec` / `AEItemStack.create`) and
  preserve NBT; fluid amounts in mB; obey AE stack limits (long) and world container stack limits (int per slot).
- Handle all error cases with existing `ErrorCodes`/RpcException (-32602 bad params, -32000 unknown handle,
  -32002 unsupported, -32003 state, -32004 no resource as appropriate); moved:0 normal. Do not touch any AE storage
  cell NBT directly; AE monitor rules (priorities, storage buses, void cells, capacities) are the source of truth.
- Tests: fake AE access + fake slots/fluid ports for extract/inject items and fluids, dryRun, count max, partial
  capacity, compensation, filter, no mutation on dryRun/errors.

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle build` passes.
- [ ] New unit tests pass; report public module class and constructor so lead can wire it, plus e2e caveats.
