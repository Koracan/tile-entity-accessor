# tea 协议与 API 参考（Protocol v6）

tea（Tile Entity Accessor）是 GTNH 1.7.10 服务端 mod 的 WebSocket JSON-RPC 控制面，用于读取与操作已加载的容器、机器、流体、AE2 网络和玩家聊天桥。协议 v6 起高频方法默认使用紧凑结果（栈令牌、短数组/元组与响应级名称字典，见概念 `compact-results`），不兼容 v5 旧形状。本文档由 `scripts/protocol.mjs` 从 `src/main/resources/com/koracan/tea/protocol.json` 生成，是协议契约的唯一文档副本；安装与配置见 [server-setup.md](server-setup.md)。

## 错误码

| 码 | 名称 | 说明 |
| --- | --- | --- |
| `-32700` | `parse_error` | 请求帧不是合法 JSON 或包含多余数据。 |
| `-32600` | `invalid_request` | 不是合法的 JSON-RPC 请求（请求形状或 id 非法）。 |
| `-32601` | `method_not_found` | 方法不存在或未注册。 |
| `-32602` | `invalid_params` | 参数缺失、类型/取值范围非法、顶层出现未声明字段，或 Select/Resource 等参数非法。 |
| `-32603` | `internal_error` | JSON-RPC 内部错误（未预期异常）。 |
| `-32000` | `unknown_handle` | 未知句柄/网络/节点/CPU/范围起点。 |
| `-32001` | `not_loaded` | 区块未加载或节点未加载。 |
| `-32002` | `unsupported` | 不支持（含调试命令未开启、agentChat.enabled=false 时的 chat.*、物品名索引未加载、节点非样板供应器、部件字段/能力不支持、不可兑换的工具类型/电动或 Unbreakable 工具）。 |
| `-32003` | `bad_state` | 状态不允许（含样板槽占用/无空槽/存储无法接收/合成提交失败/服务器未运行/工具槽为空/不可提取/耐久不足或目标容量不足/CPU 不接受任务），以及服务器繁忙、请求队列满。 |
| `-32004` | `not_found` | 找不到（含未知配方/任务、样板槽为空、无空白样板、未知帮助条目）。 |
| `-32005` | `ambiguous` | 物品查询歧义；data 为候选 StackView 数组。 |
| `-32006` | `craft_failed` | 合成不可行或提交失败。 |
| `-32099` | `internal` | 业务内部错误（含写入失败/回滚不完整说明）。 |

## 公共类型

### `Pos`

世界坐标。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `dim` | `int` | 是 | 维度 id。 |
| `x` | `int` | 是 | 方块 x 坐标。 |
| `y` | `int` | 是 | 方块 y 坐标。 |
| `z` | `int` | 是 | 方块 z 坐标。 |

### `Box`

同维度坐标包围盒（`search.box`）；维度由 `search.dim` 另给。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `min` | `int[3]` | 是 | 最小角 `[x,y,z]`。 |
| `max` | `int[3]` | 是 | 最大角 `[x,y,z]`；每轴 `min <= max`。 |

### `DimBox`

带维度的坐标包围盒。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `dim` | `int` | 是 | 维度 id。 |
| `min` | `int[3]` | 是 | 最小角 `[x,y,z]`。 |
| `max` | `int[3]` | 是 | 最大角 `[x,y,z]`；每轴 `min <= max`。 |

### `Select`

世界容器/槽位/流体端口选择器；按操作类型校验，规则见概念 `select-rules`（help select-rules）。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `handle` | `string` | 是 | 容器/机器/物理部件句柄。 |
| `owner` | `string` | 否 | 限定到 part 物理句柄（物品操作可用）。 |
| `role` | `string`（`all` \| `input` \| `output` \| `storage` \| `other`） | 否 | 角色过滤，默认 `all`。 |
| `slot` | `int` | 否 | 物品槽索引（>=0，物品操作可用）。 |
| `port` | `int` | 否 | 流体逻辑端口索引（>=0，流体操作可用）。 |

### `Destination`

`craft.order` 的产物投递目标。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `handle` | `string` | 是 | 目标容器/机器句柄。 |
| `slot` | `int` | 否 | 目标槽位索引（>=0）；不存在返回 `-32602`。 |

### `CircuitSlot`

机器虚拟编程电路槽（`inspect.circuits` 与 `machine.circuit.*` 元素）。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `owner` | `string` | 是 | 所属物理部件句柄（同 `inspect.parts` 中元素的 `handle`）。 |
| `index` | `int` | 是 | 该部件物品栏中的电路槽索引。 |
| `label` | `string` | 是 | 槽位说明。 |
| `circuit` | `int` | 是 | 当前配置的电路编号；`0` 表示未配置/空。 |
| `maxCircuit` | `int` | 是 | 最大电路编号（GT 当前为 24）。 |

### `StackView`

世界容器的物品栈形状（`tool.redeem`、`job.status`/`job.list` 结果等未紧凑化的响应）。协议 v6 的紧凑响应（`inspect` 槽位、配方产物/步骤、`craft.plan`、`search`、`transfer`、`ae.storage.list` 等）使用紧凑栈令牌，见概念 `compact-results`。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `item` | `string` | 是 | 物品 ID（协议边界统一缩写：`gregtech:gt.metaitem.01` 显示为 `:gmi`）。 |
| `meta` | `int` | 否 | meta 为 0 时省略。 |
| `count` | `int` | 是 | 数量。 |
| `display` | `string` | 否 | 服务端英文显示名。 |
| `displayZh` | `string` | 否 | 仅在加载 itempanel.csv 且该物品身份有唯一中文名时出现。 |
| `nbtDigest` | `string` | 否 | 有 NBT 时的规范化 NBT JSON 摘要。 |
| `nbt` | `object` | 否 | 仅在相应方法要求/传入 `nbt:true` 时返回。 |

### `ResourceStack`

AE 统一资源栈（输入/内部模型）；协议 v6 的 AE 读取响应输出紧凑资源令牌，见概念 `compact-results`。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `kind` | `string`（`item` \| `fluid`） | 是 | 资源类型。 |
| `item` | `string` | 否 | 物品变体必填：物品 ID（协议边界缩写为 `:gmi`；输入可用物品查询解析）。 |
| `meta` | `int` | 否 | 物品变体；省略表示 0。 |
| `count` | `long` | 否 | 物品变体必填：数量。 |
| `fluid` | `string` | 否 | 流体变体必填：Forge 流体名。 |
| `amount` | `long` | 否 | 流体变体必填：mB 数量（64 位整数）。 |
| `display` | `string` | 否 | 英文显示名。 |
| `displayZh` | `string` | 否 | 唯一中文名（若有）。 |
| `nbtDigest` | `string` | 否 | 物品有 NBT 时出现。 |
| `nbt` | `object` | 否 | 物品 NBT；协议 v6 的紧凑方法改用响应级 `nbt` 映射（见 `compact-results`）。 |

### `ResourceKey`

AE 存储条目标识，不含数量；`kind:"item"` 或 `kind:"fluid"`。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `kind` | `string`（`item` \| `fluid`） | 是 | 资源类型。 |
| `item` | `string` | 否 | 物品变体必填：物品 ID（协议边界缩写为 `:gmi`）或物品查询。 |
| `meta` | `int` | 否 | 物品变体；省略表示 0。 |
| `nbtDigest` | `string` | 否 | 物品变体；省略或空串匹配无 NBT 变体。 |
| `fluid` | `string` | 否 | 流体变体必填：Forge 流体名。 |

### `ResourceSpec`

AE 输入资源规格（样板/过滤槽/合成目标等）；ResourceStack 形状但数量可省略（默认 1）。省略 `kind` 时由唯一出现的 `item`/`fluid` 推断；物品 NBT 只能用类型化 JSON 对象 `nbt` 给出，只给非空 `nbtDigest` 无法重建物品栈（`-32602`）。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `kind` | `string`（`item` \| `fluid`） | 否 | 资源类型；省略时自动推断。 |
| `item` | `string` | 否 | 物品：物品 ID（别名或完整注册名）、`item@meta` 或中文名/显示名查询。 |
| `meta` | `int` | 否 | 物品：>=0；省略使用唯一候选的 meta。 |
| `count` | `long` | 否 | 物品数量，或流体数量的别名；>0，省略默认 1。 |
| `amount` | `long` | 否 | 流体数量（优先于 count）；>0。 |
| `nbt` | `object` | 否 | 物品：类型化 NBT JSON 对象。 |
| `nbtDigest` | `string` | 否 | 物品：仅空串可用于无 NBT 变体；非空且无 nbt 时拒绝。 |
| `fluid` | `string` | 否 | 流体：Forge 流体名。 |

### `PatternSpec`

`ae.patterns.add` 的样板规格。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `type` | `string`（`crafting` \| `processing`） | 是 | 样板类型。 |
| `inputs` | `array` | 是 | crafting：恰好 9 项（3x3 行优先，`null` 为空槽，仅物品 ResourceSpec）；processing：1..9 项物品/流体 ResourceSpec，不允许 `null`。 |
| `outputs` | `array` | 否 | crafting：可省略（由配方结果生成）；若给出必须恰好 1 项且与工作台配方结果匹配。processing：必填 1..9 项。 |
| `substitutes` | `bool` | 否 | NBT `substitute` 标记。 默认 `false`。 |
| `beSubstitute` | `bool` | 否 | `beSubstitute` 标记。 默认 `false`。 |
| `author` | `string` | 否 | 样板作者。 默认 `"tea"`。 |
| `encodedAt` | `long` | 否 | 编码时间戳（>=0，默认当前毫秒时间戳）。 |

### `Scope`

`ae.network.get` 的范围过滤；省略表示整个网络；给出时必须恰好指定 `box`/`around`/`from` 之一。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `box` | `DimBox` | 否 | 同维度坐标包围盒。 |
| `around` | `AroundScope` | 否 | 坐标附近范围。 |
| `from` | `FromScope` | 否 | 从网络内节点 BFS。 |

### `AroundScope`

`scope.around`：从坐标附近选择节点；`radius` 为同维度 Chebyshev 方块半径，`hops` 为从该位置最近节点（同维度）出发按网格连接 BFS 的跳数；至少给一个，可同时给（同时满足）。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `pos` | `Pos` | 是 | 中心坐标。 |
| `radius` | `int` | 否 | >=0。 |
| `hops` | `int` | 否 | >=0。 |

### `FromScope`

`scope.from`：从网络内指定节点 BFS。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `node` | `string` | 是 | 网络内节点句柄；不存在/不属于该网络返回 `-32000`。 |
| `hops` | `int` | 是 | >=0。 |

### `Filter`

`ae.network.get` 的节点过滤。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `type` | `string` | 否 | 机器类名子串，不区分大小写。 |
| `name` | `string` | 否 | 显示名子串，不区分大小写。 |
| `active` | `bool` | 否 | 按节点是否激活过滤。 |
| `meetsChannel` | `bool` | 否 | 按节点是否满足频道要求过滤。 |

## 连接、鉴权与通用约定

- 端点：`ws://<bindAddress>:<port>/`，默认 `ws://127.0.0.1:25580/`。
- 鉴权：握手头 `Authorization: Bearer <token>`，或 URL 参数 `?token=<token>`；失败返回 HTTP 401。
- 消息：JSON-RPC 2.0 文本帧。请求带 `id`；响应为 `result` 或 `error:{code,message,data?}`。
- 服务端主动通知：`{"jsonrpc":"2.0","method":"event","params":{...}}`（订阅事件后推送）。
- `params` 缺省等价 `{}`；必须是 JSON 对象。每个方法只接受其协议条目（`help.get`）列出的顶层参数，未知顶层参数一律返回 `-32602`。
- 每个请求都会写服务端审计日志。
- 所有方法都在服务器 tick 线程执行；阻塞查询（`events.poll`、`chat.next`）和需要多 tick 的计算（`ae.craft.plan/order` 等）通过延迟响应实现，不阻塞主线程。
- 服务器请求队列满/繁忙时返回 `-32003`。
- `session.info` 的 `protocolVersion` 当前为 **6**；客户端应校验该值。协议 v6 默认紧凑结果（见概念 `compact-results`），不兼容 v5 旧形状。
- 能力清单与单项帮助用 `help.list` / `help.get` 查询（CLI 的 `list` / `help`）；不需要通读协议文档。
- 所有方法都可能返回标准 JSON-RPC 错误；业务错误码与含义见 `help.list` 的 `errors` 表。

