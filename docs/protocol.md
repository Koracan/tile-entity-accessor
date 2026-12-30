# 协议与 API 参考（Protocol v3）

面向外部 AI agent、脚本和客户端开发者：连接方式、JSON-RPC 方法、数据结构和语义。安装配置见 [server-setup.md](server-setup.md)，v3 规格见 [spec/v3.md](spec/v3.md)（v2 历史规格见 [spec/v2.md](spec/v2.md)）。

## 连接与鉴权

- 端点：`ws://<bindAddress>:<port>/`，默认 `ws://127.0.0.1:25580/`。
- 鉴权：握手头 `Authorization: Bearer <token>`，或 URL 参数 `?token=<token>`。失败返回 HTTP 401。
- 消息：JSON-RPC 2.0 文本帧。请求带 `id`；响应为 `result` 或 `error:{code,message,data?}`。
- 服务端主动通知：`{"jsonrpc":"2.0","method":"event","params":{...}}`（订阅事件后推送）。
- 每个请求都会写服务端审计日志。
- 所有方法都在服务器 tick 线程执行；阻塞查询（如 `events.poll`）和需要多 tick 的 AE 合成计算（`ae.craft.plan/order`）通过延迟响应实现，不会阻塞主线程。
- `session.info` 的 `protocolVersion` 为 **3**。

## 句柄与资源 JSON

句柄由位置/UUID 派生，重启稳定：

- `c-<16hex>`：物理容器/普通方块实体（箱子、容器、纯流体方块、单方块机器句柄也可用 `c-`/`m-` 规则，见下）；
- `m-<16hex>`：逻辑机器/多方块（控制器坐标）；
- `n-<16hex>`：AE 网络（网格 UUID）；
- `p-<16hex>`：AE 节点/部件（由维度、坐标与部件所在面派生；方块节点侧面省略）；
- `k-<16hex>`：AE 合成 CPU（由 CPU 结构方块包围盒派生）。

### 世界容器物品（StackView）

`search`/`inspect`/`transfer` 返回的世界物品沿用 v1 形状（**没有** `kind` 字段）：

`{item:"minecraft:coal", meta?, count, display?, displayZh?, nbtDigest?, nbt?}`

- `meta` 为 0 时省略；`display` 为服务端英文显示名；`displayZh` 仅在服务端加载了 `itempanel.csv` 且该物品身份有唯一中文名时出现；`nbt` 仅在相应方法要求/传入 `nbt:true` 时返回；`nbtDigest` 是规范化 NBT JSON 的摘要，仅在物品有 NBT 时出现。
- 物品查询串（搜索/搬运过滤）：匹配注册名、`注册名@meta` 精确，或英文显示名/CSV 中文显示名精确与包含（忽略大小写、全角半角差异和空白）；查询串等于已注册的矿辞名（忽略大小写）时，匹配该矿辞的所有成员物品。StackView 只描述精确物品身份，不包含矿辞；需要完整信息（含矿辞）时调用 `items.resolve`。
- 流体查询串：匹配 Forge 流体名精确，或显示名包含（不区分大小写）。

### 物品 ID 别名

物品 ID `gregtech:gt.metaitem.01` 在协议边界统一使用别名 `:gmi`（以冒号开头，避免与其他物品注册名冲突）。所有返回物品 JSON 的 `item` 字段（StackView、ResourceStack/ResourceKey、配方输入选项/输出、`items.resolve` 候选、job/事件中的物品以及错误信息和调试输出）都缩写为 `:gmi`，需要 meta 时配合 `meta` 字段或 `:gmi@<meta>` 使用；服务端内部仍保存完整注册名。所有物品输入和物品查询串（`search.item`、`transfer.item`、`ae.storage.list.query`、`ae.patterns.list.query`、`recipe.find.item`、`craft.plan/order.item`、`items.resolve.query`、ResourceSpec/ResourceKey 的 `item`、调试命令的 `<item[@meta]>`）均接受 `:gmi` 及 `:gmi@<meta>`；完整注册名写法继续兼容。其他物品 ID 不受影响。

### AE 统一资源视图

- **ResourceStack**（AE 返回条目）：
  - 物品：`{kind:"item", item, meta?, count, display?, nbtDigest?, nbt?}`（`meta` 为 0 时省略；`nbt` 仅在 `ae.storage.list` 传 `nbt:true` 时返回；有 NBT 时带 `nbtDigest`）；
  - 流体：`{kind:"fluid", fluid, amount, display?}`（`fluid` 是 Forge 流体名，`amount` 单位 mB，64 位整数）。
- **ResourceKey**（标识存储类型，不含数量）：
  - 物品：`{kind:"item", item, meta?, nbtDigest?}`；省略 `meta` = 0，省略 `nbtDigest` = 无 NBT；
  - 流体：`{kind:"fluid", fluid}`。
  - 对物品，省略 `nbtDigest` 或给空串时匹配无 NBT 变体（不是歧义错误）。
- **ResourceSpec**（输入，如样板/过滤槽/合成目标）：ResourceStack 形状但 `count`/`amount` 可省略（默认 1）。物品用 `count`；流体优先用 `amount`，也接受 `count` 作为别名。物品 NBT 只能用类型化 JSON 对象 `nbt` 给出；只给非空 `nbtDigest` 无法重建物品栈，返回 `-32602`。省略 `kind` 时可由唯一出现的 `item`/`fluid` 推断类型。
- **物品名索引**：服务端加载 `config/itempanel.csv`（NEI 物品面板 CSV；配置项 `itemNames.itemPanelCsv`）后，`ResourceSpec`/`ResourceKey` 的 `item` 除注册名外也接受 CSV 中文名或注册名查询；若解析出多个不同 `item`/`meta` 候选，返回 `-32005` 且 `data` 为候选数组；省略 `meta` 时使用唯一候选的 meta，显式给出 `meta` 时按该 meta 过滤候选。

