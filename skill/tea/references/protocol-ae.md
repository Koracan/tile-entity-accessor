# AE 协议与 API 参考（Protocol v3，AE 后）

面向外部 AI agent、脚本和客户端开发者：AE2 相关的资源 JSON、RPC 方法、数据结构和语义。通用连接、鉴权、基础句柄、世界容器、配方、事件、聊天桥与错误码见 [protocol.md](protocol.md)；安装配置见 [server-setup.md](server-setup.md)，v3 规格见 [spec/v3.md](spec/v3.md)（v2 历史规格见 [spec/v2.md](spec/v2.md)）。

## AE 句柄与资源 JSON

句柄由位置/UUID 派生，重启稳定：

- `n-<16hex>`：AE 网络（网格 UUID）；
- `p-<16hex>`：AE 节点/部件（由维度、坐标与部件所在面派生；方块节点侧面省略）；
- `k-<16hex>`：AE 合成 CPU（由 CPU 结构方块包围盒派生）。

通用句柄 `c-`/`m-` 与物品 ID 别名（`:gmi`）见 [protocol.md](protocol.md)。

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

## AE 方法总览

| 方法 | 参数 | 返回 |
| --- | --- | --- |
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

通用方法（`session.info`、`items.resolve`、`search`、`inspect`、`transfer`、`recipe.*`、`craft.*`、`tool.redeem`、`job.*`、`events.*`、`chat.*`、`debug.*` 等）见 [protocol.md](protocol.md)。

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

## AE 事件

除通用事件外，AE 额外推送：

- `ae.craft.state`：`data = {jobId, handle, state, resource:ResourceStack, count, cpu?:{id,name}, error?}`，`handles=[networkHandle]`；在下单及状态变为 `done|cancelled|failed` 时发布。

## AE 调试命令

调试 RPC 与 `enableTestCommands` 说明见 [protocol.md](protocol.md)。以下命令面向 AE 测试环境（`/teadebug` 在游戏内还要求权限等级 2/OP，经 `debug.command` 调用时以允许的调试发送者执行）：

| 命令 | 作用 |
| --- | --- |
| `/teadebug setup <x> <y> <z>` | 搭建 AE2 测试网络（见 server-setup.md 布局；y 范围 1..252） |
| `/teadebug addpart <x> <y> <z> <up\|down\|north\|south\|east\|west> <part>` | 在已有线缆总线/IPartHost 的指定面添加或替换部件；`part` ∈ `storage_bus\|fluid_storage_bus\|import_bus\|export_bus\|interface\|level_emitter\|advanced_level_emitter` |
| `/teadebug addfluidcell <x> <y> <z> [tier]` | 向 ME 驱动器空槽插入 AE2FC 流体存储元件；`tier` ∈ `1k\|4k\|16k\|64k\|256k\|1024k\|4096k\|16384k`，省略默认 `4k` |

## 错误码

通用 JSON-RPC 与业务错误码定义见 [protocol.md](protocol.md) 的错误码一节；AE 方法的具体错误条件见上述各方法说明。

## AE 边界（调用方视角）

通用边界见 [protocol.md](protocol.md)。AE 相关：

- AE 操作遵守 AE 规则：空白样板消耗、网络/元件/存储总线容量、CPU 规则等；不直接编辑 NBT 或存储单元内容；AE 合成任务记录仅内存保存。
- 不支持升级卡编辑、存储元件分区/工作台 UI、P2P 配置、空间 IO、样板隧道创建、无线终端、网络可视化覆盖层。
- AE 合成使用 AE 合成 CPU，无代表玩家、无权限分级。
