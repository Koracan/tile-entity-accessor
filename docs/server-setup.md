# 服务器安装与运维

面向服务器管理员/使用者：如何安装、配置、运行和排查 Tile Entity Accessor (tea)。协议与 API 细节见 [protocol.md](protocol.md)（AE 前通用部分）与 [protocol-ae.md](protocol-ae.md)（AE 后部分）。

## 环境要求

- GTNH 2.9.3 服务端（GT5-Unofficial 5.09.54.279、Applied Energistics 2 rv3-beta-1104-GTNH）。
- 只装在服务端即可；单人存档的集成服务器也可使用。
- 需要 Java 17+ 运行服务端。

## 构建与安装

```bash
scripts/gradle build        # 产出 build/libs/tea-0.1.0.jar（reobf 版本）
```

把 `build/libs/tea-0.1.0.jar` 放进服务端 `mods/`，重启服务器（纯服务端模组，客户端无需安装）。首次启动会生成 `config/tea.cfg`。默认值：

```cfg
agentChat {
    B:enabled=true
    S:replyPrefix=[Agent]
    I:queueMax=64
    I:queueTtlSeconds=300
    I:leaseTicks=600
    I:replyChunkLength=400
    I:maxMessageLength=512
}
debug {
    B:enableTestCommands=false
}
itemNames {
    S:itemPanelCsv=itempanel.csv
}
server {
    B:auditLog=true
    S:bindAddress=127.0.0.1
    I:port=25580
    S:token=<自动生成的随机 token>
}
```

- `port`：控制面 WebSocket 端口，默认 25580；不要与游戏端口混淆。
- `bindAddress`：默认只监听回环地址。远程访问请走隧道/SSH 转发，不要直接暴露公网。
- `token`：唯一鉴权凭据（`Authorization: Bearer <token>` 或 `?token=`）；为空时首次启动自动生成并写回配置。个人服务器没有权限分级。
- `auditLog`：每次 RPC 调用写入 `logs/tea-audit.log`（时间、连接、方法、参数摘要、结果）。
- `enableTestCommands`：仅测试服务器使用，启用 `/tea debug ...`、`/teadebug ...` 与 RPC `debug.command`/`debug.stop`，见下文。
- `agentChat.enabled`：是否启用玩家聊天桥（`/teabot` 与 `chat.*` RPC）；关闭时 `chat.*` 返回 `-32002`。
- `agentChat.replyPrefix`：`chat.send` 广播时每行/每块前的前缀，默认 `[Agent]`（与内容之间一个空格）。
- `agentChat.queueMax`：全局聊天队列最多保留的未确认消息数，默认 64；满时 `/teabot` 拒绝并给发送者错误反馈。
- `agentChat.queueTtlSeconds`：未确认消息从入队起多少秒后过期丢弃，默认 300（`0` 表示不过期）。
- `agentChat.leaseTicks`：`chat.next` 返回给某连接的消息租约 tick 数，默认 600；未 `ack` 到期后回到队列。
- `agentChat.replyChunkLength`：`chat.send` 每行切块的最大字符数，默认 400。
- `agentChat.maxMessageLength`：`/teabot` 单条消息最大字符数，默认 512；超长拒绝并给发送者错误反馈。
- `itemNames.itemPanelCsv`：NEI 物品面板 CSV 路径，相对服务端 `config/` 目录解析（也可写绝对路径），默认 `itempanel.csv`；留空禁用中文物品名索引。

安装后启动日志应出现：

```
Tile Entity Accessor control server listening on 127.0.0.1:25580
```

协议版本为 **3**（`session.info` 返回 `protocolVersion: 3`）。v3 新增玩家聊天桥（`/teabot` 与 `chat.next/ack/send`）；v2 的 AE 方法见 [protocol-ae.md](protocol-ae.md)，旧版只读 `ae.inspect` 已移除。

## 收藏配方池

递归合成只能使用收藏的**工作台**配方，文件是 `config/tea-pool.json`：

```json
{
  "version": 1,
  "recipes": ["vanilla:29154", "vanilla:56392"]
}
```

- 配方 id 通过 `recipe.find` 查看（类似 NEI 配方列表），用 `recipe.pool.add/remove/clear` 维护；文件会自动保存；也可手改文件后调用 `recipe.pool.reload`。
- 收藏顺序就是同一产出多条配方时的候选优先级。
- 无法解析的旧 id 会保留在文件里并在 `recipe.pool.list` 的 `unresolved` 中报告，不影响其余配方。
- 详细流程和接口见 [protocol.md](protocol.md)。

## 中文物品名（NEI 物品面板转储）

