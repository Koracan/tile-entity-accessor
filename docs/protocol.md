# 协议与 API 参考（Protocol v3，AE 前）

面向外部 AI agent、脚本和客户端开发者：连接方式、通用 JSON-RPC 方法、数据结构和语义。安装配置见 [server-setup.md](server-setup.md)，v3 规格见 [spec/v3.md](spec/v3.md)（v2 历史规格见 [spec/v2.md](spec/v2.md)）。AE 相关接口（网络、存储、样板、合成、部件配置、AE 资源 JSON 与 AE 调试命令）见 [protocol-ae.md](protocol-ae.md)。

## 连接与鉴权

- 端点：`ws://<bindAddress>:<port>/`，默认 `ws://127.0.0.1:25580/`。
- 鉴权：握手头 `Authorization: Bearer <token>`，或 URL 参数 `?token=<token>`。失败返回 HTTP 401。
- 消息：JSON-RPC 2.0 文本帧。请求带 `id`；响应为 `result` 或 `error:{code,message,data?}`。
- 服务端主动通知：`{"jsonrpc":"2.0","method":"event","params":{...}}`（订阅事件后推送）。
- 每个请求都会写服务端审计日志。
- 所有方法都在服务器 tick 线程执行；阻塞查询（如 `events.poll`）和需要多 tick 的合成计算通过延迟响应实现，不会阻塞主线程。
- `session.info` 的 `protocolVersion` 为 **3**。

## 句柄与资源 JSON

句柄由位置/UUID 派生，重启稳定：

- `c-<16hex>`：物理容器/普通方块实体（箱子、容器、纯流体方块、单方块机器句柄也可用 `c-`/`m-` 规则，见下）；
- `m-<16hex>`：逻辑机器/多方块（控制器坐标）。

AE 句柄（`n-`/`p-`/`k-`）与 AE 资源对象（ResourceStack/ResourceKey/ResourceSpec）见 [protocol-ae.md](protocol-ae.md)。

### 世界容器物品（StackView）

`search`/`inspect`/`transfer` 返回的世界物品沿用 v1 形状（**没有** `kind` 字段）：

`{item:"minecraft:coal", meta?, count, display?, displayZh?, nbtDigest?, nbt?}`

- `meta` 为 0 时省略；`display` 为服务端英文显示名；`displayZh` 仅在服务端加载了 `itempanel.csv` 且该物品身份有唯一中文名时出现；`nbt` 仅在相应方法要求/传入 `nbt:true` 时返回；`nbtDigest` 是规范化 NBT JSON 的摘要，仅在物品有 NBT 时出现。
- 物品查询串（搜索/搬运过滤）：匹配注册名、`注册名@meta` 精确，或英文显示名/CSV 中文显示名精确与包含（忽略大小写、全角半角差异和空白）；查询串等于已注册的矿辞名（忽略大小写）时，匹配该矿辞的所有成员物品。StackView 只描述精确物品身份，不包含矿辞；需要完整信息（含矿辞）时调用 `items.resolve`。
- 流体查询串：匹配 Forge 流体名精确，或显示名包含（不区分大小写）。

### 物品 ID 别名

物品 ID `gregtech:gt.metaitem.01` 在协议边界统一使用别名 `:gmi`（以冒号开头，避免与其他物品注册名冲突）。所有返回物品 JSON 的 `item` 字段（StackView、ResourceStack/ResourceKey、配方输入选项/输出、`items.resolve` 候选、job/事件中的物品以及错误信息和调试输出）都缩写为 `:gmi`，需要 meta 时配合 `meta` 字段或 `:gmi@<meta>` 使用；服务端内部仍保存完整注册名。所有物品输入和物品查询串（`search.item`、`transfer.item`、`ae.storage.list.query`、`ae.patterns.list.query`、`recipe.find.item`、`craft.plan/order.item`、`items.resolve.query`、ResourceSpec/ResourceKey 的 `item`、调试命令的 `<item[@meta]>`）均接受 `:gmi` 及 `:gmi@<meta>`；完整注册名写法继续兼容。其他物品 ID 不受影响。