## 方法总览

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `session.info` | `{}` | `{modVersion, protocolVersion:3, port, gameTime, connections}` |
| `items.resolve` | `{query, limit?=50(最大200), cursor?}` | `{query, candidates:[{item, meta?, displayZh?, display?, hasNbt?, ores:[string], match}], total, nextCursor?}` |
| `search` | `{kind?, dim?, box?:{min,max}, item?, name?, summary?, limit?=50(最大200), cursor?}` | `{results:[{handle,kind,name,pos,machine?,matches?,items?}], nextCursor?}` |
| `inspect` | `{handle, nbt?}` | `{handle, kind, name, pos, machine?, parts, slots, fluidPorts}` |
| `transfer` | `{from:Select, to:Select, item?, fluid?, count?\|"max", dryRun?}` | 物品：`{moved,dryRun,items,toCapacityLeft}`；流体：`{moved,dryRun,fluid,toCapacityLeft}` |
| `recipe.find` | `{item, direction?="produces"\|"uses", kind?="vanilla"\|"machine", mapId?, limit?=50(最大200)}` | `{recipes:[RecipeView], total, limit}` |
| `recipe.get` | `{recipeId}` | `RecipeView` |
| `recipe.pool.list` | `{}` | `{recipes:[RecipeView], unresolved:[recipeId]}` |
| `recipe.pool.add` | `{recipeId}` | `{recipeId, added, favorite:true}` |
| `recipe.pool.remove` | `{recipeId}` | `{recipeId, removed}` |
| `recipe.pool.clear` | `{}` | `{removed}` |
| `recipe.pool.reload` | `{}` | `{count, unresolved}` |
| `craft.plan` | `{item, count}` | `{item, count, feasible, steps:[...], missing:[{item,count}]}` |
| `craft.order` | `{item, count, to:{handle,slot?}}` | `{jobId}`；不可行返回 `-32006`（`data.missing`） |
| `tool.redeem` | `{from:Select, to?:Select, dryRun?}` | `{dryRun, tool, toolType, maxDurability, damage, remainingDurability, durabilityPerUse, uses, unusedDurability, redeemed, source, destination, toCapacityLeft}` |
| `job.status` | `{jobId}` | `{jobId, state, item, count, progress:{stepsDone,stepsTotal,currentStep?}, result?, error?}` |
| `job.list` | `{}` | `{jobs:[...], activeJobId?}` |
| `job.cancel` | `{jobId}` | `{cancelled}` |
| `events.subscribe` | `{types?, handles?}` | `{ok:true}` |
| `events.unsubscribe` | `{}` | `{ok:true}` |
| `events.poll` | `{after?, types?, handles?, limit?=100(最大1000), timeoutTicks?=0}` | `{events, nextSeq, timedOut}` |
| `chat.next` | `{timeoutTicks?=100, limit?=8}` | `{messages:[ChatMessage], timedOut}` |
| `chat.ack` | `{ids:[string]}` | `{acked}` |
| `chat.send` | `{text:string}` | `{lines, players}` |
| `ae.list` | `{}` | `{networks:[{handle,powered,nodeCount,itemTypes,fluidTypes,craftingCpus,busyCpus}]}` |
| `ae.network.get` | `{handle, scope?, filter?, cursor?, limit?=200(最大1000)}` | `{network, nodes, truncated, nextCursor?}` |
| `ae.network.resolve` | `{pos:{dim,x,y,z}, side?}` | `{handle, nodes:[nodeRef...]}` |
| `ae.storage.list` | `{handle, channel?, query?, sort?, cursor?, limit?=100(最大1000), nbt?}` | `{resources, matched, totalTypes, nextCursor?}` |
| `ae.storage.get` | `{handle, resource:ResourceKey}` | `{stored, craftable}` |
| `ae.storage.extract` | `{handle, resource:ResourceKey, count?\|"max", to:Select, dryRun?}` | `{moved, dryRun}` |
| `ae.storage.inject` | `{handle, from:Select, resource?:ResourceKey, count?\|"max", dryRun?}` | `{moved, dryRun}` |
| `ae.providers.list` | `{handle, box?, cursor?, limit?=100(最大1000)}` | `{providers, nextCursor?}` |
| `ae.patterns.list` | `{handle, provider?, box?, query?, cursor?, limit?=100(最大1000)}` | `{patterns, nextCursor?}` |
| `ae.patterns.add` | `{provider, slot?, replace?, spec:PatternSpec}` | `{provider, slot, pattern:PatternView}` |
| `ae.patterns.remove` | `{provider, slot, to?:Select}` | `{removed:PatternView}` |
| `ae.craft.plan` | `{handle, resource:ResourceSpec, count:long>0}` | `{resource, count, feasible, bytes, error?, plan?}` |
| `ae.craft.order` | `{handle, resource:ResourceSpec, count:long>0, cpu?}` | `{jobId, cpu?, resource, count}` |
| `ae.craft.list` | `{handle}` | `{cpus:[CpuView], jobs:[JobView]}` |
| `ae.craft.status` | `{jobId}` | `JobView` |
| `ae.craft.cancel` | `{jobId}` | `{cancelled}` |
| `ae.part.list` | `{handle, box?, cursor?, limit?=100(最大1000)}` | `{parts, nextCursor?}` |
| `ae.part.get` | `{node}` | 部件配置快照（见下） |
| `ae.part.update` | `{node, settings?, priority?, filterSlots?, oreFilter?, levelEmitter?}` | 与 `ae.part.get` 相同形状 |
| `debug.command` | `{command}`（仅 `tea debug ...` / `teadebug ...`） | `{command, result, lines:[...]}`；需 `enableTestCommands` |
| `debug.stop` | `{}` | `{stopping:true}`；需 `enableTestCommands` |

### items.resolve