tea 用 NEI 物品面板转储的 `itempanel.csv` 建立中文物品名索引；该 CSV 是唯一词典来源，**不**合并语言文件或其它来源，也**不**进仓库。没有这个文件时仍可使用注册名和英文显示名，`items.resolve` 返回 `-32002`。

生成步骤（在安装了 GTNH 2.9.3 中文语言包的客户端上）：

1. 启动客户端，确认语言为简体中文且 NEI 物品面板已完整加载（能按 `F3+T` 重载语言后再次确认）。
2. 如果物品面板处于分组折叠状态，先点击面板下方的 **G** 按钮（提示 `Collapse/Expand All Collapsible Items`）展开所有可折叠分组；否则 CSV 只会导出每组的代表物品（例如 `minecraft:wool` 只有 meta 0，没有各颜色变体），中文名搜索会缺条目。
3. 在 NEI 物品面板打开选项菜单，进入“工具 → 数据存储 → 物品面板”（英文为 `Tools → Dump → Item Panel`）。
4. 将导出模式选为 **CSV**，点击导出；文件写入客户端实例的 `dumps/itempanel.csv`，例如：

   ```text
   .minecraft/versions/GT New Horizons 2.9.3/dumps/itempanel.csv
   ```

5. 把这个文件复制到服务端 `config/itempanel.csv`（或在 `tea.cfg` 的 `itemNames.itemPanelCsv` 指定路径），重启服务器。启动日志出现 `Loaded <N> item panel entries from ...` 表示加载成功。

CSV 需要包含表头 `Item Name,Item ID,Item meta,Has NBT,Display Name`，其中 `Display Name` 为中文显示名。整合包或语言包更新后应重新导出并替换该文件。NEI 隐藏的物品不会出现在 CSV 中；对这些物品 `items.resolve` 用精确注册名/`item@meta` 仍可按服务端物品注册表解析（无 `displayZh`），但无法按中文名搜索。

Agent 可调用 `items.resolve` 用中文、注册名查询候选；`search`/`transfer`/`ae.storage.list`/`recipe.find`/`craft.plan` 等查询串以及 AE `ResourceSpec` 的 `item`（见 [protocol-ae.md](protocol-ae.md)）也接受中文名（歧义时 `ResourceSpec` 返回 `-32005` 和候选，需要先解析或确认）。

## 调试/测试命令（需 `enableTestCommands=true`）

开启后，游戏内命令和 RPC `debug.command` / `debug.stop` 可用。**仅用于测试服务器**，不要在正式服开启；这些命令可以直接改世界、替换方块、修改机器进度和 AE 网络内容。

| 命令 | 作用 |
| --- | --- |
| `/tea debug cokeoven <x> <y> <z> <north\|south\|east\|west>` | 搭建 3x3x3 测试焦炉（控制器 + 焦炉仓室），可重复执行 |
| `/tea debug chest <x> <y> <z> <item[@meta]> <count>` | 在空气位置放箱子并填入物品（如 `minecraft:coal 64`、`minecraft:wool@14 16`）；位置必须是空气 |
| `/tea debug fill <x> <y> <z> <item[@meta]> <count>` | 向已有容器/机器物品栏填物品 |
| `/tea debug tank <x> <y> <z> <fluid> <amount>` | 放置 GT Super Tank（LV）并注入指定 Forge 流体（如 `water 1000`，受储罐容量限制）；会替换该位置已有方块 |
| `/tea debug dump <x> <y> <z>` | 打印该方块实体在模组中的视图、句柄、槽位与流体端口 |
| `/tea debug clear <x> <y> <z>` | 清空该位置方块/方块实体 |
| `/tea debug finish <x> <y> <z>` | 把运行中的 GT 多方块推进到最后 1 tick（测试用加速） |
| `/tea debug chat <playerName> <text...>` | 以指定玩家名走与真实玩家 `/teabot` 相同的入队路径（无位置字段），供测试/自动化验证聊天桥 |
| `/teadebug setup <x> <y> <z>` | 搭建最小 AE2 测试网络（见下方布局；`y` 必须在 1..252） |
| `/teadebug addpart <x> <y> <z> <up\|down\|north\|south\|east\|west> <part>` | 在已有线缆总线（IPartHost）的指定面添加/替换 AE2/AE2FC 部件；`part` 可选 `storage_bus`、`fluid_storage_bus`、`import_bus`、`export_bus`、`interface`、`level_emitter`、`advanced_level_emitter` |
| `/teadebug addfluidcell <x> <y> <z> [tier]` | 向 ME 驱动器空槽插入 AE2FC 流体存储元件；`tier` 可选 `1k`、`4k`、`16k`、`64k`、`256k`、`1024k`、`4096k`、`16384k`，省略默认 `4k` |

