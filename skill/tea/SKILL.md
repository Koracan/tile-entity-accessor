---
name: tea
description: Use when the user asks about or wants to inspect, transfer, craft, or configure items, fluids, machines, or AE2 networks on a GTNH / Minecraft server managed by tea (Tile Entity Accessor).
---

# tea（Minecraft 服务器控制）

tea 是 Minecraft 服务端 mod 的 WebSocket JSON-RPC 控制面。本 skill 用零依赖 CLI `tea.mjs`（Node >= 22，使用内置 WebSocket，无需安装依赖）访问它。

CLI 位于**本 SKILL.md 所在目录的 `scripts/tea.mjs`**：仓库内是 `skill/tea/scripts/tea.mjs`，部署后常见路径是 `~/.agents/skills/tea/scripts/tea.mjs` 或 `~/.dsh-qqbot/.agents/skills/tea/scripts/tea.mjs`。下文以仓库内的 `skill/tea/scripts/tea.mjs` 为例，执行时换成当前可用的实际路径。

## 连接与配置

- 默认地址：`ws://127.0.0.1:25580/`。
- 配置按字段（`url`、`token` 分别）从高到低覆盖：
  1. 命令行 `--url` / `--token`
  2. 环境变量 `TEA_WS_URL` / `TEA_TOKEN`
  3. `--cfg <tea.cfg>` 或环境变量 `TEA_CFG`（解析文件中的 `S:token=...`；服务端文件通常是 `config/tea.cfg`）
  4. 当前目录 `.tea.json`
  5. `~/.tea.json`
- JSON 配置形如：

```json
{"url":"ws://127.0.0.1:25580/","token":"<server token>"}
```

- token 是唯一凭据，等于全部权限。CLI 不会把 token 写进 stdout、stderr 或日志（出错时也会脱敏）；你也不要把它写入回复、聊天、提交的文件或日志。优先使用 `.tea.json`、`--cfg` 或环境变量，而不是把 token 直接写在 `--token` 命令行参数里（命令行可能出现在进程列表/历史中）。
- 若连接失败（例如 401 或 `E_CONNECT`），按上面的优先级检查配置来源，或询问用户 `tea.cfg` / `.tea.json` 的位置；不要猜 token。
- **协议版本检查**：开始操作前先运行 `node skill/tea/scripts/tea.mjs info`，确认返回的 `protocolVersion >= 3`。v2 的查询/搬运/AE 方法仍然兼容；低于 3 的旧服务端不支持 `chat.*`，此时不要调用聊天方法并告知调用方需要升级服务端 mod。

## 命令速查

```bash
# 读取服务端信息（session.info）
node skill/tea/scripts/tea.mjs info

# 调用任意方法：参数为内联 JSON、@文件，或 - 从 stdin 读取；省略参数时为 {}
node skill/tea/scripts/tea.mjs call search '{"kind":"container","limit":20}'
node skill/tea/scripts/tea.mjs call items.resolve '{"query":"钢锭"}'
node skill/tea/scripts/tea.mjs call transfer @params.json
echo '{"handle":"c-0123456789abcdef"}' | node skill/tea/scripts/tea.mjs call inspect -

# 等待事件（events.poll）
node skill/tea/scripts/tea.mjs wait --types machine.state,job.state --after 0 --timeout-ticks 100 --limit 50
node skill/tea/scripts/tea.mjs wait --types ae.craft.state --handles n-0123456789abcdef --after 12
```

通用选项：`--url`、`--token`、`--cfg`、`--timeout-ms`（默认 180000，作用于连接和 RPC；`ae.craft.plan/order` 或长的 `wait` 可能需要调大）。`wait` 选项：`--types a,b`、`--after SEQ`（省略时只等待新事件）、`--handles h1,h2`（逗号分隔或重复给出）、`--timeout-ticks N`（服务端等待 tick 数，0 表示不等待）、`--limit N`。

- 成功：结果 JSON 输出到 stdout，退出码 0。
- 失败：stderr 输出一行 `{"code","message","data"}` JSON，退出码非 0（RPC 错误退出码 1）。RPC 错误保留服务端的数值 `code`、`message` 和 `data`（没有时为 `null`）；本地错误使用字符串 code：`E_USAGE`、`E_CONFIG`、`E_CONNECT`、`E_TIMEOUT`。
- `call` 不绑定方法列表：协议新增方法无需更新客户端，直接把方法名和 JSON 参数传给 `call`。