## 句柄

句柄由位置/方块实体/UUID 派生，重启稳定：

- `c-<16hex>`：物理容器/普通方块实体（箱子、容器、纯流体方块、单方块机器；单方块机器也可按 `m-` 规则）；
- `m-<16hex>`：逻辑机器/多方块（控制器坐标）；
- `n-<16hex>`：AE 网络（网格 UUID）；
- `p-<16hex>`：AE 节点/部件（由维度、坐标与部件所在面派生；方块节点省略侧面）；
- `k-<16hex>`：AE 合成 CPU（由 CPU 结构方块包围盒派生）。

只对已加载区块生效；不自动加载区块（调试命令会强制加载测试区域）。

## 物品/流体查询串与中文物品名

物品 JSON（`StackView`、AE `ResourceStack`、`items.resolve` 候选、job/事件中的物品等）在索引加载且中文名唯一时带 `displayZh`，同时保留 `item`/`meta` 作为精确定位标识。服务端内部只使用规范注册名（如 `gregtech:gt.metaitem.01`）配合 `meta` 或 `@meta`。紧凑响应中的物品栈令牌沿用相同的外部 `itemId` 别名与 `@meta` 规则，见概念 `compact-results`。

物品 ID 别名：`gregtech:gt.metaitem.01` 在协议边界统一缩写为 `:gmi`（以冒号开头，避免与其他物品注册名冲突）。所有返回物品 JSON 的 `item` 字段（`StackView`、AE `ResourceStack`/`ResourceKey`、`items.resolve` 候选、job/事件中的物品）、紧凑令牌的 `itemId` 以及错误信息和调试输出都缩写为 `:gmi`，需要 meta 时配合 `meta` 字段或 `:gmi@<meta>` 使用；完整注册名写法继续兼容。其他物品 ID 不受影响。

物品查询串（`search.item`、`transfer.item`、`ae.storage.list.query`、`ae.patterns.list.query`、`recipe.find.item`、`craft.plan/order.item`、`items.resolve.query`、`ResourceSpec`/`ResourceKey` 的 `item`、调试命令的 `<item[@meta]>`）：

- 精确匹配注册名、别名或 `注册名@meta`/`别名@meta`；
- 英文显示名/CSV 中文显示名精确与包含匹配（忽略大小写、全角半角差异和空白）；
- 等于已注册矿辞名（忽略大小写）时匹配该矿辞的所有成员物品。

`StackView` 只描述精确物品身份，不包含矿辞；需要完整信息（含矿辞）时调用 `items.resolve`。物品名索引（`config/itempanel.csv`）未加载时 `items.resolve` 返回 `-32002`，且不接受中文名。

流体查询串：匹配 Forge 流体名精确，或显示名包含（不区分大小写）。

精确注册名/`注册名@meta` 即使在 CSV 中没有对应行（如 NEI 折叠分组变体或被隐藏的物品），只要服务端物品注册表存在仍返回 `match:"item"` 候选（带英文 `display`，可能没有 `displayZh`）。
候选带 `hasNbt:true` 表示该中文名对应 NBT 变体，CSV 不含 NBT 内容；优先从容器/AE 实际物品或 `ae.storage.list {"query":"...","nbt":true}` 结果取 `nbtDigest`/完整资源。
矿辞：`items.resolve` 候选带 `ores`（所属矿辞名数组）；`items.resolve {"query":"<矿辞名>"}` 返回成员物品（`match:"ore"`）。配方输入选项可能是 `{ore:"..."}`（表示接受该矿辞），不是具体物品时不要自行猜成员。
写操作或 `ResourceSpec` 遇到多个候选时先按 `-32005` 的候选或 `items.resolve` 消歧，不要猜测。

## Select 选择规则

- `slot` 与 `port` 在同一 Select 中互斥（同时给返回 `-32602`）。
- 物品操作只能用 `owner`、`slot` 或 `role`，传 `port` 返回 `-32602`；流体操作只能用 `port` 或 `role`，传 `slot` 或 `owner` 返回 `-32602`。
- `owner` 是 `inspect.parts` 返回的 part 物理句柄（`parts` 元素 `[handle,name,kind]` 的 `handle`），不存在返回 `-32602`。
- 普通容器物品：`slot` 指定槽位（可带 `owner`），否则 `role` 默认 `all`（可带 `owner` 限定范围）。
- 机器/多方块物品：可用 `owner` + `slot` 精确选择某个 part 内的槽位（`slot` 取 `inspect.slots[].i`，不存在返回 `-32602`）；也可显式给 `role:"input"`、`"output"` 或 `"storage"`（存储型机器的存储槽用 `"storage"`，可再带 `owner` 限定到某个 part）；机器上只给 `slot` 不给 `owner`，或不给 `role`/精确槽，或给 `"all"`/`"other"` 均返回 `-32602`。
- 流体：`port` 用 `inspect.fluidPorts[].i`（紧凑字段 `i`）精确选择一个逻辑端口（不存在返回 `-32602`）；否则 `role` 过滤，默认 `all`；已知角色为 `all|input|output|storage|other`，未知角色返回 `-32602`。

## 紧凑结果与栈令牌（协议 v6 默认）

协议 v6 起以下方法默认返回紧凑表示，不兼容 v5 旧形状：`recipe.find`/`recipe.get`/`recipe.pool.list`、`craft.plan`、`inspect`、`search`/`transfer`、`ae.network.get`/`ae.network.resolve`、`ae.storage.list`、`ae.patterns.list`/`ae.patterns.add`/`ae.patterns.remove`、`ae.craft.plan`/`ae.craft.order`/`ae.craft.list`/`ae.craft.status` 的资源字段、`ae.providers.list`、`ae.part.list`、`ae.part.get`/`ae.part.update` 的 `filterSlots`、`help.list` 与 `help.get`（帮助方法的元组与布尔选项见各自方法说明）。

**物品栈令牌**：`<itemId>[@<meta>][*<count>][!<nbtDigest>][+][|<name>][?<chance>]`。

- `itemId`：协议边界的外部物品 ID（沿用别名规则，如 `:gmi`）。
- `@meta` 仅在 `meta != 0` 时出现（`meta:-1` 通配写为 `@-1`）。
- `*count` 仅在 `count != 1` 时出现。
- `!nbtDigest` 仅在摘要非空时出现。
- `+` 用于 AE 资源输出（`ae.storage.list`、`ae.patterns.*`、`ae.craft.*`、`ae.part.get/update` 的 `filterSlots`）中 `craftable` 为 true 时。
- `|<name>` 用于 AE 资源令牌（`ae.storage.list`、`ae.patterns.*`、`ae.craft.*`、`ae.part.get/update` 的 `filterSlots`）的内联名称；`name` 取 `displayZh`（非空时），否则取 `display`；`|<name>` 位于令牌末尾（终止段），不与 `?chance` 同时出现。
- `?chance` 仅用于配方的物品产物/流体产物且概率小于 1.0 时；小数按 `Double.toString(rawChance/(double)fullChance)` 渲染（例如 `0.1`）。

**流体令牌**：`~<fluidName>*<amount>[+][|<name>][?<chance>]`；`amount` 始终出现；`+`、`|<name>`、`?chance` 规则同上。

示例：物品 `:gmi@11305`、`:gmi@-1*4!ab12cd`；流体 `~water*1000`；AE 存储可合成物品 `minecraft:stick*4+|木棍`；概率产物 `minecraft:coal*2?0.1`。

**响应级 `names` 字典**（`recipe.find`/`recipe.get`/`recipe.pool.list`、`inspect`、`craft.plan`、`search`、`transfer`）：可选字段 `names` 是 物品/流体身份键 -> 单个显示名（`displayZh` 非空时取它，否则取 `display`）的对象；配方家族覆盖输入选项、输出、副产物与流体输入/输出出现的身份，`inspect` 覆盖已占用槽位物品与流体端口，`search` 覆盖 `matches`/`items`，`transfer` 覆盖 `items`/`fluid`。物品身份键为 `item[@meta]`（`meta != 0` 时追加 `@<meta>`），流体身份键为 `~<fluidName>`。空显示名不加入字典；字典为空时省略 `names` 字段；键按首次出现顺序确定性插入。

**NBT 映射**（带 `nbt:true` 选项的方法，如 `inspect`、`ae.storage.list`，以及 `ae.part.get/update` 的 NBT 过滤槽）：可选字段 `nbt` 是 物品身份含摘要键 -> 完整类型化 NBT JSON 对象 的对象；键为 `item[@meta]`（`meta != 0` 时追加 `@<meta>`），摘要非空时追加 `!<digest>`（与令牌中的 `!nbtDigest` 同一摘要）。令牌中仍保留 `!nbtDigest`；没有 NBT 条目时省略 `nbt` 字段。

## 配方目录、收藏池与工作台合成

全局配方目录用于 `recipe.find`/`recipe.get`，包含原版工作台配方与 GT 机器配方（来自 `RecipeMap`，隐藏/禁用/假配方不收集）。`recipe.find` 默认查产物（类似 NEI 的 R）；`direction:"uses"` 查把该物品作为输入的配方（类似 NEI 的 U）；`kind` 和 `mapId` 可过滤工作台/机器或具体 GT 配方表。`item` 查询同样支持中文名和矿辞名。

递归合成只使用 `config/tea-pool.json` 中收藏的**工作台**配方；机器配方可以收藏和浏览，但不会被 `craft.plan`/`craft.order` 使用。典型流程：

```js
// 1. 浏览候选工作台配方
const found = await rpc.call('recipe.find', { item: 'minecraft:stick' });
// 2. 收藏（顺序即优先级，自动写入 config/tea-pool.json）
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:56392' });
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:29154' });
// 3. 规划/下单（只能使用池中的配方递归）
const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
const order = await rpc.call('craft.order', { item: 'minecraft:stick', count: 4, to: { handle: chestHandle } });
```

语义与限制：