说明：

- 物品参数语法为 `注册名` 或 `注册名@meta`（如 `minecraft:coal`、`minecraft:wool@14`）。
- `/teadebug setup` 以 `(x,y,z)` 为锚点放置：ME 控制器 `(x,y,z)`、创造能源元件 `(x+1,y,z)`、ME 驱动器 `(x-1,y,z)`（含 1k 存储元件）、1k 合成存储（单方块合成 CPU）`(x+1,y+1,z)`、ME 接口 `(x-1,y+1,z)`、分子装配室 `(x-1,y+2,z)`、线缆总线 `(x,y+1,z)`（上表面有存储总线）、箱子 `(x,y+2,z)`（含 16 个煤炭与 64 个空白样板）、流体预留位 `(x,y+1,z+1)` 留空。AE 方块在下一 tick 初始化后网格/CPU/接口才稳定。
- `/teadebug addpart` 目标位置必须已是线缆总线/IPartHost；同一面已有部件会被干净替换，相同部件重复执行幂等。`fluid_storage_bus` 与 `/teadebug addfluidcell` 依赖 AE2FC（可选运行时依赖）；未安装时返回错误。
- `/teadebug addfluidcell` 目标必须是 ME 驱动器且有空的内部槽位。
- `/tea debug` 在游戏内仅检查 `enableTestCommands`；`/teadebug` 在游戏内还要求权限等级 2（OP）。两者通过 RPC `debug.command` 调用时由测试发送者执行（同样要求 `enableTestCommands=true`）。
- 这些命令会自动强制加载涉及的区块（Forge chunk ticket），因此即使没有玩家在线也能用于测试。

## 玩家聊天桥（/teabot）

- 玩家在游戏内输入 `/teabot <message...>`（仅玩家可用，控制台执行报错）；消息进入全局单队列，仅向发送者显示私有反馈（`[tea] Sent to agent`），不会广播请求本身。
- 队列满（`queueMax`）或文本超长（`maxMessageLength`）时只给发送者明确错误反馈，不广播、不入队。
- 外部 agent 通过 WebSocket RPC `chat.next`（长轮询 + 租约）、`chat.ack`（确认）与 `chat.send`（广播回复到所有在线玩家公共聊天）消费与回复；`chat.send` 自动去 `§` 样式码、去空行、按 `replyChunkLength` 切块并加 `replyPrefix`。
- 消息仅内存保存（不落盘），未确认消息在 `queueTtlSeconds` 后过期；连接关闭会释放该连接未确认的租约。
- 配套的 agent skill / CLI（`skill/tea/`）与部署说明见仓库根 `README.md`；接口细节见 [protocol.md](protocol.md) 与 [protocol-ae.md](protocol-ae.md)。

## 日志与排查

- 模组日志前缀 `[tea]`：位于服务端常规日志（`logs/latest.log` / `logs/fml-server-latest.log`）。
- 审计日志：`logs/tea-audit.log`。
- 监听端口未开：检查 `server.port`、`server.bindAddress` 和是否被其他进程占用；鉴权失败返回 HTTP 401。
- 连接成功但调用超时：确认服务端在正常 tick（所有处理器都在服务器主线程执行）；`ae.craft.plan/order` 需要等待 AE 合成模拟计算完成。
- 调试命令报 `Debug commands are disabled` 或返回 `-32002`：确认测试服 `enableTestCommands=true` 并重启加载配置。

## v3 边界

- 只覆盖**已加载区块**（不自动加载区块；调试命令会强制加载测试区域）。
- 聊天桥为全局单队列、仅内存；只接受显式 `/teabot`，不捕获普通聊天，不支持 @ 前缀、私聊、权限分级、限流冷却、多队列或持久化；回复仅公共聊天。
- 世界容器支持物品和流体（GT 仓室、储罐、多方块逻辑输入/输出流体端口等）；AE 提供拓扑、物品/流体存储、样板、合成和部件配置控制。
- AE 操作遵守 AE 规则（容量、优先级、存储总线、CPU 规则、空白样板消耗），不直接改 NBT/存储元件内容，不做创造模式刷取；AE 合成产物回到同一网络。
- 不做权限分级，没有代表玩家；AE 操作使用系统动作源。
- 工作台递归合成仅限收藏池且任务串行；AE 合成任务记录仅内存保存，不跨重启持久化。
- 不支持升级卡编辑、存储元件分区/工作台 UI、P2P 配置、空间 IO、样板隧道创建、无线终端、网络可视化覆盖层。