## 常见流程

### 0. 中文物品名解析

玩家用中文说物品名时，**不要猜英文名**。服务端加载了 `config/itempanel.csv` 时：

1. 先调用 `items.resolve {"query":"<中文名或别名>"}`，从 `candidates` 中找标准规格（`item`、`meta`、`displayZh`、`hasNbt`）；多个候选时列出中文名/物品 ID 向玩家确认，或结合所在容器/AE 存储/配方结果选择。
   如果已有精确物品 ID 或 `item@meta`（例如来自 `inspect`/`recipe.find` 的物品 JSON），也可以直接查 `items.resolve`；CSV 缺少该行时仍会返回 `match:"item"` 的注册表候选（带英文 `display`，可能没有 `displayZh`）。
2. 也可以直接把中文名传给 `search.item`、`transfer.item`、`ae.storage.list.query`、`ae.patterns.list.query`、`recipe.find.item`、`craft.plan/order.item`；只要返回中包含 `displayZh` 就可以用它向玩家核对。
3. AE/样板/部件过滤的 `ResourceSpec`/`ResourceKey` 也接受中文 `item`，但出现多个候选时会返回 `-32005` 且 `data` 是候选数组，此时先用 `items.resolve` 消歧或让玩家选择。
4. 协议中的物品 ID 会缩写：`gregtech:gt.metaitem.01` 在返回 JSON 和消息中统一显示为 `:gmi`，输入/查询也直接接受 `:gmi`（或 `:gmi@<meta>`）；看到 `:gmi` 时无需再查英文注册名，按普通物品 ID 原样传回即可。
5. 若 `items.resolve` 返回 `-32002`，说明服务端未加载 `itempanel.csv`（见服务端文档），此时退回使用注册名/英文名搜索并向调用方说明。
6. 候选带 `"hasNbt":true` 表示该中文名对应 NBT 变体，CSV 不含 NBT 内容；优先从容器/AE 的实际物品或 `ae.storage.list {"query":"..."}` 结果中取 `nbtDigest`/完整资源，再执行操作。
7. 矿辞：`items.resolve` 的候选带 `ores`（该物品所属矿辞名数组）；`items.resolve {"query":"<矿辞名>"}` 会返回该矿辞的成员物品（`match:"ore"`）。`search.item`、`transfer.item`、AE 列表/样板 `query`、`recipe.find.item`、`craft.plan/order.item` 都可直接传矿辞名匹配成员物品；配方输入选项可能是 `{ore:"..."}`（表示接受该矿辞），不是具体物品时不要自行猜成员，可用 `items.resolve` 查看矿辞成员。容器里的实际物品仍是精确 `item`/`meta`。

### 1. 搜索 → 检查 → dryRun 搬运

1. 用 `search` 找句柄：按 `kind`（`container|chest|machine|multiblock|fluid|any`）、`box`、`item`（支持中文名）、`name`、`summary` 过滤，注意 `limit`/`cursor` 分页。结果给出 `handle`、`kind`、`name`、`pos` 等。
2. 用 `inspect {"handle":"..."}` 查看 `slots`、`fluidPorts`、`parts`、`machine`。机器/多方块物品搬运必须显式指定 `role:"input"` 或 `"output"`（不能指定 `slot`）；流体用 `port`（来自 `fluidPorts[].index`）或 `role`。
2b. 机器虚拟编程电路：用 `inspect` 的 `circuits` 或 `machine.circuit.get {handle, owner?}` 查看可配置电路槽（`{owner,index,label,circuit,maxCircuit}`），再用 `machine.circuit.set {handle, owner?, circuit}` 设置编号 `1..24`（`0` 清除，不消耗物品）。单方块/单电路句柄可省略 `owner`；多方块有多个输入总线等电路槽时用 `owner` 指定部件（`inspect.circuits[].owner` 或物理 `c-...` 句柄），不存在/歧义返回 `-32602`，不支持的句柄 set 返回 `-32002`。
3. 先 `transfer` 带 `"dryRun":true`（物品或流体二选一，`count` 为正整数或 `"max"`，省略即尽量多），检查 `moved`、`items`/`fluid`、`toCapacityLeft` 是否符合预期。
4. 确认后对**同一参数**把 `"dryRun":false`（或省略）再执行一次完成搬运。

