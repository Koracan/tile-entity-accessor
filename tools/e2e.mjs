import { spawn, execSync } from 'node:child_process';
import net from 'node:net';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const SERVER_DIR = path.join(ROOT, '.tmp', 'server');
const LOG_FILE = path.join(ROOT, '.tmp', 'e2e-server.log');
const TOKEN = 'e2e-token-1234567890';
const WS_PORT = 25580;
const JAR_SRC = path.join(ROOT, 'build', 'libs', 'bea-0.1.0.jar');
const JAR_DST = path.join(SERVER_DIR, 'mods', 'bea-0.1.0.jar');

const OVEN = [20, 40, 20];
const CHEST_A = [26, 40, 20];
const CHEST_B = [26, 40, 24];
const AE_POS = [40, 40, 40];

function log(msg) { console.log('[e2e] ' + msg); }
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }

function fail(msg) {
  console.error('[e2e] FAIL: ' + msg);
  try {
    const tail = fs.readFileSync(LOG_FILE, 'utf8').split('\n').slice(-60).join('\n');
    console.error('--- server log tail ---\n' + tail);
  } catch (e) { /* ignore */ }
  finish(1);
}

let serverProc = null;
let finished = false;
function finish(code) {
  if (finished) return;
  finished = true;
  try { if (serverProc && !serverProc.killed) { serverProc.stdin.write('stop\n'); } } catch (e) {}
  setTimeout(() => {
    try { if (serverProc && serverProc.exitCode === null) serverProc.kill(); } catch (e) {}
    process.exit(code);
  }, 4000);
}