- 配方输入（IngredientCompact）：当 `count == 1 && consumed == true && options` 只有一个选项时简化为单个选项字符串（如 `#ingotIron` 或 `minecraft:stick`），否则为数组 `[count, options, nonConsumed?]`：`options` 在只有一个选项时为字符串、多个选项时为字符串数组；第三元素字面量 `0` 仅在 `consumed == false` 时出现（省略表示 `consumed == true`）。选项字符串中精确物品为 `item[@meta]`（`meta:-1` 表示该精确物品通配任意 meta），矿辞为 `#<ore>`（表示接受该矿辞任意成员，不再展开为具体成员物品列表）。源配方中明确是矿辞的输入按矿辞显示；工作台配方中若矿辞包含不可安全消耗的工具/容器候选而被过滤，则保留过滤后的具体安全物品选项。`consumed:false` 表示模具/催化剂等不消耗的输入（当前仅机器配方）。
- 配方视图（RecipeView）：紧凑数组 `[id, inputs, outputs, meta?]`。`id` 形如 `vanilla:<index>` 或 `gt:<mapId>:<index>`，不再返回 `kind`/`mapId`（可由 id 推导）。`inputs` 为 `[IngredientCompact]`；`outputs` 为物品栈令牌数组（数量不为 1 时带 `*count`，概率性产物带 `?chance`）。`meta` 为可选对象（为空时省略）：`d`=`durationTicks`（为 0 时省略）、`tier`=`voltageTier`（为 null 时省略）、`eu`=`euPerTick`（<=0 时省略）、`amp`=`amperage`（<=0 时省略）、`fi`=`fluidInputs`（流体令牌数组 `~fluid*amount`）、`by`=`byproducts`（物品令牌数组）、`fo`=`fluidOutputs`（流体令牌数组，概率性产物带 `?chance`）、`fav:true` 表示收藏（false 时省略；`recipe.pool.list` 所有条目都是收藏，因此省略 `fav`）。`fi`/`by`/`fo` 仅在非空时出现；`byproducts` 仅在配方有固定副产物（例如容器物品返还的空桶）时出现。消耗 EU/t 的 GT 机器配方带电压等级需求：`voltageTier` 是 GT 电压等级短名（如 `LV`、`MV`、`HV`、`EV`、`IV`、`LuV`、`ZPM`、`UV`、`UHV` 等，按配方 EU/t 除以所属配方表电流后取最低等级，低电压配方按 `LV` 显示）；`euPerTick` 是配方总 EU/t（已含配方表电流）；`amperage` 是配方表电流（与 `euPerTick` 相除即每安电压）。不消耗 EU/t 的机器配方（例如燃料/锅炉配方）和原版配方省略这三个字段。概率 `?chance` 为 0–1 小数概率（例如 `0.1` 表示 10%；仅非 100% 时出现，省略表示必定产出），按 `compact-results` 的渲染规则。响应附带的可选 `names` 字典（覆盖输入选项、输出、副产物与流体输入/输出）与令牌语法见概念 `compact-results`；`recipe.find` 返回 `{recipes:[RecipeView], total:int, limit:int, names?:{}}`，`recipe.get` 返回 `{recipe:RecipeView, names?:{}}`，`recipe.pool.list` 返回 `{recipes:[RecipeView], unresolved:[recipeId], names?:{}}`。
- `craft.plan`/`craft.order` 的目标只在收藏池可产出物中解析；找不到返回 `-32004` 并提示先 `recipe.find` + `recipe.pool.add`；多个候选且查询不够精确返回 `-32005`（`data` 为候选 StackView 数组）。
- 根目标增量合成（要合成 N 个就新做 N 个，不使用世界中已有的目标产物）；递归展开配方时，非根节点的原料需求优先扣当前库存，再按收藏顺序展开配方；缺料返回 `feasible:false` 和聚合后的 `missing`（非错误；为空时省略 `missing`）。`missing` 元素（`Missing`）为紧凑数组：普通缺料 `[itemToken, count]`，矿辞缺料 `["#<ore>", count]`。`craft.order` 不可行错误 `data.missing` 使用相同的 `Missing` 数组。
- `craft.plan` 结果：`{item:itemToken, count:int, feasible:boolean, steps:[Step], missing?:[Missing], names?:{}}`；`item` 是目标物品栈令牌（数量不为 1 时带 `*count`）；`steps` 始终为数组（可为空），依赖在前。`Step` 为 `[recipeId, crafts, consumes:[itemToken], produces:[itemToken], durationTicks?]`：`durationTicks` 仅在不为 0 时出现，不再返回 `kind`/`mapId`；`produces` 包含配方副产物；`consumes`/`produces` 是实际消耗/产出的具体物品令牌（精确 `item`/`meta`，不是矿辞）。`names` 字典见 `compact-results`。
- 执行是虚拟工作台（无需世界中有工作台方块）：普通容器 → 空闲机器输出 → 空闲机器输入取料，不碰运行中的机器；只支持 `kind:"vanilla"` 的工作台步骤。
- 成品与多余中间产物投递到 `to`；若放不下则尝试其他普通容器，最后以掉落物形式掉在 `to` 位置。结果见 `job.status.result = {delivered, produced, leftoverDropped}`。
- 只支持从 `CraftingManager` 可内省的有序/无序/矿物词典配方；自定义 `IRecipe` 会被跳过。配方输入中的工具选项会逐个过滤：普通耐久工具不会在规划时被整把消耗，矿物词典中可用的一次性工具（例如 GigaGramFab 一次性工具）会保留，因此带 GT 工具的常见工作台配方可以先用 `tool.redeem` 兑换出一次性工具再合成；没有可用一次性工具选项的配方仍会被跳过。单个明确指定的非工具容器物品（例如装水桶）会保留其配方，其返还的容器物品（例如空桶）记入 `byproducts`，规划时计入库存、执行时随产物投递；选择列表里的容器物品选项仍会被过滤。
- 机器配方只能查询和收藏，不参与递归合成；实际机器操作仍只有 `inspect`/`transfer`/`events`。
- `job.status` 状态：`queued | running | done | failed | cancelled`；同一时间只有一个 job 运行，其余 FIFO 排队。`job.cancel` 对排队任务立即取消，对运行中任务在当前 tick 边界停止并尽力投递缓冲区内已有物品。

## 事件

- `events.subscribe {types?, handles?}`：替换该连接的订阅；匹配事件以 `event` 通知推送。
- `events.unsubscribe {}`：清除该连接订阅。
- `events.poll {after?, types?, handles?, limit?, timeoutTicks?}`：不带 `after` 只等待新事件；带 `after` 返回序号大于它的缓存事件；无匹配且 `timeoutTicks>0` 时延迟到事件到达或超时。
- 事件形状：`{seq, type, tick, handles, data}`。
- 事件类型：
  - `machine.state`：`data = {handle, state:MachineState}`，`handles=[handle]`；每 5 tick 检查，状态变化时发布。`MachineState` 为 `{formed, running, active, progress, maxProgress, error?, reason?, extra?}`。
  - `job.state`：`data = {jobId, state, item, count, error?}`，`handles=[]`。
  - `ae.craft.state`：`data = {jobId, handle, state, resource:resourceToken, count, cpu?:{id,name}, error?}`，`handles=[networkHandle]`；在下单及状态变为 `done|cancelled|failed` 时发布（资源为紧凑 AE 资源令牌）。

## 玩家聊天桥

面向外部 agent 的玩家消息队列：玩家用游戏内命令显式入队，agent 通过 `chat.next/ack/send` 消费并回复公共聊天；普通聊天不会被捕获。

- `/teabot <message...>`：仅玩家可执行（控制台执行报错）；把消息加入全局单一队列，只向发送者发私有反馈（`[tea] Sent to agent`），请求本身不广播。
- 消息超过 `agentChat.maxMessageLength`（默认 512 字符）或队列已满（`agentChat.queueMax`，默认 64 条未确认消息）时只给发送者明确错误反馈，不入队。
- 消息只保存在内存，不落盘；入队后 `agentChat.queueTtlSeconds`（默认 300 秒）未确认则过期丢弃。
- `chat.next`：队列为空且 `timeoutTicks>0` 时延迟响应（同 `events.poll`），有消息或超时后完成；`timeoutTicks<=0` 且无消息时立即返回空列表与 `timedOut:false`。返回的消息对当前连接租约 `agentChat.leaseTicks` 个 tick（默认 600）；未 `ack` 且租约到期后自动回到队列，可再次被取走。连接关闭时释放该连接持有的未确认租约回队列；该连接挂起的长轮询以 `timedOut:true` 完成。
- `chat.ack {ids}`：只移除当前连接仍持有的租约；未知、未持有或已过期的 id 忽略。
- `chat.send {text}`：广播到所有在线玩家；每行内容前加 `agentChat.replyPrefix`（默认 `[Agent]`，前缀与内容之间一个空格）；文本先去 `§` 样式码（`§` 与其后一个字符），按换行（`\n`/`\r\n`/`\r`）拆分，空行跳过，逐行按 `agentChat.replyChunkLength`（默认 400 字符）切块；返回的 `lines` 是实际广播的块数；没有在线玩家仍成功（`players:0`），没有合法内容时成功返回 `lines:0`。
- `agentChat.enabled=false` 时 `chat.next/ack/send` 返回 `-32002`；参数非法返回 `-32602`。

`ChatMessage` 形状：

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

`id`/`seq` 在本次服务器运行内全局递增；`time` 为入队 Unix 毫秒时间戳，`tick` 为入队时的服务器世界 tick。`pos` 在来源不是玩家（测试注入 `/tea debug chat`）时省略；`/tea debug chat` 与真实玩家走同一入队路径（无位置字段，UUID 由玩家名确定性合成）。

## AE 资源与物品名解析

ResourceStack/ResourceKey/ResourceSpec 的字段见公共类型。

- `ResourceKey`：省略 `meta` = 0；省略 `nbtDigest` 或给空串匹配无 NBT 变体（不是歧义错误）。
- `ResourceSpec`：省略 `count`/`amount` 默认 1；物品用 `count`，流体优先用 `amount`，也接受 `count` 作为别名；物品 NBT 只能用类型化 JSON 对象 `nbt` 给出，只给非空 `nbtDigest` 无法重建物品栈（`-32602`）；省略 `kind` 时可由唯一出现的 `item`/`fluid` 推断类型。
- 物品名索引：服务端加载 `config/itempanel.csv`（NEI 物品面板 CSV；配置项 `itemNames.itemPanelCsv`）后，`ResourceSpec`/`ResourceKey` 的 `item` 除注册名外也接受 CSV 中文名或注册名查询；解析出多个不同 `item`/`meta` 候选时返回 `-32005` 且 `data` 为候选数组；省略 `meta` 时使用唯一候选的 meta，显式给出 `meta` 时按该 meta 过滤候选。
- 读取：协议 v6 起 AE 读取输出（`ae.storage.list`、`ae.patterns.list/add/remove`、`ae.craft.plan/order/list/status`、`ae.part.get/update` 的 `filterSlots`）使用紧凑资源令牌（`item[@meta][*count][!digest][+]` + 可选内联 `|<name>`，流体为 `~fluid*amount` + 可选 `+`/`|<name>`）与必要的响应级 `nbt` 映射（见概念 `compact-results`），不再返回 ResourceStack 对象/数组。

## AE 拓扑

`ae.list` 只发现已加载区块里接入 AE 网格的节点/部件。`ae.network.get` 支持 `scope` 与 `filter`（字段见公共类型）；`cursor` 是不透明十进制偏移，`nextCursor` 只在还有更多匹配节点时出现。

`ae.network.get` 响应：

```
{
  network: { h: handle, p: powered, e: [stored, maxStored, avgUsage, avgInjection], c: [total, inScope, matched] },
  dim?: int,
  types: [[type, name], ...],
  nodes: [[handle, pos, typeIndex, side, flags, status, links], ...],
  truncated: bool, nextCursor?: string
}
```

- 紧凑坐标：`dim` 仅在至少有一个返回/范围内位置且这些位置共享同一维度时出现；此时所有 `pos`（节点与范围外链接桩）为 `[x,y,z]`，否则 `pos` 为 `[dim,x,y,z]`。`ae.network.resolve`、`ae.providers.list`、`ae.part.list` 使用相同的 `dim`/`pos` 规则。
- `types` 是按节点首次出现顺序排列的 `[type,name]` 调色板，节点的 `typeIndex` 指向它；`type` 为节点机器类名，`name` 为物品表示显示名。
- `side` 为 `down|up|north|south|east|west`；无面（方块节点）时为 `""`。
- `flags` 是 AE `GridFlags` 名称逗号连接，无 flag 时为 `""`。
- `status` 编码激活/频道状态：`active && meetsChannel` 时为 `""`；否则不激活为 `x`、不满足频道为 `m`，同时满足为 `xm`。
- 每条 `links` 是来自该节点的有向边，保留节点/链接顺序与方向；链接目标在本次返回的 `nodes` 中时 `targetRef` 为该数组的整数下标，否则为 `[toHandle, posCompact]` 边界桩（`inScope:false`）。链接元组为 `[targetRef, side, inScope]`，AE 报告 `channels`（非 null）时追加为第四元素 `[targetRef, side, inScope, channels]`。
- 节点按 `(dim,x,y,z,side,type,handle)` 确定性排序，links 按目标 handle 等确定性排序。
- 响应总是分页；`c.total` 是网格节点总数，`c.inScope` 是范围过滤后数量，`c.matched` 是再经 `filter` 后数量。
- `ae.network.resolve` 返回 `{handle, dim?, types:[[type,name], ...], nodes:[[handle, pos, typeIndex, side], ...]}`，`dim`/`pos`/`types`/`side` 规则同上。