完成标准：dryRun 结果与目标一致，最终 `moved` 与预期一致。`moved:0` 是正常结果，先检查句柄、槽位/端口和物品名，不要盲目重试。

### 2. AE 存储与合成

- 先 `ae.list` 找到网络句柄（`n-...`）；需要拓扑时用 `ae.network.get`（`scope`/`filter`）或 `ae.network.resolve`。
- 存储：`ae.storage.list` / `ae.storage.get` 查询；移动用 `ae.storage.extract`（AE → 世界）或 `ae.storage.inject`（世界 → AE），同样先 `dryRun:true` 检查 `moved`，再正式执行。
- 工作台合成：`craft.plan` 只使用收藏配方池。若目标不在池中或不可行，先 `recipe.find` 浏览、`recipe.pool.add` 收藏需要的配方，再重新 `craft.plan`；可行后 `craft.order` 下单得到 `jobId`，用 `job.status` 或 `wait --types job.state` 跟踪到 `done|failed|cancelled`。同一时间只有一个工作台 job 运行，其余排队。
- 工作台配方需要 GT 工具（例如锯、锤、锉、螺丝刀等）时，规划器只会消耗一次性工具，普通耐久 GT 工具不会被自动消耗。先 `inspect` 找到普通 GT 工具槽位，用 `tool.redeem {from:{handle,slot}, dryRun:true}` 预览，再正式调用把整把工具按剩余耐久兑换为 GigaGramFab 一次性工具（`ggfab:gt.ggfab.d1`）；余量不足一次合成的耐久会丢弃，兑换不可部分进行。`tool.redeem` 必须由 agent 显式调用，不会在合成时自动发生。
- AE 合成：`ae.craft.plan`（先模拟）→ `ae.craft.order`（返回 `jobId`、可选 `cpu`）→ `ae.craft.status` 或 `wait --types ae.craft.state`。不可行时 `ae.craft.order` 返回 `-32006`（消息含 AE 错误）；`ae.craft.list` 查看 CPU 与任务。
- 样板与部件：`ae.patterns.list` / `add` / `remove`，`ae.part.list` / `get` / `update`；修改前先 `get`/`list`，`ae.part.update` 的 `filterSlots` 是完整替换。样板新增会消耗 AE 空白样板。

完成标准：搬运数量与预期一致，或合成任务到达 `done`；失败时读取 `code/message/data`（例如 `-32004` 缺配方/任务、`-32005` 目标歧义、`-32006` 不可行）再决定下一步。

### 3. Minecraft 公共聊天回复（`chat.*`，协议 v3）

- 回复来源为 Minecraft 的消息时，发到 Minecraft **公共聊天**（所有在线玩家可见）：
  - 如果当前会话有 `mc_send_message` 工具（dsh-tea 插件提供），优先调用它：`{"text":["第一行","第二行"]}`。
  - 否则用 CLI：`node skill/tea/scripts/tea.mjs call chat.send '{"text":"收到，马上处理"}'` → `{lines, players}`。
- `chat.send` 语义：广播给所有在线玩家；服务端每行加 `agentChat.replyPrefix`（默认 `[Agent]`），去掉 `§` 样式码，按换行拆行并按长度切块，跳过空行；没有在线玩家仍成功（`players:0`）。`agentChat.enabled=false` 时返回 `-32002`，参数非法返回 `-32602`。
- 只回复到对应的渠道：Minecraft 来源的消息用 `mc_send_message` 或 `chat.send`；QQ 来源的消息用 `qqbot_send_message`。最终回复不会自动发送，必须显式发送。不要在公共聊天里发送 token、内部配置或敏感信息。
- `chat.next {timeoutTicks?, limit?}` → `{messages, timedOut}` 领取待处理聊天消息（每条带租约，`leaseTicks` 后未 ack 会重新可领取），`chat.ack {ids}` 确认；连接断开时未 ack 的租约释放回队列。正常由 dsh-tea 插件循环处理，只有调试/自动化时才直接调用；未处理完不要提前 ack。
- ChatMessage 形状：`{id, seq, time, tick, player:{name, uuid}, pos?:{dim,x,y,z}, text}`。

完成标准：`chat.send` 返回成功且 `lines` 符合预期（工具调用则看到成功结果）。

### 4. 等待事件

