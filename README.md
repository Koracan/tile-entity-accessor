# Block Entity Accessor (bea)

GTNH 1.7.10 服务端附属模组：把已加载区块里的容器、GT 机器/多方块、AE2 网络暴露成一个本机 WebSocket JSON-RPC 控制面，
让外部 AI agent 直接读取状态、搬运物品、递归合成，而不是模拟一个玩家。模组本身不内嵌任何 LLM。

- 目标环境：GTNH 2.9.3（GT5-Unofficial 5.09.54.279、Applied Energistics 2 rv3-beta-1104-GTNH、Java 17+ 服务端）。
- 仅服务端安装即可；单人存档的集成服务器也可以。
- 详细设计与协议见 `docs/spec/v1.md`。

## 当前能力（v1）

- 范围：所有维度已加载区块（管理员锚/强制加载的区块），惰性发现，不主动推送全量状态。
- 容器句柄：普通 `IInventory`（箱子/容器）、GT 单方块机器、GT 多方块（控制器 + 仓室聚合成一个逻辑机器句柄）。
  - 焦炉：控制器输入/输出槽 + `MTEHatchCokeOven` 仓室（按模式判定 input/output）；控制器与仓室的流体显示在 `machine.extra.fluids`。
- 搬运：`transfer`，任意已加载容器/机器槽位之间免费、瞬时、跨维度，单次调用内全有或全无（失败回滚）。
- 递归合成：`craft.plan` / `craft.order`，虚拟 3x3 合成台（不需要世界里有合成台）+ 使用世界里真实的 GT 机器加工。
  - 原版/Forge 有序、无序、矿物词典配方；GT `RecipeMap` 中已加载机器对应配方的物品配方。
  - 跳过带耐久工具作为原料的配方（GT 锯/锤等“工具合成”）、带流体输入的配方、概率产出（<100%）。
  - 合成任务串行执行（一次一个 job），进度/结果通过 `job.status` 与 `job.state` 事件观察。
- 事件：`events.subscribe` 推送、`events.poll` 长轮询等待；`machine.state`（每 5 tick 检测变化）、`job.state`。
- AE 只读视图：`ae.list` / `ae.inspect`，列出网络（子网）、节点、频道状态、能量、存储物品汇总、合成 CPU 列表。
- 调试命令（默认关闭，`enableTestCommands=true` 开启）：`/bea debug cokeoven|chest|fill|dump`、`/beadebug setup`。

## 构建

```bash
scripts/gradle spotlessApply
scripts/gradle build        # 产出 build/libs/bea-0.1.0.jar（reobf 后可直接放入服务端 mods/）
scripts/gradle test         # 单元测试（不需要启动 MC）
```

本机使用 Java 25 运行 Gradle（`scripts/gradle` 通过 mise 解析）。

## 安装与配置

把 `build/libs/bea-0.1.0.jar` 放进服务端 `mods/`，启动一次生成 `config/bea.cfg`：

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

- `token` 首次启动自动生成并写回配置；也可以用你自己的固定 token。
- 默认只监听 `127.0.0.1`。如要远程连接请自行做好隧道/防火墙，并改 `bindAddress`。
- 所有 RPC 调用写入 `logs/bea-audit.log`。

## 连接与调用

- WebSocket：`ws://127.0.0.1:25580/`
- 鉴权：握手时带 `Authorization: Bearer <token>` 头，或 URL `?token=<token>`；失败返回 HTTP 401。
- 消息：JSON-RPC 2.0 文本帧；要求 `id` 的为请求，服务端推送 `{"jsonrpc":"2.0","method":"event","params":{...}}`。
- Node 示例客户端与完整验收流程见 `tools/e2e.mjs`（用 Node 22+ 内置 WebSocket）。

最小示例：

