# 服务器安装与运维

面向服务器管理员/使用者：如何安装、配置、运行和排查 Tile Entity Accessor (tea)。完整协议、参数与错误码见 [protocol.md](protocol.md)。

## 环境要求

- GTNH 2.9.3 服务端（GT5-Unofficial 5.09.54.279、Applied Energistics 2 rv3-beta-1104-GTNH）。
- 只装在服务端即可；单人存档的集成服务器也可使用。
- 需要 Java 17+ 运行服务端。

## 构建与安装

```bash
scripts/gradle build        # 产出 build/libs/tea-<version>.jar（reobf 版本）
```

把 `build/libs/tea-<version>.jar` 放进服务端 `mods/`，重启服务器（纯服务端模组，客户端无需安装）。首次启动会生成 `config/tea.cfg`。默认值：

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
- `enableTestCommands`：仅测试服务器使用，启用 `/tea debug ...`、`/teadebug ...` 与 RPC `debug.command`/`debug.stop`。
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

协议版本为 **6**（`session.info` 返回 `protocolVersion: 6`）。

## 收藏配方池

递归合成只能使用收藏的**工作台**配方，文件是 `config/tea-pool.json`：

```json
{
  "version": 1,
  "recipes": ["vanilla:29154", "vanilla:56392"]
}
```

- 配方 id 通过 `recipe.find` 查看，用 `recipe.pool.add/remove/clear` 维护；文件会自动保存；也可手改文件后调用 `recipe.pool.reload`。
- 收藏顺序就是同一产出多条配方时的候选优先级。
- 无法解析的旧 id 会保留在文件里并在 `recipe.pool.list` 的 `unresolved` 中报告，不影响其余配方。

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

CSV 需要包含表头 `Item Name,Item ID,Item meta,Has NBT,Display Name`，其中 `Display Name` 为中文显示名。整合包或语言包更新后应重新导出并替换该文件。NEI 隐藏的物品不会出现在 CSV 中；对这些物品 `items.resolve` 用精确注册名/`item@meta` 仍可按服务端物品注册表解析（无 `displayZh`），但无法按中文名搜索。中文名与矿辞查询的完整规则见 [protocol.md](protocol.md)。

## 调试/测试命令（需 `enableTestCommands=true`）

开启后，游戏内命令和 RPC `debug.command` / `debug.stop` 可用。**仅用于测试服务器**，不要在正式服开启；这些命令可以直接改世界、替换方块、修改机器进度和 AE 网络内容。命令清单、语法、`part`/`tier` 取值与 `/teadebug setup` 布局见 [protocol.md](protocol.md) 的“调试命令”一节。命令会自动强制加载涉及的区块（Forge chunk ticket），因此即使没有玩家在线也能用于测试。

## 玩家聊天桥（/teabot）

- 玩家在游戏内输入 `/teabot <message...>`（仅玩家可用，控制台执行报错）；消息进入全局单队列，仅向发送者显示私有反馈（`[tea] Sent to agent`），不会广播请求本身。
- 队列满（`queueMax`）或文本超长（`maxMessageLength`）时只给发送者明确错误反馈，不广播、不入队；消息仅内存保存（不落盘），未确认消息在 `queueTtlSeconds` 后过期，连接关闭会释放该连接未确认的租约。
- 外部 agent 通过 RPC `chat.next`、`chat.ack`、`chat.send` 消费与回复；接口与格式化规则见 [protocol.md](protocol.md)。

## 日志与排查

- 模组日志前缀 `[tea]`：位于服务端常规日志（`logs/latest.log` / `logs/fml-server-latest.log`）。
- 审计日志：`logs/tea-audit.log`。
- 监听端口未开：检查 `server.port`、`server.bindAddress` 和是否被其他进程占用；鉴权失败返回 HTTP 401。
- 连接成功但调用超时：确认服务端在正常 tick（所有处理器都在服务器主线程执行）；`ae.craft.plan/order` 需要等待 AE 合成模拟计算完成。
- 调试命令报 `Debug commands are disabled` 或返回 `-32002`：确认测试服 `enableTestCommands=true` 并重启加载配置。