## AE 存储

`ae.storage.list` 默认按通道（物品在流体之前）及名称/meta/nbtDigest 确定性排序；`sort:"count"` 升序、`"countDesc"` 降序，同数量按名称；结果为 `{items:[itemResourceToken], fluids:[fluidResourceToken], matched:int, totalTypes:[item,fluid], nextCursor?, nbt?}`。`items`/`fluids` 始终为数组（保持物品在前、流体在后的通道顺序）；`matched` 是过滤后条目数；`totalTypes` 是整个网络正数量条目数 `[物品数, 流体数]`；`query` 按物品/流体查询串过滤。`itemResourceToken` = 物品栈令牌 + `+`（`craftable:true` 时）+ `|<name>`（显示名非空时，取 `displayZh` 非空否则 `display`）；`fluidResourceToken` = 流体令牌 + `+`（`craftable:true` 时）+ `|<display>`（非空时）。`nbt:true` 时附加可选 `nbt` 映射（键为物品身份含摘要 `item[@meta][!digest]`），没有 NBT 条目时省略。令牌语法与字典约定见 `compact-results`。

`ae.storage.get` 找不到条目的资源返回 `stored:0, craftable:false`（不是错误）。

`ae.storage.extract` / `ae.storage.inject`：

- `extract`：把 AE 存储中的资源移动到世界容器的物品槽/流体端口 → `{moved, dryRun}`；`inject`：把世界容器物品槽/流体端口中的资源注入 AE 存储 → `{moved, dryRun}`。
- `inject` 的 `resource` 省略时通道按 `from` 推断：有 `port` → 流体；有 `slot` 或 `owner` → 物品；否则若该 `role` 有槽位则物品，否则流体。给了 `resource` 时，`to`/`from` 的选中类型必须与资源类型匹配（物品资源不能给 `port`，流体资源不能给 `slot` 或 `owner`）。
- `count` 为正整数或 `"max"`（省略同 max；AE 侧为 64 位数量）；`moved:0` 是正常结果；`dryRun:true` 只模拟。
- 两端先模拟（AE `Actionable.SIMULATE` + 世界槽位/流体端口模拟），计算最大可移动量后再应用；失败时补偿/回滚，不静默复制或销毁资源。
- 只通过 AE 的 `IMEInventory.injectItems/extractItems` 和物品/流体 `IMEMonitor` 操作，动作为非玩家、非机器的系统 `BaseActionSource`；AE 规则（存储元件、优先级、存储总线、虚空元件、容量）全部生效。
- `Select` 规则同 `transfer`；AE 句柄未知返回 `-32000`，网络无网格/不支持返回对应业务码；未知物品/流体在应用阶段返回 `-32002`。

## AE 样板

样板供应器是机器实现 `IInterfaceHost` 的 AE 网络节点（方块或线缆部件），节点句柄同拓扑 `p-...`。

- `ae.providers.list` → `{providers:[[node, pos, side, type, name, size, used], ...], dim?, nextCursor?}`；`dim`/`pos` 规则同 AE 拓扑紧凑坐标；`side` 无面时为 `""`；`size`/`used` 为样板槽总数/已用数。按节点位置/类型/句柄确定性排序分页。
- `ae.patterns.list` → `{patterns:[{provider, slot, type:"crafting"|"processing", inputs:[resourceToken], outputs:[resourceToken], substitutes, beSubstitute, valid}], nextCursor?}`；`provider` 指定时必须是该网络中的样板供应器（否则 `-32000`/`-32002`）；`inputs`/`outputs` 元素为紧凑 AE 资源令牌（含内联显示名与可选 `+` craftable 标记，见 `compact-results`），合并重复资源并求和，顺序确定；`query` 匹配任意输入/输出资源的名称（含 `item@meta`）或显示名包含，不区分大小写；非空但无法解码的槽位仍会列出，`valid:false`。
- `ae.patterns.add`：`{provider, slot?, replace?, spec:PatternSpec}` → `{provider, slot, pattern}`（pattern 含 type/inputs/outputs/substitutes/beSubstitute/valid，不含 provider/slot；inputs/outputs 为紧凑 AE 资源令牌数组）。`spec` 字段见 `PatternSpec`。工作台样板使用 `encodedPattern` 并校验匹配工作台配方；处理样板使用 `encodedUltimatePattern`（支持流体栈）；编码结果必须能通过 `ICraftingPatternItem.getPatternForItem` 解码校验，否则 `-32602`。新增样板从网络物品存储消耗 1 个 AE2 空白样板（先模拟提取）；没有空白样板返回 `-32004`。省略 `slot` 使用第一个空槽位；提供槽位时若已被占用必须传 `replace:true`，否则 `-32003`；无空槽位返回 `-32003`；槽位越界返回 `-32602`。替换时旧编码样板回收到同一网络物品存储（写入前先模拟能否接收，不能接收返回 `-32003` 且不改动）；写入槽位后校验供应器能识别该样板并在需要时调用保存钩子；失败/异常会回滚槽位并归还空白样板，错误带说明（`-32003` 或失败原因）。未知 `provider` 句柄 `-32000`；节点不是样板供应器 `-32002`；供应器世界未加载 `-32001`。
- `ae.patterns.remove`：`{provider, slot, to?:Select}` → `{removed: patternView}（patternView 的 inputs/outputs 为紧凑资源令牌数组）`。`to` 省略时编码样板回收到同一 AE 网络物品存储；给了 `to` 时必须是物品选择（`handle` + 可选 `owner`/`slot`/`role`，不允许 `port`），先模拟能否接收再把编码样板投递到该世界容器；空槽位返回 `-32004`；槽位越界 `-32602`；目标/AE 存储无法接收返回 `-32003` 且槽位保持不变；未知提供者 `-32000`，非供应器 `-32002`；清空槽位后需通过 AE 变更路径刷新供应器合成列表并校验，失败则回滚。

## AE 合成

- `ae.craft.plan`：`resource` 只用身份（内置数量被忽略），数量以 `count` 为准。响应延迟到 AE 合成模拟计算完成：`{resource:resourceToken, count, feasible:bool, bytes:long, error?:string, plan?:[resourceToken]}`；不可行时 `feasible:false` 并带 AE 错误。资源字段为紧凑 AE 资源令牌（见 `compact-results`）。
- `ae.craft.order`：同样先模拟；不可行返回 `-32006`（消息为 AE 错误）；成功返回 `{jobId, cpu?:{id,name}, resource:resourceToken, count}`。`cpu` 省略由 AE 选择空闲 CPU；指定但不存在/不属于该网络返回 `-32000`；无可接受任务的 CPU（忙/容量/规则不允许）返回 `-32003`。下单使用非空 `ICraftingRequester`（不合并相同输出任务，带生命周期回调），产物通过 AE 外层网络处理回到同一网络存储（类似终端请求），使用系统 `BaseActionSource`，无代表玩家/权限档位。
- `ae.craft.list {handle}` → `{cpus:[CpuView], jobs:[JobView]}`（`jobs` 只含本运行进程跟踪的该网络任务）。`ae.craft.status` 未知任务 `-32004`；`ae.craft.cancel` 未知任务 `-32004`，已结束任务返回 `{cancelled:false}`。
- 任务记录仅在内存中，不跨服务器重启持久化（AE CPU 自身任务按 AE 规则持久化）。

`CpuView`：`{id:"k-<16hex>", name, busy, coProcessors, availableBytes, usedBytes?, startCount?, remainingCount?, finalOutput?:resourceToken, elapsedTicks?, craftingAllow?}`；`craftingAllow` 为 AE `CraftingAllow` 枚举名。

`JobView`：`{jobId, handle, state:"running"|"done"|"cancelled"|"failed", resource:resourceToken, count, cpu?:{id,name}, startedTick, progress?:{usedBytes?, startCount?, remainingCount?, finalOutput?:resourceToken}, error?}`。

## AE 部件配置

`ae.part.list` 只返回至少有一项能力为 true 的节点，按节点顺序确定性分页：`{types:[[type,name], ...], parts:[[node, pos, typeIndex, side, capabilities], ...], dim?, nextCursor?}`。`types` 是按首次出现顺序排列的 `[type,name]` 调色板，`typeIndex` 指向它；`dim`/`pos` 规则同 AE 拓扑紧凑坐标；`side` 无面时为 `""`；`capabilities` 为按固定顺序 `settings, priority, filter, oreFilter, levelEmitter, patternProvider` 排列的 true 能力名数组。

`ae.part.get`/`ae.part.update` 的 `capabilities`：`{settings, priority, filter, oreFilter, levelEmitter, patternProvider}`（布尔值，通用探测 AE 主机接口能力）；`ae.part.list` 的 `capabilities` 是 true 能力名数组。

`ae.part.get` 快照形状：

```
{
  node: {handle, pos:{dim,x,y,z}, side?, type, name, network},
  capabilities: {settings, priority, filter, oreFilter, levelEmitter, patternProvider},
  settings?: {"<SETTING_ENUM_NAME>": "<ENUM_VALUE_NAME>", ...},
  settingOptions?: {"<SETTING_ENUM_NAME>": ["<值名>", ...]},
  priority?: int,
  filterSlots?: [resourceToken|null, ...],
  nbt?: {"<itemKeyWithDigest>": <typed NBT JSON>},
  oreFilter?: string,
  upgrades?: {"<UPGRADE_ENUM_NAME>": int, ...},
  levelEmitter?: {threshold:long, stored:long} | {slots:[{index, threshold, active, inverted, stored}]}
}
```

- 只有对应能力为 true 时才会出现 `settings/settingOptions`、`priority`、`filterSlots`、`oreFilter`、`levelEmitter`；
- `upgrades` 只读，仅报告主机为可升级主机时安装数量（非 0 项写入对象，无升级时为 `{}`）；
- 基础等级发射器返回 `{threshold, stored}`；高级等级发射器返回 `{slots:[...]}`；
- 未知 `node` 句柄 `-32000`，节点未加载 `-32001`。

`ae.part.update` 只允许 `node/settings/priority/filterSlots/oreFilter/levelEmitter`（未知顶层字段 `-32602`），返回更新后的同形状快照：

- `settings`：键必须存在于当前 `settings`，值必须在该设置的 `settingOptions` 中，否则 `-32602`；写入通过 AE `IConfigManager.putSetting` 并触发主机通知/保存。
- `priority`：整数，通过 `IPriorityHost.setPriority`。
- `filterSlots`：**完整替换**，长度必须等于当前过滤槽数量（不匹配返回 `-32602`）；每项为 ResourceSpec 或 `null`；仅支持物品的过滤栏位拒绝流体（`-32602`）。
- `oreFilter`：字符串，通过 `IOreFilterable.setFilter`。
- `levelEmitter`：基础型只接受 `threshold`（给 `slots` 返回 `-32002`）；高级型只接受 `slots:[{index, threshold?, active?, inverted?}]`（给 `threshold` 返回 `-32002`；`index` 必填且必须为现有槽位，重复/越界/未知字段返回 `-32602`）。
- 所有请求先完整校验再应用；节点不支持某能力/字段返回 `-32002`，参数/值/槽位长度非法返回 `-32602`，未知节点 `-32000`，未加载 `-32001`。
- `filterSlots` 元素为非 null 的紧凑 AE 资源令牌或 `null`；物品过滤槽若带完整 NBT，则放在顶层可选 `nbt` 映射中（键为含摘要的物品身份 `item[@meta][!digest]`）。

