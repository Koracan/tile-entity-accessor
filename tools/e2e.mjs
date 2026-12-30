import fs from 'node:fs';
import path from 'node:path';
import { connectRpc, createDebug, sleep, waitForAsync, token, wsUrl } from './lib/rpc.mjs';
import { startServer, stopServer } from './dev-server.mjs';

const ROOT = process.cwd();
const LOG_FILE = path.join(ROOT, '.tmp', 'dev-server.log');
const ATTACH = process.argv.includes('--attach');

const OVEN = [20, 40, 20];
const CHEST_A = [26, 40, 20];
const CHEST_B = [26, 40, 24];
const AE_POS = [40, 40, 40];
const EXT_COAL = [30, 40, 20];
const EXT_LOG = [31, 40, 20];
const EXT_BULK = [32, 40, 20];
const TANK1 = [40, 41, 41];
const TANK2 = [45, 41, 41];
const TANK3 = [46, 41, 41];

function log(msg) { console.log('[e2e] ' + msg); }
function fail(msg) {
  console.error('[e2e] FAIL: ' + msg);
  try {
    const tail = fs.readFileSync(LOG_FILE, 'utf8').split(/\r?\n/).slice(-100).join('\n');
    console.error('--- server log tail ---\n' + tail);
  } catch (e) { /* ignore */ }
  throw new Error(msg);
}
function check(cond, msg) { if (!cond) fail(msg); }
function nearPos(r, p) { return r && r.pos && r.pos.x === p[0] && r.pos.y === p[1] && r.pos.z === p[2]; }

function findPlankRecipe(result) {
  return (result.recipes || []).find((r) =>
    r.kind === 'vanilla' &&
    r.outputs.some((o) => o.item === 'minecraft:planks' && (o.meta || 0) === 0) &&
    r.inputs.length === 1 &&
    r.inputs[0].count === 1 &&
    r.inputs[0].options.length === 1 &&
    r.inputs[0].options[0].item === 'minecraft:log' &&
    (r.inputs[0].options[0].meta || 0) === 0);
}
function isPlanksOption(o) {
  return o.ore === 'plankWood' || (o.item === 'minecraft:planks' && (o.meta === -1 || (o.meta || 0) === 0));
}
function findStickRecipe(result) {
  return (result.recipes || []).find((r) =>
    r.kind === 'vanilla' &&
    r.outputs.some((o) => o.item === 'minecraft:stick' && o.count >= 2) &&
    r.inputs.length >= 1 &&
    r.inputs.reduce((n, i) => n + i.count, 0) <= 2 &&
    r.inputs.every((i) => i.options.some(isPlanksOption)));
}

