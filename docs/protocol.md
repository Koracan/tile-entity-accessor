# 协议与 API 参考

面向外部 AI agent、脚本和客户端开发者：连接方式、JSON-RPC 方法、数据结构和语义。安装配置见 [server-setup.md](server-setup.md)。

## 连接与鉴权

- 端点：`ws://<bindAddress>:<port>/`，默认 `ws://127.0.0.1:25580/`。
- 鉴权：握手头 `Authorization: Bearer <token>`，或 URL 参数 `?token=<token>`。失败返回 HTTP 401。
- 消息：JSON-RPC 2.0 文本帧。请求带 `id`；响应为 `result` 或 `error:{code,message,data?}`。
- 服务端主动通知：`{"jsonrpc":"2.0","method":"event","params":{...}}`（订阅事件后推送）。
- 每个请求都会写服务端审计日志。
- 所有方法都在服务器 tick 线程执行；阻塞查询（如 `events.poll`）通过延迟响应实现，不会阻塞主线程。

## 句柄与物品

- 句柄由位置/UUID 派生，重启稳定：
  - `c-<16hex>`：物理容器/仓室
  - `m-<16hex>`：逻辑机器/多方块（控制器坐标）
  - `n-<16hex>`：AE 网络（网格 UUID）
- 物品（StackView）：`{item:"minecraft:coal", meta?, count, display?, nbtDigest?, nbt?}`
  - `meta` 为 0 时省略；`nbt` 仅在 `inspect` 传 `nbt:true` 时返回；`nbtDigest` 是规范化 NBT JSON 的 SHA-1。
- 物品查询串：匹配注册名、`注册名@meta`、显示名精确/包含（均不区分大小写）。歧义时返回 `-32005`（`data` 为候选 StackView 列表）。
- 配方输入（IngredientView）：`{count, options:[{item, meta}]}`；`meta:-1` 表示矿物词典通配任意 meta。
- 配方视图（RecipeView）：`{id, kind:"vanilla", durationTicks:0, inputs:[IngredientView], outputs:[StackView], favorite:bool}`。

## 方法总览

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `session.info` | `{}` | `{modVersion, protocolVersion, port, gameTime, connections}` |
| `search` | `{kind?, dim?, box?:{min,max}, item?, name?, summary?, limit?=50(最大200), cursor?}` | `{results:[{handle,kind,name,pos,machine?,matches?,items?}], nextCursor?}` |
| `inspect` | `{handle, nbt?}` | `{handle, kind, name, pos, machine?, parts, slots}` |
| `transfer` | `{from:Select, to:Select, item?, count?\|"max", dryRun?}` | `{moved, dryRun, items:[StackView], toCapacityLeft}` |
| `recipe.find` | `{item, limit?=50(最大200)}` | `{recipes:[RecipeView], total, limit}` |
| `recipe.get` | `{recipeId}` | `RecipeView` |
| `recipe.pool.list` | `{}` | `{recipes:[RecipeView], unresolved:[recipeId]}` |
| `recipe.pool.add` | `{recipeId}` | `{recipeId, added, favorite:true}` |
| `recipe.pool.remove` | `{recipeId}` | `{recipeId, removed}` |
| `recipe.pool.clear` | `{}` | `{removed}` |
| `recipe.pool.reload` | `{}` | `{count, unresolved}` |
| `craft.plan` | `{item, count}` | `{item, count, feasible, steps:[...], missing:[{item,count}]}` |
| `craft.order` | `{item, count, to:{handle, slot?}}` | `{jobId}`；规划不可行时返回 `-32006`（`data.missing`） |
| `job.status` | `{jobId}` | `{jobId, state, item, count, progress:{stepsDone,stepsTotal,currentStep?}, result?, error?}` |
| `job.list` | `{}` | `{jobs:[...], activeJobId?}` |
| `job.cancel` | `{jobId}` | `{cancelled}` |
| `events.subscribe` | `{types?, handles?}` | `{ok:true}` |
| `events.unsubscribe` | `{}` | `{ok:true}` |
| `events.poll` | `{after?, types?, handles?, limit?=100(最大1000), timeoutTicks?=0}` | `{events, nextSeq, timedOut}` |
| `ae.list` | `{}` | `{networks:[{handle,nodeCount,powered,storageTypes,craftingCpus,busyCpus}]}` |
| `ae.inspect` | `{handle, nbt?}` | `{handle, powered, energy, nodes, storage, crafting}` |
| `debug.command` | `{command}`（仅 `bea debug ...` / `beadebug ...`） | `{command, result, lines:[...]}`；需 `enableTestCommands` |
| `debug.stop` | `{}` | `{stopping:true}`；需 `enableTestCommands` |

## 容器与机器

### search

`kind` 可为 `container | chest | machine | multiblock | any`；`box` 指定维度坐标范围；`item` 按物品查询串过滤；`name` 过滤名称；`summary:true` 在结果中附带聚合 `items`；`cursor` 用于翻页。结果按维度/坐标/句柄排序。

### inspect

返回 `parts`（多方块/机器的组成部件）和 `slots`：`{owner, index, role, label, capacity, canInsert, canExtract, item?}`。
`machine` 为 `{formed, running, active, progress, maxProgress, reason, error, extra}`；焦炉的流体在 `machine.extra.fluids`。

