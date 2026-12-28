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

function log(msg) { console.log('[e2e] ' + msg); }
function fail(msg) {
  console.error('[e2e] FAIL: ' + msg);
  try {
    const tail = fs.readFileSync(LOG_FILE, 'utf8').split(/\r?\n/).slice(-80).join('\n');
    console.error('--- server log tail ---\n' + tail);
  } catch (e) { /* ignore */ }
  throw new Error(msg);
}
function check(cond, msg) { if (!cond) fail(msg); }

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
  return o.item === 'minecraft:planks' && (o.meta === -1 || (o.meta || 0) === 0);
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

  try {
    const info = await rpc.call('session.info', {});
    log('session.info ' + JSON.stringify(info));
    check(info.protocolVersion === 1, 'bad protocolVersion');

    // --- clean slate for the test positions and recipe pool ---
    await rpc.call('recipe.pool.clear', {});
    for (const p of [CHEST_A, CHEST_B]) await cmd('/bea debug clear ' + p.join(' '));
    await cmd('/bea debug cokeoven ' + OVEN.join(' ') + ' north');
    await cmd('/bea debug chest ' + CHEST_A.join(' ') + ' minecraft:coal 64');
    await cmd('/bea debug chest ' + CHEST_B.join(' ') + ' minecraft:log 4');

    // --- find containers ---
    const chestSearch = await rpc.call('search', { kind: 'chest', limit: 50 });
    const chestA = chestSearch.results.find((r) => r.pos.x === CHEST_A[0] && r.pos.y === CHEST_A[1] && r.pos.z === CHEST_A[2]);
    const chestB = chestSearch.results.find((r) => r.pos.x === CHEST_B[0] && r.pos.y === CHEST_B[1] && r.pos.z === CHEST_B[2]);
    check(chestA, 'chest A not found: ' + JSON.stringify(chestSearch));
    check(chestB, 'chest B not found');
    log('chest A handle ' + chestA.handle + ', chest B handle ' + chestB.handle);
    let ovenHandle = null;
    await waitForAsync(async () => {
      const s = await rpc.call('search', { kind: 'multiblock', limit: 50 });
      const oven = s.results.find((r) => r.pos.x === OVEN[0] && r.pos.y === OVEN[1] && r.pos.z === OVEN[2]);
      if (oven) { ovenHandle = oven.handle; return true; }
      return false;
    }, 10000, 500, 'coke oven in search');
    log('coke oven handle ' + ovenHandle);
    let ov = await rpc.call('inspect', { handle: ovenHandle });
    await waitForAsync(async () => {
      ov = await rpc.call('inspect', { handle: ovenHandle });
      return ov.machine && ov.machine.formed;
    }, 10000, 500, 'oven formed');

    // --- chest -> oven ---
    let tr = await rpc.call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 2 });
    log('transfer chest->oven: ' + JSON.stringify(tr));
    check(tr.moved === 2, 'expected moved 2 from chest to oven, got ' + JSON.stringify(tr));

    // --- wait for the coke oven to start, then fast-forward it via debug command ---
    let sawRunning = false;
    await waitForAsync(async () => {
      ov = await rpc.call('inspect', { handle: ovenHandle });
      if (ov.machine && ov.machine.running) { sawRunning = true; return true; }
      return false;
    }, 10000, 200, 'oven running');
    if (process.env.BEA_E2E_REALTIME) {
      await waitForAsync(async () => {
        ov = await rpc.call('inspect', { handle: ovenHandle });
        return ov.slots.some((s) => s.item && s.role === 'output');
      }, 150000, 1000, 'oven finish (realtime)');
    } else {
      await cmd('/bea debug finish ' + OVEN.join(' '));
      await waitForAsync(async () => {
        ov = await rpc.call('inspect', { handle: ovenHandle });
        return ov.slots.some((s) => s.item && s.role === 'output');
      }, 5000, 100, 'oven finish after fast-forward');
    }
    log('oven finished, sawRunning=' + sawRunning + ', output slots=' + JSON.stringify(ov.slots.filter((s) => s.item).map((s) => ({ r: s.role, item: s.item }))));

    // --- oven -> chest ---
    tr = await rpc.call('transfer', { from: { handle: ovenHandle, role: 'output' }, to: { handle: chestA.handle, role: 'all' } });
    log('transfer oven->chest: ' + JSON.stringify(tr));
    check(tr.moved >= 1, 'expected coke moved to chest');
    let ch = await rpc.call('inspect', { handle: chestA.handle });
    const cokeStack = ch.slots.map((s) => s.item).filter(Boolean).find((i) => /coke/i.test(i.display || ''));
    check(cokeStack, 'no coke found in chest after transfer: ' + JSON.stringify(ch.slots.map((s) => s.item).filter(Boolean)));

    // --- one more transfer chest -> oven ---
    tr = await rpc.call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 1 });
    log('transfer coal 1 back into oven: ' + JSON.stringify(tr));
    check(tr.moved === 1, 'expected 1 coal into oven');

    // --- favorite recipes and recursive crafting from the pool only ---
    const planksFind = await rpc.call('recipe.find', { item: 'minecraft:planks@0', limit: 200 });
    const planksRecipe = findPlankRecipe(planksFind);
    check(planksRecipe, 'no log->planks recipe found in recipe.find');
    const sticksFind = await rpc.call('recipe.find', { item: 'minecraft:stick', limit: 200 });
    const sticksRecipe = findStickRecipe(sticksFind);
    check(sticksRecipe, 'no planks->sticks recipe found in recipe.find');
    log('favorite recipes: ' + planksRecipe.id + ', ' + sticksRecipe.id);
    const add1 = await rpc.call('recipe.pool.add', { recipeId: planksRecipe.id });
    const add2 = await rpc.call('recipe.pool.add', { recipeId: sticksRecipe.id });
    check(add1.added && add2.added, 'pool.add failed: ' + JSON.stringify([add1, add2]));
    const poolList = await rpc.call('recipe.pool.list', {});
    log('recipe pool ' + JSON.stringify(poolList.recipes.map((r) => r.id)));

    const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
    log('craft.plan ' + JSON.stringify(plan).slice(0, 700));
    check(plan.feasible, 'craft plan not feasible: ' + JSON.stringify(plan.missing));
    check(plan.steps.length >= 2, 'expected recursive plan with >= 2 steps');
    const order = await rpc.call('craft.order', { item: 'minecraft:stick', count: 4, to: { handle: chestB.handle } });
    log('craft.order ' + JSON.stringify(order));
    let jobStatus = null;
    await waitForAsync(async () => {
      jobStatus = await rpc.call('job.status', { jobId: order.jobId });
      if (jobStatus.state === 'failed') fail('craft job failed: ' + JSON.stringify(jobStatus));
      return jobStatus.state === 'done';
    }, 20000, 500, 'craft job done');
    log('job status ' + JSON.stringify(jobStatus));
    ch = await rpc.call('inspect', { handle: chestB.handle });
    const sticks = ch.slots.map((s) => s.item).filter(Boolean).filter((i) => i.item === 'minecraft:stick').reduce((a, i) => a + i.count, 0);
    log('chest B items after crafting: ' + JSON.stringify(ch.slots.map((s) => s.item).filter(Boolean)));
    check(sticks >= 4, 'expected >=4 sticks in chest B, got ' + sticks);

    // Unfavorited recipes must not be usable for planning.
    await rpc.call('recipe.pool.clear', {});
    const emptyPlan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 }).catch((e) => ({ error: e.message }));
    check(emptyPlan && emptyPlan.error, 'craft.plan should fail with an empty favorite pool');
    log('empty pool plan rejected: ' + emptyPlan.error);

    // --- AE view ---
    await cmd('/beadebug setup ' + AE_POS.join(' '));
    let networks = [];
    await waitForAsync(async () => {
      const r = await rpc.call('ae.list', {});
      networks = r.networks || [];
      return networks.length > 0;
    }, 20000, 1000, 'AE network appear');
    log('ae.list ' + JSON.stringify(networks));
    const net = networks[0];
    let inspected = null;
    await waitForAsync(async () => {
      inspected = await rpc.call('ae.inspect', { handle: net.handle });
      return inspected && inspected.powered && inspected.storage && inspected.storage.totalTypes > 0;
    }, 20000, 1000, 'AE storage visible');
    log('ae.inspect summary: powered=' + inspected.powered + ' nodes=' + inspected.nodes.length + ' energy=' + JSON.stringify(inspected.energy) + ' storageTypes=' + inspected.storage.totalTypes);
    check(inspected.nodes.length > 0, 'AE network has no nodes');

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
