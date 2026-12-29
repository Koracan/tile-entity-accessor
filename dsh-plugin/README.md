# @local/dsh-bea

DeepSeek Harness (DSH) 插件：把 Minecraft 服务器的 `/beabot` 公共聊天消息接入现有 QQ 会话，并让 Agent 用 `mc_send_message` 在 Minecraft 公共聊天中回复。

## 功能

- 通过 bea mod 的 WebSocket JSON-RPC（协议 v3）连接 Minecraft 服务器。
- 轮询 `chat.next`，把每条 Minecraft 消息格式化为带来源标注的模型可见文本，调用 `qqbot.submitInbound({ channel: 'minecraft', ... })` 注入到指定的 QQ 会话（群聊或私聊）。
- 注入成功后才 `chat.ack`；注入失败不 ack，短暂等待后断开重连以释放租约并重试。
- 提供宿主服务 `bea`：`connected` 状态与 `sendMessage(texts)`（逐条 `chat.send` 广播到 Minecraft 公共聊天）。
- `@local/dsh-bea/tools` 子入口在 agent preset 作用域内注册 `mc_send_message` 工具。
- token 不进入日志，URL 中的 `?token=` 在日志中脱敏为 `token=***`。

## 安装

在 DSH 中把本目录作为本地插件 bundle 安装/链接进目标 profile（例如 **Plugins → Add plugin** 选择本 `dsh-plugin/` 目录，或由部署方把本包链接进 profile）。安装后 `cordis.patch.yml` 会插入 `id: bea` 的主插件行。

## 配置

`cordis.patch.yml` 中默认配置：

```yaml
- id: bea
  name: '@local/dsh-bea'
  config:
    url: 'ws://127.0.0.1:25580/'
    bind: ''                # 'group:<targetId>' / 'c2c:<targetId>'，或 { scope, targetId }
    serverName: 'minecraft'
```

可选字段：

- `bind`：共享 QQ 会话。字符串 `group:<targetId>` 或 `c2c:<targetId>`，也可以写对象 `{ scope: 'group' | 'c2c', targetId: '<id>' }`。留空时插件不连接、只打印日志提示，不影响 DSH 其他功能；`bea` 服务仍存在，但 `sendMessage` 会报未连接错误。
- `token`：bea 的鉴权 token（与服务端 `bea.cfg` 的 `S:token=` 一致）。
- `configPath`：不直接写 `token` 时，填写 `bea.cfg` 路径；每次连接时读取并解析其中的 `S:token=...`。显式 `token` 优先于 `configPath`。
- `serverName`：显示在模型文本来源标注里的服务器名，默认 `minecraft`。
- `pollTimeoutTicks`：`chat.next` 的等待 tick 数，默认 `100`（5 秒）。

示例（从 bea.cfg 读取 token、绑定现有 QQ 群）：

```yaml
- id: bea
  name: '@local/dsh-bea'
  config:
    url: 'ws://127.0.0.1:25580/'
    configPath: 'C:/path/to/server/config/bea.cfg'
    bind: 'group:123456789'
    serverName: 'GTNH'
```

## 与 QQ 会话共享

Minecraft 消息不会新建会话，而是通过 qqbot 的 `submitInbound` 注入到 `bind` 指定的现有 QQ 群聊/私聊会话，与 QQ 消息共享同一段对话历史和同一个 Agent preset。模型看到的每条消息形如：

```text
[来源: Minecraft | 服务器 minecraft | 玩家 Steve]
（这是 Minecraft 公共聊天消息，不是 QQ 消息。回复请调用 mc_send_message；只有确实要在 QQ 说话时才用 qqbot_send_message。最终回复不会自动发出。）
Steve: 帮我看下箱子
```

消息带玩家位置时会附加 `维度` 与 `坐标`。

在 QQ 会话使用的 agent preset 的 `plugins` 列表里增加工具行：

```yaml
- id: bea-tools
  name: '@local/dsh-bea/tools'
```

该子入口 `inject: ['bea']`，只在声明它的 preset 作用域内注册 `mc_send_message`，宿主其他会话看不到这个工具。

## `mc_send_message` 工具

- 参数：`{ text: string[] }`，非空数组，每项必须是非空字符串；拒绝裸字符串和 JSON 编码的字符串。
- 无 `target` 参数：固定广播到 Minecraft 公共聊天（所有在线玩家可见）。
- 返回 `{ channel: 'minecraft', count, length }`，render 输出中文结果文本。
- 模型最终回复不会自动发到 Minecraft，必须显式调用本工具；回复 QQ 时使用 `qqbot_send_message`。

## 限制

- 仅绑定单个 Minecraft 服务器和单个 QQ 会话（`bind`），不支持多服务器/多会话绑定。
- 仅支持显式 `/beabot` 消息，不抓取普通公共聊天。
- 只能发到 Minecraft 公共聊天，不支持私聊。
- 不自动回传 Agent 最终回复，必须调用 `mc_send_message`。
- DSH 的问题/审批等交互仍走 QQ 渠道。

## 测试

无运行时依赖；使用 Node 内置测试运行器（Node ≥22，全局 `WebSocket` 可用）：

```bash
cd dsh-plugin
npm test        # node --test
```

测试使用 fake WebSocket、fake qqbot 与 fake ctx 对象，不访问真实网络，覆盖配置解析、`bea.cfg` token 读取与日志脱敏、消息格式化、连接/chat.next/chat.ack/chat.send、请求失败与注入失败重试、重连退避、最近 id 去重、`ctx.effect` 清理以及 `mc_send_message` 参数校验与调用。
