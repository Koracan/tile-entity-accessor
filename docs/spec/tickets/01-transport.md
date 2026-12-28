# 01: WebSocket JSON-RPC transport + tick queue + audit

**What to build:** the network front door of the mod, in package `com.koracan.bea.rpc` (new classes only; keep existing
interfaces in that package unchanged). Read `docs/spec/v1.md` sections Protocol, Architecture, Environment first.

- `ServerTickQueue implements TickQueue`: `submit(Runnable)` from any thread queues work for the next server tick;
  `addTickTask(Runnable)` registers a per-tick task. Use Forge 1.7.10 `TickEvent.ServerTickEvent` (Phase.END) on
  `FMLCommonHandler.instance().bus()`; expose `attach()` / `detach()` so the lead can wire events. `attach()` must be
  safe when called on server start. Drain tasks each tick; a task throwing must not kill the tick loop (log it).
- `RpcDispatcher implements ApiRegistry`: maps method name -> `RpcMethod`; maintains a map of connections; audit
  logging to `logs/bea-audit.log` when `BeaConfig.auditLog` (timestamp, connection id, method, compact params, outcome,
  never log the token). Handles params missing/null -> empty JsonObject. Invokes methods on the tick thread via
  `TickQueue` (submit Runnable); when a method returns a `CompletionStage`, attach completion handlers that send the
  response; exceptions map: `RpcException` -> its code/data; `BeaException` (from model) -> its code; other -> -32603
  with message. Unknown method -> -32601. Invalid JSON -> -32700; non-object / missing method -> -32600.
- `RpcConnection` + `WebSocketRpcServer` (pure JDK, no new dependencies; Gson is already on the classpath):
  HTTP/1.1 upgrade handshake on `BeaConfig.bindAddress:BeaConfig.port` with RFC6455 `Sec-WebSocket-Accept`
  (SHA-1 + `java.util.Base64`). Auth: `Authorization: Bearer <token>` header or `?token=` query param, constant-time
  compare recommended; failure -> HTTP 401 response then close. One reader thread per connection parses masked client
  frames: text (JSON-RPC request / notification -> ignore notifications without id, or process and no response),
  ping -> pong, close -> close reply. Fragment frames should be handled or rejected cleanly. Outgoing messages go
  through a per-connection outbox + writer thread so `RpcContext.notify` is safe from any thread. Server must not
  crash the game when a client sends garbage or disconnects abruptly.
- `RpcContext` implementation per connection: `connectionId()` (e.g. "c1"), `notify(method, params)` sends a
  JSON-RPC notification frame, `onClose(Runnable)` callbacks run on the tick thread after disconnect (queue them
  through TickQueue). Also let the server maintain `connections` count for `session.info`.
- `SessionApi implements ApiModule`: method `session.info` -> `{modVersion: Tags.VERSION, protocolVersion: 1, port:
  BeaConfig.port, gameTime, connections}` where gameTime = `MinecraftServer.getServer().worldServers[0]
  .getTotalWorldTime()` when the server exists else 0. Constructor takes a `LongSupplier gameTime` and connection
  count supplier so it is unit testable.
- `WebSocketRpcServer` public API for the lead: constructor `(String bindAddress, int port, String token,
  RpcDispatcher dispatcher)`; `start()` and `stop()` (idempotent; logs bind address/port, never the token).
- Unit tests (JUnit 4) under `src/test/java/com/koracan/bea/rpc/`: handshake/auth accept+reject against a server on
  port 0 / ephemeral port, a JSON-RPC roundtrip through a fake tick queue (call `runTick()` manually), error mapping,
  notification push from another thread, onClose callback, audit file writing (use a temp dir if possible; keep
  audit path injectable).

**Blocked by:** None (base interfaces are already in the repo).

**Status:** ready-for-agent

- [ ] `scripts/gradle test --tests 'com.koracan.bea.rpc.*'` passes
- [ ] `scripts/gradle spotlessApply` then `scripts/gradle build` succeeds
- [ ] No edits to existing files in `model/`, `rpc/Rpc*.java`, `rpc/Api*.java`, `rpc/TickQueue.java`, `BeaConfig.java`
      (report to lead instead if something is genuinely missing)