## 调试命令

仅当服务端配置 `enableTestCommands=true` 时可用。`debug.command {command}` 只接受 `/tea debug ...` 或 `/teadebug ...`（可带或不带前导 `/`；返回的 `command` 已去掉前导 `/`），在服务器主线程执行并返回 `{command, result, lines:[...]}`；`debug.stop {}` 请求服务器正常关闭 → `{stopping:true}`。未开启测试命令返回 `-32002`；服务器未运行返回 `-32003`；参数/命令格式非法返回 `-32602`。

`/tea debug` 命令（游戏内仅需 `enableTestCommands`）：

| 命令 | 作用 |
| --- | --- |
| `/tea debug cokeoven <x> <y> <z> <north\|south\|east\|west>` | 搭建 3x3x3 测试焦炉（控制器 + 焦炉仓室），可重复执行 |
| `/tea debug chest <x> <y> <z> <item[@meta]> <count>` | 在空气位置放箱子并填入物品（如 `minecraft:coal 64`、`minecraft:wool@14 16`） |
| `/tea debug fill <x> <y> <z> <item[@meta]> <count>` | 向已有容器填物品 |
| `/tea debug tank <x> <y> <z> <fluid> <amount>` | 放置 GT Super Tank LV 并注入指定 Forge 流体（如 `water 1000`，容量上限内） |
| `/tea debug dump <x> <y> <z>` | 打印该方块实体在模组中的视图、句柄、槽位与流体端口 |
| `/tea debug clear <x> <y> <z>` | 清空该位置方块/方块实体 |
| `/tea debug finish <x> <y> <z>` | 把运行中的 GT 多方块推进到最后 1 tick（测试加速） |
| `/tea debug chat <playerName> <text...>` | 以指定玩家名走与玩家 `/teabot` 相同的入队路径（无 `pos` 字段） |

`/teadebug` 命令（游戏内还要求权限等级 2/OP；经 `debug.command` 调用时以允许的调试发送者执行）：

| 命令 | 作用 |
| --- | --- |
| `/teadebug setup <x> <y> <z>` | 搭建 AE2 测试网络（布局见下；`y` 范围 1..252） |
| `/teadebug addpart <x> <y> <z> <up\|down\|north\|south\|east\|west> <part>` | 在已有线缆总线/IPartHost 的指定面添加或替换部件；`part` ∈ `storage_bus\|fluid_storage_bus\|import_bus\|export_bus\|interface\|level_emitter\|advanced_level_emitter` |
| `/teadebug addfluidcell <x> <y> <z> [tier]` | 向 ME 驱动器空槽插入 AE2FC 流体存储元件；`tier` ∈ `1k\|4k\|16k\|64k\|256k\|1024k\|4096k\|16384k`，省略默认 `4k` |

说明：

- 物品参数语法为物品 ID 或 `物品 ID@meta`（如 `minecraft:coal`、`minecraft:wool@14`、`:gmi@11305`；完整注册名写法继续兼容）。
- `/teadebug setup` 以 `(x,y,z)` 为锚点放置：ME 控制器 `(x,y,z)`、创造能源元件 `(x+1,y,z)`、ME 驱动器 `(x-1,y,z)`（含 1k 存储元件）、1k 合成存储（单方块合成 CPU）`(x+1,y+1,z)`、ME 接口 `(x-1,y+1,z)`、分子装配室 `(x-1,y+2,z)`、线缆总线 `(x,y+1,z)`（上表面有存储总线）、箱子 `(x,y+2,z)`（含 16 个煤炭与 64 个空白样板）、流体预留位 `(x,y+1,z+1)` 留空。AE 方块在下一 tick 初始化后网格/CPU/接口才稳定。
- `/teadebug addpart` 目标位置必须已是线缆总线/IPartHost；同一面已有部件会被干净替换，相同部件重复执行幂等；`fluid_storage_bus` 与 `/teadebug addfluidcell` 依赖 AE2FC（可选运行时依赖），未安装时返回错误；`/teadebug addfluidcell` 目标必须是 ME 驱动器且有空的内部槽位。
- 这些命令会自动强制加载涉及的区块（Forge chunk ticket），因此即使没有玩家在线也能用于测试。

## 边界（调用方视角）

- 只对已加载区块生效；不自动加载区块（调试命令会强制加载测试区域）。
- 聊天桥为全局单队列、仅内存；只接受显式 `/teabot`，不捕获普通聊天，不支持 @ 前缀、私聊、权限分级、限流冷却、多队列或持久化；需要外部 agent 主动消费 `chat.next` 并用 `chat.send` 回复。
- 工作台递归合成仅限收藏池且任务串行；机器配方只能查询和收藏，不参与递归合成。
- 流体操作以逻辑端口/槽位选择；单次 `transfer` 流体移动一种匹配流体类型。
- AE 操作遵守 AE 规则：空白样板消耗、网络/元件/存储总线容量、CPU 规则等；不直接编辑 NBT 或存储单元内容；AE 合成任务记录仅内存保存。
- 不做权限分级，没有代表玩家；AE 操作使用非玩家、非机器的系统动作源。
- 不支持升级卡编辑、存储元件分区/工作台 UI、P2P 配置、空间 IO、样板隧道创建、无线终端、网络可视化覆盖层。

## 方法

### 会话与物品解析

#### `session.info`

返回模组版本、协议版本、控制端口、世界时间与当前连接数。

**参数**

无。

**返回**：{modVersion:string, protocolVersion:int, port:int, gameTime:long, connections:int}

**说明**：

- `protocolVersion` 当前为 6。

**相关概念**：`connection` 连接、鉴权与通用约定

**错误码**：仅标准 JSON-RPC 错误。

#### `items.resolve`

用物品名索引/物品注册表/矿辞解析物品查询串，返回候选物品与完整信息。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `query` | `string` | 是 | - | 物品查询串（注册名、`注册名@meta`、英文显示名、CSV 中文名或矿辞名）。 |
| `limit` | `int` | 否 | `50` | 正整数，默认 50，最大 200（超出截为 200）。 |
| `cursor` | `string` | 否 | - | 上一页 `nextCursor`，非负十进制字符串。 |

**返回**：{query, candidates:[{item, meta?, display?, displayZh?, hasNbt?, ores:[string], match}], total, nextCursor?}

**说明**：

- 匹配优先级：精确注册名/`注册名@meta`、中文名精确、中文名前缀、中文名包含。精确注册名/`注册名@meta` 即使在 CSV 中没有对应行（如 NEI 折叠分组变体或被 NEI 隐藏的物品），只要服务端物品注册表存在仍按 `match:"item"` 返回注册表候选，并带英文 `display`（无中文名时不带 `displayZh`）。
- 候选 `match` 为 `item`、`ore`、`exact`、`prefix` 或 `contains`；`meta` 为 0 时省略；`displayZh` 仅在 CSV 有该物品身份中文名时出现；`hasNbt` 仅在 CSV 对应行为 `true` 时出现（表示该显示名属于 NBT 变体，CSV 不含 NBT 内容）；`ores` 是该精确 `item`/`meta` 所属矿辞名排序数组（不属于任何矿辞时为空数组）。
- `query` 等于已注册矿辞名（忽略大小写）时，除名称匹配外还返回该矿辞所有成员候选（`match:"ore"`，按 `item`/`meta` 确定性排序，按身份去重；通配 meta 成员以 `meta:-1` 表示）。
- `query` 为空、`limit`/`cursor` 非法返回 `-32602`；物品名索引未加载返回 `-32002`。

**相关概念**：`item-queries` 物品/流体查询串与中文物品名

**错误码**：`-32602` invalid_params、`-32002` unsupported

### 容器、机器与流体

#### `search`

搜索已加载的容器、机器与流体容器。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `kind` | `string`（`container` \| `chest` \| `machine` \| `multiblock` \| `fluid` \| `any`） | 否 | - | 容器类型过滤，默认任意。 |
| `dim` | `int` | 否 | - | 维度 id 过滤。 |
| `box` | `Box` | 否 | - | 同维度坐标范围过滤（维度由 `dim` 另给）。 |
| `item` | `string` | 否 | - | 按物品查询串过滤并返回 `matches` 聚合。 |
| `name` | `string` | 否 | - | 按名称包含过滤（不区分大小写）。 |
| `summary` | `bool` | 否 | `false` | 是否附带全部物品的聚合 `items`。 |
| `limit` | `int` | 否 | `50` | 正整数，默认 50，最大 200（超出截为 200）。 |
| `cursor` | `string` | 否 | - | 上一页 `nextCursor`，非负十进制字符串。 |

**返回**：{results:[{handle, kind, name, pos:[dim,x,y,z], machine?, matches?:[itemToken], items?:[itemToken]}], nextCursor?, names?:{}}

**说明**：

- `kind` 可为 `container|chest|machine|multiblock|fluid|any`；实现流体处理器但没有物品栏的方块/机器以 `kind:"fluid"` 列出。
- `item` 按物品查询串过滤并返回 `matches` 聚合；`summary:true` 附带全部物品的聚合 `items`；`cursor` 翻页；结果按维度/坐标/句柄排序。
- 协议 v6 起 `pos` 为紧凑数组 `[dim,x,y,z]`；`matches`/`items` 元素为物品栈令牌，响应级可选 `names` 字典记录显示名（规则见概念 `compact-results`）。

**相关概念**：`handles` 句柄、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params

#### `inspect`

查看一个容器/机器/多方块的部件、槽位、电路槽与流体端口。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | 容器/机器句柄。 |
| `nbt` | `bool` | 否 | `false` | 是否在槽位物品中返回完整 `nbt`。 |

**返回**：{handle, kind, name, pos:[dim,x,y,z], machine?, parts:[[handle,name,kind]], slots:[{i, o?, role?, l?, cap?, io?, item:itemToken}], empty?:[[ownerRef, role, capacity, io, ranges]], slotCount:int, circuits:[CircuitSlot], fluidPorts:[{i, o?, r, l, cap, io?, fluid?:fluidToken}], names?:{}, nbt?:{}}

**说明**：

- `parts` 元素为 `[handle,name,kind]`；`pos` 为紧凑数组 `[dim,x,y,z]`；`machine` 形状不变（`{formed, running, active, progress, maxProgress, error?, reason?, extra?}`，焦炉等机器的流体信息也可能在 `machine.extra.fluids`）。
- `slots` 只列已占用槽位（`item` 为物品栈令牌），`slotCount` 是旧版槽位总数；空槽位不列入 `slots`，而是按 `(owner, role, capacity, canExtract, canInsert)` 分组列在可选 `empty` 元组 `[ownerRef, role, capacity, io, ranges]` 中（`ranges` 为升序索引列表，单个索引为数字、连续索引合并为 `[from,to]` 闭区间；`ownerRef` 为 `parts` 下标，所属物主等于顶层 handle 时为 `-1`；空槽位不输出标签）。
- 紧凑槽位对象：`i` 槽位索引；`o` 物主引用（`parts` 下标，所属物主等于顶层 handle 时省略；其他未列出物主为原始句柄字符串）；`role` 为 `"storage"` 时省略；`l` 标签等于 `"slot "+i` 时省略；`cap` 容量等于 64 时省略；`io` 为 `r`（`canExtract`）与 `w`（`canInsert`）按 `rw` 顺序拼接（值可为 `rw`/`r`/`w`/`""`，`rw` 时省略）；`item` 为物品栈令牌。
- 紧凑流体端口对象：`i` 索引；`o` 物主引用（顶层 handle 时省略）；`r` 角色、`l` 标签、`cap` 容量总是出现；`io` 规则同槽位（`rw` 时省略）；空端口省略 `fluid`，否则 `fluid` 为流体栈令牌。
- `circuits` 列出该句柄下所有可配置的虚拟编程电路槽（形状不变，不支持时为空数组）；`names` 记录已占用物品与流体令牌的显示名（`displayZh` 非空优先，否则 `display`），为空时省略；`nbt:true` 时附加 `nbt` 映射（键为含摘要的物品身份，没有 NBT 条目时省略）。令牌与字典规则见“紧凑结果”。未知句柄 `-32000`、未加载 `-32001`。

