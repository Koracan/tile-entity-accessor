# 开发与调试

面向模组贡献者/维护者：构建、单元测试、常驻开发服务器、attach 脚本与验收流程。安装和协议见 [server-setup.md](server-setup.md) / [protocol.md](protocol.md) / [protocol-ae.md](protocol-ae.md)。

## 构建与单元测试

只通过 `scripts/gradle` 调用 Gradle（会设置 mise 的 Java 25、git PATH 并关闭配置缓存）：

```bash
scripts/gradle spotlessApply   # 提交/构建前必须先格式化的代码（Java 代码；文档改动可只跑 build/check）
scripts/gradle test            # 单元测试，无需启动 MC
scripts/gradle build           # spotlessCheck + test + reobfJar -> build/libs/tea-0.1.0.jar
```

纯逻辑单元测试位于 `src/test/java`，覆盖：RPC/传输与槽位搬运、容器/机器/流体端口与 `transfer` 流体逻辑、机器虚拟编程电路读取/设置/错误映射、事件、合成规划与 job 引擎、配方池、AE 节点/网络句柄、拓扑范围/过滤/分页、物品/流体资源视图与 key/spec 解析、AE 存储 list/get/extract/inject 事务与回滚、样板规格/列表/添加移除事务、AE 合成状态机与事件、AE 部件配置读取/校验/更新、聊天桥队列/租约/ack/TTL/队列满/发送格式化、调试命令解析等。这些测试跑得快，逻辑改动应优先用单测验证。

## 高效调试链路（不反复重启服务器）

Forge 1.7.10 不支持安全热替换 mod 类：Java 代码改动仍需要一次重建 + 重启常驻测试服。除此之外的所有迭代（脚本、断言、配方池、世界状态、事件和 RPC 调用）都在常驻服务器上完成，不需要重启。

前置条件：GTNH 2.9.3 测试服务端已解压在 `.tmp/server`（已配置端口 25665、离线模式、测试存档 `TestWorld`、`enableTestCommands=true`）。测试服**不能**使用正式服的 25565 端口；控制端口固定为 25581（与正式服默认的 25580 分开）；检测到控制端口或游戏端口被占用时启动会立即报错退出，不会挂起等待。

### 1. 启动/管理常驻测试服

```bash
node tools/dev-server.mjs start --fresh   # 复制最新 jar、生成测试配置、清空 TestWorld 和配方池后后台启动
node tools/dev-server.mjs start           # 复用已有 TestWorld 与 config/tea-pool.json
node tools/dev-server.mjs status          # pid、端口、session.info
node tools/dev-server.mjs logs 80         # 查看 .tmp/dev-server.log 末尾
node tools/dev-server.mjs restart [--fresh]
node tools/dev-server.mjs stop            # 通过 debug.stop 优雅关闭，必要时兜底 kill
```

日志在 `.tmp/dev-server.log`，pid 在 `.tmp/dev-server.pid`。若测试服已在运行，`start`/attach 都不会重启它。

### 2. attach 客户端与热改脚本

```bash
node tools/dev.mjs info                              # session.info
node tools/dev.mjs call recipe.find '{"item":"minecraft:stick"}'
node tools/dev.mjs debug "tea debug chest 26 40 20 minecraft:coal 64"
node tools/dev.mjs debug "teadebug setup 40 40 40"
node tools/dev.mjs debug "tea debug chat Steve hello"   # 入队一条测试玩家消息
node tools/dev.mjs run .tmp/dev/my-scenario.mjs      # 运行自定义异步脚本（直接改再重跑，无需重启）
```

`node tools/dev.mjs run <script.mjs> [args...]` 中脚本默认导出一个异步函数，参数 `ctx` 提供：

- `rpc` / `call(method, params, timeoutMs?)`：JSON-RPC 客户端
- `debug(command)`：调用 `debug.command`，返回 `{command, result, lines}`
- `log`、`sleep`、`waitForAsync(pred, timeoutMs, intervalMs, label)`、`args`、`wsUrl`、`token`

