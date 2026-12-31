#!/usr/bin/env node
import { spawn, execSync, execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { RpcClient, token, tcpOpen, sleep, waitTcp } from './lib/rpc.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
export const SERVER_DIR = path.join(ROOT, '.tmp', 'server');
const LOG_FILE = path.join(ROOT, '.tmp', 'dev-server.log');
const PID_FILE = path.join(ROOT, '.tmp', 'dev-server.pid');
const BUILD_GRADLE = path.join(ROOT, 'build.gradle.kts');
const WS_PORT = Number(process.env.TEA_WS_PORT || 25581);
const GAME_PORT = 25665;

function log(msg) { console.log('[dev-server] ' + msg); }

function readModVersion() {
  let text;
  try {
    text = fs.readFileSync(BUILD_GRADLE, 'utf8');
  } catch (e) {
    throw new Error('cannot read ' + BUILD_GRADLE + ': ' + (e && e.message || e));
  }
  const match = text.match(/modVersion["']?\s*\]?\s*=\s*["']([^"']+)["']/);
  if (!match || !match[1]) throw new Error('cannot find modVersion in ' + BUILD_GRADLE);
  return match[1];
}

const MOD_VERSION = readModVersion();
const JAR_NAME = 'tea-' + MOD_VERSION + '.jar';
const JAR_SRC = path.join(ROOT, 'build', 'libs', JAR_NAME);
const JAR_DST = path.join(SERVER_DIR, 'mods', JAR_NAME);

function removeStaleModJars() {
  const modsDir = path.join(SERVER_DIR, 'mods');
  if (!fs.existsSync(modsDir)) return;
  for (const name of fs.readdirSync(modsDir)) {
    if (name !== JAR_NAME && /^tea-.*\.jar$/.test(name)) {
      fs.rmSync(path.join(modsDir, name), { force: true });
    }
  }
}

function writeConfig() {
  const cfg = [
    '# Configuration file',
    'debug {',
    '    B:enableTestCommands=true',
    '}',
    'server {',
    '    B:auditLog=true',
    '    S:bindAddress=127.0.0.1',
    '    I:port=' + WS_PORT,
    '    S:token=' + token(),
    '}',
    ''
  ].join('\n');
  fs.writeFileSync(path.join(SERVER_DIR, 'config', 'tea.cfg'), cfg);
}

function ensureTestServerPort() {
  const propsFile = path.join(SERVER_DIR, 'server.properties');
  if (!fs.existsSync(propsFile)) throw new Error('missing ' + propsFile);
  let props = fs.readFileSync(propsFile, 'utf8');
  const match = props.match(/^server-port=(\d+)/m);
  if (!match) {
    props += '\nserver-port=' + GAME_PORT + '\n';
  } else if (Number(match[1]) !== GAME_PORT) {
    if (Number(match[1]) === 25565) {
      throw new Error('refusing to run test server on 25565 (occupied by the real server); set server-port=25665 in server.properties');
    }
    props = props.replace(/^server-port=\d+/m, 'server-port=' + GAME_PORT);
  }
  fs.writeFileSync(propsFile, props);
}

function readPid() {
  try {
    const raw = fs.readFileSync(PID_FILE, 'utf8').trim();
    const pid = Number(raw);
    return Number.isFinite(pid) && pid > 0 ? pid : null;
  } catch (e) { return null; }
}

function pidAlive(pid) {
  if (!pid) return false;
  try { process.kill(pid, 0); return true; } catch (e) { return false; }
}

async function wsInfo(timeoutMs = 3000) {
  const rpc = new RpcClient('ws://127.0.0.1:' + WS_PORT + '/?token=' + encodeURIComponent(token()));
  try {
    await rpc.connect(1500);
    const info = await rpc.call('session.info', {}, timeoutMs);
    rpc.close();
    return info;
  } catch (e) {
    try { rpc.close(); } catch (ignored) {}
    return null;
  }
}

export async function startServer(opts = {}) {
  const fresh = !!opts.fresh;
  if (!fs.existsSync(JAR_SRC)) throw new Error('missing mod jar ' + JAR_SRC + ' (run scripts/gradle build)');
  if (!fs.existsSync(SERVER_DIR)) throw new Error('missing test server directory ' + SERVER_DIR);

  if (await tcpOpen('127.0.0.1', WS_PORT, 500)) {
    const info = await wsInfo(1000);
    if (!info) {
      throw new Error('control port ' + WS_PORT + ' is already in use; set TEA_WS_PORT to a free port');
    }
    if (!fresh) {
      log('already running on ws://127.0.0.1:' + WS_PORT + ' ' + JSON.stringify(info));
      return info;
    }
    await stopServer();
  }
  if (await tcpOpen('127.0.0.1', WS_PORT, 500)) {
    throw new Error('control port ' + WS_PORT + ' is still in use after stopping the test server');
  }
  if (await tcpOpen('127.0.0.1', GAME_PORT, 300)) {
    throw new Error('game port ' + GAME_PORT + ' is already in use');
  }

  removeStaleModJars();
  fs.copyFileSync(JAR_SRC, JAR_DST);
  writeConfig();
  ensureTestServerPort();
  fs.rmSync(path.join(ROOT, '.tmp', 'dev-server.log'), { force: true });
  if (fresh) {
    const worldDir = path.join(SERVER_DIR, 'TestWorld');
    if (fs.existsSync(worldDir)) fs.rmSync(worldDir, { recursive: true, force: true });
    fs.rmSync(path.join(SERVER_DIR, 'config', 'tea-pool.json'), { force: true });
    log('fresh test world and recipe pool');
  }

  const java = process.env.TEA_JAVA || execSync('mise where java@25').toString().trim();
  const javaExe = path.join(java, 'bin', process.platform === 'win32' ? 'java.exe' : 'java');
  const args = ['-Xms2G', '-Xmx5G', '-Dfml.readTimeout=180', '-Duser.language=en', '@java9args.txt', '-jar', 'lwjgl3ify-forgePatches.jar', 'nogui'];
  const outFd = fs.openSync(LOG_FILE, 'a');
  log('starting test server on game port ' + GAME_PORT + ', control port ' + WS_PORT + '...');
  const child = spawn(javaExe, args, {
    cwd: SERVER_DIR,
    detached: true,
    windowsHide: true,
    stdio: ['ignore', outFd, outFd],
  });
  child.unref();
  try { fs.closeSync(outFd); } catch (e) {}
  fs.writeFileSync(PID_FILE, String(child.pid));

  const deadline = Date.now() + 8 * 60 * 1000;
  let done = false;
  while (Date.now() < deadline) {
    if (!pidAlive(child.pid)) {
      throw new Error('test server process exited early; see ' + LOG_FILE);
    }
    let currentLog = '';
    try {
      currentLog = fs.readFileSync(LOG_FILE, 'utf8');
    } catch (e) { /* ignore */ }
    if (currentLog.includes('Failed to bind TEA WebSocket RPC') || currentLog.includes('FAILED TO BIND TO PORT')) {
      try {
        if (process.platform === 'win32') execFileSync('taskkill', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
        else process.kill(child.pid, 'SIGKILL');
      } catch (e) { /* ignore */ }
      throw new Error('test server failed to bind its ports; see ' + LOG_FILE);
    }
    if (!done) {
      try {
        done = currentLog.includes('Done (');
      } catch (e) { /* ignore */ }
    }
    if (done && await tcpOpen('127.0.0.1', WS_PORT, 300)) {
      const ready = await wsInfo(2000);
      if (ready) {
        log('ready pid=' + child.pid + ' ' + JSON.stringify(ready));
        return ready;
      }
    }
    await sleep(1000);
  }
  throw new Error('timeout waiting for test server readiness; see ' + LOG_FILE);
}

export async function stopServer(opts = {}) {
  const pid = readPid();
  if (!(await tcpOpen('127.0.0.1', WS_PORT)) && !pidAlive(pid)) {
    fs.rmSync(PID_FILE, { force: true });
    log('not running');
    return;
  }
  log('stopping test server' + (pid ? ' pid=' + pid : '') + '...');
  try {
    const rpc = new RpcClient('ws://127.0.0.1:' + WS_PORT + '/?token=' + encodeURIComponent(token()));
    await rpc.connect(1500);
    await rpc.call('debug.stop', {}, 5000).catch(() => {});
    rpc.close();
  } catch (e) { /* server may close before replying */ }
  const waitMs = opts.timeoutMs || 90000;
  const end = Date.now() + waitMs;
  while (Date.now() < end) {
    const portUp = await tcpOpen('127.0.0.1', WS_PORT, 300);
    if (!portUp && !pidAlive(pid)) break;
    await sleep(1000);
  }
  if (await tcpOpen('127.0.0.1', WS_PORT, 500) || pidAlive(pid)) {
    log('graceful stop timed out; killing process');
    if (pid) {
      try {
        if (process.platform === 'win32') execFileSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
        else process.kill(pid, 'SIGKILL');
      } catch (e) { /* ignore */ }
    }
  }
  fs.rmSync(PID_FILE, { force: true });
  log('stopped');
}

async function status() {
  const pid = readPid();
  const alive = pidAlive(pid);
  const portUp = await tcpOpen('127.0.0.1', WS_PORT, 500);
  const info = portUp ? await wsInfo(2000) : null;
  log('pid=' + (pid || 'none') + ' processAlive=' + alive + ' controlPortOpen=' + portUp + (info ? ' ' + JSON.stringify(info) : ''));
}

function logs(lines = 40) {
  if (!fs.existsSync(LOG_FILE)) { log('no log file yet'); return; }
  const all = fs.readFileSync(LOG_FILE, 'utf8').split(/\r?\n/);
  console.log(all.slice(-lines).join('\n'));
}

async function main() {
  const [cmd = 'status', ...rest] = process.argv.slice(2);
  if (cmd === 'start') {
    await startServer({ fresh: rest.includes('--fresh') });
  } else if (cmd === 'stop') {
    await stopServer();
  } else if (cmd === 'restart') {
    await stopServer();
    await startServer({ fresh: rest.includes('--fresh') });
  } else if (cmd === 'status') {
    await status();
  } else if (cmd === 'logs') {
    logs(Number(rest[0] || 40));
  } else {
    console.error('usage: node tools/dev-server.mjs start [--fresh] | stop | restart [--fresh] | status | logs [lines]');
    process.exit(2);
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => { console.error('[dev-server] ' + (e && e.stack || e)); process.exit(1); });
}