**相关概念**：`handles` 句柄、`select-rules` Select 选择规则、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded

#### `machine.circuit.get`

读取机器/部件的虚拟编程电路槽。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | 容器/机器/物理部件句柄。 |
| `owner` | `string` | 否 | - | 只返回该物理部件的电路槽；不存在返回 `-32602`。 |

**返回**：{handle, circuits:[CircuitSlot]}

**说明**：

- 支持 GT 虚拟配置电路槽：单方块机器、输入总线（含多方块的输入总线/仓室部件）以及其它实现 `IConfigurationCircuitSupport` 且允许选择电路的部件；不支持的容器/机器返回 `circuits:[]`。
- `owner` 指定时只返回该物理部件的电路槽，不存在返回 `-32602`；也可直接对物理部件句柄（`c-...`）调用。句柄未知 `-32000`、未加载 `-32001`。

**相关概念**：`select-rules` Select 选择规则

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded

#### `machine.circuit.set`

设置或清除机器/部件的虚拟编程电路槽。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | 容器/机器/物理部件句柄。 |
| `owner` | `string` | 否 | - | 指定要修改的物理部件的电路槽。 |
| `circuit` | `int` | 是 | - | 电路编号：`0` 清除，`1..maxCircuit`（GT 当前 24）。 |

**返回**：{handle, circuits:[CircuitSlot]}（更新后该句柄的全部电路槽）

**说明**：

- `circuit` 为 `0` 时清除，`1..maxCircuit` 时配置对应虚拟编程电路，不消耗物品，与机器 GUI 的虚拟电路槽一致写入幽灵物品并立即参与配方选择/机器运行。
- 单电路槽句柄（单方块机器通常只有一个）可省略 `owner`；多方块有多个电路槽时必须用 `owner` 指定，否则返回 `-32602`；`owner` 不存在也返回 `-32602`。
- 参数非法（`circuit` 缺失/非整数/超出 `0..maxCircuit`、`owner` 为空或未知）返回 `-32602`；句柄没有可配置虚拟电路返回 `-32002`；未知句柄 `-32000`、未加载 `-32001`。

**相关概念**：`select-rules` Select 选择规则

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32099` internal

#### `transfer`

在容器/机器槽位/流体端口之间原子搬运物品或流体。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `from` | `Select` | 是 | - | 来源选择器。 |
| `to` | `Select` | 是 | - | 目标选择器。 |
| `item` | `string` | 否 | - | 物品查询串；与 `fluid` 互斥。 |
| `fluid` | `string` | 否 | - | 流体查询串；与 `item` 互斥。 |
| `count` | `int\|string` | 否 | `"max"` | 正整数或 `"max"`；省略表示尽量多。 |
| `dryRun` | `bool` | 否 | `false` | 只模拟不写入。 |

**返回**：物品模式：`{moved, dryRun, items:[itemToken], toCapacityLeft, names?:{}}`；流体模式：`{moved, dryRun, fluid:fluidToken, toCapacityLeft, names?:{}}`。

**说明**：

- 物品模式（未给 `fluid`）：`{from,to,item?,count?,dryRun?}`；流体模式（给了 `fluid`）：`{from,to,fluid?,count?,dryRun?}`；`item` 与 `fluid` 同时给出返回 `-32602`。
- 单次调用原子执行（先模拟再应用，失败回滚），`moved:0` 是正常结果；`dryRun:true` 只模拟；流体模式每次移动源选择中匹配的第一种流体类型。
- 协议 v6 起返回紧凑栈令牌；可选响应级 `names` 字典记录物品/流体显示名（规则见概念 `compact-results`）。

**相关概念**：`select-rules` Select 选择规则、`item-queries` 物品/流体查询串与中文物品名、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32003` bad_state、`-32099` internal

### 配方、工作台合成与任务

#### `recipe.find`

按产物或用途查询工作台与 GT 机器配方。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `item` | `string` | 是 | - | 物品查询串（支持中文名和矿辞名）。 |
| `direction` | `string`（`produces` \| `uses`） | 否 | `"produces"` | 产物或用途方向，默认 `produces`（类似 NEI R / U）。 |
| `kind` | `string`（`vanilla` \| `machine`） | 否 | - | 配方类型过滤。 |
| `mapId` | `string` | 否 | - | GT 配方表 id 过滤。 |
| `limit` | `int` | 否 | `50` | 正整数，默认 50，最大 200（超出截为 200）。 |

**返回**：{recipes:[RecipeView], total:int, limit:int, names?:{}}

**说明**：

- `direction:"produces"` 查产物（类似 NEI R）；`"uses"` 查把该物品作为输入的配方（类似 NEI U，也匹配直接接受该矿辞的输入）。`kind`/`mapId` 可过滤工作台/机器或具体 GT 配方表；`item` 支持中文名和矿辞名。
- `total` 是匹配总数，`recipes` 按 `limit` 截断；`RecipeView` 为紧凑数组 `[id, inputs, outputs, meta?]`，`names` 为可选的物品/流体显示名字典；详细形状见“配方目录、收藏池与工作台合成”与“紧凑结果”。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成、`item-queries` 物品/流体查询串与中文物品名、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params

#### `recipe.get`

按 id 获取配方视图。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `recipeId` | `string` | 是 | - | 配方 id（`vanilla:<index>` 或 `gt:<mapId>:<index>`）。 |

**返回**：{recipe:RecipeView, names?:{}}

**说明**：

- `recipe` 为紧凑 RecipeView 数组 `[id, inputs, outputs, meta?]`（外层包装以便携带响应级 `names` 字典）；形状见“配方目录、收藏池与工作台合成”与“紧凑结果”。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32004` not_found

#### `recipe.pool.list`

列出收藏配方池（已解析配方与无法解析的 id）。

**参数**

无。

**返回**：{recipes:[RecipeView], unresolved:[recipeId], names?:{}}

**说明**：

- `unresolved` 是无法解析但保留在 `config/tea-pool.json` 的 id，不影响其余配方。
- 收藏池条目均为收藏，`RecipeView` 省略 `fav`；`names` 字典与紧凑形状见“紧凑结果”。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：仅标准 JSON-RPC 错误。

#### `recipe.pool.add`

将配方加入收藏池（顺序即候选优先级）。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `recipeId` | `string` | 是 | - | 要收藏的配方 id。 |

**返回**：{recipeId, added:boolean, favorite:true}

**说明**：

- 自动写入 `config/tea-pool.json`；未知配方 id 返回 `-32004`。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：`-32602` invalid_params、`-32004` not_found

#### `recipe.pool.remove`

从收藏池移除配方。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `recipeId` | `string` | 是 | - | 要移除的配方 id。 |

**返回**：{recipeId, removed:boolean}

**说明**：

- 不在池中时 `removed:false`（幂等）。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：`-32602` invalid_params

#### `recipe.pool.clear`

清空收藏配方池。

**参数**

无。

**返回**：{removed:int}

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：仅标准 JSON-RPC 错误。

#### `recipe.pool.reload`

从磁盘重新加载收藏配方池。

**参数**

无。

**返回**：{count:int, unresolved:[recipeId]}

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：仅标准 JSON-RPC 错误。

#### `craft.plan`

用收藏池中的工作台配方规划递归合成（不执行）。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `item` | `string` | 是 | - | 目标物品查询串（只在收藏池可产出物中解析）。 |
| `count` | `int` | 是 | - | 正整数目标数量。 |

**返回**：{item:itemToken, count:int, feasible:boolean, steps:[Step], missing?:[Missing], names?:{}}

**说明**：

- 目标找不到返回 `-32004`（提示先 `recipe.find` + `recipe.pool.add`）；多个候选且查询不够精确返回 `-32005`（`data` 为候选 StackView 数组）。
- 缺料返回 `feasible:false` 和聚合 `missing`（非错误；为空时省略 `missing`）；`steps` 始终为数组（可为空），依赖在前、`produces` 包含副产物。`Step = [recipeId, crafts, consumes:[itemToken], produces:[itemToken], durationTicks?]`（`durationTicks` 为 0 时省略，不返回 `kind`/`mapId`）；`Missing = [itemToken, count]` 或 `["#<ore>", count]`；`item` 是目标物品栈令牌（数量不为 1 时带 `*count`）；语义与令牌规则见“配方目录、收藏池与工作台合成”与“紧凑结果”。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32004` not_found、`-32005` ambiguous

#### `craft.order`

下单执行收藏池工作台递归合成，产物投递到目标容器。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `item` | `string` | 是 | - | 目标物品查询串（只在收藏池可产出物中解析）。 |
| `count` | `int` | 是 | - | 正整数目标数量。 |
| `to` | `Destination` | 是 | - | 产物投递目标容器/槽位。 |

**返回**：{jobId:string}

**说明**：

- 不可行返回 `-32006`，`data.missing` 为聚合缺料数组（元素是与 `craft.plan.missing` 相同的 `Missing` 紧凑数组）；成功返回 `jobId`，任务按 FIFO 串行执行。
- 目标句柄未知 `-32000`，目标槽位不存在 `-32602`；产物投递规则见“配方目录、收藏池与工作台合成”。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32004` not_found、`-32005` ambiguous、`-32006` craft_failed

#### `tool.redeem`

把一把普通 GT 工具按剩余耐久整把兑换为 GigaGramFab 一次性工具。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `from` | `Select` | 是 | - | 来源槽位；必须精确选择单个槽位（`handle` + `slot`，机器还需 `owner`），不允许 `port`。 |
| `to` | `Select` | 否 | - | 目标物品选择；省略时默认放回来源槽位所在容器（来源槽优先，然后容器其余可插入槽位）。 |
| `dryRun` | `bool` | 否 | `false` | 只模拟不写入。 |

**返回**：{dryRun, tool:StackView, toolType, maxDurability, damage, remainingDurability, durabilityPerUse, uses, unusedDurability, redeemed:StackView, source, destination, toCapacityLeft}

**说明**：

- 不会在合成时自动发生，必须显式调用；移出整把工具，不能只兑换一部分耐久。
- 支持 8 类 GT 工具及对应单次工具 meta：File(0, 每次合成损耗 400)、Wrench(1, 800)、Crowbar(2, 100)、WireCutter(3, 400)、HardHammer(4, 400)、SoftMallet(5, 800)、Screwdriver(6, 400)、Saw(7, 200)。`uses = (MaxDamage - Damage) / 每次合成损耗` 向下取整；不足一次合成的余量丢弃并在 `unusedDurability` 返回。
- `from` 必须精确选择一个槽位（匹配数不是 1 返回 `-32602`）；来源槽必须可提取；目标容量不足整批一次性工具时返回 `-32003` 且不修改任何槽位。
- 电动工具、`Unbreakable` 工具、没有 `GT.ToolStats` NBT 或没有对应一次性工具类型的 GT 工具返回 `-32002`；来源槽为空/不可提取、耐久不足一次合成、目标容量不足返回 `-32003`；参数/槽位选择非法返回 `-32602`；未知句柄返回 `-32000`。
- `dryRun:true` 只模拟；实际执行时所有相关槽位写入是原子的，写入失败会回滚；`redeemed` 为一次性工具 StackView（`count = uses`），`source` 为来源槽位信息，`destination` 为目标句柄。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32099` internal