连接参数可用环境变量覆盖：`TEA_WS_URL`、`TEA_WS_PORT`、`TEA_TOKEN`（默认 token 为测试配置里的 `e2e-token-1234567890`）。

调试/测试命令通过 `debug.command` RPC 执行（见 [server-setup.md](server-setup.md)），因此常驻后台进程不需要 stdin 控制台。修改 `config/tea-pool.json` 后调用 `recipe.pool.reload` 即生效，不需要重启；世界状态用 `/tea debug clear/chest/cokeoven/tank` 和 `/teadebug setup` 等命令重建。

同一测试世界可以连续多次跑验收脚本而不重启：`/tea debug cokeoven`/`chest`/`tank` 可重复执行（`chest` 要求目标为空气），`clear` 可清理指定位置，`/teadebug setup` 会清理并重建自己的测试区域。

### 3. 跳过慢速等待

验收里的焦炉烧炼原本需要真实 1800 tick（约 90 秒）。测试辅助命令：

```
/tea debug finish <x> <y> <z>
```

会把正在运行的 GT 多方块进度推进到最后一 tick，下一游戏 tick 即产出，因此默认验收几秒内完成。需要验证真实烧炼时间/过程时，设置环境变量 `TEA_E2E_REALTIME=1` 再跑验收。

### 4. 端到端验收

```bash
node tools/e2e.mjs            # 自动全新启动测试服、跑完整验收并关闭
node tools/e2e.mjs --attach   # 连接已运行的常驻测试服跑同一验收（不重启、不删世界、不关闭服务器）
```

验收内容（协议 v3 场景）：会话与 `protocolVersion: 3`；聊天桥 `/tea debug chat` 入队、`chat.next` 字段/租约/长轮询超时与消息唤醒、`chat.ack` 确认、`chat.send` 去样式码/切块/空行与无在线玩家 `players:0`、非法参数 `-32602`；焦炉/箱子/测试储罐搭建与查找；物品与流体搬运（`transfer` 物品/流体模式、`dryRun`、容量限制）；`events.poll`；焦炉加速完成与产物取出；`recipe.find` → `recipe.pool.add` → `craft.plan/order` 递归合成与投递，以及矿辞 `items.resolve`/`recipe.find` 与配方按矿辞显示；清空池后拒绝规划；AE 测试网络（`/teadebug setup`、`/teadebug addpart` 含 `fluid_storage_bus`）与拓扑摘要/范围分页/边界连线/`ae.network.resolve`；AE 存储物品/流体 list/get/extract/inject（含 dryRun、容量限制与储罐间流体移动）；样板供应器/样板列表、添加工作台样板（消耗空白样板）、移除并回收编码样板；AE 合成 plan（可行/不可行）、order/status/list/cancel 与 `ae.craft.state` 事件、产物出现在网络存储；部件配置 list/get/update（接口设置/优先级/过滤槽、存储总线优先级/过滤/矿辞过滤、等级发射器阈值）。

`--attach` 会在测试坐标清理箱子并清空配方池后重建场景；测试过程中服务器保持运行，可以在同一进程上反复执行。默认不要为了改一行脚本或断言重复启动全新服务器。

## 环境与目录提示

- 仓库根：`D:/Koracan/source/java/tile-entity-accessor`；测试服解压目录：`.tmp/server`（gitignored）。
- `.tmp/` 下是本地测试产物（测试存档、日志、临时场景脚本等），不要提交。
- 协议和配置变更时同步维护：`docs/protocol.md`、`docs/protocol-ae.md`、`docs/server-setup.md`、`README.md` 以及当前规格 `docs/spec/v3.md`（v2/v1 历史规格见 `docs/spec/v2.md`、`docs/spec/v1.md`）。
- 提交前运行 `scripts/gradle spotlessApply && scripts/gradle build`。