用物品名索引解析物品查询串，按精确注册名/`注册名@meta`、中文名精确、中文名前缀、中文名包含的优先级返回候选，适合 Agent 在搜索或操作前确认标准物品规格；该接口也是查询物品完整信息（含矿辞归属）的入口。精确注册名/`注册名@meta` 即使在 CSV 中没有对应行（例如 NEI 折叠分组里的元数据变体或被 NEI 隐藏的物品），只要服务端物品注册表存在该物品，仍会按 `match:"item"` 返回注册表候选，并带服务端英文 `display`（没有 CSV 中文名时不带 `displayZh`）。每个候选带 `ores:[string]`（该精确 `item`/`meta` 所属矿辞名的排序数组，不属于任何矿辞时为空数组）；StackView/ResourceStack/配方产物等其它物品 JSON 不携带矿辞，需要时再调用 `items.resolve`。`query` 等于已注册矿辞名（忽略大小写）时，除原有名称匹配外，还会返回该矿辞的所有成员物品候选（`match:"ore"`，按 `item`/`meta` 确定性排序，与已有候选按身份去重；通配 meta 成员以 `meta:-1` 表示）。候选的 `match` 为 `item`、`ore`、`exact`、`prefix` 或 `contains`；`meta` 为 0 时省略；`displayZh` 仅在 CSV 有该物品身份的中文显示名时出现；`hasNbt` 仅在 CSV 对应行为 `true` 时出现（表示该显示名属于 NBT 变体，CSV 不包含 NBT 内容）。索引未加载时返回 `-32002`；`query` 为空、`limit`/`cursor` 非法返回 `-32602`。

返回示例：

```json
{
  "query": "钢锭",
  "candidates": [
    {"item": ":gmi", "meta": 11305, "displayZh": "钢锭", "ores": ["ingotSteel"], "match": "exact"},
    {"item": "Botania:manaResource", "displayZh": "魔力钢锭", "ores": [], "match": "contains"}
  ],
  "total": 2
}
```

### `displayZh` 与中文查询

物品 JSON（世界 `StackView`、AE `ResourceStack`、配方输入选项/配方输出/合成结果中的物品）在索引加载且中文名唯一时带 `displayZh`，同时保留 `item`/`meta` 作为精确定位标识。`search` 的 `item`、`transfer` 的 `item`、`ae.storage.list` 的 `query`、`ae.patterns.list` 的 `query`、`recipe.find`/`craft.plan`/`craft.order` 的 `item` 都可直接使用中文名，也都可以使用矿辞名（匹配该矿辞成员；`recipe.find` 的 `uses` 还匹配直接接受该矿辞的配方输入）；写操作或 `ResourceSpec` 遇到多个候选时先按 `-32005` 的候选或 `items.resolve` 消歧，不要猜测。`items.resolve` 的 `item@meta` 查询可直接用注册名确认物品；CSV 缺少该行时仍返回注册表候选，但只有 CSV 覆盖的物品才有中文名。

## 容器、机器与流体

### search

`kind` 可为 `container | chest | machine | multiblock | fluid | any`；实现流体处理器但没有物品栏的方块/机器以 `kind:"fluid"` 列出。`box` 指定同维度坐标范围；`item` 按物品查询串过滤并返回 `matches` 聚合；`name` 过滤名称；`summary:true` 附带全部物品的聚合 `items`；`cursor` 翻页；结果按维度/坐标/句柄排序。

### inspect

返回 `handle, kind, name, pos`，可选 `machine`，以及：

- `parts`：`[{handle, name, kind}]`（多方块/机器的组成句柄）；
- `slots`：`[{owner, index, role, label, capacity, canInsert, canExtract, item?:StackView}]`；
- `fluidPorts`：`[{owner, index, role, label, capacity, canInsert, canExtract, fluid?:{fluid, amount, display?}}]`；空端口省略 `fluid`。

`machine` 为 `{formed, running, active, progress, maxProgress, error?, reason?, extra?}`；焦炉等机器的流体信息也可能在 `machine.extra.fluids`。

### Select（世界容器/槽位/流体端口选择）

`Select = {handle, owner?, role?, slot?, port?}`：

- `slot` 与 `port` 在同一 Select 中互斥（同时给返回 `-32602`）；
- 物品操作只能用 `owner`、`slot` 或 `role`，传 `port` 返回 `-32602`；
- 流体操作只能用 `port` 或 `role`，传 `slot` 或 `owner` 返回 `-32602`；
- `owner` 是 `inspect.slots[].owner` 返回的 part 物理句柄，不存在返回 `-32602`；
- 普通容器物品：`slot` 指定槽位（可带 `owner`），否则 `role` 默认 `all`（可带 `owner` 限定范围）；
- 机器/多方块物品：可用 `owner` + `slot` 精确选择某个 part 内的槽位（`slot` 取 `inspect.slots[].index`，不存在返回 `-32602`）；也可显式给 `role:"input"`、`"output"` 或 `"storage"`（存储型机器的存储槽用 `"storage"`，可再带 `owner` 限定到某个 part）；机器上只给 `slot` 不给 `owner`，或不给 `role`/精确槽，或给 `"all"`/`"other"` 均返回 `-32602`；
- 流体：`port` 用 `inspect.fluidPorts` 的 `index` 精确选择一个逻辑端口（不存在返回 `-32602`）；否则 `role` 过滤，默认 `all`；已知角色为 `all|input|output|storage|other`，未知角色返回 `-32602`。

### transfer

- 物品模式（未给 `fluid`）：`{from, to, item?, count?, dryRun?}` → `{moved, dryRun, items:[StackView], toCapacityLeft}`。
- 流体模式（给了 `fluid`）：`{from, to, fluid?, count?, dryRun?}` → `{moved, dryRun, fluid:{fluid, amount, display?}, toCapacityLeft}`。
- `item` 与 `fluid` 同时给出返回 `-32602`。
- `count` 为正整数或 `"max"`；省略表示尽量多（`items`/`fluid` 为实际移动量）。
- 单次调用原子执行（模拟后应用，失败回滚），`moved:0` 是正常结果；`dryRun:true` 只模拟。流体模式每次移动源选择中匹配的第一种流体类型。

## 收藏配方池与工作台合成