async function main() {
  if (!fs.existsSync(JAR_SRC)) fail('missing mod jar ' + JAR_SRC);
  if (!fs.existsSync(SERVER_DIR)) fail('missing server dir ' + SERVER_DIR);
  fs.copyFileSync(JAR_SRC, JAR_DST);
  fs.writeFileSync(path.join(SERVER_DIR, 'config', 'bea.cfg'), [
    '# Configuration file',
    'debug {',
    '    B:enableTestCommands=true',
    '}',
    'server {',
    '    B:auditLog=true',
    '    S:bindAddress=127.0.0.1',
    '    I:port=' + WS_PORT,
    '    S:token=' + TOKEN,
    '}',
    ''
  ].join('\n'));
  fs.rmSync(path.join(SERVER_DIR, 'TestWorld'), { recursive: true, force: true });
  if (fs.existsSync(LOG_FILE)) fs.rmSync(LOG_FILE);
  const logStream = fs.createWriteStream(LOG_FILE);
  const java = process.env.BEA_JAVA || execSync('mise where java@25').toString().trim();
  const javaExe = path.join(java, 'bin', process.platform === 'win32' ? 'java.exe' : 'java');
  const args = ['-Xms2G', '-Xmx5G', '-Dfml.readTimeout=180', '-Duser.language=en', '@java9args.txt', '-jar', 'lwjgl3ify-forgePatches.jar', 'nogui'];
  log('starting server on port 25665...');
  serverProc = spawn(javaExe, args, { cwd: SERVER_DIR, stdio: ['pipe', 'pipe', 'pipe'] });
  let logBuf = '';
  const onData = (d) => { const s = d.toString(); logStream.write(s); logBuf += s; if (logBuf.length > 200000) logBuf = logBuf.slice(-100000); };
  serverProc.stdout.on('data', onData);
  serverProc.stderr.on('data', onData);
  serverProc.on('exit', (code) => { if (!finished) { log('server exited unexpectedly with ' + code); finish(1); } });
  await waitFor(() => logBuf.includes('Done ('), 480000, 1000, 'server Done');
  await waitTcp(25580, 180000);
  log('control server port open');
  await sleep(500);

  const rpc = new RpcClient('ws://127.0.0.1:' + WS_PORT + '/?token=' + TOKEN);
  await rpc.connect();
  const info = await rpc.call('session.info', {});
  log('session.info ' + JSON.stringify(info));
  if (info.protocolVersion !== 1) fail('bad protocolVersion');

  const cmd = async (c, waitMs = 1500) => { log('console: ' + c); serverProc.stdin.write(c + '\n'); await sleep(waitMs); };

  // --- setup world ---
  await cmd('/bea debug cokeoven ' + OVEN.join(' ') + ' north', 2000);
  await cmd('/bea debug chest ' + CHEST_A.join(' ') + ' minecraft:coal 64', 1000);
  await cmd('/bea debug chest ' + CHEST_B.join(' ') + ' minecraft:log 4', 1000);

  // --- find containers ---
  const chestSearch = await rpc.call('search', { kind: 'chest', limit: 50 });
  const chestA = chestSearch.results.find(r => r.pos.x === CHEST_A[0] && r.pos.y === CHEST_A[1] && r.pos.z === CHEST_A[2]);
  const chestB = chestSearch.results.find(r => r.pos.x === CHEST_B[0] && r.pos.y === CHEST_B[1] && r.pos.z === CHEST_B[2]);
  if (!chestA) fail('chest A not found: ' + JSON.stringify(chestSearch));
  if (!chestB) fail('chest B not found');
  log('chest A handle ' + chestA.handle + ', chest B handle ' + chestB.handle);
  let ovenHandle = null;
  await waitForAsync(async () => {
    const s = await rpc.call('search', { kind: 'multiblock', limit: 50 });
    const oven = s.results.find(r => r.pos.x === OVEN[0] && r.pos.y === OVEN[1] && r.pos.z === OVEN[2]);
    if (oven) { ovenHandle = oven.handle; return true; }
    return false;
  }, 10000, 500, 'coke oven in search');
  log('coke oven handle ' + ovenHandle);
  let ov = await rpc.call('inspect', { handle: ovenHandle });
  log('oven before: machine=' + JSON.stringify(ov.machine) + ' slots=' + JSON.stringify(ov.slots.map(s => ({ o: s.owner, i: s.index, r: s.role, item: s.item && s.item.display }))));
  await waitForAsync(async () => { ov = await rpc.call('inspect', { handle: ovenHandle }); return ov.machine && ov.machine.formed; }, 10000, 500, 'oven formed');

  // --- chest -> oven ---
  let tr = await rpc.call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 2 });
  log('transfer chest->oven: ' + JSON.stringify(tr));
  if (!(tr.moved === 2)) fail('expected moved 2 from chest to oven, got ' + JSON.stringify(tr));

  // --- wait for coke oven to finish using events.poll ---
  let lastSeq = (await rpc.call('events.poll', { after: 0, limit: 1 })).nextSeq || 0;
  let finishedOven = false;
  const deadline = Date.now() + 150000;
  let sawRunning = false;
  let iter = 0;
  while (Date.now() < deadline) {
    iter++;
    const poll = await rpc.call('events.poll', { after: lastSeq, types: ['machine.state'], handles: [ovenHandle], timeoutTicks: 100, limit: 100 });
    if (poll.events && poll.events.length > 0) {
      for (const ev of poll.events) {
        if (ev.data && ev.data.state) { if (ev.data.state.running) sawRunning = true; }
      }
    }
    lastSeq = poll.nextSeq;
    ov = await rpc.call('inspect', { handle: ovenHandle });
    const outItems = ov.slots.filter(s => s.item && s.role === 'output');
    if (iter % 50 === 0) { const info = await rpc.call('session.info', {}); log('iter ' + iter + ' gameTime=' + info.gameTime + ' progress=' + ov.machine.progress + '/' + ov.machine.maxProgress + ' running=' + ov.machine.running + ' events=' + (poll.events ? poll.events.length : 0)); }
    if (outItems.length > 0) { finishedOven = true; break; }
  }
  if (!finishedOven) { fail('coke oven did not finish in time; last inspect machine=' + JSON.stringify(ov.machine)); return; }
  log('oven finished, sawRunning=' + sawRunning + ', output slots=' + JSON.stringify(ov.slots.filter(s => s.item).map(s => ({ r: s.role, item: s.item }))));

  // --- oven -> chest ---
  tr = await rpc.call('transfer', { from: { handle: ovenHandle, role: 'output' }, to: { handle: chestA.handle, role: 'all' } });
  log('transfer oven->chest: ' + JSON.stringify(tr));
  if (!(tr.moved >= 1)) fail('expected coke moved to chest');
  let ch = await rpc.call('inspect', { handle: chestA.handle });
  const cokeStack = ch.slots.map(s => s.item).filter(Boolean).find(i => /coke/i.test(i.display || ''));
  log('chest A items after: ' + JSON.stringify(ch.slots.map(s => s.item).filter(Boolean)));
  if (!cokeStack) fail('no coke found in chest after transfer');

  // --- one more transfer chest -> oven (reverse direction still works) ---
  tr = await rpc.call('transfer', { from: { handle: chestA.handle, role: 'all' }, to: { handle: ovenHandle, role: 'input' }, item: 'minecraft:coal', count: 1 });
  log('transfer coal 1 back into oven: ' + JSON.stringify(tr));
  if (!(tr.moved === 1)) fail('expected 1 coal into oven');

  // --- recursive crafting ---
  const plan = await rpc.call('craft.plan', { item: 'minecraft:stick', count: 4 });
  log('craft.plan ' + JSON.stringify(plan).slice(0, 600));
  if (!plan.feasible) fail('craft plan not feasible');
  if (!plan.steps || plan.steps.length < 2) fail('expected recursive plan with >= 2 steps');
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
  const sticks = ch.slots.map(s => s.item).filter(Boolean).filter(i => i.item === 'minecraft:stick').reduce((a, i) => a + i.count, 0);
  log('chest B items after crafting: ' + JSON.stringify(ch.slots.map(s => s.item).filter(Boolean)));
  if (sticks < 4) fail('expected >=4 sticks in chest B, got ' + sticks);

  // --- GT machine recipe plan (coke oven map indexed from the loaded multiblock) ---
  const cokePlan = await rpc.call('craft.plan', { item: 'Railcraft:fuel.coke', count: 2 });
  log('coke craft.plan ' + JSON.stringify(cokePlan).slice(0, 900));
  if (!cokePlan.feasible) fail('coke oven machine recipe plan is not feasible');
  if (!cokePlan.steps.some(st => st.kind === 'machine')) fail('expected a machine step for coke');

  // --- AE view ---
  await cmd('/beadebug setup ' + AE_POS.join(' '), 3000);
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
  log('ae.inspect summary: powered=' + inspected.powered + ' nodes=' + inspected.nodes.length + ' energy=' + JSON.stringify(inspected.energy) + ' storageTypes=' + inspected.storage.totalTypes + ' cpus=' + JSON.stringify(inspected.crafting));
  if (!(inspected.nodes.length > 0)) fail('AE network has no nodes');

  log('ALL PASSED');
  rpc.close();
  finish(0);
}

