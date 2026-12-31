# 开发与调试

面向模组贡献者/维护者：构建、单元测试、常驻开发服务器、attach 脚本与端到端验收。安装和配置见 [server-setup.md](server-setup.md)，协议见 [protocol.md](protocol.md)。

## 构建与单元测试

只通过 `scripts/gradle` 调用 Gradle（会设置 mise 的 Java 25、git PATH 并关闭配置缓存）：

```bash
scripts/gradle spotlessApply   # 提交/构建前必须先格式化的代码（Java 代码；文档改动可只跑 build/check）
scripts/gradle test            # 单元测试，无需启动 MC
scripts/gradle build           # spotlessCheck + test + reobfJar -> build/libs/tea-0.1.0.jar
```

纯逻辑单元测试位于 `src/test/java`；逻辑改动应优先用单测验证。提交前运行 `scripts/gradle spotlessApply && scripts/gradle build`。

## 协议契约

`src/main/resources/com/koracan/tea/protocol.json` 是协议的唯一机器可读来源（当前 protocolVersion 4）。修改协议后运行 `node scripts/protocol.mjs` 重新生成 `docs/protocol.md`（不要手改生成文档）；`node scripts/protocol.mjs --check` 校验生成文档与契约一致。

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

调试/测试命令通过 `debug.command` RPC 执行（命令语法见 [protocol.md](protocol.md) 的“调试命令”），因此常驻后台进程不需要 stdin 控制台。修改 `config/tea-pool.json` 后调用 `recipe.pool.reload` 即生效，不需要重启；世界状态用 `/tea debug clear/chest/cokeoven/tank` 和 `/teadebug setup` 等命令重建。同一测试世界可以连续多次跑验收脚本而不重启。

### 3. 跳过慢速等待

验收里的焦炉烧炼原本需要真实 1800 tick（约 90 秒）。使用 `/tea debug finish <x> <y> <z>` 把正在运行的 GT 多方块进度推进到最后一 tick，下一游戏 tick 即产出；需要验证真实烧炼时间/过程时，设置环境变量 `TEA_E2E_REALTIME=1` 再跑验收。

### 4. 端到端验收

```bash
node tools/e2e.mjs            # 自动全新启动测试服、跑完整验收并关闭
node tools/e2e.mjs --attach   # 连接已运行的常驻测试服跑同一验收（不重启、不删世界、不关闭服务器）
```

验收覆盖核心 RPC 读写路径（聊天桥、物品/流体搬运、配方池与合成、AE 拓扑/存储/样板/合成/部件配置、事件）并校验 `protocolVersion: 4`。`--attach` 会在测试坐标清理箱子并清空配方池后重建场景；测试过程中服务器保持运行，可以在同一进程上反复执行。默认不要为了改一行脚本或断言重复启动全新服务器。

## 环境与目录提示

- 仓库根：`D:/Koracan/source/java/tile-entity-accessor`；测试服解压目录：`.tmp/server`（gitignored）。
- `.tmp/` 下是本地测试产物（测试存档、日志、临时场景脚本等），不要提交。
- 协议变更只修改 `protocol.json` 并运行生成器更新 `docs/protocol.md`；配置/管理员文档改动见 [server-setup.md](server-setup.md)。
- 提交前运行 `scripts/gradle spotlessApply && scripts/gradle build`。