全局配方目录用于 `recipe.find`/`recipe.get`，包含原版工作台配方与 GT 机器配方（来自 `RecipeMap`，隐藏/禁用/假配方不收集）。`recipe.find` 默认查产物（类似 NEI 的 R）；`direction:"uses"` 查把该物品作为输入的配方（类似 NEI 的 U）；`kind` 和 `mapId` 可过滤工作台/机器或具体 GT 配方表。`item` 查询同样支持中文名和矿辞名。递归合成只使用 `config/tea-pool.json` 中收藏的工作台配方；机器配方可以收藏和浏览，但不会被 `craft.plan`/`craft.order` 使用。

典型流程：

```js
// 1. 浏览候选工作台配方（类似 NEI 配方列表）
const found = await rpc.call('recipe.find', { item: 'minecraft:stick' });
// 2. 收藏（顺序即优先级，自动写入 config/tea-pool.json）
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:56392' });
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:29154' });
// 3. 规划/下单（只能使用池中的配方递归）
const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
const order = await rpc.call('craft.order', { item: 'minecraft:stick', count: 4, to: { handle: chestHandle } });
```

语义与限制：

- 配方输入（IngredientView）：`{count, consumed?:false, options:[...]}`；每个 option 是该输入接受的物品/矿辞选项之一：精确物品为 `{item, meta, displayZh?}`（`meta:-1` 表示该精确物品通配任意 meta，`displayZh` 仅在物品名索引已加载且该物品身份有唯一中文名时出现），矿辞为 `{ore:"ingotIron"}`（表示接受该矿辞任意成员，不再展开为具体成员物品列表）。源配方中明确是矿辞的输入按矿辞显示；工作台配方中若矿辞包含不可安全消耗的工具/容器候选而被过滤，则保留过滤后的具体安全物品选项。`consumed:false` 表示模具/催化剂等不消耗的输入（当前仅机器配方）。
- 配方视图（RecipeView）：`{id, kind:"vanilla"|"machine", mapId?, durationTicks, inputs:[IngredientView], fluidInputs?, outputs:[StackView], byproducts?:[StackView], fluidOutputs?, favorite:bool}`；`outputs` 元素为 StackView，概率性产物额外带 `chance`（0–1 的小数概率，例如 `0.1` 表示 10%；仅非 100% 时出现，省略表示必定产出）；`fluidInputs`/`fluidOutputs` 仅在有流体时出现，`fluidInputs` 元素为 `{fluid, amount, display?}`、`fluidOutputs` 元素为 `{fluid, amount, display?, chance?}`（`amount` 单位 mB，`chance` 规则同上）；`byproducts` 仅在配方有固定副产物（例如容器物品返还的空桶）时出现；配方 id 形如 `vanilla:<index>` 或 `gt:<mapId>:<index>`。
- `craft.plan`/`craft.order` 的目标只在收藏池可产出物中解析；找不到返回 `-32004` 并提示先 `recipe.find` + `recipe.pool.add`；多个候选且查询不够精确返回 `-32005`（`data` 为候选 StackView 数组）。
- 规划先扣当前库存，再按收藏顺序递归展开配方；缺料返回 `feasible:false` 和聚合后的 `missing`（非错误）。`missing` 普通元素为 `{item:StackView, count}`；若缺的是矿辞输入则为 `{ore:"ingotIron", count}`。
- `craft.plan.steps[]`：`{recipe, kind, crafts, durationTicks, consumes:[StackView], produces:[StackView]}`，依赖在前；`produces` 包含配方副产物；`consumes`/`produces` 是实际消耗/产出的具体物品身份（精确 `item`/`meta`，不是矿辞）。
- 执行是虚拟工作台（无需世界中有工作台方块）：普通容器 → 空闲机器输出 → 空闲机器输入取料，不碰运行中的机器；只支持 `kind:"vanilla"` 的工作台步骤。
- 成品与多余中间产物投递到 `to`；若放不下则尝试其他普通容器，最后以掉落物形式掉在 `to` 位置。结果见 `job.status.result = {delivered, produced, leftoverDropped}`。
- 只支持从 `CraftingManager` 可内省的有序/无序/矿物词典配方；自定义 `IRecipe` 会被跳过。配方输入中的工具选项会逐个过滤：普通耐久工具不会在规划时被整把消耗，矿物词典中可用的一次性工具（例如 GigaGramFab 一次性工具）会保留，因此带 GT 工具的常见工作台配方可以先用 `tool.redeem` 兑换出一次性工具再合成；没有可用一次性工具选项的配方仍会被跳过。单个明确指定的非工具容器物品（例如装水桶）会保留其配方，其返还的容器物品（例如空桶）记入 `byproducts`，规划时计入库存、执行时随产物投递；选择列表里的容器物品选项仍会被过滤。
- 机器配方只能查询和收藏，不参与递归合成；实际机器操作仍只有 `inspect`/`transfer`/`events`。
- `job.status` 状态：`queued | running | done | failed | cancelled`；同一时间只有一个 job 运行，其余 FIFO 排队。`job.cancel` 对排队任务立即取消，对运行中任务在当前 tick 边界停止并尽力投递缓冲区内已有物品。

### tool.redeem

显式兑换：把一把普通 GT 工具按剩余耐久整把兑换成 GigaGramFab 一次性工具（`ggfab:gt.ggfab.d1`），不会在合成时自动发生。

