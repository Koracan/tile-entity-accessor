# 服务器安装与运维

面向服务器管理员/使用者：如何安装、配置、运行和排查 Block Entity Accessor (bea)。协议与 API 细节见 [protocol.md](protocol.md)。

## 环境要求

- GTNH 2.9.3 服务端（GT5-Unofficial 5.09.54.279、Applied Energistics 2 rv3-beta-1104-GTNH）。
- 只装在服务端即可；单人存档的集成服务器也可使用。
- 需要 Java 17+ 运行服务端。

## 构建与安装

```bash
scripts/gradle build        # 产出 build/libs/bea-0.1.0.jar（reobf 版本）
```

把 `build/libs/bea-0.1.0.jar` 放进服务端 `mods/`，重启服务器。首次启动会生成 `config/bea.cfg`。默认值：

```cfg
debug {
    B:enableTestCommands=false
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
- `auditLog`：每次 RPC 调用写入 `logs/bea-audit.log`（时间、连接、方法、参数摘要、结果）。
- `enableTestCommands`：仅测试服务器使用，见下文。

安装后启动日志应出现：

```
Block Entity Accessor control server listening on 127.0.0.1:25580
```

## 收藏配方池

递归合成只能使用收藏的**工作台**配方，文件是 `config/bea-pool.json`：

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

## 调试/测试命令（需 `enableTestCommands=true`）

开启后，游戏内命令和 RPC `debug.command` / `debug.stop` 可用。**仅用于测试服务器**，不要在正式服开启；这些命令可以直接改世界和修改机器进度。

| 命令 | 作用 |
| --- | --- |
| `/bea debug cokeoven <x> <y> <z> <facing>` | 搭建 3x3x3 测试焦炉（控制器 + 焦炉仓室），`facing` 为 north/south/east/west，可重复执行 |
| `/bea debug chest <x> <y> <z> <item> <count>` | 在空气位置放箱子并填入物品（如 `minecraft:coal 64`） |
| `/bea debug fill <x> <y> <z> <item> <count>` | 向已有容器填物品 |
| `/bea debug dump <x> <y> <z>` | 打印该方块实体在模组中的视图、句柄和槽位 |
| `/bea debug clear <x> <y> <z>` | 清空该位置方块/方块实体 |
| `/bea debug finish <x> <y> <z>` | 把运行中的 GT 多方块推进到最后 1 tick（测试用加速） |
| `/beadebug setup <x> <y> <z>` | 搭建最小 AE2 测试网络（控制器 + 能源 + ME 驱动 + 1k 元件 + 线缆/存储总线 + 箱子） |

这些命令会自动强制加载涉及的区块（Forge chunk ticket），因此即使没有玩家在线也能用于测试。

## 日志与排查

- 模组日志前缀 `[bea]`：位于服务端常规日志（`logs/latest.log` / `logs/fml-server-latest.log`）。
- 审计日志：`logs/bea-audit.log`。
- 监听端口未开：检查 `server.port`、`server.bindAddress` 和是否被其他进程占用；鉴权失败返回 HTTP 401。
- 连接成功但调用超时：确认服务端在正常 tick（所有处理器都在服务器主线程执行）。

## v1 边界

- 只覆盖**已加载区块**（已加载的区块/锚/强制加载 ticket）；不自动加载区块。
- 不搬运流体；AE 仅只读；没有权限分级。
- 合成仅限工作台配方收藏池，不做机器自动化，也不做 AE 式自动合成。
- 合成任务串行执行（同一时间一个 job），不跨重启持久化。