### transfer

- `Select = {handle, slot?, role?}`。
- 普通容器默认 `role:"all"`；机器必须显式给 `role:"input"` 或 `"output"`；`slot` 只对普通容器有效。
- `item` 省略表示任意物品；`count` 省略或 `"max"` 表示尽量多；`dryRun:true` 只模拟。
- 单次调用原子执行（模拟后一次性应用），失败不改动；`moved:0` 是正常结果，不是错误。

## 收藏配方池与工作台合成

递归合成只使用 `config/bea-pool.json` 中收藏的工作台配方；全局配方目录只用于 `recipe.find`/`recipe.get`。

典型流程：

```js
// 1. 浏览候选工作台配方（类似 NEI 配方列表）
const found = await rpc.call('recipe.find', { item: 'minecraft:stick' });
// 从 found.recipes 选择目标配方，查看 id/inputs/outputs/favorite

// 2. 收藏（顺序即优先级，自动写入 config/bea-pool.json）
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:56392' });
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:29154' });

// 3. 规划/下单（只能使用池中的配方递归）
const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
const order = await rpc.call('craft.order', {
  item: 'minecraft:stick', count: 4, to: { handle: chestHandle }
});
```

语义与限制：

- `craft.plan` 的目标只在收藏池可产出物中解析；找不到返回 `-32004` 并提示先 `recipe.find` + `recipe.pool.add`；歧义返回 `-32005`。
- 规划先扣当前库存，再按收藏顺序递归展开配方；缺料返回 `feasible:false` 和聚合后的 `missing`（非错误）。
- `craft.plan.steps[]`：`{recipe, kind, crafts, durationTicks, consumes:[StackView], produces:[StackView]}`，依赖在前。
- 执行是虚拟工作台（无需世界中有工作台方块）：普通容器 → 空闲机器输出 → 空闲机器输入取料，不碰运行中的机器；只支持 `kind:"vanilla"` 的工作台步骤。
- 成品与多余中间产物投递到 `to`；若放不下则尝试其他普通容器，最后以掉落物形式掉在 `to` 位置。结果见 `job.status.result = {delivered, produced, leftoverDropped}`。
- 只支持从 `CraftingManager` 可内省的有序/无序/矿物词典配方；带耐久工具作为原料的配方以及自定义 `IRecipe` 会被跳过。
- 不收集/不支持机器配方；机器的操作只有 `inspect`/`transfer`/`events`。

### job 状态

状态：`queued | running | done | failed | cancelled`。同一时间只有一个 job 运行，其余 FIFO 排队。`job.cancel` 对排队任务立即取消；对运行中任务在当前 tick 边界停止，并尽力投递缓冲区内已有物品。`job.state` 事件数据：`{jobId, state, item, count, error?}`。

## 事件

- `events.subscribe {types?, handles?}`：替换该连接的订阅；匹配事件以 `event` 通知推送。
- `events.poll {after?, types?, handles?, limit?, timeoutTicks?}`：不带 `after` 只等待新事件；带 `after` 返回序号大于它的缓存事件；无匹配且 `timeoutTicks>0` 时延迟到事件到达或超时。
- 返回：`{events:[{seq,type,tick,handles,data}], nextSeq, timedOut}`。
- 事件类型：
  - `machine.state`：`data = {handle, state:MachineState}`，`handles=[handle]`；每 5 tick 检查，状态变化时发布。
  - `job.state`：`data = {jobId, state, item, count, error?}`，`handles=[]`。

## AE 只读视图

- `ae.list {}` → 网络摘要 `{handle, nodeCount, powered, storageTypes, craftingCpus, busyCpus}`。
- `ae.inspect {handle, nbt?}` → `{handle, powered, energy:{stored,maxStored,avgUsage,avgInjection}, nodes:[{type,name,pos,active,meetsChannelRequirements,flags?}], storage:{items:[StackView], totalTypes}, crafting:{cpus:[...]}}`。
- 仅发现已加载区块里接入 AE 网格的节点/部件；不提供任何写入操作。

## 调试 RPC

仅在服务端配置 `enableTestCommands=true` 时可用（见 [server-setup.md](server-setup.md)）：

- `debug.command {command}`：只接受 `/bea debug ...` 或 `/beadebug ...`（可带或不带前导 `/`），在服务器主线程执行并返回捕获到的输出行 `{command, result, lines}`。
- `debug.stop {}`：请求服务器正常关闭。

## 错误码

- 标准 JSON-RPC：`-32700` 解析错误、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误、`-32603` 内部错误。
- 业务码：`-32000` 未知句柄、`-32001` 区块未加载/方块实体不存在、`-32002` 不支持、`-32003` 状态不允许、`-32004` 找不到物品/配方/任务、`-32005` 物品查询歧义（`data` 候选列表）、`-32006` 合成不可行（`data.missing`）、`-32099` 内部错误。

## v1 边界（调用方视角）

只对已加载区块生效；不搬流体；AE 只读；工作台合成仅限收藏池；合成任务串行且不跨重启持久化。
