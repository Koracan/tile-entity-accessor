# Block Entity Accessor (bea)

GTNH 1.7.10 服务端附属模组：把已加载区块里的容器、GT 机器/多方块、AE2 网络暴露成一个本机 WebSocket JSON-RPC 控制面，
让外部 AI/脚本读取状态、搬运物品，并按“收藏的合成配方池”执行工作台递归合成。模组本身不内嵌 LLM。

- 目标环境：GTNH 2.9.3（GT5-Unofficial 5.09.54.279、Applied Energistics 2 rv3-beta-1104-GTNH）。
- 仅服务端安装即可。
- 模块边界：合成只做工作台的虚拟 3x3/2x2 配方，**不做机器配方自动化，也不模拟 AE 自动合成**。

## 当前能力（v1）

- **范围**：所有维度已加载区块（管理员锚/强制加载的区块），惰性发现，没有全量状态推送。
- **容器/机器句柄**：普通 `IInventory`（箱子/容器）、GT 单方块机器、GT 多方块（控制器 + 仓室聚合成一个逻辑机器句柄）。
  - 焦炉：控制器输入/输出槽 + `MTEHatchCokeOven` 仓室（输入/输出按模式判定）；流体显示在 `machine.extra.fluids`。
- **搬运**：`transfer`，任意已加载容器/机器槽位之间免费、瞬时、跨维度，单次调用全有或全无（失败回滚）。
- **工作台递归合成**：`craft.plan` / `craft.order`，只在**收藏的配方池**里选配方（`config/bea-pool.json`）。
  - 配方来源：`CraftingManager` 里可解析的有序/无序/矿物词典工作台配方；不需要世界里放工作台方块。
  - 必须先通过 `recipe.find` 找到具体配方 id，再用 `recipe.pool.add` 收藏；池中无该物品的配方时不能规划。
  - 收藏顺序即候选优先级（同一产出有多条收藏时按收藏顺序尝试）；执行串行，一次一个 job。
- **事件**：`events.subscribe` 推送 + `events.poll` 长轮询；`machine.state`、`job.state`。
- **AE 只读视图**：`ae.list` / `ae.inspect`（网络、节点、供电/能量、存储物品、合成 CPU 列表）。
- **调试/测试命令**（默认关闭，配置 `enableTestCommands=true` 开启）：`/bea debug ...`、`/beadebug setup`，以及对应 RPC。
- **持久化**：`config/bea-pool.json` 保存收藏配方；`logs/bea-audit.log` 记录每次 RPC 调用。

## 构建

```bash
scripts/gradle spotlessApply
scripts/gradle build        # 产出 build/libs/bea-0.1.0.jar（reobf，可直接放进服务端 mods/）
scripts/gradle test         # 纯单元测试，不需要启动 MC
```

本机通过 `scripts/gradle` 使用 mise 的 Java 25 运行 Gradle。

## 安装与配置

把 `build/libs/bea-0.1.0.jar` 放进服务端 `mods/`，启动生成 `config/bea.cfg`：

```cfg
debug {
    B:enableTestCommands=false
}
server {
    B:auditLog=true
    S:bindAddress=127.0.0.1
    I:port=25580
    S:token=<自动生成/自定义 token>
}
```

- 默认只监听 `127.0.0.1:25580`；远程连接请走隧道并自行保护。
- `token` 为空时首次启动自动生成并写回配置。
- 收藏配方池文件：`config/bea-pool.json`（`{"version":1,"recipes":["vanilla:29154", ...]}`），可手改后调 `recipe.pool.reload`。

## 连接

- WebSocket：`ws://127.0.0.1:25580/`，握手带 `Authorization: Bearer <token>` 或 `?token=<token>`。
- JSON-RPC 2.0 文本帧；服务端主动通知：`{"jsonrpc":"2.0","method":"event","params":{...}}`。
- 调试脚本：`node tools/dev.mjs info`、`node tools/dev.mjs call recipe.find '{"item":"minecraft:stick"}'`。

### 句柄与物品

- 句柄：`c-<16hex>` 物理容器/仓室；`m-<16hex>` 逻辑机器/多方块；`n-<16hex>` AE 网络。均由位置/UUID 派生，重启稳定。
- 物品（StackView）：`{item, meta? (0 省略), count, display?, nbtDigest?, nbt?}`，`nbt` 仅在 `inspect` 传 `nbt:true` 时返回。
- 物品查询串：注册名、`注册名@meta`、显示名（精确/包含，不区分大小写）。
- 配方输入选项：`{item, meta}`，`meta:-1` 表示矿物词典通配（任意 meta）。

## 收藏配方池与工作台合成

