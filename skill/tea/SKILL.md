---
name: tea
description: Use when the user asks about or wants to inspect, transfer, craft, or configure items, fluids, machines, or AE2 networks on a GTNH / Minecraft server managed by tea (Tile Entity Accessor).
---

# tea（Minecraft 服务器控制）

tea 是 Minecraft 服务端 mod 的 WebSocket JSON-RPC 控制面。本 skill 用零依赖 CLI `tea.mjs`（Node >= 22，使用内置 WebSocket，无需安装依赖）访问它。

CLI 位于**本 SKILL.md 所在目录的 `scripts/tea.mjs`**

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
- **协议版本检查**：开始操作前先运行 `node scripts/tea.mjs info`，确认返回的 `protocolVersion === 6`。若版本不匹配，停止操作并告知调用方需要匹配的服务端 mod 与 skill 版本；不提供旧协议兼容。

## 命令速查

```bash
# 读取服务端信息（session.info）
node scripts/tea.mjs info

# 能力清单（help.list）：不记得有哪些能力时先看它
node scripts/tea.mjs list
node scripts/tea.mjs list --group ae-crafting
node scripts/tea.mjs list --search 样板
node scripts/tea.mjs list --errors

# 单项帮助（help.get）：方法、公共类型或概念主题
node scripts/tea.mjs help transfer
node scripts/tea.mjs help transfer --include-types
node scripts/tea.mjs help Select
node scripts/tea.mjs help select-rules

# 调用任意方法：参数为内联 JSON、@文件，或 - 从 stdin 读取；省略参数时为 {}
node scripts/tea.mjs call search '{"kind":"container","limit":20}'
node scripts/tea.mjs call items.resolve '{"query":"钢锭"}'
node scripts/tea.mjs call transfer @params.json
echo '{"handle":"c-0123456789abcdef"}' | node scripts/tea.mjs call inspect -

# 等待事件（events.poll）
node scripts/tea.mjs wait --types machine.state,job.state --after 0 --timeout-ticks 100 --limit 50
node scripts/tea.mjs wait --types ae.craft.state --handles n-0123456789abcdef --after 12
```

通用选项：`--url`、`--token`、`--cfg`、`--timeout-ms`（默认 180000，作用于连接和 RPC；`ae.craft.plan/order` 或长的 `wait` 可能需要调大）。`list` 选项：`--group ID`、`--search TEXT`、`--errors`（CLI 以 `details:true` 调用 `help.list`，包含方法简述、类型与错误码描述）；`help` 选项：`--include-types`（以 `includeTypes:true` 调用 `help.get`，展开引用的公共类型定义；默认省略 `types`）；`list`/`help` 默认输出文本，加 `--json` 输出服务端原始结果。`wait` 选项：`--types a,b`、`--after SEQ`（省略时只等待新事件）、`--handles h1,h2`（逗号分隔或重复给出）、`--timeout-ticks N`（服务端等待 tick 数，0 表示不等待）、`--limit N`。