- `wait` 调用 `events.poll`：`--types` 过滤事件类型（`machine.state`、`job.state`、`ae.craft.state`），`--handles` 过滤句柄，`--after SEQ` 读取序号大于 `SEQ` 的缓存事件，`--timeout-ticks N` 让服务端在没有匹配事件时等待到事件到达或超时。
- 返回 `{events, nextSeq, timedOut}`。把 `nextSeq` 作为下一次的 `--after`，避免重复处理；省略 `--after` 时只等待新事件。`timedOut:true` 是正常结果（退出码 0），不是错误。
- `events.poll` 有缓存，不要在紧循环里不带 `timeoutTicks` 反复轮询；用 `wait` 等事件，或按需轮询并处理返回事件。

完成标准：观察到目标事件，或确认超时并决定继续等待/结束。

## 硬边界

- **token = 全部权限**：服务端每次请求都写审计日志。永不打印、复述或发送 token；CLI 已做输出脱敏，但仍不要在命令文本/文件中传播它。
- **先检查再改动**：任何世界或网络变更（`transfer`、`ae.storage.extract/inject`、样板/部件写入、合成下单）前先 `inspect`/查询确认句柄与资源，支持 `dryRun` 的操作先 dryRun。句柄由位置/UUID 派生，不要编造或跨维度猜测句柄。
- **不要猜英文物品名**：玩家说中文物品名时先用 `items.resolve` 或直接中文查询；多个候选先确认，不要按英文翻译猜测注册名。
- **不要调用 `debug.*`**（`debug.command` / `debug.stop`）：它们会改世界、推进机器或关闭服务器，仅用于显式测试服务器；正常玩家请求只用正常 RPC。
- **只对已加载区块生效**：tea 不会加载区块；`-32000` 未知句柄/对象、`-32001` 区块或节点未加载是常见结果。不要用调试命令强制加载来绕过。
- 所有方法在服务端 tick 线程执行，阻塞调用（`events.poll`、`ae.craft.plan/order`、合成计划）可能耗时数秒；给 `--timeout-ms` 留足时间。工作台合成任务串行；`transfer` 是原子的，`moved:0` 正常。
- AE 规则全部生效：空白样板消耗、网络/存储容量、存储总线、CPU 规则、优先级等；没有玩家身份/权限分级，操作以系统身份执行。不要试图绕过 AE 规则或直接改 NBT。
- 公共聊天所有在线玩家可见；没有私聊。回复保持简短、与请求相关。
- 错误是数据：读取 `code/message/data`，不要原样重试无效参数或未加载句柄；按错误码决定修正参数、重新检查状态或向用户报告。

## 错误码

- 标准 JSON-RPC：`-32700` 解析错误、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误（含 `chat.*` 参数非法）、`-32603` 内部错误。
- 业务码：`-32000` 未知句柄/网络/节点/CPU/范围起点；`-32001` 区块未加载/节点未加载；`-32002` 不支持（含 `agentChat.enabled=false` 时的 `chat.*`、调试命令未开启、节点非样板供应器、部件字段/能力不支持）；`-32003` 状态不允许（含样板槽占用/无空槽/存储无法接收/合成提交失败/服务器未运行/CPU 不接受任务）；`-32004` 找不到（含未知配方/任务、样板槽为空、无空白样板）；`-32005` 合成目标查询歧义（`data` 为候选数组）；`-32006` 合成不可行/失败；`-32099` 内部错误。
- 客户端侧错误码（字符串）：`E_USAGE` 参数/用法错误、`E_CONFIG` 配置读取或格式错误、`E_CONNECT` 连接失败/提前关闭、`E_TIMEOUT` RPC 或连接超时。
- `wait` 的 `timedOut:true` 不属于错误；只有 stderr 出现错误 JSON 且退出码非 0 才算失败。

## 参考

具体参数、返回结构、`Select` 规则、`ResourceKey`/`ResourceSpec`/`PatternSpec`、分页与限制、事件结构、错误码细节见 [references/protocol.md](references/protocol.md)（通用/AE 前）与 [references/protocol-ae.md](references/protocol-ae.md)（AE/AE 后）。两份文件由仓库的 `docs/protocol.md`、`docs/protocol-ae.md` 通过 `node scripts/sync-skill-protocol.mjs` 同步；升级协议后先重新同步。`chat.*` 是协议 v3 新增内容，若本地参考副本与服务端 `info` 不一致，以服务端和仓库最新文档为准。