递归规划只读取收藏池，不再从全局配方池自动搜索/递归；全局目录仅用于 `recipe.find` 浏览和按 id 校验。

典型流程：

```js
// 1. 查工作台配方候选（类似 NEI 配方列表）
const found = await rpc.call('recipe.find', { item: 'minecraft:stick' });
// 从 found.recipes 里人工/agent 选择想要的那条，看 inputs/outputs/id/favorite

// 2. 收藏（顺序即优先级，写入 config/bea-pool.json）
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:56392' });
await rpc.call('recipe.pool.add', { recipeId: 'vanilla:29154' });

// 3. 递归规划/下单（只允许使用池中配方）
const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
const order = await rpc.call('craft.order', {
  item: 'minecraft:stick', count: 4, to: { handle: chestHandle }
});
```

说明：

- 目标物品解析优先精确注册名 > 精确显示名 > 显示名包含；歧义返回 `-32005` 和候选列表。
- 目标物品必须在收藏池的可产出物品里，否则 `-32004`，提示先 `recipe.find` + `recipe.pool.add`。
- `craft.plan` 只读当前库存快照；缺料时返回 `feasible:false` 和聚合后的 `missing` 叶子物品。
- 执行顺序：普通容器 → 空闲机器输出 → 空闲机器输入取料（不碰运行中的机器）；不涉及机器加工。
- 成品与多余中间产物投递到 `to`（可指定 `slot`）；放不下则尝试其他普通容器，最后掉落在 `to` 位置。
- 只解析工作台配方；带耐久工具作原料的配方（如 GT 锯/锤合成）、自定义 `IRecipe`（无法内省）会被跳过。

## JSON-RPC 方法

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `session.info` | `{}` | `{modVersion, protocolVersion, port, gameTime, connections}` |
| `search` | `{kind?, dim?, box?:{min,max}, item?, name?, summary?, limit?=50(最大200), cursor?}` | `{results:[...], nextCursor?}` |
| `inspect` | `{handle, nbt?}` | `{handle, kind, name, pos, machine?, parts, slots}` |
| `transfer` | `{from:{handle, slot?, role?}, to:{...}, item?, count?|'max', dryRun?}` | `{moved, dryRun, items, toCapacityLeft}` |
| `recipe.find` | `{item, limit?=50(最大200)}` | `{recipes:[RecipeView], total, limit}` |
| `recipe.get` | `{recipeId}` | `RecipeView` |
| `recipe.pool.list` | `{}` | `{recipes:[RecipeView...], unresolved:[recipeId...]}` |
| `recipe.pool.add` | `{recipeId}` | `{recipeId, added, favorite:true}` |
| `recipe.pool.remove` | `{recipeId}` | `{recipeId, removed}` |
| `recipe.pool.clear` | `{}` | `{removed}` |
| `recipe.pool.reload` | `{}` | `{count, unresolved}`（重新读取 `bea-pool.json`） |
| `craft.plan` | `{item, count}` | `{item, count, feasible, steps:[...], missing:[{item,count}]}` |
| `craft.order` | `{item, count, to:{handle, slot?}}` | `{jobId}`；不可行时 `-32006` 带 `data.missing` |
| `job.status` | `{jobId}` | `{jobId, state, item, count, progress:{stepsDone,stepsTotal,currentStep?}, result?, error?}` |
| `job.list` | `{}` | `{jobs:[...], activeJobId?}` |
| `job.cancel` | `{jobId}` | `{cancelled}` |
| `events.subscribe` | `{types?, handles?}` | `{ok:true}` |
| `events.unsubscribe` | `{}` | `{ok:true}` |
| `events.poll` | `{after?, types?, handles?, limit?, timeoutTicks?}` | `{events, nextSeq, timedOut}` |
| `ae.list` | `{}` | `{networks:[{handle,nodeCount,powered,storageTypes,craftingCpus,busyCpus}]}` |
| `ae.inspect` | `{handle, nbt?}` | `{handle, powered, energy, nodes, storage, crafting}` |
| `debug.command` | `{command}`（仅 `bea debug ...` / `beadebug ...`） | `{command, result, lines:[...]}`（需 `enableTestCommands`） |
| `debug.stop` | `{}` | `{stopping:true}`（需 `enableTestCommands`） |

`RecipeView`：`{id, kind:"vanilla", durationTicks:0, inputs:[{count, options:[{item, meta}]}], outputs:[StackView], favorite:bool}`。
`CraftPlan.steps[]`：`{recipe, kind, crafts, durationTicks, consumes:[StackView], produces:[StackView]}`。
`job.status.result`：`{delivered:[...], produced:[...], leftoverDropped:[...]}`。

### 搬运语义

