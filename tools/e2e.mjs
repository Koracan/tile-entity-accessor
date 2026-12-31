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
function nearPos(r, p) {
  return r && Array.isArray(r.pos) && r.pos.length === 4
    && r.pos[1] === p[0] && r.pos[2] === p[1] && r.pos[3] === p[2];
}

const SIDES = new Set(['', 'down', 'up', 'north', 'south', 'east', 'west']);
function checkSide(side, label) {
  check(typeof side === 'string' && SIDES.has(side), 'bad ' + label + ' side ' + JSON.stringify(side));
}
function splitTokenSuffix(token) {
  check(typeof token === 'string' && token.length > 0, 'bad stack token ' + JSON.stringify(token));
  let body = token;
  let name = null;
  const bar = body.indexOf('|');
  if (bar !== -1) {
    name = body.slice(bar + 1);
    check(name.length > 0, 'empty inline name in token ' + JSON.stringify(token));
    body = body.slice(0, bar);
  }
  let chance = null;
  const q = body.indexOf('?');
  if (q !== -1) {
    const rawChance = body.slice(q + 1);
    check(/^(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?$/.test(rawChance), 'bad chance in token ' + JSON.stringify(token));
    chance = Number(rawChance);
    check(Number.isFinite(chance) && chance >= 0 && chance < 1, 'bad chance in token ' + JSON.stringify(token));
    body = body.slice(0, q);
  }
  let craftable = false;
  if (body.endsWith('+')) {
    craftable = true;
    body = body.slice(0, -1);
  }
  return { body, craftable, name, chance };
}
function parseItemToken(token) {
  const { body: rawBody, craftable, name, chance } = splitTokenSuffix(token);
  let body = rawBody;
  check(body.length > 0 && !body.startsWith('~'), 'bad item token ' + JSON.stringify(token));
  let digest = '';
  const bang = body.indexOf('!');
  if (bang !== -1) {
    digest = body.slice(bang + 1);
    body = body.slice(0, bang);
    check(digest.length > 0 && digest.indexOf('!') === -1, 'bad digest in token ' + JSON.stringify(token));
  }
  let count = 1;
  const star = body.indexOf('*');
  if (star !== -1) {
    const raw = body.slice(star + 1);
    check(/^\d+$/.test(raw), 'bad count in token ' + JSON.stringify(token));
    count = Number(raw);
    body = body.slice(0, star);
  }
  let meta = 0;
  const at = body.indexOf('@');
  if (at !== -1) {
    const raw = body.slice(at + 1);
    check(/^-?\d+$/.test(raw), 'bad meta in token ' + JSON.stringify(token));
    meta = Number(raw);
    body = body.slice(0, at);
  }
  check(body.length > 0 && body.indexOf('*') === -1 && body.indexOf('@') === -1 && body.indexOf('!') === -1,
    'bad item token ' + JSON.stringify(token));
  return { raw: token, item: body, meta, count, digest, craftable, name, chance };
}
function parseFluidToken(token) {
  const { body, craftable, name, chance } = splitTokenSuffix(token);
  check(body.startsWith('~'), 'bad fluid token ' + JSON.stringify(token));
  const star = body.lastIndexOf('*');
  check(star > 1, 'bad fluid token ' + JSON.stringify(token));
  const fluid = body.slice(1, star);
  const rawAmount = body.slice(star + 1);
  check(fluid.length > 0 && fluid.indexOf('*') === -1 && /^\d+$/.test(rawAmount), 'bad fluid token ' + JSON.stringify(token));
  return { raw: token, fluid, amount: Number(rawAmount), craftable, name, chance };
}
function itemIdentity(value) {
  const t = typeof value === 'string' ? parseItemToken(value) : value;
  return t.item + (t.meta !== 0 ? '@' + t.meta : '');
}
function recipeParts(view) {
  check(Array.isArray(view) && (view.length === 3 || view.length === 4), 'bad recipe view ' + JSON.stringify(view));
  const [id, inputs, outputs, meta] = view;
  check(typeof id === 'string' && id.length > 0, 'bad recipe id ' + JSON.stringify(id));
  check(Array.isArray(inputs) && Array.isArray(outputs), 'bad recipe inputs/outputs for ' + id);
  if (view.length === 4) {
    check(meta !== null && typeof meta === 'object' && !Array.isArray(meta) && Object.keys(meta).length > 0,
      'bad recipe meta for ' + id + ': ' + JSON.stringify(meta));
  }
  return { id, inputs, outputs, meta: meta || {} };
}
function recipeKind(id) {
  return id.startsWith('vanilla:') ? 'vanilla' : id.startsWith('gt:') ? 'gt' : 'other';
}
function normalizeIngredient(input) {
  if (typeof input === 'string') return { count: 1, options: [input], consumed: true };
  check(Array.isArray(input) && (input.length === 2 || input.length === 3), 'bad ingredient ' + JSON.stringify(input));
  const count = input[0];
  check(Number.isInteger(count) && count > 0, 'bad ingredient count ' + JSON.stringify(input));
  const rawOptions = input[1];
  const options = typeof rawOptions === 'string' ? [rawOptions] : rawOptions;
  check(Array.isArray(options) && options.length >= 1 && options.every((o) => typeof o === 'string'),
    'bad ingredient options ' + JSON.stringify(input));
  let consumed = true;
  if (input.length === 3) {
    check(input[2] === 0, 'bad ingredient consumed marker ' + JSON.stringify(input));
    consumed = false;
  }
  return { count, options, consumed };
}
function parseOptionToken(option) {
  check(typeof option === 'string' && option.length > 0, 'bad option token ' + JSON.stringify(option));
  if (option.startsWith('#')) {
    check(option.length > 1, 'bad ore option token ' + JSON.stringify(option));
    return { ore: option.slice(1) };
  }
  return parseItemToken(option);
}
function findPlankRecipe(result) {
  for (const view of result.recipes || []) {
    const recipe = recipeParts(view);
    if (recipeKind(recipe.id) !== 'vanilla') continue;
    if (!recipe.outputs.some((token) => {
      const output = parseItemToken(token);
      return output.item === 'minecraft:planks' && output.meta === 0;
    })) continue;
    if (recipe.inputs.length !== 1) continue;
    const input = normalizeIngredient(recipe.inputs[0]);
    if (input.count !== 1 || !input.consumed || input.options.length !== 1) continue;
    const option = parseOptionToken(input.options[0]);
    if (option.ore === undefined && option.item === 'minecraft:log' && option.meta === 0) return recipe;
  }
  return null;
}
function isPlanksOption(token) {
  const option = parseOptionToken(token);
  return option.ore === 'plankWood' ||
    (option.item === 'minecraft:planks' && (option.meta === -1 || option.meta === 0));
}
function findStickRecipe(result) {
  for (const view of result.recipes || []) {
    const recipe = recipeParts(view);
    if (recipeKind(recipe.id) !== 'vanilla') continue;
    if (!recipe.outputs.some((token) => {
      const output = parseItemToken(token);
      return output.item === 'minecraft:stick' && output.count >= 2;
    })) continue;
    if (recipe.inputs.length < 1) continue;
    const inputs = recipe.inputs.map(normalizeIngredient);
    if (inputs.reduce((n, input) => n + input.count, 0) > 2) continue;
    if (inputs.every((input) => input.options.some(isPlanksOption))) return recipe;
  }
  return null;
}
function parseNetworkPage(res) {
  check(res && typeof res === 'object', 'bad ae.network.get response');
  const network = res.network;
  check(network && typeof network === 'object', 'ae.network.get missing network');
  check(typeof network.h === 'string' && network.h.length > 0, 'bad network.h ' + JSON.stringify(network.h));
  check(typeof network.p === 'boolean', 'bad network.p ' + JSON.stringify(network.p));
  check(Array.isArray(network.e) && network.e.length === 4 && network.e.every((v) => typeof v === 'number'),
    'bad network.e ' + JSON.stringify(network.e));
  check(Array.isArray(network.c) && network.c.length === 3 && network.c.every((v) => Number.isInteger(v)),
    'bad network.c ' + JSON.stringify(network.c));
  if (res.dim !== undefined) check(Number.isInteger(res.dim), 'bad network dim ' + JSON.stringify(res.dim));
  check(Array.isArray(res.types) && res.types.every((t) => Array.isArray(t) && t.length === 2 &&
    typeof t[0] === 'string' && typeof t[1] === 'string'), 'bad network types palette ' + JSON.stringify(res.types));
  check(Array.isArray(res.nodes), 'bad network nodes ' + JSON.stringify(res.nodes));
  check(typeof res.truncated === 'boolean', 'bad network truncated ' + JSON.stringify(res.truncated));
  return res;
}
function networkPos(page, pos) {
  check(Array.isArray(pos), 'bad network pos ' + JSON.stringify(pos));
  if (page.dim !== undefined) {
    check(pos.length === 3 && pos.every((v) => Number.isInteger(v)), 'bad compact pos ' + JSON.stringify(pos));
    return { dim: page.dim, x: pos[0], y: pos[1], z: pos[2] };
  }
  check(pos.length === 4 && pos.every((v) => Number.isInteger(v)), 'bad full pos ' + JSON.stringify(pos));
  return { dim: pos[0], x: pos[1], y: pos[2], z: pos[3] };
}
function parseNetworkNode(page, tuple) {
  check(Array.isArray(tuple) && tuple.length === 7, 'bad node tuple ' + JSON.stringify(tuple));
  const [handle, pos, typeIndex, side, flags, status, links] = tuple;
  check(typeof handle === 'string' && handle.length > 0, 'bad node handle ' + JSON.stringify(handle));
  const parsedPos = networkPos(page, pos);
  check(Number.isInteger(typeIndex) && typeIndex >= 0 && typeIndex < page.types.length,
    'bad node typeIndex ' + JSON.stringify(tuple));
  const [type, name] = page.types[typeIndex];
  checkSide(side, 'node');
  check(typeof flags === 'string', 'bad node flags ' + JSON.stringify(flags));
  check(typeof status === 'string' && /^(?:|x|m|xm)$/.test(status), 'bad node status ' + JSON.stringify(status));
  check(Array.isArray(links), 'bad node links ' + JSON.stringify(links));
  const parsedLinks = links.map((link) => {
    check(Array.isArray(link) && (link.length === 3 || link.length === 4), 'bad link tuple ' + JSON.stringify(link));
    const target = link[0];
    if (Array.isArray(target)) {
      check(target.length === 2 && typeof target[0] === 'string' && target[0].length > 0,
        'bad link stub ref ' + JSON.stringify(target));
      networkPos(page, target[1]);
    } else {
      check(Number.isInteger(target) && target >= 0 && target < page.nodes.length,
        'bad link target index ' + JSON.stringify(link));
    }
    checkSide(link[1], 'link');
    check(typeof link[2] === 'boolean', 'bad link inScope ' + JSON.stringify(link));
    if (link.length === 4) check(Number.isInteger(link[3]), 'bad link channels ' + JSON.stringify(link));
    return { target, side: link[1], inScope: link[2], channels: link.length === 4 ? link[3] : null };
  });
  return { handle, pos: parsedPos, typeIndex, type, name, side, flags, status, links: parsedLinks };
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
      .map(parseItemToken)
      .filter((t) => t.item === item).reduce((a, t) => a + t.count, 0);
  };
  const fluidAmount = async (handle) => {
    const inv = await call('inspect', { handle });
    const port = (inv.fluidPorts || [])[0];
    return port && port.fluid ? parseFluidToken(port.fluid).amount : 0;
  };
  const findTankHandle = async (pos) => {
    const s = await call('search', { kind: 'any', limit: 500 });
    const r = (s.results || []).find((x) => nearPos(x, pos));
    check(r, 'tank not found at ' + pos.join(','));
    return r.handle;
  };
  const networkWater = async (net) => {
    const l = await call('ae.storage.list', { handle: net, channel: 'fluid', limit: 100 });
    check(Array.isArray(l.fluids), 'ae.storage.list missing fluids array');
    const w = l.fluids.map(parseFluidToken).find((t) => t.fluid === 'water');
    return w ? w.amount : 0;
  };

  try {
    const info = await call('session.info', {});
    log('session.info ' + JSON.stringify(info));
    check(info.protocolVersion === 6, 'bad protocolVersion ' + info.protocolVersion);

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
    // Coke oven, transfers, recipe-pool crafting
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
    const ovenOutputs = (ov.slots || []).filter((s) => s.role === 'output' && s.item).map((s) => parseItemToken(s.item));
    check(ovenOutputs.length > 0, 'oven finished without an output item: ' + JSON.stringify(ov.slots));

    tr = await call('transfer', { from: { handle: ovenHandle, role: 'output' }, to: { handle: chestA.handle, role: 'all' } });
    log('transfer oven->chest: ' + JSON.stringify(tr));
    check(tr.moved >= 1, 'expected coke moved to chest');
    let ch = await call('inspect', { handle: chestA.handle });
    const ovenOutputIds = new Set(ovenOutputs.map(itemIdentity));
    const cokeStack = (ch.slots || []).map((s) => parseItemToken(s.item)).find((t) => ovenOutputIds.has(itemIdentity(t)));
    check(cokeStack, 'no coke found in chest after transfer: ' + JSON.stringify(ch.slots));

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
    const sticksByOre = await call('recipe.find', { item: 'plankWood', direction: 'uses', kind: 'vanilla', limit: 200 });
    const oreRecipes = (sticksByOre.recipes || []).map(recipeParts);
    check(oreRecipes.length >= 1, 'recipe.find uses by ore name returned no recipes');
    check(Number.isInteger(sticksByOre.total) && sticksByOre.total >= oreRecipes.length && sticksByOre.limit === 200,
      'recipe.find uses by ore name paging mismatch: ' + JSON.stringify({ total: sticksByOre.total, limit: sticksByOre.limit }));
    const hasPlankWoodOre = (recipe) => recipeKind(recipe.id) === 'vanilla' && recipe.inputs.some((input) =>
      normalizeIngredient(input).options.some((token) => parseOptionToken(token).ore === 'plankWood'));
    const oreRecipe = oreRecipes.find(hasPlankWoodOre);
    check(oreRecipe, 'recipe.find uses by ore name returned no recipe with #plankWood input');
    const oreRecipeGet = await call('recipe.get', { recipeId: oreRecipe.id });
    const fetchedOreRecipe = recipeParts(oreRecipeGet && oreRecipeGet.recipe);
    check(fetchedOreRecipe.id === oreRecipe.id, 'recipe.get id mismatch: ' + JSON.stringify(fetchedOreRecipe.id));
    check(hasPlankWoodOre(fetchedOreRecipe), 'recipe.get did not preserve #plankWood input for ' + oreRecipe.id);
    log('favorite recipes: ' + planksRecipe.id + ', ' + sticksRecipe.id);
    const add1 = await call('recipe.pool.add', { recipeId: planksRecipe.id });
    const add2 = await call('recipe.pool.add', { recipeId: sticksRecipe.id });
    check(add1.added && add2.added, 'pool.add failed');
    const plan = await call('craft.plan', { item: 'minecraft:stick', count: 4 });
    log('craft.plan feasible=' + plan.feasible + ' steps=' + (plan.steps || []).length);
    check(plan.feasible, 'craft plan not feasible: ' + JSON.stringify(plan.missing));
    const planItem = parseItemToken(plan.item);
    check(planItem.item === 'minecraft:stick' && planItem.count === 4, 'craft.plan item token mismatch: ' + JSON.stringify(plan.item));
    check(plan.count === 4, 'craft.plan count mismatch: ' + JSON.stringify(plan.count));
    check(plan.missing === undefined, 'feasible craft.plan should omit missing: ' + JSON.stringify(plan.missing));
    check(Array.isArray(plan.steps) && plan.steps.length > 0, 'craft.plan steps missing: ' + JSON.stringify(plan.steps));
    for (const step of plan.steps) {
      check(Array.isArray(step) && (step.length === 4 || step.length === 5), 'bad craft.plan step ' + JSON.stringify(step));
      check(typeof step[0] === 'string' && step[0].length > 0, 'bad craft.plan step recipe id ' + JSON.stringify(step));
      check(Number.isInteger(step[1]) && step[1] > 0, 'bad craft.plan step crafts ' + JSON.stringify(step));
      check(Array.isArray(step[2]) && Array.isArray(step[3]), 'bad craft.plan step stacks ' + JSON.stringify(step));
      step[2].forEach(parseItemToken);
      step[3].forEach(parseItemToken);
      if (step.length === 5) check(Number.isInteger(step[4]) && step[4] !== 0, 'bad craft.plan step duration ' + JSON.stringify(step));
    }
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
    log('oven + recipe-pool crafting OK');

    // =====================================================================
    // AE: setup, topology, storage (items + fluids), patterns, crafting, config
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
    const page1 = parseNetworkPage(await call('ae.network.get', { handle: net, limit: 3 }));
    check(Array.isArray(page1.nodes) && page1.nodes.length === 3, 'expected 3 nodes on first page');
    check(page1.truncated === true && page1.nextCursor, 'expected truncated page 1');
    check(page1.network.c[0] >= 8, 'unexpected total node count ' + JSON.stringify(page1.network.c));
    const totalNodes = page1.network.c[0];
    const seenHandles = new Set();
    let cursor = null;
    let pageCount = 0;
    for (;;) {
      const page = cursor
        ? parseNetworkPage(await call('ae.network.get', { handle: net, limit: 3, cursor }))
        : page1;
      for (const tuple of page.nodes) {
        const n = parseNetworkNode(page, tuple);
        check(!seenHandles.has(n.handle), 'duplicate node across pages ' + n.handle);
        seenHandles.add(n.handle);
      }
      pageCount++;
      if (!page.nextCursor) {
        check(page.truncated === false, 'last page should not be truncated');
        break;
      }
      cursor = page.nextCursor;
      check(pageCount < 20, 'too many pages, cursor loop?');
    }
    check(seenHandles.size === totalNodes, 'paged nodes ' + seenHandles.size + ' != total ' + totalNodes);

    const boxScope = { box: { dim: 0, min: [40, 41, 40], max: [40, 41, 40] } };
    const scoped = parseNetworkPage(await call('ae.network.get', { handle: net, scope: boxScope, limit: 50 }));
    check(scoped.nodes.length >= 1, 'box scope returned no nodes');
    const scopedNodes = scoped.nodes.map((tuple) => parseNetworkNode(scoped, tuple));
    for (const n of scopedNodes) {
      check(n.pos.dim === 0 && n.pos.x === 40 && n.pos.y === 41 && n.pos.z === 40, 'node outside box scope: ' + JSON.stringify(n.pos));
    }
    const boundaryLinks = scopedNodes.flatMap((n) => n.links).filter((l) => l.inScope === false);
    check(boundaryLinks.length > 0, 'expected boundary link stubs outside box scope');

    const aroundScope = parseNetworkPage(await call('ae.network.get', {
      handle: net,
      scope: { around: { pos: posParam([40, 41, 40]), radius: 0 } },
      limit: 100
    }));
    const aroundNodes = aroundScope.nodes.map((tuple) => parseNetworkNode(aroundScope, tuple));
    check(aroundNodes.length >= 1 && aroundNodes.length < totalNodes, 'around radius 0 should be a strict local subset');
    for (const n of aroundNodes) {
      check(n.pos.dim === 0 && n.pos.x === 40 && n.pos.y === 41 && n.pos.z === 40, 'node outside radius 0: ' + JSON.stringify(n.pos));
    }
    const ifaceFiltered = parseNetworkPage(await call('ae.network.get', { handle: net, filter: { name: 'Interface' }, limit: 50 }));
    const ifaceNodes = ifaceFiltered.nodes.map((tuple) => parseNetworkNode(ifaceFiltered, tuple));
    check(ifaceNodes.length >= 1 && ifaceNodes.every((n) => (n.name || '').toLowerCase().includes('interface')), 'name filter failed');
    const resolved = await call('ae.network.resolve', { pos: posParam([40, 41, 40]) });
    check(resolved.handle === net, 'ae.network.resolve handle mismatch: ' + JSON.stringify(resolved.handle));
    if (resolved.dim !== undefined) check(Number.isInteger(resolved.dim), 'bad resolve dim ' + JSON.stringify(resolved.dim));
    check(Array.isArray(resolved.types) && resolved.types.every((t) => Array.isArray(t) && t.length === 2 &&
      typeof t[0] === 'string' && typeof t[1] === 'string'), 'bad resolve types ' + JSON.stringify(resolved.types));
    check(Array.isArray(resolved.nodes) && resolved.nodes.length >= 1, 'ae.network.resolve mismatch');
    for (const tuple of resolved.nodes) {
      check(Array.isArray(tuple) && tuple.length === 4, 'bad resolved node tuple ' + JSON.stringify(tuple));
      check(typeof tuple[0] === 'string' && tuple[0].length > 0, 'bad resolved node handle ' + JSON.stringify(tuple));
      const pos = networkPos(resolved, tuple[1]);
      check(pos.dim === 0 && pos.x === 40 && pos.y === 41 && pos.z === 40, 'resolved node pos mismatch: ' + JSON.stringify(tuple[1]));
      check(Number.isInteger(tuple[2]) && tuple[2] >= 0 && tuple[2] < resolved.types.length, 'bad resolved typeIndex ' + JSON.stringify(tuple));
      checkSide(tuple[3], 'resolved node');
    }
    log('topology scoping/paging/resolve OK');

    // --- storage read ---
    let storageAll = await call('ae.storage.list', { handle: net, channel: 'all', limit: 100 });
    check(Array.isArray(storageAll.items) && Array.isArray(storageAll.fluids), 'bad ae.storage.list shape: ' + JSON.stringify(storageAll));
    check(Array.isArray(storageAll.totalTypes) && storageAll.totalTypes.length === 2 &&
      storageAll.totalTypes.every((v) => Number.isInteger(v)), 'bad ae.storage.list totalTypes: ' + JSON.stringify(storageAll.totalTypes));
    const storageItems = storageAll.items.map(parseItemToken);
    const coalRes = storageItems.find((t) => t.item === 'minecraft:coal');
    const blankRes = storageItems.find((t) => /blank\s*pattern|空白样板/i.test(t.name || '')) ||
      storageItems.find((t) => t.count === 64 && /appliedenergistics2|appeng/i.test(t.item));
    check(coalRes && coalRes.count === 16, 'expected 16 coal in AE, got ' + JSON.stringify(coalRes));
    check(blankRes && blankRes.count === 64, 'expected 64 blank patterns in AE, got ' + JSON.stringify(blankRes));
    const blankKey = { kind: 'item', item: blankRes.item, meta: blankRes.meta };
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
    check(worldFluid.moved === 100 && worldFluid.fluid && parseFluidToken(worldFluid.fluid).fluid === 'water', 'world fluid transfer ' + JSON.stringify(worldFluid));
    check(await fluidAmount(tank3) === 200 && await fluidAmount(tank2) === 900, 'tank amounts after world fluid transfer wrong');
    log('fluid AE storage extract/inject OK');

    // --- patterns + AE crafting plan/order/status/list/cancel/events ---
    const providers = await call('ae.providers.list', { handle: net, limit: 100 });
    check(Array.isArray(providers.providers), 'bad ae.providers.list shape: ' + JSON.stringify(providers));
    if (providers.dim !== undefined) check(Number.isInteger(providers.dim), 'bad providers dim ' + JSON.stringify(providers.dim));
    for (const tuple of providers.providers) {
      check(Array.isArray(tuple) && tuple.length === 7, 'bad provider tuple ' + JSON.stringify(tuple));
      check(typeof tuple[0] === 'string' && tuple[0].length > 0, 'bad provider node ' + JSON.stringify(tuple));
      networkPos(providers, tuple[1]);
      checkSide(tuple[2], 'provider');
      check(typeof tuple[3] === 'string' && typeof tuple[4] === 'string', 'bad provider type/name ' + JSON.stringify(tuple));
      check(Number.isInteger(tuple[5]) && tuple[5] >= 0 && Number.isInteger(tuple[6]) && tuple[6] >= 0 && tuple[6] <= tuple[5],
        'bad provider size/used ' + JSON.stringify(tuple));
    }
    const ifaceProvider = providers.providers.find((tuple) => tuple[3] === 'TileInterface');
    check(ifaceProvider, 'no interface pattern provider found: ' + JSON.stringify(providers));
    check(ifaceProvider[5] >= 9, 'unexpected pattern slot size: ' + JSON.stringify(ifaceProvider));
    const provider = ifaceProvider[0];
    check((await call('ae.patterns.list', { handle: net })).patterns.length === 0, 'expected no patterns initially');

    const infeasibleBefore = await call('ae.craft.plan', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    check(infeasibleBefore.feasible === false, 'plan should be infeasible before adding pattern');

    const craftingInputs = [null, null, null, null, null, null, null, null, null];
    craftingInputs[0] = { kind: 'item', item: 'minecraft:log', meta: 0, count: 1 };
    const addedCraft = await call('ae.patterns.add', { provider, spec: { type: 'crafting', inputs: craftingInputs } });
    log('added crafting pattern ' + JSON.stringify(addedCraft));
    check(addedCraft.pattern && addedCraft.pattern.type === 'crafting' && addedCraft.pattern.valid === true, 'crafting pattern add failed');
    const craftedOutputs = addedCraft.pattern.outputs || [];
    const plankPerCraft = (craftedOutputs.map(parseItemToken).find((o) => o.item === 'minecraft:planks') || {}).count || 0;
    check(plankPerCraft >= 1, 'pattern has no planks output: ' + JSON.stringify(craftedOutputs));
    check((await call('ae.storage.get', { handle: net, resource: blankKey })).stored === 63, 'blank pattern was not consumed');

    const patList = await call('ae.patterns.list', { handle: net });
    check(patList.patterns.length === 1 && patList.patterns[0].type === 'crafting' && patList.patterns[0].valid === true, 'patterns.list mismatch');
    const patFiltered = await call('ae.patterns.list', { handle: net, query: 'planks' });
    check(patFiltered.patterns.length === 1, 'patterns.list query planks failed');

    const planOk = await call('ae.craft.plan', { handle: net, resource: { kind: 'item', item: 'minecraft:planks', meta: 0 }, count: 4 });
    log('ae.craft.plan ' + JSON.stringify(planOk));
    check(planOk.feasible === true && planOk.bytes > 0, 'AE plan not feasible');
    const planLogs = planOk.plan ? planOk.plan.map(parseItemToken).find((p) => p.item === 'minecraft:log') : null;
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
    check(Array.isArray(storageAfterRemove.items), 'bad ae.storage.list shape after remove: ' + JSON.stringify(storageAfterRemove));
    check(storageAfterRemove.items.map(parseItemToken).some((t) => t.digest.length > 0),
      'removed encoded pattern item not delivered to network storage');
    log('patterns add/list/query/remove OK');

    // --- part config list/get/update ---
    await cmd('/teadebug addpart 40 41 40 north level_emitter');
    const partList = await call('ae.part.list', { handle: net, limit: 200 });
    check(Array.isArray(partList.types) && partList.types.every((t) => Array.isArray(t) && t.length === 2 &&
      typeof t[0] === 'string' && typeof t[1] === 'string'), 'bad part.list types: ' + JSON.stringify(partList.types));
    check(Array.isArray(partList.parts), 'bad part.list parts: ' + JSON.stringify(partList));
    if (partList.dim !== undefined) check(Number.isInteger(partList.dim), 'bad part.list dim ' + JSON.stringify(partList.dim));
    const partEntries = partList.parts.map((tuple) => {
      check(Array.isArray(tuple) && tuple.length === 5, 'bad part tuple ' + JSON.stringify(tuple));
      const [node, pos, typeIndex, side, capabilities] = tuple;
      check(typeof node === 'string' && node.length > 0, 'bad part node ' + JSON.stringify(tuple));
      networkPos(partList, pos);
      check(Number.isInteger(typeIndex) && typeIndex >= 0 && typeIndex < partList.types.length,
        'bad part typeIndex ' + JSON.stringify(tuple));
      checkSide(side, 'part');
      check(Array.isArray(capabilities) && capabilities.every((c) => typeof c === 'string'),
        'bad part capabilities ' + JSON.stringify(tuple));
      const [type, name] = partList.types[typeIndex];
      return { node, pos, typeIndex, side, capabilities, type, name };
    });
    log('part.list ' + JSON.stringify(partEntries.map((p) => ({ node: p.node, type: p.type, side: p.side, caps: p.capabilities }))));
    const ifacePart = partEntries.find((p) => p.type === 'TileInterface' && p.capabilities.includes('patternProvider'));
    const busPart = partEntries.find((p) => p.capabilities.includes('oreFilter') && p.capabilities.includes('priority') && p.side === 'up');
    const emitterPart = partEntries.find((p) => p.capabilities.includes('levelEmitter'));
    check(ifacePart && busPart && emitterPart, 'expected configurable parts missing');

    const ifaceGet = await call('ae.part.get', { node: ifacePart.node });
    check(ifaceGet.capabilities && ifaceGet.capabilities.settings && ifaceGet.settings && ifaceGet.settingOptions, 'interface settings missing');
    check(Array.isArray(ifaceGet.filterSlots) && ifaceGet.filterSlots.length === 9, 'interface filterSlots length != 9');
    const filterPatch = new Array(ifaceGet.filterSlots.length).fill(null);
    filterPatch[0] = { kind: 'item', item: 'minecraft:diamond', count: 1 };
    const ifaceUpd = await call('ae.part.update', { node: ifacePart.node, priority: 5, filterSlots: filterPatch });
    check(ifaceUpd.priority === 5, 'priority update failed');
    check(ifaceUpd.filterSlots[0] && parseItemToken(ifaceUpd.filterSlots[0]).item === 'minecraft:diamond', 'filterSlots update failed');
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
