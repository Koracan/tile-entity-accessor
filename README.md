# Tile Entity Accessor (tea)

GTNH 1.7.10 服务端附属模组：在 `127.0.0.1:25580` 提供 WebSocket JSON-RPC 接口（协议版本 **6**），让外部程序/AI 读取和操作已加载的容器、机器、流体与 AE2 网络，并接入玩家聊天桥。模组不内嵌 LLM。

## 能力概览

- 查看/搜索容器、机器、多方块与流体端口，读取和设置 GT 虚拟编程电路。
- 在容器、机器槽位与流体端口之间原子搬运物品/流体，支持 `dryRun`。
- 浏览并收藏工作台/GT 机器配方；递归合成只使用收藏池中的工作台配方，支持任务跟踪与工具兑换；机器配方只查询/收藏，不自动调度。
- AE2：网络拓扑、存储查询与提取/注入、样板供应器/样板、合成规划/下单/状态/取消、部件配置。
- 推送/长轮询 `machine.state`、`job.state`、`ae.craft.state` 事件。
- 玩家聊天桥：`/teabot` 入队，agent 通过 `chat.next/ack/send` 消费并回复（仅内存、显式入队）。
- 中文物品名（NEI `itempanel.csv`）与矿辞查询；可选调试/测试命令。
- 物品 ID 别名：协议边界把 `gregtech:gt.metaitem.01` 统一缩写为 `:gmi`，内部仍使用完整注册名。
- 协议自描述：`help.list` 列出分组/方法/类型/概念/错误码，`help.get` 返回单项完整说明。

## 边界

不做机器配方自动调度、权限分级、直接改 NBT/存储元件内容或创造模式刷取；只对已加载区块生效；聊天桥为全局单队列且仅内存保存。完整接口、参数、错误码与调用方边界见 [docs/protocol.md](docs/protocol.md)。

## 快速开始

1. 构建并安装：`scripts/gradle build`，把 `build/libs/tea-<version>.jar` 放进服务端 `mods/`。
2. 首次启动生成 `config/tea.cfg`，用其中的 `token` 连接 `ws://127.0.0.1:25580/?token=<token>`；管理员配置见 [docs/server-setup.md](docs/server-setup.md)。
3. `session.info` 返回 `protocolVersion: 6`。

```bash
scripts/gradle build
node tools/dev.mjs call session.info '{}'   # 开发用 attach 客户端，需服务端已运行
```

## 文档

| 读者 | 文档 |
| --- | --- |
| 服务器管理员（安装、配置、日志、排查） | [docs/server-setup.md](docs/server-setup.md) |
| Agent / 脚本 / 客户端开发者（完整协议参考） | [docs/protocol.md](docs/protocol.md) |
| Agent skill / CLI（`info`、`call`、`wait` 与常用流程） | [skill/tea/SKILL.md](skill/tea/SKILL.md) |
| 模组贡献者（构建、测试、常驻调试服、e2e） | [docs/development.md](docs/development.md) |