- `from` 必须精确选择一个槽位：`handle` + `slot`（机器槽还需要 `owner`，选择规则同 `Select`）；来源槽必须可提取。
- `to` 可选，规则同物品 `Select`；省略时默认放回来源槽位所在容器（来源槽位优先，然后容器其余可插入槽位）。目标容量不足整批一次性工具时返回 `-32003` 且不修改任何槽位。
- 支持 8 类 GT 工具及对应单次工具 meta：File(0, 每次合成损耗 400)、Wrench(1, 800)、Crowbar(2, 100)、WireCutter(3, 400)、HardHammer(4, 400)、SoftMallet(5, 800)、Screwdriver(6, 400)、Saw(7, 200)。`uses = (MaxDamage - Damage) / 每次合成损耗` 向下取整；不足一次合成的余量丢弃并在 `unusedDurability` 返回。每次兑换都会移除整把工具，不能只兑换一部分耐久。
- 电动工具、`Unbreakable` 工具、没有 `GT.ToolStats` NBT 或没有对应一次性工具类型的 GT 工具返回 `-32002`；来源槽为空/不可提取、耐久不足一次合成、目标容量不足返回 `-32003`；参数/槽位选择非法返回 `-32602`；未知句柄返回 `-32000`。
- `dryRun:true` 只模拟。实际执行时所有相关槽位写入是原子的，写入失败会回滚；返回 `redeemed`（一次性工具 StackView，`count = uses`）、`source` 槽位信息和 `destination` 句柄。

## 事件

- `events.subscribe {types?, handles?}`：替换该连接的订阅；匹配事件以 `event` 通知推送。
- `events.unsubscribe {}`：清除该连接订阅。
- `events.poll {after?, types?, handles?, limit?, timeoutTicks?}`：不带 `after` 只等待新事件；带 `after` 返回序号大于它的缓存事件；无匹配且 `timeoutTicks>0` 时延迟到事件到达或超时。
- 返回：`{events:[{seq,type,tick,handles,data}], nextSeq, timedOut}`。
- 事件类型：
  - `machine.state`：`data = {handle, state:MachineState}`，`handles=[handle]`；每 5 tick 检查，状态变化时发布。
  - `job.state`：`data = {jobId, state, item, count, error?}`，`handles=[]`。
  - `ae.craft.state`：`data = {jobId, handle, state, resource:ResourceStack, count, cpu?:{id,name}, error?}`，`handles=[networkHandle]`；在下单及状态变为 `done|cancelled|failed` 时发布。

## 玩家聊天桥

面向外部 agent 的玩家消息队列：玩家用游戏内命令显式入队，agent 通过 `chat.next/ack/send` 消费并回复公共聊天。普通聊天不会被捕获。

### /teabot

- `/teabot <message...>`：仅玩家可执行（控制台执行报错）；把消息加入全局单一队列，并只向发送者发私有反馈（`[tea] Sent to agent`）。请求本身不广播。
- 消息超过 `agentChat.maxMessageLength`（默认 512 字符）或队列已满（`agentChat.queueMax`，默认 64 条未确认消息）时只给发送者明确错误反馈，不入队。
- 消息只保存在内存，不落盘；入队后 `agentChat.queueTtlSeconds`（默认 300 秒）未确认则过期丢弃。

### chat.next

`chat.next {timeoutTicks?=100, limit?=8}` → `{messages:[ChatMessage], timedOut:boolean}`。

- 队列为空且 `timeoutTicks>0` 时延迟响应（同 `events.poll`），有消息或超时后完成；`timeoutTicks<=0` 且无消息时立即返回空列表与 `timedOut:false`。
- 返回的消息对当前连接租约 `agentChat.leaseTicks` 个 tick（默认 600）；未 `ack` 且租约到期后自动回到队列，可再次被取走。
- 连接关闭时释放该连接持有的未确认租约回队列；该连接挂起的长轮询以 `timedOut:true` 完成。

### chat.ack

`chat.ack {ids:string[]}` → `{acked:number}`。只移除当前连接仍持有的租约；未知、未持有或已过期的 id 忽略。

### chat.send

`chat.send {text:string}` → `{lines:number, players:number}`。

- 广播到所有在线玩家；每行内容前加 `agentChat.replyPrefix`（默认 `[Agent]`，前缀与内容之间一个空格）。
- 文本先去 `§` 样式码（`§` 与其后一个字符）；按换行（`\n`/`\r\n`/`\r`）拆分，空行跳过；逐行按 `agentChat.replyChunkLength`（默认 400 字符）切块；返回的 `lines` 是实际广播的块数。
- 没有在线玩家仍成功，`players:0`。没有合法内容时成功返回 `lines:0`。

### ChatMessage

```json
{
  "id": "m-1",
  "seq": 1,
  "time": 1730000000000,
  "tick": 123456,
  "player": { "name": "Steve", "uuid": "..." },
  "pos": { "dim": 0, "x": 12.5, "y": 64.0, "z": -3.5 },
  "text": "帮我看下箱子"
}
```

- `id`/`seq` 在本次服务器运行内全局递增；`time` 为入队 Unix 毫秒时间戳，`tick` 为入队时的服务器世界 tick。
- `pos` 在来源不是玩家（测试注入 `/tea debug chat`）时省略；`/tea debug chat` 与真实玩家走同一入队路径（无位置字段，UUID 由玩家名确定性合成）。
- `agentChat.enabled=false` 时 `chat.next/ack/send` 返回 `-32002`；参数非法返回 `-32602`。

## AE 拓扑

### ae.list

`ae.list {}` → `{networks:[{handle, powered, nodeCount, itemTypes, fluidTypes, craftingCpus, busyCpus}]}`。仅发现已加载区块里接入 AE 网格的节点/部件。

### ae.network.get

`{handle, scope?, filter?, cursor?, limit?=200(最大1000)}`（`limit` 超过 1000 会被截为 1000）。

`scope`（省略为整个网络；给 `scope` 时必须恰好指定 `box`/`around`/`from` 之一）：

- `{box:{dim, min:[x,y,z], max:[x,y,z]}}`：同维度坐标包围盒；
- `{around:{pos:{dim,x,y,z}, radius?:int, hops?:int}}`：`radius` 为同维度 Chebyshev 方块半径；`hops` 为从该位置最近节点（同维度）出发按网格连接 BFS 的跳数；至少给一个，二者可同时给（同时满足）；
- `{from:{node:nodeHandle, hops:int}}`：从网络内指定节点 BFS；节点不属于该网络/不存在返回 `-32000`。

`filter`：`{type?: string, name?: string, active?: bool, meetsChannel?: bool}`；`type`/`name` 为不区分大小写的子串匹配。

