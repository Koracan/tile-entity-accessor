# Block Entity Accessor (bea)

GTNH 1.7.10 服务端附属模组：在 `127.0.0.1:25580` 提供一个 WebSocket JSON-RPC 接口，让外部程序/AI 读取已加载容器和机器、搬运物品，并按收藏的工作台配方做递归合成。模组不内嵌 LLM。

## 能做什么

- **查看**：搜索/检查箱子、普通容器、GT 单方块机器、GT 多方块（控制器与仓室聚合成一个逻辑机器）和 AE2 网络（只读）。
- **搬运**：容器/机器槽位之间免费、瞬时、跨维度移动物品，单次调用全有或全无。
- **工作台递归合成**：只从用户收藏的配方池（`config/bea-pool.json`）里选配方，在虚拟工作台执行；不支持机器配方自动化。
- **观察**：推送/长轮询 `machine.state` 与 `job.state` 事件。
- **测试/调试命令**：可选的建焦炉、放箱子、加速机器等测试辅助命令。

## 不做什么

不做机器配方自动调度或 AE 式自动合成，不搬运流体，不向 AE 写入（下单/改样板），不做权限分级。详细边界见各文档。

## 快速开始

1. 构建并安装：`scripts/gradle build`，把 `build/libs/bea-0.1.0.jar` 放进服务端 `mods/`。
2. 首次启动生成 `config/bea.cfg`，用其中的 `token` 连接 `ws://127.0.0.1:25580/?token=<token>`。
3. 例如 `session.info`；完整接口见协议文档。

```bash
scripts/gradle build
node tools/dev.mjs call session.info '{}'   # 开发用 attach 客户端，需服务端已运行
```

## 文档（按读者分）

| 读者 | 文档 |
| --- | --- |
| 服务器管理员 / 使用者（安装、配置、日志、调试命令、运维边界） | [docs/server-setup.md](docs/server-setup.md) |
| Agent / 脚本 / 客户端开发者（连接、全部 RPC、返回结构、错误码、配方池流程） | [docs/protocol.md](docs/protocol.md) |
| 模组贡献者 / 维护者（构建测试、常驻调试服、attach 脚本、e2e） | [docs/development.md](docs/development.md) |
| 设计与实现规格（内部） | [docs/spec/v1.md](docs/spec/v1.md) |
