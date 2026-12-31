# Tile Entity Accessor (tea)

GTNH 1.7.10 服务端附属模组：在 `127.0.0.1:25580` 提供一个 WebSocket JSON-RPC 接口（协议版本 **3**），让外部程序/AI 读取和操作已加载的容器、机器、流体与 AE2 网络，并接入玩家聊天桥。模组不内嵌 LLM。

## 能做什么

- **查看**：搜索/检查箱子、普通容器、GT 单方块机器、GT 多方块（控制器与仓室聚合成一个逻辑机器）、纯流体容器，以及它们的流体端口（`inspect.fluidPorts`）。
- **机器配置**：读取/设置 GT 机器、输入总线/仓室等部件上的虚拟编程电路槽（`machine.circuit.get/set`，编号 1–24，0 清除；`inspect` 也会列出可配置的 `circuits`），与游戏内虚拟电路槽同样生效。
- **搬运物品和流体**：容器/机器槽位/流体端口之间免费、瞬时、跨维度移动物品或流体，单次调用全有或全无；支持 `dryRun` 与容量上限。
- **AE2 全功能控制**（通过 AE2 自己的 API，遵守 AE 规则）：
  - 网络拓扑：`ae.list`、分页/按范围查看网络节点与连线（`ae.network.get`）、按坐标解析网络与节点（`ae.network.resolve`）；
  - 存储：查看物品/流体存储与可合成标记（`ae.storage.list/get`），在 AE 存储和世界容器/储罐之间提取/注入物品和流体（`ae.storage.extract/inject`）；
  - 样板：列出样板供应器与编码样板（`ae.providers.list`、`ae.patterns.list`），用空白样板添加/替换/移除工作台或处理样板（`ae.patterns.add/remove`）；
  - 合成：用 AE 合成 CPU 规划、下单、查看、取消合成任务（`ae.craft.plan/order/list/status/cancel`），产物回到同一 AE 网络；
  - 部件配置：列出/读取/修改 AE 部件或机器的设置、优先级、过滤槽、矿辞过滤和等级发射器阈值（`ae.part.list/get/update`）。
- **配方浏览与工作台递归合成**：`recipe.find`/`recipe.get` 可按产物（类似 NEI R）或按用途（类似 NEI U）查询工作台与 GT 机器配方；GT 机器配方显示电压等级需求（`voltageTier`）及 `euPerTick`/`amperage`；配方可收藏到 `config/tea-pool.json`，但递归合成仍只使用收藏的工作台配方，在虚拟工作台执行；带 GT 工具的配方可用一次性工具制作，并可通过 `tool.redeem` 显式把普通 GT 工具按剩余耐久整把兑换为一次性工具；不支持机器配方自动化。
- **观察**：推送/长轮询 `machine.state`、`job.state` 与 `ae.craft.state` 事件。
- **玩家聊天桥**：玩家用 `/teabot <消息>` 显式入队（不捕获普通聊天），外部 agent 通过 `chat.next`（长轮询 + 租约）/`chat.ack`/`chat.send` 消费并广播格式化回复到公共聊天；队列与消息仅内存保存。
- **中文物品名**：加载 NEI 物品面板导出的 `itempanel.csv`（`config/itempanel.csv`，不进仓库）后，`items.resolve` 与各类物品查询/规格支持中文名，物品 JSON 可带 `displayZh`；取法见 [docs/server-setup.md](docs/server-setup.md)。
 - **物品 ID 别名**：协议输入输出中把 `gregtech:gt.metaitem.01` 统一缩写为 `:gmi`（输出只出现别名，输入兼容 `:gmi` 与 `:gmi@<meta>`），内部仍使用完整注册名。
- **矿物辞典**：`items.resolve` 返回每个候选所属矿辞（`ores`），并可按矿辞名查到成员物品；各类物品查询/搜索与 `recipe.find` 支持按矿辞名匹配；配方中接受矿辞的输入按 `{ore}` 显示，缺料时报告为矿辞。容器物品与配方产物仍只给精确 `item`/`meta`，需要完整信息时再调用 `items.resolve`。
- **测试/调试命令**：可选的建焦炉、放箱子、放储罐/流体、加速机器，以及搭建 AE2 测试网络、添加部件/流体元件等测试辅助命令。

## 不做什么

- 不做机器配方自动调度；工作台递归合成仅限收藏池，AE 合成仅通过 AE 合成 CPU 按 AE 规则执行。
- 不做权限分级；AE 操作使用非玩家、非机器的系统动作源，没有“代表玩家”配置。
- 不直接改 NBT、不做“创造模式刷物品”或直接操作 AE 存储元件/单元内容；AE 规则（元件容量、优先级、存储总线、合成 CPU 规则、空白样板消耗等）仍然生效。
- 不支持编辑升级卡、存储元件分区/工作台 UI、P2P 配置、空间 IO、样板隧道创建、无线终端、网络可视化覆盖层；AE 合成任务记录不跨重启持久化。
- 只对已加载区块生效，不自动加载区块（调试命令除外）。
- 聊天桥只接受显式 `/teabot`，不捕获普通聊天；不支持 @ 前缀、私聊回复、权限分级、限流冷却、多队列或持久化；需要外部 agent 主动消费与回复。

详细边界见各文档。

## 快速开始

1. 构建并安装：`scripts/gradle build`，把 `build/libs/tea-0.1.0.jar` 放进服务端 `mods/`。
2. 首次启动生成 `config/tea.cfg`，用其中的 `token` 连接 `ws://127.0.0.1:25580/?token=<token>`。
3. 例如 `session.info`（Protocol v3 返回 `protocolVersion: 3`）；完整接口见协议文档。

```bash
scripts/gradle build
node tools/dev.mjs call session.info '{}'   # 开发用 attach 客户端，需服务端已运行
```

## 文档（按读者分）

| 读者 | 文档 |
| --- | --- |
| 服务器管理员 / 使用者（安装、配置、日志、调试命令、运维边界） | [docs/server-setup.md](docs/server-setup.md) |
| Agent / 脚本 / 客户端开发者（连接、通用 RPC、返回结构、错误码、配方池流程、聊天桥、流体） | [docs/protocol.md](docs/protocol.md) |
| Agent / 脚本 / 客户端开发者（AE 资源 JSON、拓扑/存储/样板/合成/部件配置、AE 事件与调试） | [docs/protocol-ae.md](docs/protocol-ae.md) |
| Agent skill / CLI（`tea info`、`tea call`、`tea wait` 与聊天桥调用说明） | [skill/tea/SKILL.md](skill/tea/SKILL.md) |
| 模组贡献者 / 维护者（构建测试、常驻调试服、attach 脚本、e2e） | [docs/development.md](docs/development.md) |
| 设计与实现规格（内部） | [docs/spec/v3.md](docs/spec/v3.md)（v3 聊天桥）、[docs/spec/v2.md](docs/spec/v2.md)（v2 历史）、[docs/spec/v1.md](docs/spec/v1.md)（v1 历史） |