响应：

```
{
  network: {handle, powered, energy:{stored,maxStored,avgUsage,avgInjection},
            counts:{total, inScope, matched}},
  nodes: [{handle, pos:{dim,x,y,z}, side?, type, name, active, meetsChannel,
           flags:[string],
           links:[{to, pos:{dim,x,y,z}, side?, inScope, channels?}]}],
  truncated: bool, nextCursor?: string
}
```

- `side` 为 `down|up|north|south|west|east`；方块节点（side=-1）省略该字段；
- `flags` 是 AE `GridFlags` 名称；`type` 为节点机器类名，`name` 为物品表示显示名；
- 每条 `links` 是来自该节点的有向边；指向范围外节点的边保留为边界桩（`inScope:false`）；`channels` 在 AE 报告时出现；
- 节点按 `(dim,x,y,z,side,type,handle)` 确定性排序，links 按目标 handle 等确定性排序；
- 响应总是分页；`counts.total` 是网格节点总数，`inScope` 是范围过滤后数量，`matched` 是再经 `filter` 后数量；`cursor` 是不透明十进制偏移，`nextCursor` 只在还有更多匹配节点时出现。

### ae.network.resolve

`{pos:{dim,x,y,z}, side?}` → `{handle: networkHandle, nodes:[{handle, pos, side?, type, name}]}`。`side` 可为方向名或 ForgeDirection 序号（-1..6）。该坐标无 AE 节点返回 `-32000`。

## AE 存储

### ae.storage.list

`{handle, channel?:"item"|"fluid"|"all"(默认 all), query?, sort?:"name"|"count"|"countDesc"(默认 name), cursor?, limit?=100(最大1000), nbt?:false}`

→ `{resources:[ResourceStack + {craftable?:true}], matched, totalTypes:{item, fluid}, nextCursor?}`。

- `query` 按物品/流体查询串过滤（物品：注册名、`注册名@meta` 精确或显示名包含；流体：名称精确或显示名包含，不区分大小写）。
- 默认按通道（物品在流体之前）及名称/meta/nbtDigest 确定性排序；`count` 升序、`countDesc` 降序，同数量按名称。
- `craftable:true` 仅在可合成时出现；`matched` 是过滤后条目数；`totalTypes` 是整个网络正数量条目数。分页偏移写入 `nextCursor`（十进制字符串）。

### ae.storage.get

`{handle, resource:ResourceKey}` → `{stored:long, craftable:bool}`。找不到条目的资源返回 `stored:0, craftable:false`（不是错误）。

### ae.storage.extract / inject

- `extract {handle, resource:ResourceKey, count?: long|"max", to: Select, dryRun?}`：把 AE 存储中的资源移动到世界容器的物品槽/流体端口 → `{moved: long, dryRun}`。
- `inject {handle, from: Select, resource?: ResourceKey, count?: long|"max", dryRun?}`：把世界容器物品槽/流体端口中的资源注入 AE 存储 → `{moved: long, dryRun}`。
  - `resource` 省略时通道按 `from` 推断：有 `port` → 流体；有 `slot` 或 `owner` → 物品；否则若该 `role` 有槽位则物品，否则流体。
  - 给了 `resource` 时，`to`/`from` 的选中类型必须与资源类型匹配（物品资源不能给 `port`，流体资源不能给 `slot` 或 `owner`）。
- `count` 为正整数或 `"max"`（省略同 max，AE 侧为 64 位数量）；`moved:0` 是正常结果；`dryRun:true` 只模拟。
- 两端先模拟（AE `Actionable.SIMULATE` + 世界槽位/流体端口模拟），计算最大可移动量后再应用；失败时补偿/回滚，不静默复制或销毁资源。
- 只通过 AE 的 `IMEInventory.injectItems/extractItems` 和物品/流体 `IMEMonitor` 操作，动作为非玩家、非机器的系统 `BaseActionSource`；AE 规则（存储元件、优先级、存储总线、虚空元件、容量）全部生效。
- `Select` 规则同 `transfer`；AE 句柄未知返回 `-32000`，网络无网格/不支持返回对应业务码；未知物品/流体在应用阶段返回 `-32002`。

## AE 样板

样板供应器是机器实现 `IInterfaceHost` 的 AE 网络节点（方块或线缆部件），节点句柄同拓扑 `p-...`。

### ae.providers.list

`{handle, box?:{dim,min,max}, cursor?, limit?=100(最大1000)}` → `{providers:[{node, pos, side?, type, name, patternSlots:{size, used}}], nextCursor?}`。按节点位置/类型/句柄确定性排序分页。

### ae.patterns.list

`{handle, provider?:nodeHandle, box?:{dim,min,max}, query?, cursor?, limit?=100(最大1000)}`

→ `{patterns:[{provider, slot, type:"crafting"|"processing", inputs:[ResourceStack], outputs:[ResourceStack], substitutes, beSubstitute, valid}], nextCursor?}`。

- `provider` 指定时必须是该网络中的样板供应器（否则 `-32000`/`-32002`）。
- `inputs`/`outputs` 合并重复资源并求和，顺序确定；`query` 匹配任意输入/输出资源的名称（含 `item@meta`）或显示名包含，不区分大小写。
- 非空但无法解码的槽位仍会列出，`valid:false`。

### ae.patterns.add

`{provider:nodeHandle, slot?:int, replace?:bool(默认 false), spec:PatternSpec}` → `{provider, slot, pattern:PatternView}`（`pattern` 含 `type/inputs/outputs/substitutes/beSubstitute/valid`，不含 provider/slot）。

`PatternSpec`：

- `type`: `"crafting"|"processing"`；
- `inputs`：crafting 必须恰好 9 项（3x3 行优先，`null` 为空槽，仅物品 ResourceSpec）；processing 为 1..9 项物品/流体 ResourceSpec，不允许 `null`；
- `outputs`：crafting 可省略（省略时由配方结果生成）；若给出必须恰好 1 项且与工作台配方结果匹配；processing 必填 1..9 项；
- `substitutes?: bool`（默认 false，NBT `substitute`）、`beSubstitute?: bool`（默认 false）；
- 可选 `author?: string`（默认 `"tea"`）和 `encodedAt?: long`（0..，默认当前毫秒时间戳）。