- 成功：结果 JSON 输出到 stdout，退出码 0。
- 失败：stderr 输出一行 `{"code","message","data"}` JSON，退出码非 0（RPC 错误退出码 1）。RPC 错误保留服务端的数值 `code`、`message` 和 `data`（没有时为 `null`）；本地错误使用字符串 code：`E_USAGE`、`E_CONFIG`、`E_CONNECT`、`E_TIMEOUT`。
- **先查再调**：不记得能力先 `list`；不确定参数、返回、限制或错误码先 `help <方法名|类型名|概念id>`，不要猜参数形状或字段名。`help` 会给出参数、返回、说明、错误码、引用类型与相关概念索引。
- `call` 不绑定方法列表：直接把方法名和 JSON 参数传给 `call`。
- `list` 只给简要能力索引（每个方法一行简述，`--group`/`--search` 可过滤，`--errors` 附错误码表）；`help` 默认省略引用类型定义，需要字段定义时加 `--include-types`；概念正文用 `help <概念id>`。
- 协议 v6 默认返回精简结果（详见 `help compact-results`）：物品/流体使用紧凑 token（如 `item@meta*count!nbtDigest`、`~fluid*amount`），显示名集中在响应级 `names` 字典或 AE 资源令牌内联名称（`|名称`）；`search` 的 `pos` 是 `[dim,x,y,z]`，其 `matches`/`items` 与 `transfer` 的 `items`/`fluid` 均为 token；`inspect` 只列占用槽位并用 `empty` 区间压缩空槽；`recipe.find/get/pool.list`、`craft.plan`、`ae.network.get/resolve`、`ae.storage.list`、`ae.providers.list`、`ae.part.list`、`help.list` 均按 v6 精简形状返回；`ae.patterns.*` 的 `inputs`/`outputs`、`ae.craft.*` 的资源字段及 `ae.part.get/update` 的 `filterSlots` 均为 AE 资源 token（可带 `+` 与内联名称，NBT 在响应级 `nbt` 映射），不要按旧字段猜测。

## 工作流

### 0. 中文物品名

玩家用中文说物品名时**不要猜英文名**。

- 先 `items.resolve {"query":"<中文名或别名>"}`，或直接把中文名传给支持查询串的字段（列表见 `help item-queries`）。多个候选时列出中文名/物品 ID 向玩家确认，或结合容器/AE/配方结果选择。
- 物品身份用规范注册名 `item` + `meta`（`注册名@meta`）；NBT 变体与矿辞的处理见 `help item-queries`、`help items.resolve`。
- `items.resolve` 返回 `-32002` 表示服务端未加载 `itempanel.csv`，退回英文名/注册名并告知调用方。

### 1. 搜索 → 检查 → dryRun → 搬运

1. `search` 找句柄（`handle/kind/name/pos`），注意 `limit`/`cursor` 分页。
2. `inspect {"handle":"..."}` 查看实际槽位、流体端口、电路槽与机器状态；选择规则见 `help Select`、`help select-rules`。
3. 任何世界/网络变更前先确认句柄与资源；支持 `dryRun` 的操作先 `dryRun:true` 检查结果，再对**同一参数**正式执行。
4. 完成标准：操作结果与预期一致；结果异常先检查句柄、选择器和物品名，不要盲目重试。

### 2. AE 网络与合成

- 先 `ae.list` 找网络句柄（`n-...`）；需要拓扑时用 `ae.network.get` 或 `ae.network.resolve`。
- 存储：`ae.storage.list` / `ae.storage.get` 查询；`ae.storage.extract`（AE → 世界）/ `ae.storage.inject`（世界 → AE）搬运，先 dryRun。
- 工作台合成：`recipe.find` 浏览 → `recipe.pool.add` 收藏 → `craft.plan` 规划 → `craft.order` 下单得到 `jobId` → `job.status` 或 `wait --types job.state` 跟踪到 `done|failed|cancelled`。规则与工具兑换见 `help recipe-crafting`、`help tool.redeem`。
- AE 合成：`ae.craft.plan`（先模拟）→ `ae.craft.order`（返回 `jobId`、可选 `cpu`）→ `ae.craft.status` 或 `wait --types ae.craft.state`；`ae.craft.list` 查看 CPU 与任务。
- 样板与部件：修改前先 `ae.providers.list` / `ae.patterns.list` / `ae.part.list` / `ae.part.get`；写入约束见 `help ae-patterns`、`help ae-part-config`。
- 失败时读取 `code/message/data` 再决定下一步。

### 3. Minecraft 公共聊天回复

- 回复来源为 Minecraft 的消息时，发到 Minecraft **公共聊天**（所有在线玩家可见）：
  - 如果当前会话有 `mc_send_message` 工具（dsh-tea 插件提供），优先调用它：`{"text":["第一行","第二行"]}`。
  - 否则用 CLI：`node scripts/tea.mjs call chat.send '{"text":"收到，马上处理"}'`。