## 方法总览

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `session.info` | `{}` | `{modVersion, protocolVersion:3, port, gameTime, connections}` |
| `items.resolve` | `{query, limit?=50(最大200), cursor?}` | `{query, candidates:[{item, meta?, displayZh?, display?, hasNbt?, ores:[string], match}], total, nextCursor?}` |
| `search` | `{kind?, dim?, box?:{min,max}, item?, name?, summary?, limit?=50(最大200), cursor?}` | `{results:[{handle,kind,name,pos,machine?,matches?,items?}], nextCursor?}` |
| `inspect` | `{handle, nbt?}` | `{handle, kind, name, pos, machine?, parts, slots, circuits, fluidPorts}` |
| `machine.circuit.get` | `{handle, owner?}` | `{handle, circuits:[CircuitSlot]}` |
| `machine.circuit.set` | `{handle, owner?, circuit}` | `{handle, circuits:[CircuitSlot]}` |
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
| `debug.command` | `{command}`（仅 `tea debug ...` / `teadebug ...`） | `{command, result, lines:[...]}`；需 `enableTestCommands` |
| `debug.stop` | `{}` | `{stopping:true}`；需 `enableTestCommands` |

AE 方法（`ae.*`）总览见 [protocol-ae.md](protocol-ae.md)。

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
- `circuits`：`[CircuitSlot]`（可配置的虚拟编程电路槽，形状见下节；不支持的容器/机器为空数组）；
- `fluidPorts`：`[{owner, index, role, label, capacity, canInsert, canExtract, fluid?:{fluid, amount, display?}}]`；空端口省略 `fluid`。

`machine` 为 `{formed, running, active, progress, maxProgress, error?, reason?, extra?}`；焦炉等机器的流体信息也可能在 `machine.extra.fluids`。

### 机器虚拟编程电路（machine.circuit.get / machine.circuit.set）

`CircuitSlot = {owner, index, label, circuit, maxCircuit}`：`owner` 是所属物理部件句柄（同 `slots[].owner`），`index` 是该部件物品栏中的电路槽索引，`label` 是槽位说明，`circuit` 为当前配置（`0` 表示未配置/空），`maxCircuit` 为最大电路编号（GT 当前为 24）。

- 支持 GT 虚拟配置电路槽：单方块机器（如 `MTEBasicMachine`）、输入总线（含多方块的输入总线/仓室部件）以及其它实现 `IConfigurationCircuitSupport` 且允许选择电路的部件。`inspect` 的 `circuits` 会列出句柄下所有可配置槽；也可用 `machine.circuit.get` 单独查询。
- `machine.circuit.get {handle, owner?}` → `{handle, circuits:[CircuitSlot]}`。`owner` 指定时只返回该物理部件的电路槽，不存在返回 `-32602`；不支持的容器/机器返回空数组 `circuits:[]`。句柄未知 `-32000`、未加载 `-32001`。
- `machine.circuit.set {handle, owner?, circuit}` → `{handle, circuits:[CircuitSlot]}`（更新后该句柄的全部电路槽）。`circuit` 为 `0` 时清除，`1..24` 时配置对应虚拟编程电路，不消耗物品，与机器 GUI 的虚拟电路槽一致写入幽灵物品并立即参与配方选择/机器运行。
- 单电路槽句柄（单方块机器通常只有一个）可省略 `owner`；多方块有多个电路槽（例如多个输入总线）时必须用 `owner` 指定，否则返回 `-32602`；`owner` 不存在也返回 `-32602`。也可以直接对物理部件句柄（`c-...`）调用。
- 参数非法（`circuit` 缺失/非整数/超出 `0..maxCircuit`、`owner` 为空或未知）返回 `-32602`；句柄没有可配置虚拟电路返回 `-32002`；未知句柄 `-32000`、未加载 `-32001`。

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
- 配方视图（RecipeView）：`{id, kind:"vanilla"|"machine", mapId?, durationTicks, voltageTier?, euPerTick?, amperage?, inputs:[IngredientView], fluidInputs?, outputs:[StackView], byproducts?:[StackView], fluidOutputs?, favorite:bool}`；`outputs` 元素为 StackView，概率性产物额外带 `chance`（0–1 的小数概率，例如 `0.1` 表示 10%；仅非 100% 时出现，省略表示必定产出）；`fluidInputs`/`fluidOutputs` 仅在有流体时出现，`fluidInputs` 元素为 `{fluid, amount, display?}`、`fluidOutputs` 元素为 `{fluid, amount, display?, chance?}`（`amount` 单位 mB，`chance` 规则同上）；`byproducts` 仅在配方有固定副产物（例如容器物品返还的空桶）时出现；配方 id 形如 `vanilla:<index>` 或 `gt:<mapId>:<index>`。消耗 EU/t 的 GT 机器配方带电压等级需求：`voltageTier` 是 GT 电压等级短名（如 `LV`、`MV`、`HV`、`EV`、`IV`、`LuV`、`ZPM`、`UV`、`UHV` 等，按配方 EU/t 除以所属配方表电流后取最低等级，低电压配方按 `LV` 显示）；`euPerTick` 是配方总 EU/t（已含配方表电流）；`amperage` 是配方表电流（与 `euPerTick` 相除即每安电压）。不消耗 EU/t 的机器配方（例如燃料/锅炉配方）和原版配方省略这三个字段。
- `craft.plan`/`craft.order` 的目标只在收藏池可产出物中解析；找不到返回 `-32004` 并提示先 `recipe.find` + `recipe.pool.add`；多个候选且查询不够精确返回 `-32005`（`data` 为候选 StackView 数组）。
- 根目标增量合成（要合成 N 个就新做 N 个，不使用世界中已有的目标产物）；递归展开配方时，非根节点的原料需求优先扣当前库存，再按收藏顺序展开配方；缺料返回 `feasible:false` 和聚合后的 `missing`（非错误）。`missing` 普通元素为 `{item:StackView, count}`；若缺的是矿辞输入则为 `{ore:"ingotIron", count}`。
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
  - AE 的 `ae.craft.state` 事件见 [protocol-ae.md](protocol-ae.md)。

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

