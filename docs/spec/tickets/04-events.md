# 04: Event log, subscriptions, long-poll wait, machine state watcher

**What to build:** package `com.koracan.bea.events`. Read `docs/spec/v1.md` Protocol (events.*, event types) and
Environment first.

- `Event` value class: `long seq; String type; long tick; List<String> handles; JsonObject data;` -> `toJson()`
  producing `{seq, type, tick, handles:[...], data:{...}}`.
- `EventLog implements EventSink`: ring buffer (e.g. 4096 events, drop oldest), monotonic seq starting at 1, knows
  the current tick via an injected `LongSupplier tick` (lead wires `gateway::gameTime`; tests inject a fake).
  `publish(type, data, handles...)` stores event; notifies listeners registered on the log (e.g. subscribers and
  waiters) synchronously on the tick thread. `poll(afterSeqExclusive, types, handles, limit)` returns matching
  events in seq order. Event handling match rule: types null/empty = all; handles null/empty = all; otherwise match
  any. Method `currentSeq()`.
- `EventService implements ApiModule`: constructor `(EventLog log, TickQueue tickQueue)` or expose `onTick()` for the
  lead to register. Methods:
  - `events.subscribe {types?, handles?}`: replaces this connection's subscription (store connectionId -> filter in a
    map; the subscription is only for `ctx.notify` push and does NOT change events.poll semantics). On log publish,
    push matching events to subscribed connections as `ctx.notify("event", event.toJson())`. Clean up on connection
    close via `ctx.onClose(...)` (callback runs on tick thread by transport contract).
  - `events.unsubscribe {}` -> clear subscription.
  - `events.poll {after?, types?, handles?, limit=100 (cap 1000), timeoutTicks?=0}`: compute `after` (explicit or
    current seq), gather matching buffered events. If present (or timeoutTicks <= 0): return immediately
    `{events, nextSeq, timedOut:false}` where nextSeq = seq of last returned event or `after` when none (for the
    omitted-after case when none: current seq). If none and timeoutTicks > 0: register a waiter and return a
    `CompletableFuture<Object>` completed by `onTick()` when matching events arrive or the tick deadline passes
    (deadline = tick + timeoutTicks; on expiry `{events:[], nextSeq: after, timedOut:true}`). Waiters must also be
    cleaned up if the connection closes (ctx.onClose -> complete with timeout/failure; choose timeout).
  - The tick task must be invoked each server tick; provide `EventService.onTick()` and let the lead call
    `tickQueue.addTickTask(eventService::onTick)`.
- `MachineWatcher`: constructor `(WorldGateway gateway, EventSink sink)`. `onTick()` checks every 5 server ticks
  (use gateway.gameTime()): call `gateway.listLoaded()`, for every machine ref (`isMachine()` and `machine != null`),
  compare `machine` with the previous snapshot per handle; if changed, publish `machine.state` with data
  `{handle, state: state.toJson()}` and handles `[handle]`. First observation seeds the map without publishing.
  Machines that disappear stop being tracked (drop from map); machines that reappear are seeded silently. When a
  machine's `machine` field is null on a ref, skip it (lead's gateway fills it). Handle exceptions from gateway
  gracefully (log once, don't break the tick loop).
- Unit tests: ring buffer eviction + seq; poll filtering (types/handles/after/limit); subscribe push through a fake
  RpcContext; poll timeout resolution with a fake tick driver (advance ticks, assert future completes); waiter
  cleanup on close; watcher publishes on change only, seeds silently, drops disappeared machines.

**Blocked by:** None.

**Status:** ready-for-agent

- [ ] `scripts/gradle test --tests 'com.koracan.bea.events.*'` passes
- [ ] `scripts/gradle build` succeeds after `spotlessApply`
- [ ] Only new files under `com.koracan.bea.events` and tests; no edits to `model/` or `rpc/` base interfaces