- 只回复到对应的渠道：Minecraft 来源的消息用 `mc_send_message` 或 `chat.send`；QQ 来源的消息用 `qqbot_send_message`。最终回复不会自动发送，必须显式发送。不要在公共聊天里发送 token、内部配置或敏感信息。
- `chat.next` / `chat.ack` 正常由 dsh-tea 插件循环处理，只有调试/自动化时才直接调用；未处理完不要提前 ack。语义见 `help chat`、`help chat.send`。

### 4. 等待事件

- `wait` 调用 `events.poll`；返回 `{events, nextSeq, timedOut}`。把 `nextSeq` 作为下一次的 `--after`，避免重复处理；省略 `--after` 时只等待新事件。
- `timedOut:true` 是正常结果（退出码 0），不是错误；不要在紧循环里不带 `timeoutTicks` 反复轮询。事件类型与语义见 `help events`、`help events.poll`。

## 硬边界

- **token = 全部权限**：服务端每次请求都写审计日志。永不打印、复述或发送 token；CLI 已做输出脱敏，但仍不要在命令文本/文件中传播它。
- **先检查再改动**：任何世界或网络变更（`transfer`、`ae.storage.extract/inject`、样板/部件写入、合成下单）前先 `inspect`/查询确认句柄与资源，支持 `dryRun` 的操作先 dryRun。句柄由位置/UUID 派生，不要编造或跨维度猜测句柄。
- **不要猜英文物品名**：玩家说中文物品名时先用 `items.resolve` 或直接中文查询；多个候选先确认，不要按英文翻译猜测注册名。
- **不要调用 `debug.*`**（`debug.command` / `debug.stop`）：它们会改世界、推进机器或关闭服务器，仅用于显式测试服务器；正常玩家请求只用正常 RPC。
- **只对已加载区块生效**：tea 不会加载区块；不要用调试命令强制加载来绕过未加载结果。
- 阻塞调用可能耗时数秒，给 `--timeout-ms` 留足时间。
- AE 规则全部生效；没有玩家身份/权限分级，操作以系统身份执行。不要试图绕过 AE 规则或直接改 NBT。
- 公共聊天所有在线玩家可见；没有私聊。回复保持简短、与请求相关。
- 错误是数据：读取 `code/message/data`，不要原样重试无效参数或未加载句柄；方法与错误码细节用 `help <方法名>`，总表用 `list --errors`。

## 错误与退出码

- 服务端错误码与每个方法的错误条件用 `list --errors`（错误码总表）和 `help <方法名>`（该方法声明的错误码）查看。
- 客户端侧错误码（字符串）：`E_USAGE` 参数/用法错误、`E_CONFIG` 配置读取或格式错误、`E_CONNECT` 连接失败/提前关闭、`E_TIMEOUT` RPC 或连接超时。
- `wait` 的 `timedOut:true` 不属于错误；只有 stderr 出现错误 JSON 且退出码非 0 才算失败。

## 参考

- **能力清单**：`node scripts/tea.mjs list`（服务端 `help.list`，CLI 传 `details:true`）；可按 `--group`/`--search` 过滤，`--errors` 附错误码表（含描述）。直接 `call help.list` 默认不带描述，需要时传 `{"details":true}`。
- **单项说明**：`node scripts/tea.mjs help <方法名|类型名|概念id>`（服务端 `help.get`）；方法返回参数、返回形状、说明、错误码与相关概念，类型返回字段定义，概念返回规则正文；默认省略引用的公共类型定义，加 `--include-types`（服务端 `includeTypes:true`）展开。
- **规则与边界概念**：`help select-rules`、`help item-queries`、`help recipe-crafting`、`help ae-resources`、`help events`、`help chat`、`help boundaries` 等。
- 需要原始 JSON 时给 `list`/`help` 加 `--json`，或直接 `call help.list` / `call help.get`。
- 若本地 skill 与服务端 `info` 返回的 `protocolVersion` 不一致，以服务端版本为准并报告不匹配。