```js
const ws = new WebSocket(`ws://127.0.0.1:25580/?token=${encodeURIComponent(token)}`);
ws.onopen = () => ws.send(JSON.stringify({
  jsonrpc: '2.0', id: 1, method: 'search', params: { kind: 'chest', limit: 20 }
}));
```

### 句柄与物品表示

- 句柄：`c-<16位hex>` 物理容器/仓室；`m-<16位hex>` 逻辑机器/多方块（控制器坐标决定，重启稳定）；`n-<16位hex>` AE 网络（UUID 决定）。
- 物品 JSON（StackView）：`{item:"minecraft:coal", meta?, count, display?, nbtDigest?, nbt?}`。
  - `meta` 为 0 时省略；`nbt` 仅在 `inspect` 传 `nbt:true` 时返回；`nbtDigest` 是规范化 NBT JSON 的 SHA-1。
  - 物品查询串（`item` 参数）：匹配注册名（不区分大小写）、`注册名@meta`、显示名精确/包含（不区分大小写）。
  - 合成目标解析优先精确注册名 > 精确显示名 > 显示名包含；仍不唯一时返回 `-32005` 并附候选列表。

## JSON-RPC 方法

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `session.info` | `{}` | `{modVersion, protocolVersion, port, gameTime, connections}` |
| `search` | `{kind?, dim?, box?:{min:[x,y,z],max:[x,y,z]}, item?, name?, summary?, limit?=50(最大200), cursor?}` | `{results:[{handle, kind, name, pos:{dim,x,y,z}, machine?, matches?, items?}], nextCursor?}` |
| `inspect` | `{handle, nbt?}` | `{handle, kind, name, pos, machine?, parts:[{handle,name,kind}], slots:[{owner, index, role, label, capacity, canInsert, canExtract, item?}]}` |
| `transfer` | `{from:{handle, slot?, role?}, to:{...}, item?, count?|'max', dryRun?}` | `{moved, dryRun, items:[StackView], toCapacityLeft}` |
| `events.subscribe` | `{types?, handles?}` | `{ok:true}`；随后匹配事件以 `event` 通知推送 |
| `events.unsubscribe` | `{}` | `{ok:true}` |
| `events.poll` | `{after?, types?, handles?, limit?=100 (最大1000), timeoutTicks?=0}` | `{events:[{seq,type,tick,handles,data}], nextSeq, timedOut}` |
| `craft.plan` | `{item, count}` | `{item, count, feasible, steps:[...], missing:[{item,count}]}` |
| `craft.order` | `{item, count, to:{handle, slot?}}` | `{jobId}`；计划不可行时直接报错 `-32006`（`data.missing`） |
| `job.status` | `{jobId}` | `{jobId, state:queued|running|done|failed|cancelled, item, count, progress:{stepsDone,stepsTotal,currentStep?}, result?, error?}` |
| `job.list` | `{}` | `{jobs:[...], activeJobId?}` |
| `job.cancel` | `{jobId}` | `{cancelled:bool}` |
| `ae.list` | `{}` | `{networks:[{handle, nodeCount, powered, storageTypes, craftingCpus, busyCpus}]}` |
| `ae.inspect` | `{handle, nbt?}` | `{handle, powered, energy:{stored,maxStored,avgUsage,avgInjection}, nodes:[{type,name,pos,active,meetsChannelRequirements,flags}], storage:{items:[StackView], totalTypes}, crafting:{cpus:[...]}}` |

### 搬运语义

`Select = {handle, slot?, role?}`：
- `slot`：仅普通容器可用，指定槽位下标；对机器句柄使用 `slot` 会被拒绝（-32602）。
- `role`：`all`（普通容器默认）、`input`、`output`；机器句柄必须显式给 `input` 或 `output`。
- 同句柄 `all -> all` 会在槽位间整理合并，不会复制物品。
- `item` 省略表示任意物品；`count` 省略或 `"max"` 表示尽量多搬；`dryRun:true` 只模拟不改动。
- 成功搬运 0 个是正常结果（`moved:0`），不是错误。

### 合成语义与限制

- 计划：先扣当前库存，再递归展开配方；每一步有尝试预算（全局 20000、单候选 300 次）防止 GTNH 巨大配方图回溯爆炸。
- 执行：虚拟合成步直接从库存取料并产出；机器步选择空闲且结构完整的匹配机器，把原料放进其输入槽，轮询等待机器启动并完成
  （启动超时 200 tick，运行超时 `max(200, duration*4+400)` tick），再取走产物。
- 取料优先级：普通容器 -> 空闲机器输出 -> 空闲机器输入；不碰运行中的机器。
- 最终产物与多余中间产物投递到 `to`；放不下时尝试其他普通容器，最后才以掉落物形式掉在 `to` 位置。
- 流体输入配方、概率产出、工具类（带耐久物品作原料）配方在 v1 不参与合成规划。

### 错误码

- 标准 JSON-RPC：`-32700` 解析错误、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误、`-32603` 内部错误。
- 应用错误：`-32000` 未知句柄、`-32001` 区块未加载/方块实体不存在、`-32002` 不支持、`-32003` 状态不允许、
  `-32004` 找不到物品、`-32005` 物品查询不唯一（`data` 为候选列表）、`-32006` 合成失败/不可行（`data.missing`）、`-32099` 内部错误。

## 调试/测试命令

仅当 `config/bea.cfg` 中 `enableTestCommands=true`：

- `/bea debug cokeoven <x> <y> <z> <north|south|east|west>`：在指定控制器坐标搭建 3x3x3 焦炉（含一个焦炉仓室）。
- `/bea debug chest <x> <y> <z> <item> <count>`：放一个箱子并填入物品（例如 `minecraft:coal 64`）。
- `/bea debug fill <x> <y> <z> <item> <count>`：向已有容器填物品。
- `/bea debug dump <x> <y> <z>`：打印该方块实体在模组里的视图/句柄/槽位。
- `/beadebug setup <x> <y> <z>`：搭建最小 AE2 测试网络（控制器 + 创造能源元件 + ME 驱动 + 1k 元件 + 线缆总线 + 存储总线 + 箱子）。

调试命令会自动强制加载涉及的区块（Forge chunk ticket），方便在没有玩家在线时测试。

## 端到端验收

`tools/e2e.mjs` 会自行启动解压在 `.tmp/server` 的 GTNH 测试服务端（端口 25665，WS 端口 25580，独立测试存档），
依次验证：箱子↔焦炉互搬（真实 90 秒烧炼）、`events.poll` 等待、递归合成（原木→木板→木棍）、GT 机器配方计划、AE 只读视图。

```bash
# 需要先解压 GTNH 服务端到 .tmp/server，并生成 build/libs/bea-0.1.0.jar
node tools/e2e.mjs
```

注意：机器上真实在跑的 GTNH 服务器占用了 25565，测试服务端用 25665。

## v1 不包含

流体搬运、AE 写入（下单/改样板/接口库存）、权限分级、自动区块加载（依赖已有加载器/锚）、电量时序监控与防跳电分析、
跨重启的合成任务持久化、MCP 桥接（只提供本协议，agent 侧自行接入）。