- `Select = {handle, slot?, role?}`：普通容器默认 `role:"all"`；机器必须显式 `input` 或 `output`；`slot` 只对普通容器有效。
- `count` 省略或 `"max"` 表示尽量多；`dryRun:true` 只模拟不落地；`moved:0` 是正常结果。

### 错误码

- 标准：`-32700` 解析、`-32600` 非法请求、`-32601` 方法不存在、`-32602` 参数错误、`-32603` 内部错误。
- 业务：`-32000` 未知句柄、`-32001` 区块未加载/方块实体不存在、`-32002` 不支持、`-32003` 状态不允许、
  `-32004` 找不到（物品/配方/任务）、`-32005` 物品查询歧义（`data` 候选列表）、`-32006` 合成不可行（`data.missing`）、`-32099` 内部错误。

## 调试命令与高效调试链路

调试命令/RPC 只在 `config/bea.cfg` 设置 `enableTestCommands=true` 时可用：

- `/bea debug cokeoven <x> <y> <z> <north|south|east|west>`：搭建 3x3x3 焦炉（控制器 + 焦炉仓室），可重复执行。
- `/bea debug chest <x> <y> <z> <item> <count>`：放一个箱子并填物品（例如 `minecraft:coal 64`）。
- `/bea debug fill <x> <y> <z> <item> <count>`：向已有容器填充物品。
- `/bea debug dump <x> <y> <z>`：打印方块实体视图/句柄/槽位。
- `/bea debug clear <x> <y> <z>`：清空该位置方块/方块实体。
- `/bea debug finish <x> <y> <z>`：测试用加速，把正在运行的 GT 多方块进度推进到最后 1 tick（下 tick 完成，不用等 90s 烧炼）。
- `/beadebug setup <x> <y> <z>`：搭建最小 AE2 测试网络（控制器 + 创造能源 + ME 驱动 + 1k 元件 + 线缆 + 存储总线 + 箱子）。

调试命令也会自动强制加载相关区块（Forge chunk ticket），无玩家在线也能用。

### 不反复重启服务器的调试流程

```bash
# 1) 纯逻辑改动：直接跑单元测试（秒级，无 MC 启动）
scripts/gradle test

# 2) 需要实机验证：构建一次并启动常驻测试服（仅在 Java 代码变化后重启）
scripts/gradle build
node tools/dev-server.mjs start --fresh   # 首次/重置；不加 --fresh 保留 TestWorld 与配方池

# 3) 常驻期间热调脚本和状态（不重启服务器）
node tools/dev.mjs info
node tools/dev.mjs call recipe.find '{"item":"minecraft:stick"}'
node tools/dev.mjs debug "bea debug chest 26 40 20 minecraft:coal 64"
node tools/dev.mjs run .tmp/dev/my-scenario.mjs   # 脚本改完直接重跑；ctx 提供 rpc/call/debug/waitForAsync/log

# 修改 config/bea-pool.json 后：node tools/dev.mjs call recipe.pool.reload '{}'
# Java 代码改动后批量构建再重启：
node tools/dev-server.mjs restart
node tools/dev-server.mjs stop
```

- 测试服固定游戏端口 25665、控制端口 25580，不碰正式服 25565。
- 常驻服务器把日志写到 `.tmp/dev-server.log`，pid 在 `.tmp/dev-server.pid`；`node tools/dev-server.mjs logs 80` 看日志。
- 配方池变更可即时通过 RPC 生效（`recipe.pool.*` / `recipe.pool.reload`），世界状态用调试命令重建，不用重启。
- Forge 1.7.10 无法安全热替换 mod 类；只有 Java 代码改动需要一次 `restart`，应攒批处理。

## 端到端验收

`node tools/e2e.mjs` 自动启动全新测试服，执行：焦炉/箱子搬运、`events.poll`、`/bea debug finish` 加速烧炼、
收藏配方池（`recipe.find` → `recipe.pool.add` → `craft.plan/order`）、空池拒绝规划、AE 只读视图。
默认用 `/bea debug finish` 跳过 90s 等待；设置 `BEA_E2E_REALTIME=1` 可跑真实耗时烧炼。

```bash
# 完整启动一次服务器并验收
node tools/e2e.mjs
# 或者复用已运行的常驻测试服（不重启、不重开世界）
node tools/e2e.mjs --attach
```

注意：`--attach` 需要测试服已按上面的 `dev-server.mjs start` 启动；脚本会清空测试坐标的箱子和配方池后重建场景。

## v1 不包含

机器配方自动化/跨机器合成调度（不做 AE 式自动合成）、流体搬运、AE 写入（下单/改样板/接口库存）、权限分级、
自动区块加载（依赖已有锚/加载器）、跨重启合成任务持久化、MCP 桥接（只提供本协议）。