class RpcClient {
  constructor(url) { this.url = url; this.nextId = 1; this.pending = new Map(); this.ws = null; }
  connect() {
    return new Promise((resolve, reject) => {
      this.ws = new WebSocket(this.url);
      this.ws.onopen = () => resolve();
      this.ws.onerror = (e) => reject(new Error('ws error ' + (e.message || e)));
      this.ws.onclose = () => { for (const p of this.pending.values()) p.reject(new Error('ws closed')); this.pending.clear(); };
      this.ws.onmessage = (ev) => {
        let m; try { m = JSON.parse(ev.data); } catch (e) { return; }
        if (m.id !== undefined && this.pending.has(m.id)) {
          const p = this.pending.get(m.id); this.pending.delete(m.id);
          if (m.error) p.reject(new Error('rpc error ' + m.error.code + ': ' + m.error.message + ' ' + JSON.stringify(m.error.data || '')));
          else p.resolve(m.result);
        }
      };
    });
  }
  call(method, params, timeoutMs = 180000) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error('rpc timeout ' + method)); }, timeoutMs);
      this.pending.set(id, { resolve: (v) => { clearTimeout(timer); resolve(v); }, reject: (e) => { clearTimeout(timer); reject(e); } });
      this.ws.send(JSON.stringify({ jsonrpc: '2.0', id, method, params: params || {} }));
    });
  }
  close() { try { this.ws.close(); } catch (e) {} }
}

function waitTcp(port, timeoutMs) {
  const end = Date.now() + timeoutMs;
  return new Promise((resolve, reject) => {
    const tryOnce = () => {
      const sock = net.connect({ host: '127.0.0.1', port }, () => { sock.destroy(); resolve(); });
      sock.on('error', () => { sock.destroy(); if (Date.now() > end) reject(new Error('timeout waiting for tcp ' + port)); else setTimeout(tryOnce, 500); });
    };
    tryOnce();
  });
}
async function waitFor(pred, timeoutMs, intervalMs, label) {
  const end = Date.now() + timeoutMs;
  while (Date.now() < end) {
    if (pred()) return;
    await sleep(intervalMs);
  }
  fail('timeout waiting for ' + label);
}
async function waitForAsync(pred, timeoutMs, intervalMs, label) {
  const end = Date.now() + timeoutMs;
  let lastErr = null;
  while (Date.now() < end) {
    try { if (await pred()) return; } catch (e) { lastErr = e; }
    await sleep(intervalMs);
  }
  fail('timeout waiting for ' + label + (lastErr ? ' (' + lastErr.message + ')' : ''));
}

process.on('unhandledRejection', (e) => { fail('unhandled: ' + (e && e.stack || e)); });
main().catch((e) => fail(e && e.stack || String(e)));