## 调试 RPC 与调试命令

仅在服务端配置 `enableTestCommands=true` 时可用（见 [server-setup.md](server-setup.md)）。

- `debug.command {command}`：只接受 `/tea debug ...` 或 `/teadebug ...`（可带或不带前导 `/`；返回的 `command` 已去掉前导 `/`），在服务器主线程执行并返回 `{command, result, lines:[...]}`。
- `debug.stop {}`：请求服务器正常关闭 → `{stopping:true}`。
- 未开启测试命令返回 `-32002`；服务器未运行返回 `-32003`；参数/命令格式非法返回 `-32602`。

命令语法（`/tea debug` 仅需 `enableTestCommands`；AE 的 `/teadebug` 命令见 [protocol-ae.md](protocol-ae.md)）：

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

## 错误码

- 标准 JSON-RPC：`-32700` 解析错误、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误、`-32603` 内部错误。
- 业务码：`-32000` 未知句柄/网络/节点/CPU/范围起点、`-32001` 区块未加载/节点未加载、`-32002` 不支持（含调试命令未开启、`agentChat.enabled=false` 时的 `chat.*`、节点非样板供应器、部件字段/能力不支持、不可兑换的工具类型/电动或 Unbreakable 工具）、`-32003` 状态不允许（含样板槽占用/无空槽/存储无法接收/合成提交失败/服务器未运行、工具槽为空/不可提取/耐久不足或目标容量不足）、`-32004` 找不到（含未知配方/任务、样板槽为空、无空白样板）、`-32005` 合成目标物品查询歧义（`data` 为候选 StackView 数组）、`-32006` 合成不可行/失败、`-32099` 内部错误。

## v3 边界（调用方视角）

- 只对已加载区块生效；不自动加载区块（调试命令会强制加载测试区域）。
- v3 聊天桥为全局单队列、仅内存；只接受显式 `/teabot`，不捕获普通聊天，不支持 @ 前缀、私聊、权限分级、限流冷却、多队列或持久化；需要外部 agent 主动消费 `chat.next` 并用 `chat.send` 回复。
- 工作台递归合成仅限收藏池且任务串行。
- 流体操作以逻辑端口/槽位选择；单次 `transfer` 流体移动一种匹配流体类型。

AE 相关边界见 [protocol-ae.md](protocol-ae.md)。