行为与错误：

- 工作台样板使用 `encodedPattern` 并校验匹配工作台配方；处理样板使用 `encodedUltimatePattern`（支持流体栈）；编码结果必须能通过 `ICraftingPatternItem.getPatternForItem` 解码校验，否则 `-32602`。
- 新增样板从网络物品存储消耗 1 个 AE2 空白样板（先模拟提取）；没有空白样板返回 `-32004`。
- 省略 `slot` 使用第一个空槽位；提供槽位时若已被占用必须传 `replace:true`，否则 `-32003`；无空槽位返回 `-32003`；槽位越界返回 `-32602`。
- 替换时旧编码样板回收到同一网络物品存储（写入前先模拟能否接收，不能接收返回 `-32003` 且不改动）；写入槽位后校验供应器能识别该样板并在需要时调用保存钩子；失败/异常会回滚槽位并归还空白样板，错误带说明（`-32003` 或失败原因）。
- 未知 `provider` 句柄 `-32000`；节点不是样板供应器 `-32002`；供应器世界未加载 `-32001`。

### ae.patterns.remove

`{provider:nodeHandle, slot:int, to?:Select}` → `{removed: PatternView}`。

- `to` 省略：编码样板回收到同一 AE 网络物品存储；
 - 给了 `to`：必须是物品选择（`handle` + 可选 `owner`/`slot`/`role`，不允许 `port`），先模拟能否接收，再把编码样板投递到该世界容器；
- 空槽位返回 `-32004`；槽位越界 `-32602`；目标/AE 存储无法接收返回 `-32003` 且槽位保持不变；未知提供者 `-32000`，非供应器 `-32002`。
- 清空槽位后需通过 AE 变更路径刷新供应器合成列表并校验，失败则回滚。

## AE 合成

- `ae.craft.plan {handle, resource:ResourceSpec, count:long>0}`：`resource` 只用身份（内置数量被忽略），数量以 `count` 为准。响应延迟到 AE 合成模拟计算完成：`{resource:ResourceStack, count, feasible:bool, bytes:long, error?:string, plan?:[ResourceStack]}`；不可行时 `feasible:false` 并带 AE 错误。
- `ae.craft.order {handle, resource:ResourceSpec, count:long>0, cpu?:cpuHandle}`：同样先模拟；不可行返回 `-32006`（消息为 AE 错误）；成功返回 `{jobId, cpu?:{id,name}, resource, count}`。`cpu` 省略由 AE 选择空闲 CPU；指定但不存在/不属于该网络返回 `-32000`；无可接受任务的 CPU（忙/容量/规则不允许）返回 `-32003`。
- `ae.craft.list {handle}` → `{cpus:[CpuView], jobs:[JobView]}`（`jobs` 只含本运行进程跟踪的该网络任务）。
- `ae.craft.status {jobId}` → `JobView`；未知任务 `-32004`。
- `ae.craft.cancel {jobId}` → `{cancelled:bool}`；未知任务 `-32004`；已结束任务返回 `{cancelled:false}`。
- 下单使用非空 `ICraftingRequester`（不合并相同输出任务，带生命周期回调），产物通过 AE 外层网络处理回到同一网络存储（类似终端请求），使用系统 `BaseActionSource`，无代表玩家/权限档位。
- 任务记录仅在内存中，不跨服务器重启持久化（AE CPU 自身任务按 AE 规则持久化）。

`CpuView`：`{id:"k-<16hex>", name, busy, coProcessors, availableBytes, usedBytes?, startCount?, remainingCount?, finalOutput?:ResourceStack, elapsedTicks?, craftingAllow?}`。`craftingAllow` 为 AE `CraftingAllow` 枚举名。

`JobView`：`{jobId, handle, state:"running"|"done"|"cancelled"|"failed", resource:ResourceStack, count, cpu?:{id,name}, startedTick, progress?:{usedBytes?, startCount?, remainingCount?, finalOutput?:ResourceStack}, error?}`。

## AE 部件配置

### ae.part.list

`{handle, box?:{dim,min,max}, cursor?, limit?=100(最大1000)}` → `{parts:[{node, pos, side?, type, name, capabilities}], nextCursor?}`。只返回至少有一项能力为 true 的节点，按节点顺序确定性分页。

`capabilities`：`{settings, priority, filter, oreFilter, levelEmitter, patternProvider}`（布尔值，通用探测 AE 主机接口能力）。

### ae.part.get

`{node}` →

```
{
  node: {handle, pos:{dim,x,y,z}, side?, type, name, network},
  capabilities: {settings, priority, filter, oreFilter, levelEmitter, patternProvider},
  settings?: {"<SETTING_ENUM_NAME>": "<ENUM_VALUE_NAME>", ...},
  settingOptions?: {"<SETTING_ENUM_NAME>": ["<值名>", ...]} ,
  priority?: int,
  filterSlots?: [ResourceStack|null, ...],
  oreFilter?: string,
  upgrades?: {"<UPGRADE_ENUM_NAME>": int, ...},
  levelEmitter?: {threshold:long, stored:long} | {slots:[{index, threshold, active, inverted, stored}]}
}
```

- 只有对应能力为 true 时才会出现 `settings/settingOptions`、`priority`、`filterSlots`、`oreFilter`、`levelEmitter`；
- `upgrades` 只读，仅报告主机为可升级主机时安装数量（非 0 项写入对象，无升级时为 `{}`）；
- 基础等级发射器返回 `{threshold, stored}`；高级等级发射器返回 `{slots:[...]}`；
- 未知 `node` 句柄 `-32000`，节点未加载 `-32001`。

### ae.part.update