async function main() {
  let startedHere = false;
  if (ATTACH) {
    log('attaching to running server at ' + wsUrl());
  } else {
    await startServer({ fresh: true });
    startedHere = true;
  }

  const rpc = await connectRpc();
  const debug = createDebug(rpc);
  const cmd = async (c) => {
    log('debug: ' + c);
    const res = await debug(c);
    if (res.lines && res.lines.length) log('  ' + res.lines.join(' | '));
    if (res.lines && res.lines.some((l) => l.includes('ERROR:'))) fail('debug command failed: ' + c + ' -> ' + res.lines.join(' | '));
    return res;
  };
  const call = (method, params, timeoutMs) => rpc.call(method, params, timeoutMs);
  const posParam = (p) => ({ dim: 0, x: p[0], y: p[1], z: p[2] });
  const inspectSum = async (handle, item) => {
    const inv = await call('inspect', { handle });
    return (inv.slots || []).map((s) => s.item).filter(Boolean)
      .filter((i) => i.item === item).reduce((a, i) => a + i.count, 0);
  };
  const fluidAmount = async (handle) => {
    const inv = await call('inspect', { handle });
    const port = (inv.fluidPorts || [])[0];
    return port && port.fluid ? port.fluid.amount : 0;
  };
  const findTankHandle = async (pos) => {
    const s = await call('search', { kind: 'any', limit: 500 });
    const r = (s.results || []).find((x) => nearPos(x, pos));
    check(r, 'tank not found at ' + pos.join(','));
    return r.handle;
  };
  const networkWater = async (net) => {
    const l = await call('ae.storage.list', { handle: net, channel: 'fluid', limit: 100 });
    const w = (l.resources || []).find((r) => r.fluid === 'water');
    return w ? w.amount : 0;
  };

  try {
    const info = await call('session.info', {});
    log('session.info ' + JSON.stringify(info));
    check(info.protocolVersion === 3, 'bad protocolVersion ' + info.protocolVersion);

    // =====================================================================
    // Chat bridge v3: /tea debug chat -> chat.next/ack/send
    // =====================================================================
    for (let i = 0; i < 10; i++) {
      const drain = await call('chat.next', { timeoutTicks: 0, limit: 1000 });
      if (!drain.messages || drain.messages.length === 0) break;
      await call('chat.ack', { ids: drain.messages.map((m) => m.id) });
    }
    const badNextLimit = await call('chat.next', { limit: 0 }).catch((e) => e);
    check(badNextLimit && badNextLimit.code === -32602, 'chat.next invalid limit should be -32602, got ' + JSON.stringify(badNextLimit));
    const badAck = await call('chat.ack', { ids: 'm-1' }).catch((e) => e);
    check(badAck && badAck.code === -32602, 'chat.ack invalid ids should be -32602, got ' + JSON.stringify(badAck));
    const badSend = await call('chat.send', { text: 42 }).catch((e) => e);
    check(badSend && badSend.code === -32602, 'chat.send invalid text should be -32602, got ' + JSON.stringify(badSend));

    const tooLong = await debug('/tea debug chat Steve ' + 'x'.repeat(513));
    check((tooLong.lines || []).some((l) => l.includes('ERROR:') && l.includes('Message too long')), 'too long /tea debug chat should be rejected: ' + JSON.stringify(tooLong.lines));

    await cmd('/tea debug chat Steve 帮我看下箱子');
    const next1 = await call('chat.next', { timeoutTicks: 0, limit: 8 });
    check(next1.timedOut === false && next1.messages.length === 1, 'chat.next expected one message: ' + JSON.stringify(next1));
    const msg = next1.messages[0];
    check(typeof msg.id === 'string' && /^m-\d+$/.test(msg.id), 'bad chat message id ' + JSON.stringify(msg));
    check(typeof msg.seq === 'number' && msg.seq >= 1, 'bad chat message seq ' + JSON.stringify(msg));
    check(typeof msg.time === 'number' && typeof msg.tick === 'number', 'bad chat message time/tick ' + JSON.stringify(msg));
    check(msg.player && msg.player.name === 'Steve' && typeof msg.player.uuid === 'string', 'bad chat player ' + JSON.stringify(msg.player));
    check(msg.pos === undefined, 'debug chat message should not have pos: ' + JSON.stringify(msg));
    check(msg.text === '帮我看下箱子', 'bad chat text ' + JSON.stringify(msg.text));
    const nextEmpty = await call('chat.next', { timeoutTicks: 0 });
    check(nextEmpty.messages.length === 0 && nextEmpty.timedOut === false, 'leased chat message returned too early: ' + JSON.stringify(nextEmpty));
    const ack1 = await call('chat.ack', { ids: [msg.id] });
    check(ack1.acked === 1, 'chat.ack expected 1, got ' + JSON.stringify(ack1));
    const ackAgain = await call('chat.ack', { ids: [msg.id] });
    check(ackAgain.acked === 0, 'chat.ack repeat expected 0, got ' + JSON.stringify(ackAgain));

    const sent = await call('chat.send', { text: '\u00a7aHello\n\n\u00a7bWorld' });
    check(sent.lines === 2 && sent.players === 0, 'chat.send formatting/count mismatch: ' + JSON.stringify(sent));
    const sentChunked = await call('chat.send', { text: 'x'.repeat(401) });
    check(sentChunked.lines === 2 && sentChunked.players === 0, 'chat.send chunk mismatch: ' + JSON.stringify(sentChunked));

    const timedOutNext = await call('chat.next', { timeoutTicks: 2, limit: 4 });
    check(timedOutNext.timedOut === true && timedOutNext.messages.length === 0, 'chat.next timeout mismatch: ' + JSON.stringify(timedOutNext));

    const pendingNext = call('chat.next', { timeoutTicks: 200, limit: 4 });
    await sleep(300);
    await cmd('/tea debug chat Alex hello from long poll');
    const polled = await pendingNext;
    check(polled.timedOut === false && polled.messages.length === 1 && polled.messages[0].player.name === 'Alex' && polled.messages[0].text === 'hello from long poll', 'chat.next long poll mismatch: ' + JSON.stringify(polled));
    const ack2 = await call('chat.ack', { ids: polled.messages.map((m) => m.id) });
    check(ack2.acked === 1, 'chat.ack long poll expected 1, got ' + JSON.stringify(ack2));
    log('chat bridge debug chat/next/ack/send OK');

    // =====================================================================
    // Existing v1 flows: coke oven, transfers, recipe-pool crafting
    // =====================================================================
    await call('recipe.pool.clear', {});
    for (const p of [CHEST_A, CHEST_B]) await cmd('/tea debug clear ' + p.join(' '));
    await cmd('/tea debug cokeoven ' + OVEN.join(' ') + ' north');
    await cmd('/tea debug chest ' + CHEST_A.join(' ') + ' minecraft:coal 64');
    await cmd('/tea debug chest ' + CHEST_B.join(' ') + ' minecraft:log 4');

    const chestSearch = await call('search', { kind: 'chest', limit: 100 });
    const chestA = chestSearch.results.find((r) => nearPos(r, CHEST_A));
    const chestB = chestSearch.results.find((r) => nearPos(r, CHEST_B));
    check(chestA, 'chest A not found');
    check(chestB, 'chest B not found');
    log('chest A handle ' + chestA.handle + ', chest B handle ' + chestB.handle);
    let ovenHandle = null;
    await waitForAsync(async () => {
      const s = await call('search', { kind: 'multiblock', limit: 100 });
      const oven = s.results.find((r) => nearPos(r, OVEN));
      if (oven) { ovenHandle = oven.handle; return true; }
      return false;
    }, 15000, 500, 'coke oven in search');
    log('coke oven handle ' + ovenHandle);
    let ov = await call('inspect', { handle: ovenHandle });
    await waitForAsync(async () => {
      ov = await call('inspect', { handle: ovenHandle });
      return ov.machine && ov.machine.formed;
    }, 15000, 500, 'oven formed');

    let tr = await call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 2 });
    log('transfer chest->oven: ' + JSON.stringify(tr));
    check(tr.moved === 2, 'expected moved 2 from chest to oven, got ' + JSON.stringify(tr));

    let sawRunning = false;
    await waitForAsync(async () => {
      ov = await call('inspect', { handle: ovenHandle });
      if (ov.machine && ov.machine.running) { sawRunning = true; return true; }
      return false;
    }, 15000, 200, 'oven running');
    if (process.env.TEA_E2E_REALTIME) {
      await waitForAsync(async () => {
        ov = await call('inspect', { handle: ovenHandle });
        return ov.slots.some((s) => s.item && s.role === 'output');
      }, 150000, 1000, 'oven finish (realtime)');
    } else {
      await cmd('/tea debug finish ' + OVEN.join(' '));
      await waitForAsync(async () => {
        ov = await call('inspect', { handle: ovenHandle });
        return ov.slots.some((s) => s.item && s.role === 'output');
      }, 5000, 100, 'oven finish after fast-forward');
    }
    log('oven finished, sawRunning=' + sawRunning);

    tr = await call('transfer', { from: { handle: ovenHandle, role: 'output' }, to: { handle: chestA.handle, role: 'all' } });
    log('transfer oven->chest: ' + JSON.stringify(tr));
    check(tr.moved >= 1, 'expected coke moved to chest');
    let ch = await call('inspect', { handle: chestA.handle });
    const cokeStack = ch.slots.map((s) => s.item).filter(Boolean).find((i) => /coke/i.test(i.display || ''));
    check(cokeStack, 'no coke found in chest after transfer');

    tr = await call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 1 });
    log('transfer coal 1 back into oven: ' + JSON.stringify(tr));
    check(tr.moved === 1, 'expected 1 coal into oven');

    const planksFind = await call('recipe.find', { item: 'minecraft:planks@0', limit: 200 });
    const planksRecipe = findPlankRecipe(planksFind);
    check(planksRecipe, 'no log->planks recipe found in recipe.find');
    const sticksFind = await call('recipe.find', { item: 'minecraft:stick', limit: 200 });
    const sticksRecipe = findStickRecipe(sticksFind);
    check(sticksRecipe, 'no planks->sticks recipe found in recipe.find');
    const oreResolve = await call('items.resolve', { query: 'plankWood', limit: 200 });
    const plankOre = (oreResolve.candidates || []).find((c) => c.match === 'ore' && Array.isArray(c.ores) && c.ores.includes('plankWood'));
    check(plankOre, 'items.resolve ore query failed: ' + JSON.stringify(oreResolve).slice(0, 500));
    const sticksByOre = await call('recipe.find', { item: 'plankWood', direction: 'uses', limit: 200 });
    check((sticksByOre.recipes || []).some((r) => r.id === sticksRecipe.id), 'recipe.find uses by ore name did not find stick recipe');
    log('favorite recipes: ' + planksRecipe.id + ', ' + sticksRecipe.id);
    const add1 = await call('recipe.pool.add', { recipeId: planksRecipe.id });
    const add2 = await call('recipe.pool.add', { recipeId: sticksRecipe.id });
    check(add1.added && add2.added, 'pool.add failed');
    const plan = await call('craft.plan', { item: 'minecraft:stick', count: 4 });
    log('craft.plan feasible=' + plan.feasible + ' steps=' + (plan.steps || []).length);
    check(plan.feasible, 'craft plan not feasible: ' + JSON.stringify(plan.missing));
    const order = await call('craft.order', { item: 'minecraft:stick', count: 4, to: { handle: chestB.handle } });
    await waitForAsync(async () => {
      const jobStatus = await call('job.status', { jobId: order.jobId });
      if (jobStatus.state === 'failed') fail('craft job failed: ' + JSON.stringify(jobStatus));
      return jobStatus.state === 'done';
    }, 20000, 500, 'craft job done');
    const sticks = await inspectSum(chestB.handle, 'minecraft:stick');
    check(sticks >= 4, 'expected >=4 sticks in chest B, got ' + sticks);
    await call('recipe.pool.clear', {});
    const emptyPlan = await call('craft.plan', { item: 'minecraft:stick', count: 4 }).catch((e) => ({ error: e.message }));
    check(emptyPlan && emptyPlan.error, 'craft.plan should fail with an empty favorite pool');
    log('v1 oven + recipe-pool crafting OK');

    // =====================================================================
    // AE v2: setup, topology, storage (items + fluids), patterns, crafting, config
    // =====================================================================
    await cmd('/teadebug setup ' + AE_POS.join(' '));
    for (const p of [EXT_COAL, EXT_LOG, EXT_BULK, TANK1, TANK2, TANK3]) await cmd('/tea debug clear ' + p.join(' '));
    let netSummary = null;
    await waitForAsync(async () => {
      const r = await call('ae.list', {});
      const ns = (r.networks || []).find((n) => n.powered && n.craftingCpus >= 1);
      if (ns) { netSummary = ns; return true; }
      return false;
    }, 20000, 500, 'AE network with crafting CPU');
    const net = netSummary.handle;
    log('ae.list summary ' + JSON.stringify(netSummary));

    // --- topology: paging, scoped local view with boundary links, resolve ---
    const page1 = await call('ae.network.get', { handle: net, limit: 3 });
    check(Array.isArray(page1.nodes) && page1.nodes.length === 3, 'expected 3 nodes on first page');
    check(page1.truncated === true && page1.nextCursor, 'expected truncated page 1');
    check(page1.network.counts.total >= 8, 'unexpected total node count ' + JSON.stringify(page1.network.counts));
    const seenHandles = new Set();
    let cursor = null;
    let pageCount = 0;
    for (;;) {
      const page = cursor
        ? await call('ae.network.get', { handle: net, limit: 3, cursor })
        : page1;
      for (const n of page.nodes) {
        check(!seenHandles.has(n.handle), 'duplicate node across pages ' + n.handle);
        seenHandles.add(n.handle);
        check(n.pos && typeof n.lastRecheck !== 'string', 'bad node shape');
      }
      pageCount++;
      if (!page.nextCursor) {
        check(page.truncated === false, 'last page should not be truncated');
        break;
      }
      cursor = page.nextCursor;
      check(pageCount < 20, 'too many pages, cursor loop?');
    }
    check(seenHandles.size === page1.network.counts.total, 'paged nodes ' + seenHandles.size + ' != total ' + page1.network.counts.total);

    const boxScope = { box: { dim: 0, min: [40, 41, 40], max: [40, 41, 40] } };
    const scoped = await call('ae.network.get', { handle: net, scope: boxScope, limit: 50 });
    check(scoped.nodes.length >= 1, 'box scope returned no nodes');
    for (const n of scoped.nodes) {
      check(n.pos.x === 40 && n.pos.y === 41 && n.pos.z === 40, 'node outside box scope: ' + JSON.stringify(n.pos));
    }
    const boundaryLinks = scoped.nodes.flatMap((n) => n.links || []).filter((l) => l.inScope === false);
    check(boundaryLinks.length > 0, 'expected boundary link stubs outside box scope');

    const aroundScope = await call('ae.network.get', {
      handle: net,
      scope: { around: { pos: posParam([40, 41, 40]), radius: 0 } },
      limit: 100
    });
    check(aroundScope.nodes.length >= 1 && aroundScope.nodes.length < page1.network.counts.total, 'around radius 0 should be a strict local subset');
    for (const n of aroundScope.nodes) {
      check(n.pos.x === 40 && n.pos.y === 41 && n.pos.z === 40, 'node outside radius 0: ' + JSON.stringify(n.pos));
    }
    const ifaceFiltered = await call('ae.network.get', { handle: net, filter: { name: 'Interface' }, limit: 50 });
    check(ifaceFiltered.nodes.length >= 1 && ifaceFiltered.nodes.every((n) => (n.name || '').toLowerCase().includes('interface')), 'name filter failed');
    const resolved = await call('ae.network.resolve', { pos: posParam([40, 41, 40]) });
    check(resolved.handle === net && (resolved.nodes || []).length >= 1, 'ae.network.resolve mismatch');
    log('topology scoping/paging/resolve OK');

    // --- storage read ---
    let storageAll = await call('ae.storage.list', { handle: net, channel: 'all', limit: 100 });
    const coalRes = storageAll.resources.find((r) => r.item === 'minecraft:coal');
    const blankRes = storageAll.resources.find((r) => r.display === 'Blank Pattern');
    check(coalRes && coalRes.count === 16, 'expected 16 coal in AE, got ' + JSON.stringify(coalRes));
    check(blankRes && blankRes.count === 64, 'expected 64 blank patterns in AE, got ' + JSON.stringify(blankRes));
    const blankKey = { kind: 'item', item: blankRes.item, meta: blankRes.meta || 0 };
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' } })).stored === 16, 'storage.get coal mismatch');
    log('storage read OK');

    // --- item extract/inject with world chests ---
    await cmd('/tea debug chest ' + EXT_COAL.join(' ') + ' minecraft:coal 8');
    await cmd('/tea debug chest ' + EXT_LOG.join(' ') + ' minecraft:log 4');
    const extSearch = await call('search', { kind: 'chest', limit: 200 });
    const extCoal = extSearch.results.find((r) => nearPos(r, EXT_COAL));
    const extLog = extSearch.results.find((r) => nearPos(r, EXT_LOG));
    check(extCoal && extLog, 'external chests not found');

    const dryExt = await call('ae.storage.extract', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' }, count: 5, to: { handle: extCoal.handle }, dryRun: true });
    check(dryExt.moved === 5 && dryExt.dryRun === true, 'item dry extract ' + JSON.stringify(dryExt));
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' } })).stored === 16, 'dryRun mutated AE storage');
    check(await inspectSum(extCoal.handle, 'minecraft:coal') === 8, 'dryRun mutated chest');
    const realExt = await call('ae.storage.extract', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' }, count: 5, to: { handle: extCoal.handle } });
    check(realExt.moved === 5, 'item extract ' + JSON.stringify(realExt));
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' } })).stored === 11, 'AE coal after extract != 11');
    check(await inspectSum(extCoal.handle, 'minecraft:coal') === 13, 'chest coal after extract != 13');
    const dryInj = await call('ae.storage.inject', { handle: net, from: { handle: extCoal.handle }, resource: { kind: 'item', item: 'minecraft:coal' }, count: 4, dryRun: true });
    check(dryInj.moved === 4 && dryInj.dryRun === true, 'item dry inject ' + JSON.stringify(dryInj));
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' } })).stored === 11, 'dry inject mutated AE');
    const realInj = await call('ae.storage.inject', { handle: net, from: { handle: extCoal.handle }, resource: { kind: 'item', item: 'minecraft:coal' }, count: 4 });
    check(realInj.moved === 4, 'item inject ' + JSON.stringify(realInj));
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:coal' } })).stored === 15, 'AE coal after inject != 15');
    check(await inspectSum(extCoal.handle, 'minecraft:coal') === 9, 'chest coal after inject != 9');
    const logInj = await call('ae.storage.inject', { handle: net, from: { handle: extLog.handle }, count: 4 });
    check(logInj.moved === 4, 'log inject ' + JSON.stringify(logInj));
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:log' } })).stored === 4, 'AE log != 4');
    log('item AE storage extract/inject OK');

    // --- fluid storage: tank via AE2FC fluid storage bus, extract/inject to/from tanks ---
    await cmd('/tea debug tank ' + TANK1.join(' ') + ' water 1000');
    await cmd('/teadebug addpart 40 41 40 south fluid_storage_bus');
    await waitForAsync(async () => {
      const l = await call('ae.list', {});
      return l.networks.some((n) => n.handle === net && n.fluidTypes >= 1);
    }, 20000, 500, 'AE fluid storage visible');
    await waitForAsync(async () => (await networkWater(net)) === 1000, 10000, 250, 'AE water = 1000');
    await cmd('/tea debug tank ' + TANK2.join(' ') + ' water 500');
    await cmd('/tea debug tank ' + TANK3.join(' ') + ' water 500');
    const tank1 = await findTankHandle(TANK1);
    const tank2 = await findTankHandle(TANK2);
    const tank3 = await findTankHandle(TANK3);
    check(await fluidAmount(tank1) === 1000 && await fluidAmount(tank2) === 500, 'tank initial amounts wrong');
    const dryFluid = await call('ae.storage.extract', { handle: net, resource: { kind: 'fluid', fluid: 'water' }, count: 300, to: { handle: tank2 }, dryRun: true });
    check(dryFluid.moved === 300 && dryFluid.dryRun === true, 'fluid dry extract ' + JSON.stringify(dryFluid));
    check(await networkWater(net) === 1000 && await fluidAmount(tank2) === 500, 'fluid dryRun mutated state');
    const fluidExt = await call('ae.storage.extract', { handle: net, resource: { kind: 'fluid', fluid: 'water' }, count: 300, to: { handle: tank2 } });
    check(fluidExt.moved === 300, 'fluid extract ' + JSON.stringify(fluidExt));
    check(await fluidAmount(tank1) === 700 && await fluidAmount(tank2) === 800, 'tank amounts after fluid extract wrong');
    check(await networkWater(net) === 700, 'network water after extract != 700');
    const fluidInj = await call('ae.storage.inject', { handle: net, from: { handle: tank3 }, resource: { kind: 'fluid', fluid: 'water' }, count: 200 });
    check(fluidInj.moved === 200, 'fluid inject ' + JSON.stringify(fluidInj));
    check(await fluidAmount(tank3) === 300, 'tank3 after fluid inject != 300');
    check(await networkWater(net) === 900, 'network water after inject != 900');
    const worldFluid = await call('transfer', { from: { handle: tank3 }, to: { handle: tank2 }, fluid: 'water', count: 100 });
    check(worldFluid.moved === 100 && worldFluid.fluid && worldFluid.fluid.fluid === 'water', 'world fluid transfer ' + JSON.stringify(worldFluid));
    check(await fluidAmount(tank3) === 200 && await fluidAmount(tank2) === 900, 'tank amounts after world fluid transfer wrong');
    log('fluid AE storage extract/inject OK');

    // --- patterns + AE crafting plan/order/status/list/cancel/events ---
    const providers = await call('ae.providers.list', { handle: net, limit: 100 });
    const ifaceProvider = (providers.providers || []).find((p) => p.type === 'TileInterface' || p.patternSlots);
    check(ifaceProvider, 'no interface pattern provider found: ' + JSON.stringify(providers));
    check(ifaceProvider.patternSlots && ifaceProvider.patternSlots.size >= 9, 'unexpected pattern slot size');
    const provider = ifaceProvider.node;
    check((await call('ae.patterns.list', { handle: net })).patterns.length === 0, 'expected no patterns initially');

    const infeasibleBefore = await call('ae.craft.plan', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    check(infeasibleBefore.feasible === false, 'plan should be infeasible before adding pattern');

    const craftingInputs = [null, null, null, null, null, null, null, null, null];
    craftingInputs[0] = { kind: 'item', item: 'minecraft:log', meta: 0, count: 1 };
    const addedCraft = await call('ae.patterns.add', { provider, spec: { type: 'crafting', inputs: craftingInputs } });
    log('added crafting pattern ' + JSON.stringify(addedCraft));
    check(addedCraft.pattern && addedCraft.pattern.type === 'crafting' && addedCraft.pattern.valid === true, 'crafting pattern add failed');
    const craftedOutputs = addedCraft.pattern.outputs || [];
    const plankPerCraft = (craftedOutputs.find((o) => o.item === 'minecraft:planks') || {}).count || 0;
    check(plankPerCraft >= 1, 'pattern has no planks output: ' + JSON.stringify(craftedOutputs));
    check((await call('ae.storage.get', { handle: net, resource: blankKey })).stored === 63, 'blank pattern was not consumed');

    const patList = await call('ae.patterns.list', { handle: net });
    check(patList.patterns.length === 1 && patList.patterns[0].type === 'crafting' && patList.patterns[0].valid === true, 'patterns.list mismatch');
    const patFiltered = await call('ae.patterns.list', { handle: net, query: 'planks' });
    check(patFiltered.patterns.length === 1, 'patterns.list query planks failed');

    const planOk = await call('ae.craft.plan', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    log('ae.craft.plan ' + JSON.stringify(planOk));
    check(planOk.feasible === true && planOk.bytes > 0, 'AE plan not feasible');
    const planLogs = planOk.plan ? planOk.plan.find((p) => p.item === 'minecraft:log') : null;
    const expectedCrafts = Math.ceil(4 / plankPerCraft);
    check(planLogs && planLogs.count === expectedCrafts, 'expected plan to consume ' + expectedCrafts + ' logs, got ' + JSON.stringify(planOk.plan));

    const order1 = await call('ae.craft.order', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    log('ae.craft.order ' + JSON.stringify(order1));
    check(order1.jobId && order1.cpu && /^k-/.test(order1.cpu.id), 'bad order response');
    let finalStatus = null;
    await waitForAsync(async () => {
      const st = await call('ae.craft.status', { jobId: order1.jobId });
      if (st.state === 'failed') fail('AE craft job failed: ' + JSON.stringify(st));
      if (st.state === 'done') { finalStatus = st; return true; }
      return false;
    }, 30000, 250, 'AE craft order done');
    log('AE craft done ' + JSON.stringify(finalStatus));
    await sleep(300);
    check((await call('ae.storage.get', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 } })).stored >= 4, 'crafted planks not in AE storage');
    const craftList1 = await call('ae.craft.list', { handle: net });
    check((craftList1.cpus || []).some((c) => c.id === order1.cpu.id), 'cpu missing from craft.list');
    check((craftList1.jobs || []).some((j) => j.jobId === order1.jobId && j.state === 'done'), 'job missing/done state wrong in craft.list');
    const ev1 = await call('events.poll', { after: 0, types: ['ae.craft.state'], limit: 100 });
    const jobEvents1 = ev1.events.filter((e) => e.data && e.data.jobId === order1.jobId);
    check(jobEvents1.some((e) => e.data.state === 'running') && jobEvents1.some((e) => e.data.state === 'done'), 'missing craft state events for done job');
    check(jobEvents1.every((e) => (e.handles || []).includes(net)), 'craft event missing network handle');

    // cancel a big order
    await cmd('/tea debug chest ' + EXT_BULK.join(' ') + ' minecraft:log 64');
    const bulkSearch = await call('search', { kind: 'chest', limit: 200 });
    const extBulk = bulkSearch.results.find((r) => nearPos(r, EXT_BULK));
    check(extBulk, 'bulk log chest not found');
    const bulkInj = await call('ae.storage.inject', { handle: net, from: { handle: extBulk.handle }, count: 64 });
    check(bulkInj.moved === 64, 'bulk log inject ' + JSON.stringify(bulkInj));
    const order2 = await call('ae.craft.order', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 * plankPerCraft * 8 });
    const cancelRes = await call('ae.craft.cancel', { jobId: order2.jobId });
    log('cancel ' + JSON.stringify(cancelRes));
    check(cancelRes.cancelled === true, 'cancel did not accept');
    let cancelledState = null;
    await waitForAsync(async () => {
      const st = await call('ae.craft.status', { jobId: order2.jobId });
      if (st.state === 'cancelled' || st.state === 'done') { cancelledState = st; return true; }
      return false;
    }, 15000, 150, 'job cancelled');
    check(cancelledState.state === 'cancelled', 'expected cancelled state, got ' + cancelledState.state);
    const ev2 = await call('events.poll', { after: 0, types: ['ae.craft.state'], limit: 200 });
    check(ev2.events.some((e) => e.data && e.data.jobId === order2.jobId && e.data.state === 'cancelled'), 'missing cancelled event');
    log('AE crafting order/cancel/status/list/events OK');

    // processing pattern with fluid output
    const procSpec = {
      type: 'processing',
      inputs: [{ kind: 'item', item: 'minecraft:coal', count: 1 }],
      outputs: [{ kind: 'fluid', fluid: 'water', amount: 250 }, { kind: 'item', item: 'minecraft:stick', count: 2 }],
      substitutes: true
    };
    const addedProc = await call('ae.patterns.add', { provider, spec: procSpec });
    log('added processing pattern ' + JSON.stringify(addedProc));
    check(addedProc.pattern && addedProc.pattern.type === 'processing' && addedProc.pattern.outputs.length === 2, 'processing pattern add failed');
    const procQuery = await call('ae.patterns.list', { handle: net, query: 'water' });
    check(procQuery.patterns.length === 1, 'patterns.list fluid query failed');
    const fluidPlan = await call('ae.craft.plan', { handle: net, resource: { kind: 'fluid', fluid: 'water' }, count: 500 });
    check(fluidPlan.feasible === true, 'fluid plan should be feasible: ' + JSON.stringify(fluidPlan));
    const removedProc = await call('ae.patterns.remove', { provider, slot: addedProc.slot });
    check(removedProc.removed && removedProc.removed.type === 'processing', 'remove processing pattern failed');

    const removedCraft = await call('ae.patterns.remove', { provider, slot: addedCraft.slot });
    check(removedCraft.removed && removedCraft.removed.type === 'crafting', 'remove crafting pattern failed');
    check((await call('ae.patterns.list', { handle: net })).patterns.length === 0, 'patterns not empty after removal');
    const infeasibleAfter = await call('ae.craft.plan', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    check(infeasibleAfter.feasible === false, 'plan should be infeasible after removing pattern');
    const storageAfterRemove = await call('ae.storage.list', { handle: net, limit: 200 });
    check(storageAfterRemove.resources.some((r) => r.kind === 'item' && r.nbtDigest), 'removed encoded pattern item not delivered to network storage');
    log('patterns add/list/query/remove OK');

    // --- part config list/get/update ---
    await cmd('/teadebug addpart 40 41 40 north level_emitter');
    const partList = await call('ae.part.list', { handle: net, limit: 200 });
    log('part.list ' + JSON.stringify(partList.parts.map((p) => ({ node: p.node, type: p.type, side: p.side, caps: p.capabilities }))));
    const ifacePart = partList.parts.find((p) => p.type === 'TileInterface' && p.capabilities.patternProvider);
    const busPart = partList.parts.find((p) => p.capabilities.oreFilter && p.capabilities.priority && p.side === 'up');
    const emitterPart = partList.parts.find((p) => p.capabilities.levelEmitter);
    check(ifacePart && busPart && emitterPart, 'expected configurable parts missing');

    const ifaceGet = await call('ae.part.get', { node: ifacePart.node });
    check(ifaceGet.capabilities && ifaceGet.capabilities.settings && ifaceGet.settings && ifaceGet.settingOptions, 'interface settings missing');
    check(Array.isArray(ifaceGet.filterSlots) && ifaceGet.filterSlots.length === 9, 'interface filterSlots length != 9');
    const filterPatch = new Array(ifaceGet.filterSlots.length).fill(null);
    filterPatch[0] = { kind: 'item', item: 'minecraft:diamond', count: 1 };
    const ifaceUpd = await call('ae.part.update', { node: ifacePart.node, priority: 5, filterSlots: filterPatch });
    check(ifaceUpd.priority === 5, 'priority update failed');
    check(ifaceUpd.filterSlots[0] && ifaceUpd.filterSlots[0].item === 'minecraft:diamond', 'filterSlots update failed');
    const settingName = Object.keys(ifaceGet.settings).find((k) => (ifaceGet.settingOptions[k] || []).some((v) => v !== ifaceGet.settings[k]));
    check(settingName, 'no toggleable interface setting found');
    const newSettingVal = ifaceGet.settingOptions[settingName].find((v) => v !== ifaceGet.settings[settingName]);
    const ifaceSet = await call('ae.part.update', { node: ifacePart.node, settings: { [settingName]: newSettingVal } });
    check(ifaceSet.settings[settingName] === newSettingVal, 'setting update failed');

    const busGet = await call('ae.part.get', { node: busPart.node });
    check(Array.isArray(busGet.filterSlots) && busGet.filterSlots.length === 63, 'storage bus filterSlots length != 63');
    const busUpd = await call('ae.part.update', { node: busPart.node, priority: 9, oreFilter: 'ingotGold' });
    check(busUpd.priority === 9 && busUpd.oreFilter === 'ingotGold', 'storage bus config update failed');

    const emitterGet = await call('ae.part.get', { node: emitterPart.node });
    check(emitterGet.levelEmitter && typeof emitterGet.levelEmitter.threshold === 'number', 'level emitter view missing');
    const emitterUpd = await call('ae.part.update', { node: emitterPart.node, levelEmitter: { threshold: 77 } });
    check(emitterUpd.levelEmitter.threshold === 77, 'level emitter threshold update failed');

    const badUpdate = await call('ae.part.update', { node: ifacePart.node, settings: { NOT_A_SETTING: 'X' } }).catch((e) => e);
    check(badUpdate && badUpdate.code === -32602, 'invalid setting should return -32602, got ' + JSON.stringify(badUpdate));
    log('part config list/get/update OK');

    log('ALL PASSED');
  } finally {
    try { rpc.close(); } catch (e) {}
    if (startedHere) await stopServer();
  }
}

main().catch((e) => {
  if (!/\[e2e\] FAIL/.test(String(e && e.message))) console.error('[e2e] ERROR: ' + (e && e.stack || e));
  process.exit(1);
});