#### `job.status`

查询合成任务状态。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `jobId` | `string` | 是 | - | 任务 id。 |

**返回**：{jobId, state:"queued"|"running"|"done"|"failed"|"cancelled", item, count, progress:{stepsDone, stepsTotal, currentStep?}, result?:{delivered, produced, leftoverDropped}, error?}

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：`-32602` invalid_params、`-32004` not_found

#### `job.list`

列出当前服务器内的合成任务。

**参数**

无。

**返回**：{jobs:[status...], activeJobId?}

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：仅标准 JSON-RPC 错误。

#### `job.cancel`

取消排队的合成任务或请求停止运行中的任务。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `jobId` | `string` | 是 | - | 任务 id。 |

**返回**：{cancelled:boolean}

**说明**：

- 对排队任务立即取消；对运行中任务在当前 tick 边界停止并尽力投递缓冲区内已有物品；已结束任务返回 `cancelled:false`。

**相关概念**：`recipe-crafting` 配方目录、收藏池与工作台合成

**错误码**：`-32602` invalid_params、`-32004` not_found

### 事件

#### `events.subscribe`

替换当前连接的事件订阅，匹配事件以 `event` 通知推送。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `types` | `string[]` | 否 | - | 只保留这些事件类型。 |
| `handles` | `string[]` | 否 | - | 只保留涉及这些句柄的事件。 |

**返回**：{ok:true}

**说明**：

- 订阅按连接保存；不传过滤字段表示匹配所有事件。

**相关概念**：`events` 事件

**错误码**：`-32602` invalid_params

#### `events.unsubscribe`

清除当前连接的事件订阅。

**参数**

无。

**返回**：{ok:true}

**相关概念**：`events` 事件

**错误码**：仅标准 JSON-RPC 错误。

#### `events.poll`

轮询或长轮询事件。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `after` | `long` | 否 | - | 返回序号大于该值的缓存事件；省略时只等待新事件。 |
| `types` | `string[]` | 否 | - | 事件类型过滤。 |
| `handles` | `string[]` | 否 | - | 句柄过滤。 |
| `limit` | `int` | 否 | `100` | 正整数，默认 100，最大 1000（超出截为 1000）。 |
| `timeoutTicks` | `long` | 否 | `0` | >0 时无匹配事件则延迟到事件到达或超时（<0 按 0）。 |

**返回**：{events:[{seq, type, tick, handles, data}], nextSeq:long, timedOut:boolean}

**说明**：

- `timedOut:true` 是正常结果；把 `nextSeq` 作为下一次 `after` 避免重复处理。

**相关概念**：`events` 事件

**错误码**：`-32602` invalid_params

### 玩家聊天桥

#### `chat.next`

领取待处理玩家聊天消息（长轮询 + 租约）。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `timeoutTicks` | `long` | 否 | `100` | 队列为空时的服务端等待 tick 数，默认 100；<=0 且无消息立即返回。 |
| `limit` | `int` | 否 | `8` | 最多返回消息数，默认 8（正整数）。 |

**返回**：{messages:[ChatMessage], timedOut:boolean}

**说明**：

- 队列为空且 `timeoutTicks>0` 时延迟响应，有消息或超时后完成；返回的消息对当前连接租约 `agentChat.leaseTicks`（默认 600）个 tick，未 ack 到期后回到队列。
- 连接关闭时释放该连接持有的未确认租约；该连接挂起的长轮询以 `timedOut:true` 完成。

**相关概念**：`chat` 玩家聊天桥

**错误码**：`-32602` invalid_params、`-32002` unsupported

#### `chat.ack`

确认当前连接持有的玩家消息租约。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `ids` | `string[]` | 是 | - | 要确认的消息 id 数组。 |

**返回**：{acked:int}

**说明**：

- 只移除当前连接仍持有的租约；未知、未持有或已过期的 id 忽略。

**相关概念**：`chat` 玩家聊天桥

**错误码**：`-32602` invalid_params、`-32002` unsupported

#### `chat.send`

向所有在线玩家广播格式化回复。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `text` | `string` | 是 | - | 要广播的文本（可含换行与 `§` 样式码）。 |

**返回**：{lines:int, players:int}

**说明**：

- 广播给所有在线玩家；服务端去 `§` 样式码、按换行拆行并跳过空行、按 `agentChat.replyChunkLength`（默认 400）切块，每块前加 `agentChat.replyPrefix`（默认 `[Agent]` + 空格）；`lines` 是实际广播块数。
- 没有在线玩家仍成功（`players:0`）；没有合法内容时成功返回 `lines:0`。

**相关概念**：`chat` 玩家聊天桥

**错误码**：`-32602` invalid_params、`-32002` unsupported

### AE 网络拓扑

#### `ae.list`

列出已加载区块中的 AE 网络摘要。

**参数**

无。

**返回**：{networks:[{handle, powered, nodeCount, itemTypes, fluidTypes, craftingCpus, busyCpus}]}

**说明**：

- 只发现已加载区块里接入 AE 网格的节点/部件。

**相关概念**：`ae-topology` AE 拓扑、`ae-resources` AE 资源与物品名解析

**错误码**：仅标准 JSON-RPC 错误。

#### `ae.network.get`

分页查看 AE 网络拓扑（节点、连线、能量与计数）。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄（`n-...`）。 |
| `scope` | `Scope` | 否 | - | 范围过滤；省略为整个网络。 |
| `filter` | `Filter` | 否 | - | 节点属性过滤。 |
| `cursor` | `string` | 否 | - | 不透明十进制偏移（上一页 `nextCursor`）。 |
| `limit` | `int` | 否 | `200` | 正整数，默认 200，最大 1000（超出截为 1000）。 |

**返回**：{network:{h:handle, p:powered, e:[stored,maxStored,avgUsage,avgInjection], c:[total,inScope,matched]}, dim?:int, types:[[type,name]], nodes:[[handle,pos,typeIndex,side,flags,status,links]], truncated:boolean, nextCursor?}

**说明**：

- 响应与节点/链接紧凑元组、维度提升坐标、排序和分页语义见“AE 拓扑”；令牌与字典约定见“紧凑结果”。

**相关概念**：`ae-topology` AE 拓扑、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.network.resolve`

按坐标解析 AE 网络与节点。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `pos` | `Pos` | 是 | - | 方块坐标。 |
| `side` | `string\|int` | 否 | - | 方向名 `down\|up\|north\|south\|east\|west` 或 ForgeDirection 序号 -1..6。 |

**返回**：{handle:networkHandle, dim?:int, types:[[type,name]], nodes:[[handle,pos,typeIndex,side]]}

**说明**：

- 该坐标无 AE 节点返回 `-32000`；`dim`/`pos`/`types`/`side` 紧凑规则同 `ae.network.get`（见“AE 拓扑”）。

**相关概念**：`ae-topology` AE 拓扑、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

### AE 存储

#### `ae.storage.list`

列出 AE 网络存储中的物品/流体资源。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `channel` | `string`（`item` \| `fluid` \| `all`） | 否 | `"all"` | 通道过滤，默认 `all`。 |
| `query` | `string` | 否 | - | 物品/流体查询串过滤。 |
| `sort` | `string`（`name` \| `count` \| `countDesc`） | 否 | `"name"` | 排序方式，默认 `name`。 |
| `cursor` | `string` | 否 | - | 十进制偏移（上一页 `nextCursor`）。 |
| `limit` | `int` | 否 | `100` | 正整数，默认 100，最大 1000（超出截为 1000）。 |
| `nbt` | `bool` | 否 | `false` | 是否返回物品完整类型化 `nbt`。 |

**返回**：{items:[itemResourceToken], fluids:[fluidResourceToken], matched:int, totalTypes:[item,fluid], nextCursor?, nbt?}

**说明**：

- 语义与紧凑令牌见“AE 存储”和“紧凑结果”：物品/流体令牌含 `*count`/`!nbtDigest`/`+`（可合成）/`|<name>`（显示名）；`items`/`fluids` 保持物品在前、流体在后的通道顺序；`nbt:true` 时 `nbt` 映射的键为含摘要的物品身份，没有 NBT 条目时省略。

**相关概念**：`ae-storage` AE 存储、`ae-resources` AE 资源与物品名解析、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.storage.get`

查询 AE 网络中某个资源的存储量与可合成标记。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `resource` | `ResourceKey` | 是 | - | 要查询的资源标识。 |

**返回**：{stored:long, craftable:boolean}

**说明**：

- 找不到条目的资源返回 `stored:0, craftable:false`（不是错误）。

**相关概念**：`ae-storage` AE 存储、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.storage.extract`

把 AE 存储中的物品/流体提取到世界容器或流体端口。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `resource` | `ResourceKey` | 是 | - | 要提取的资源标识。 |
| `count` | `int\|string` | 否 | `"max"` | 正整数或 `"max"`；省略表示尽量多。 |
| `to` | `Select` | 是 | - | 目标世界容器/端口选择器；规则同 `transfer`。 |
| `dryRun` | `bool` | 否 | `false` | 只模拟不写入。 |

**返回**：{moved:long, dryRun:boolean}

**说明**：

- 先模拟再应用，失败补偿/回滚；`Select` 规则与资源类型必须匹配；语义见“AE 存储”。

**相关概念**：`ae-storage` AE 存储、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32099` internal

#### `ae.storage.inject`

把世界容器/流体端口中的物品/流体注入 AE 存储。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `from` | `Select` | 是 | - | 来源世界容器/端口选择器；规则同 `transfer`。 |
| `resource` | `ResourceKey` | 否 | - | 资源标识；省略时按 `from` 推断通道（见“AE 存储”）。 |
| `count` | `int\|string` | 否 | `"max"` | 正整数或 `"max"`；省略表示尽量多。 |
| `dryRun` | `bool` | 否 | `false` | 只模拟不写入。 |

**返回**：{moved:long, dryRun:boolean}

**说明**：

- 先模拟再应用，失败补偿/回滚；给了 `resource` 时 `from` 的选中类型必须与资源类型匹配；语义见“AE 存储”。

**相关概念**：`ae-storage` AE 存储、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32099` internal

### AE 样板

#### `ae.providers.list`

列出 AE 网络中的样板供应器。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `box` | `DimBox` | 否 | - | 同维度坐标范围过滤。 |
| `cursor` | `string` | 否 | - | 十进制偏移（上一页 `nextCursor`）。 |
| `limit` | `int` | 否 | `100` | 正整数，默认 100，最大 1000（超出截为 1000）。 |

**返回**：{providers:[[node,pos,side,type,name,size,used]], dim?:int, nextCursor?}

**说明**：

- 按节点位置/类型/句柄确定性排序分页；`dim`/`pos` 紧凑规则同 AE 拓扑，`side` 无面时为 `""`；`size`/`used` 为样板槽总数/已用数。

**相关概念**：`ae-patterns` AE 样板、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.patterns.list`

列出样板供应器中的编码样板。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `provider` | `string` | 否 | - | 只列指定样板供应器（必须是该网络中的供应器）。 |
| `box` | `DimBox` | 否 | - | 同维度坐标范围过滤。 |
| `query` | `string` | 否 | - | 匹配输入/输出资源名称（含 `item@meta`）或显示名包含。 |
| `cursor` | `string` | 否 | - | 十进制偏移（上一页 `nextCursor`）。 |
| `limit` | `int` | 否 | `100` | 正整数，默认 100，最大 1000（超出截为 1000）。 |