`{node, settings?, priority?, filterSlots?, oreFilter?, levelEmitter?}` → 与 `ae.part.get` 相同形状（更新后快照）。只允许上述字段，未知顶层字段返回 `-32602`。

- `settings`：键必须存在于当前 `settings`，值必须在该设置的 `settingOptions` 中，否则 `-32602`；写入通过 AE `IConfigManager.putSetting` 并触发主机通知/保存。
- `priority`：整数，通过 `IPriorityHost.setPriority`。
- `filterSlots`：**完整替换**，长度必须等于当前过滤槽数量（不匹配返回 `-32602`）；每项为 ResourceSpec 或 `null`；仅支持物品的过滤栏位拒绝流体（`-32602`）。
- `oreFilter`：字符串，通过 `IOreFilterable.setFilter`。
- `levelEmitter`：基础型只接受 `threshold`（给 `slots` 返回 `-32002`）；高级型只接受 `slots:[{index, threshold?, active?, inverted?}]`（给 `threshold` 返回 `-32002`；`index` 必填且必须为现有槽位，重复/越界/未知字段返回 `-32602`）。
- 所有请求先完整校验再应用；节点不支持某能力/字段返回 `-32002`，参数/值/槽位长度非法返回 `-32602`，未知节点 `-32000`，未加载 `-32001`。

## 调试 RPC 与调试命令

仅在服务端配置 `enableTestCommands=true` 时可用（见 [server-setup.md](server-setup.md)）。

- `debug.command {command}`：只接受 `/tea debug ...` 或 `/teadebug ...`（可带或不带前导 `/`；返回的 `command` 已去掉前导 `/`），在服务器主线程执行并返回 `{command, result, lines:[...]}`。
- `debug.stop {}`：请求服务器正常关闭 → `{stopping:true}`。
- 未开启测试命令返回 `-32002`；服务器未运行返回 `-32003`；参数/命令格式非法返回 `-32602`。

命令语法（`/tea debug` 仅需 `enableTestCommands`；`/teadebug` 在游戏内还要求权限等级 2/OP，经 `debug.command` 调用时以允许的调试发送者执行）：

| 命令 | 作用 |
| --- | --- |
| `/tea debug cokeoven <x> <y> <z> <north\|south\|east\|west>` | 搭建 3x3x3 测试焦炉（控制器 + 焦炉仓室），可重复执行 |
| `/tea debug chest <x> <y> <z> <item[@meta]> <count>` | 在空气位置放箱子并填入物品（如 `minecraft:coal 64`、`minecraft:wool@14 16`、`:gmi@11305 16`） |
| `/tea debug fill <x> <y> <z> <item[@meta]> <count>` | 向已有容器填物品 |
| `/tea debug tank <x> <y> <z> <fluid> <amount>` | 放置 GT Super Tank LV 并注入指定 Forge 流体（如 `water 1000`，容量上限内） |
| `/tea debug dump <x> <y> <z>` | 打印该方块实体在模组中的视图、句柄、槽位与流体端口 |
| `/tea debug clear <x> <y> <z>` | 清空该位置方块/方块实体 |
| `/tea debug finish <x> <y> <z>` | 把运行中的 GT 多方块推进到最后 1 tick（测试加速） |
| `/tea debug chat <playerName> <text...>` | 以指定玩家名走与玩家 `/teabot` 相同的入队路径（无 `pos` 字段）；需 `enableTestCommands` |
| `/teadebug setup <x> <y> <z>` | 搭建 AE2 测试网络（见 server-setup.md 布局；y 范围 1..252） |
| `/teadebug addpart <x> <y> <z> <up\|down\|north\|south\|east\|west> <part>` | 在已有线缆总线/IPartHost 的指定面添加或替换部件；`part` ∈ `storage_bus\|fluid_storage_bus\|import_bus\|export_bus\|interface\|level_emitter\|advanced_level_emitter` |
| `/teadebug addfluidcell <x> <y> <z> [tier]` | 向 ME 驱动器空槽插入 AE2FC 流体存储元件；`tier` ∈ `1k\|4k\|16k\|64k\|256k\|1024k\|4096k\|16384k`，省略默认 `4k` |

## 错误码

- 标准 JSON-RPC：`-32700` 解析错误、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误、`-32603` 内部错误。
- 业务码：`-32000` 未知句柄/网络/节点/CPU/范围起点、`-32001` 区块未加载/节点未加载、`-32002` 不支持（含调试命令未开启、`agentChat.enabled=false` 时的 `chat.*`、节点非样板供应器、部件字段/能力不支持、不可兑换的工具类型/电动或 Unbreakable 工具）、`-32003` 状态不允许（含样板槽占用/无空槽/存储无法接收/合成提交失败/服务器未运行、工具槽为空/不可提取/耐久不足或目标容量不足）、`-32004` 找不到（含未知配方/任务、样板槽为空、无空白样板）、`-32005` 合成目标物品查询歧义（`data` 为候选 StackView 数组）、`-32006` 合成不可行/失败、`-32099` 内部错误。

## v3 边界（调用方视角）

- 只对已加载区块生效；不自动加载区块（调试命令会强制加载测试区域）。
- v3 聊天桥为全局单队列、仅内存；只接受显式 `/teabot`，不捕获普通聊天，不支持 @ 前缀、私聊、权限分级、限流冷却、多队列或持久化；需要外部 agent 主动消费 `chat.next` 并用 `chat.send` 回复。
- AE 操作遵守 AE 规则：空白样板消耗、网络/元件/存储总线容量、CPU 规则等；不直接编辑 NBT 或存储单元内容；AE 合成任务记录仅内存保存。
- 不支持升级卡编辑、存储元件分区/工作台 UI、P2P 配置、空间 IO、样板隧道创建、无线终端、网络可视化覆盖层。
- 工作台递归合成仅限收藏池且任务串行；AE 合成使用 AE 合成 CPU，无代表玩家、无权限分级。
- 流体操作以逻辑端口/槽位选择；单次 `transfer` 流体移动一种匹配流体类型。