**返回**：{patterns:[{provider, slot, type:"crafting"|"processing", inputs:[resourceToken], outputs:[resourceToken], substitutes, beSubstitute, valid}], nextCursor?}

**说明**：

- 非空但无法解码的槽位仍会列出，`valid:false`；语义见“AE 样板”。
- `inputs`/`outputs` 元素为紧凑 AE 资源令牌（含内联显示名与可选 `+` craftable 标记，规则见概念 `compact-results`）。

**相关概念**：`ae-patterns` AE 样板、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32002` unsupported

#### `ae.patterns.add`

用空白样板新增或替换工作台/处理样板。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `provider` | `string` | 是 | - | 样板供应器节点句柄（`p-...`）。 |
| `slot` | `int` | 否 | - | 目标槽位（>=0）；省略使用第一个空槽位。 |
| `replace` | `bool` | 否 | `false` | 槽位已占用时必须为 `true` 才能替换。 |
| `spec` | `PatternSpec` | 是 | - | 样板规格。 |

**返回**：{provider, slot, pattern:{type, inputs:[resourceToken], outputs:[resourceToken], substitutes, beSubstitute, valid}}

**说明**：

- 新增会从 AE 网络物品存储消耗 1 个空白样板；替换时旧样板回收到同一网络存储；失败回滚并归还空白样板；细节见“AE 样板”。
- `pattern.inputs`/`outputs` 为紧凑 AE 资源令牌数组（见概念 `compact-results`）。

**相关概念**：`ae-patterns` AE 样板、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32004` not_found、`-32005` ambiguous、`-32099` internal

#### `ae.patterns.remove`

移除编码样板并回收到 AE 存储或投递到世界容器。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `provider` | `string` | 是 | - | 样板供应器节点句柄（`p-...`）。 |
| `slot` | `int` | 是 | - | 目标槽位（>=0）。 |
| `to` | `Select` | 否 | - | 物品选择（不允许 `port`）；省略时回收到同一 AE 网络物品存储。 |

**返回**：{removed:{provider, slot, type, inputs:[resourceToken], outputs:[resourceToken], substitutes, beSubstitute, valid}}

**说明**：

- 空槽位 `-32004`；目标/AE 存储无法接收 `-32003` 且槽位不变；细节见“AE 样板”。
- `removed.inputs`/`outputs` 为紧凑 AE 资源令牌数组（见概念 `compact-results`）。

**相关概念**：`ae-patterns` AE 样板、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32004` not_found、`-32005` ambiguous、`-32099` internal

### AE 合成

#### `ae.craft.plan`

模拟 AE 合成计划（不提交任务）。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `resource` | `ResourceSpec` | 是 | - | 目标资源规格；只用身份，内置数量被忽略，数量以 `count` 为准。 |
| `count` | `long` | 是 | - | 目标数量（>0）。 |

**返回**：{resource:resourceToken, count:long, feasible:boolean, bytes:long, error?:string, plan?:[resourceToken]}

**说明**：

- 响应延迟到 AE 合成模拟计算完成；不可行时 `feasible:false` 并带 AE 错误（不是 RPC 错误）；语义见“AE 合成”。
- `resource`/`plan[]` 为紧凑 AE 资源令牌（见概念 `compact-results`）。

**相关概念**：`ae-crafting` AE 合成、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32099` internal

#### `ae.craft.order`

提交 AE 合成任务到合成 CPU。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `resource` | `ResourceSpec` | 是 | - | 目标资源规格；只用身份，数量以 `count` 为准。 |
| `count` | `long` | 是 | - | 目标数量（>0）。 |
| `cpu` | `string` | 否 | - | 指定合成 CPU 句柄（`k-...`）；省略由 AE 选择空闲 CPU。 |

**返回**：{jobId:string, cpu?:{id, name}, resource:resourceToken, count:long}

**说明**：

- 同样先模拟；不可行返回 `-32006`（消息为 AE 错误）；`cpu` 指定但不存在/不属于该网络返回 `-32000`；无可接受任务的 CPU（忙/容量/规则不允许）返回 `-32003`。
- 下单行为与任务记录语义见“AE 合成”；响应中的资源为紧凑 AE 资源令牌。

**相关概念**：`ae-crafting` AE 合成、`ae-resources` AE 资源与物品名解析

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32003` bad_state、`-32005` ambiguous、`-32006` craft_failed、`-32099` internal

#### `ae.craft.list`

列出 AE 网络的合成 CPU 与当前进程跟踪的任务。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |

**返回**：{cpus:[CpuView], jobs:[JobView]}

**说明**：

- `jobs` 只含本运行进程跟踪的该网络任务；形状见“AE 合成”（资源字段为紧凑令牌）。

**相关概念**：`ae-crafting` AE 合成

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.craft.status`

查询 AE 合成任务状态。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `jobId` | `string` | 是 | - | AE 合成任务 id。 |

**返回**：JobView

**相关概念**：`ae-crafting` AE 合成

**错误码**：`-32602` invalid_params、`-32004` not_found

#### `ae.craft.cancel`

取消 AE 合成任务。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `jobId` | `string` | 是 | - | AE 合成任务 id。 |

**返回**：{cancelled:boolean}

**说明**：

- 未知任务 `-32004`；已结束任务返回 `{cancelled:false}`。

**相关概念**：`ae-crafting` AE 合成

**错误码**：`-32602` invalid_params、`-32004` not_found

### AE 部件配置

#### `ae.part.list`

列出具有可配置能力的 AE 部件/机器节点。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `handle` | `string` | 是 | - | AE 网络句柄。 |
| `box` | `DimBox` | 否 | - | 同维度坐标范围过滤。 |
| `cursor` | `string` | 否 | - | 十进制偏移（上一页 `nextCursor`）。 |
| `limit` | `int` | 否 | `100` | 正整数，默认 100，最大 1000（超出截为 1000）。 |

**返回**：{types:[[type,name]], parts:[[node,pos,typeIndex,side,capabilities]], dim?:int, nextCursor?}

**说明**：

- 只返回至少有一项能力为 true 的节点，按节点顺序确定性分页；`capabilities` 为按固定顺序 `settings, priority, filter, oreFilter, levelEmitter, patternProvider` 排列的 true 能力名数组，`dim`/`pos` 紧凑规则同 AE 拓扑；`ae.part.get`/`ae.part.update` 快照字段见“AE 部件配置”。

**相关概念**：`ae-part-config` AE 部件配置、`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32000` unknown_handle

#### `ae.part.get`

读取 AE 部件/机器的配置快照。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `node` | `string` | 是 | - | AE 节点句柄（`p-...`）。 |

**返回**：部件配置快照（见“AE 部件配置”）

**相关概念**：`ae-part-config` AE 部件配置

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded

#### `ae.part.update`

修改 AE 部件/机器的设置、优先级、过滤槽、矿辞过滤或等级发射器配置。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `node` | `string` | 是 | - | AE 节点句柄（`p-...`）。 |
| `settings` | `object` | 否 | - | 设置键值补丁；键必须存在于当前 `settings`，值必须在 `settingOptions` 中。 |
| `priority` | `int` | 否 | - | AE 主机优先级。 |
| `filterSlots` | `array` | 否 | - | 完整替换当前过滤槽；长度必须等于当前槽数；元素为 ResourceSpec 或 `null`。 |
| `oreFilter` | `string` | 否 | - | 矿辞过滤字符串。 |
| `levelEmitter` | `object` | 否 | - | 等级发射器补丁：基础型 `{threshold}`；高级型 `{slots:[{index, threshold?, active?, inverted?}]}`。 |

**返回**：与 `ae.part.get` 相同的更新后快照

**说明**：

- 只允许 `node/settings/priority/filterSlots/oreFilter/levelEmitter`（未知顶层字段 `-32602`）；所有请求先完整校验再应用；语义见“AE 部件配置”。
- 响应与 `ae.part.get` 同形状；`filterSlots` 为非 null 紧凑资源令牌与 null 的数组，带 NBT 时附加顶层 `nbt` 映射。

**相关概念**：`ae-part-config` AE 部件配置

**错误码**：`-32602` invalid_params、`-32000` unknown_handle、`-32001` not_loaded、`-32002` unsupported、`-32005` ambiguous、`-32099` internal

### 调试 RPC

#### `debug.command`

在服务器主线程执行一条调试命令并返回捕获输出。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `command` | `string` | 是 | - | 仅 `/tea debug ...` 或 `/teadebug ...`，可带或不带前导 `/`。 |

**返回**：{command:string, result:int, lines:[string]}

**说明**：

- 需 `enableTestCommands=true`；返回的 `command` 已去掉前导 `/`；命令列表与语法见“调试命令”。

**相关概念**：`debug-commands` 调试命令、`boundaries` 边界（调用方视角）

**错误码**：`-32602` invalid_params、`-32002` unsupported、`-32003` bad_state

#### `debug.stop`

请求服务器正常关闭。

**参数**

无。

**返回**：{stopping:true}

**说明**：

- 需 `enableTestCommands=true`；服务器未运行返回 `-32003`。

**相关概念**：`debug-commands` 调试命令、`boundaries` 边界（调用方视角）

**错误码**：`-32002` unsupported、`-32003` bad_state

### 帮助

#### `help.list`

列出协议中的全部分组、方法、公共类型与概念主题。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `details` | `bool` | 否 | `false` | 是否返回类型与错误码的完整描述（true 时 types 为 [name,description] 元组、errors 为 [code,name,description] 元组；false 时 types 只含名称、errors 只含 [code,name]）。 |

**返回**：{protocolVersion:int, groups:[[id,title]], methods:[[name,group,brief]], types:details?[[name,description]]:[name], concepts:[[id,title]], errors:details?[[code,name,description]]:[[code,name]]}

**说明**：

- 方法、类型与概念按协议契约顺序返回；`methods` 为 `[name,group,brief]` 元组，永不返回 `summary`（完整摘要用 `help.get` 查询）；`groups`/`concepts` 为 `[id,title]` 元组。
- `details` 默认 false：`types` 只列名称字符串、`errors` 为 `[code,name]` 元组；`details:true` 时 `types` 为 `[name,description]`、`errors` 为 `[code,name,description]`。
- `brief` 是 `summary` 的第一个从句，用于能力清单；客户端可用它生成能力清单，无需先读取 docs/protocol.md。

**相关概念**：`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：仅标准 JSON-RPC 错误。

#### `help.get`

查询一个方法、公共类型或概念主题的完整说明。

**参数**

| 参数 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `name` | `string` | 是 | - | 方法名（如 `transfer`）、公共类型名（如 `Select`）或概念 id（如 `select-rules`）。 |
| `includeTypes` | `bool` | 否 | `false` | 是否在方法/类型结果中展开引用的公共类型定义（默认 false 时省略 `types`）。 |

**返回**：方法：`{kind:"method", name, group, groupTitle, summary, params, result, notes, errors, types?, concepts}`；类型：`{kind:"type", name, description, fields, types?}`；概念：`{kind:"concept", id, title, markdown}`。`types` 仅在 `includeTypes:true` 且存在引用类型时出现，是该项引用到的公共类型定义（不含自身，含传递引用）；`concepts` 是 `{id,title}` 索引。

**说明**：

- 方法名、类型名、概念 id 的命名空间互不重叠，可统一按 `name` 查询；找不到返回 `-32004`。
- 方法/类型结果默认省略 `types`；`includeTypes:true` 时展开参数/字段/结果/说明引用到的公共类型（含传递引用），仅在非空时加入 `types`。
- 方法条目的 `concepts` 只给索引，需要正文时再调用 `help.get` 查询概念 id。
- 每个 `errors` 元素带 `code`、`name`、`description`；方法只列自身声明的错误码。

**相关概念**：`compact-results` 紧凑结果与栈令牌（协议 v6 默认）

**错误码**：`-32602` invalid_params、`-32004` not_found
