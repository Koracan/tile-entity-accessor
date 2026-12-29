#!/usr/bin/env node
// bea.mjs - Block Entity Accessor JSON-RPC CLI.
// Zero dependencies; requires Node >= 22 (global WebSocket).

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import process from 'node:process';

const DEFAULT_URL = 'ws://127.0.0.1:25580/';
const DEFAULT_TIMEOUT_MS = 180000;

const USAGE = [
  'Usage:',
  '  node bea.mjs info [options]',
  '  node bea.mjs call <method> [json | @file | -] [options]',
  '  node bea.mjs wait [options]',
  '',
  'Commands:',
  '  info                       Call session.info',
  '  call <method> [params]     Call any JSON-RPC method (params default {})',
  '                             params: inline JSON object, @file, or - for stdin',
  '  wait                       Call events.poll',
  '    --types a,b              Event types filter',
  '    --after SEQ              Return cached events with seq > SEQ (omit for new events)',
  '    --handles h1,h2          Handle filter (comma-separated or repeated)',
  '    --timeout-ticks N        Server-side wait in ticks (0 = no wait)',
  '    --limit N                Maximum events',
  '',
  'Options:',
  '  --url URL                  bea WebSocket URL (default ' + DEFAULT_URL + ')',
  '  --token TOKEN              Auth token (prefer --cfg / env / config files)',
  '  --cfg PATH                 bea.cfg; reads S:token=...',
  '  --timeout-ms N             Connect/RPC timeout in ms (default ' + DEFAULT_TIMEOUT_MS + ')',
  '  -h, --help                 Show this help',
  '',
  'Config precedence (per field): --url/--token > BEA_WS_URL/BEA_TOKEN >',
  '  --cfg/BEA_CFG > ./.bea.json > ~/.bea.json > default URL.',
  'JSON config: {"url":"ws://127.0.0.1:25580/","token":"..."}',
  '             or {"url":"...","cfg":"path/to/bea.cfg"} (reads S:token=...)',
  '',
  'Output: result JSON on stdout; errors as {"code","message","data"} JSON on stderr, exit 1.',
  'The token is never written to output or logs.',
].join('\n');

class CliError extends Error {
  constructor(code, message, data = null) {
    super(message);
    this.name = 'CliError';
    this.code = code;
    this.data = data;
  }
}

const isPlainObject = (v) => v !== null && typeof v === 'object' && !Array.isArray(v);

const VALUE_FLAGS = new Set([
  '--url', '--token', '--cfg', '--timeout-ms',
  '--types', '--after', '--handles', '--timeout-ticks', '--limit',
]);
const REPEATABLE_FLAGS = new Set(['--types', '--handles']);

function parseArgs(argv) {
  const flags = {};
  const values = {};
  const positionals = [];
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '-h' || arg === '--help') {
      flags.help = true;
      continue;
    }
    if (arg === '-' || !arg.startsWith('-')) {
      positionals.push(arg);
      continue;
    }
    if (!arg.startsWith('--')) {
      throw new CliError('E_USAGE', 'unknown option ' + arg, { option: arg });
    }
    let name = arg;
    let value;
    const eq = arg.indexOf('=');
    if (eq !== -1) {
      name = arg.slice(0, eq);
      value = arg.slice(eq + 1);
    }
    if (!VALUE_FLAGS.has(name)) {
      throw new CliError('E_USAGE', 'unknown option ' + name, { option: name });
    }
    if (value === undefined) {
      const next = argv[i + 1];
      if (next === undefined || next.startsWith('--')) {
        throw new CliError('E_USAGE', 'option ' + name + ' requires a value', { option: name });
      }
      value = argv[++i];
    }
    if (REPEATABLE_FLAGS.has(name)) {
      if (!values[name]) values[name] = [];
      for (const part of value.split(',')) {
        const trimmed = part.trim();
        if (trimmed) values[name].push(trimmed);
      }
    } else {
      flags[name.slice(2)] = value;
    }
  }
  return { flags, values, positionals };
}

function parseIntFlag(flags, name, min) {
  if (flags[name] === undefined) return undefined;
  const raw = flags[name];
  if (!/^\d+$/.test(raw)) {
    throw new CliError('E_USAGE', 'option --' + name + ' must be an integer >= ' + min, { option: '--' + name });
  }
  const n = Number(raw);
  if (!Number.isSafeInteger(n) || n < min) {
    throw new CliError('E_USAGE', 'option --' + name + ' must be an integer >= ' + min, { option: '--' + name });
  }
  return n;
}

function readJsonConfig(file, required) {
  if (!fs.existsSync(file)) {
    if (required) throw new CliError('E_CONFIG', 'config file not found: ' + file, { path: file });
    return null;
  }
  let text;
  try {
    text = fs.readFileSync(file, 'utf8');
  } catch {
    throw new CliError('E_CONFIG', 'failed to read config file: ' + file, { path: file });
  }
  let parsed;
  try {
    parsed = JSON.parse(text);
  } catch {
    // Do not include the parser snippet: it could contain a token.
    throw new CliError('E_CONFIG', 'invalid JSON in config file: ' + file, { path: file });
  }
  if (!isPlainObject(parsed)) {
    throw new CliError('E_CONFIG', 'config file must contain a JSON object: ' + file, { path: file });
  }
  const out = {};
  if (parsed.url !== undefined) {
    if (typeof parsed.url !== 'string' || !parsed.url.trim()) {
      throw new CliError('E_CONFIG', 'config "url" must be a non-empty string: ' + file, { path: file });
    }
    out.url = parsed.url;
  }
  if (parsed.token !== undefined) {
    if (typeof parsed.token !== 'string') {
      throw new CliError('E_CONFIG', 'config "token" must be a string: ' + file, { path: file });
    }
    if (parsed.token) out.token = parsed.token;
  }
  const cfg = parsed.cfg !== undefined ? parsed.cfg : parsed.cfgPath;
  if (cfg !== undefined) {
    if (typeof cfg !== 'string' || !cfg.trim()) {
      throw new CliError('E_CONFIG', 'config "cfg" must be a non-empty path: ' + file, { path: file });
    }
    out.cfg = path.resolve(path.dirname(file), cfg);
  }
  return out;
}

function readBeaCfg(file) {
  if (!fs.existsSync(file)) {
    throw new CliError('E_CONFIG', 'bea.cfg not found: ' + file, { path: file });
  }
  let text;
  try {
    text = fs.readFileSync(file, 'utf8');
  } catch {
    throw new CliError('E_CONFIG', 'failed to read bea.cfg: ' + file, { path: file });
  }
  let token;
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    const match = /^S:token\s*=\s*(.*)$/.exec(line);
    if (!match) continue;
    const value = match[1].trim();
    if (value) token = value;
  }
  return token ? { token } : {};
}

function mergeConfig(target, source) {
  if (!source) return;
  if (typeof source.url === 'string' && source.url) target.url = source.url;
  if (typeof source.token === 'string' && source.token) target.token = source.token;
}

function applyJsonConfig(target, json, secrets) {
  if (!json) return;
  if (json.cfg) {
    const fromCfg = readBeaCfg(json.cfg);
    if (fromCfg.token) {
      secrets.add(fromCfg.token);
      target.token = fromCfg.token;
    }
  }
  if (json.token) secrets.add(json.token);
  mergeConfig(target, json);
}

function redactString(text, secrets) {
  let out = String(text);
  const variants = new Set();
  for (const secret of secrets) {
    if (typeof secret !== 'string' || !secret) continue;
    variants.add(secret);
    try { variants.add(encodeURIComponent(secret)); } catch { /* ignore */ }
    try { variants.add(encodeURI(secret)); } catch { /* ignore */ }
    try { variants.add(new URLSearchParams({ token: secret }).toString().slice('token='.length)); } catch { /* ignore */ }
  }
  const ordered = [...variants].filter(Boolean).sort((a, b) => b.length - a.length);
  for (const variant of ordered) out = out.split(variant).join('[REDACTED]');
  return out;
}

function redactValue(value, secrets) {
  if (typeof value === 'string') return redactString(value, secrets);
  if (Array.isArray(value)) return value.map((item) => redactValue(item, secrets));
  if (isPlainObject(value)) {
    const out = {};
    for (const [key, item] of Object.entries(value)) out[key] = redactValue(item, secrets);
    return out;
  }
  return value;
}

function redactUrlText(text, secrets) {
  return redactString(text, secrets).replace(/([?&]token=)[^&#\s]*/gi, '$1[REDACTED]');
}

function preseedSecretsFromArgv(argv, secrets) {
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--token' && i + 1 < argv.length && !argv[i + 1].startsWith('--')) {
      const value = argv[i + 1];
      if (value) secrets.add(value);
    } else if (arg.startsWith('--token=')) {
      const value = arg.slice('--token='.length);
      if (value) secrets.add(value);
    }
  }
}

function resolveConfig(parsed, secrets) {
  const flags = parsed.flags;
  const env = process.env;
  const config = {};

  let jsonCfgError;
  const applyJson = (json) => {
    try {
      applyJsonConfig(config, json, secrets);
    } catch (error) {
      if (!jsonCfgError) jsonCfgError = error;
    }
  };
  const homeConfig = readJsonConfig(path.join(os.homedir(), '.bea.json'), false);
  applyJson(homeConfig);

  const cwdConfig = readJsonConfig(path.resolve(process.cwd(), '.bea.json'), false);
  applyJson(cwdConfig);

  const cfgPath = flags.cfg !== undefined ? flags.cfg : (env.BEA_CFG || '');
  if (cfgPath) {
    const fromCfg = readBeaCfg(cfgPath);
    if (fromCfg.token) secrets.add(fromCfg.token);
    mergeConfig(config, fromCfg);
  }

  if (env.BEA_WS_URL && env.BEA_WS_URL.trim()) config.url = env.BEA_WS_URL;
  if (env.BEA_TOKEN) {
    secrets.add(env.BEA_TOKEN);
    config.token = env.BEA_TOKEN;
  }

  if (flags.url !== undefined) {
    if (!flags.url.trim()) throw new CliError('E_USAGE', 'option --url requires a non-empty value', { option: '--url' });
    config.url = flags.url;
  }
  if (flags.token !== undefined) {
    if (!flags.token) throw new CliError('E_USAGE', 'option --token requires a non-empty value', { option: '--token' });
    config.token = flags.token;
    secrets.add(flags.token);
  }

  const rawUrl = config.url || DEFAULT_URL;
  const token = config.token || '';
  if (!token && jsonCfgError) throw jsonCfgError;
  if (token) secrets.add(token);
  let url;
  try {
    url = new URL(rawUrl);
  } catch {
    throw new CliError('E_CONFIG', 'invalid WebSocket URL', { url: redactUrlText(rawUrl, secrets) });
  }
  const embedded = url.searchParams.get('token');
  if (embedded) secrets.add(embedded);
  if (url.protocol !== 'ws:' && url.protocol !== 'wss:') {
    throw new CliError('E_CONFIG', 'WebSocket URL must use ws:// or wss://', { url: redactUrlText(rawUrl, secrets) });
  }
  if (token) url.searchParams.set('token', token);
  const display = new URL(url.toString());
  display.searchParams.delete('token');
  return { url: url.toString(), displayUrl: display.toString() };
}

async function readStdin() {
  process.stdin.setEncoding('utf8');
  let text = '';
  for await (const chunk of process.stdin) text += chunk;
  return text;
}

async function parseParams(raw) {
  if (raw === undefined) return {};
  let text;
  let source;
  if (raw === '-') {
    source = 'stdin';
    text = await readStdin();
  } else if (raw.startsWith('@')) {
    const file = raw.slice(1);
    if (!file) throw new CliError('E_USAGE', 'params @file requires a path', { source: 'inline' });
    source = file;
    try {
      text = fs.readFileSync(file, 'utf8');
    } catch {
      throw new CliError('E_USAGE', 'failed to read params file: ' + file, { file });
    }
  } else {
    source = 'inline';
    text = raw;
  }
  if (!text.trim()) return {};
  let value;
  try {
    value = JSON.parse(text);
  } catch {
    throw new CliError('E_USAGE', 'params is not valid JSON', { source });
  }
  if (!isPlainObject(value)) {
    throw new CliError('E_USAGE', 'params must be a JSON object', { source });
  }
  return value;
}

function buildWaitParams(parsed) {
  const { flags, values } = parsed;
  const params = {};
  if (flags.after !== undefined) params.after = parseIntFlag(flags, 'after', 0);
  if (values['--types'] !== undefined) {
    if (values['--types'].length === 0) {
      throw new CliError('E_USAGE', 'option --types requires at least one value', { option: '--types' });
    }
    params.types = values['--types'];
  }
  if (values['--handles'] !== undefined) {
    if (values['--handles'].length === 0) {
      throw new CliError('E_USAGE', 'option --handles requires at least one value', { option: '--handles' });
    }
    params.handles = values['--handles'];
  }
  if (flags.limit !== undefined) params.limit = parseIntFlag(flags, 'limit', 1);
  if (flags['timeout-ticks'] !== undefined) params.timeoutTicks = parseIntFlag(flags, 'timeout-ticks', 0);
  return params;
}

function rejectWaitFlags(parsed) {
  const waitFlagNames = ['after', 'limit', 'timeout-ticks'];
  if (parsed.values['--types'] !== undefined || parsed.values['--handles'] !== undefined ||
      waitFlagNames.some((name) => parsed.flags[name] !== undefined)) {
    throw new CliError('E_USAGE', '--types/--handles/--after/--timeout-ticks/--limit are only valid with wait', null);
  }
}

function rpcCall({ url, displayUrl, method, params, timeoutMs }) {
  return new Promise((resolve, reject) => {
    let ws = null;
    let settled = false;
    let timer = null;
    const finish = (fn, value) => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      if (ws) {
        try { ws.close(); } catch { /* ignore */ }
      }
      fn(value);
    };
    timer = setTimeout(() => {
      finish(reject, new CliError('E_TIMEOUT', 'RPC "' + method + '" timed out after ' + timeoutMs + ' ms', { method, timeoutMs }));
    }, timeoutMs);
    try {
      ws = new WebSocket(url);
    } catch {
      clearTimeout(timer);
      settled = true;
      reject(new CliError('E_CONNECT', 'invalid WebSocket URL: ' + displayUrl, { method }));
      return;
    }
    ws.addEventListener('open', () => {
      if (settled) return;
      try {
        ws.send(JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }));
      } catch {
        finish(reject, new CliError('E_CONNECT', 'failed to send request to ' + displayUrl, { method }));
      }
    });
    ws.addEventListener('message', (ev) => {
      if (settled) return;
      let msg;
      try {
        msg = JSON.parse(typeof ev.data === 'string' ? ev.data : String(ev.data));
      } catch {
        return;
      }
      if (!msg || msg.id !== 1) return;
      if (msg.error && typeof msg.error === 'object') {
        const code = (typeof msg.error.code === 'number' || typeof msg.error.code === 'string') ? msg.error.code : 'E_RPC';
        const message = typeof msg.error.message === 'string' && msg.error.message ? msg.error.message : 'RPC error';
        const data = msg.error.data === undefined ? null : msg.error.data;
        finish(reject, new CliError(code, message, data));
      } else {
        finish(resolve, msg.result === undefined ? null : msg.result);
      }
    });
    ws.addEventListener('error', (ev) => {
      const detail = (ev && (ev.message || (ev.error && ev.error.message))) || '';
      finish(reject, new CliError('E_CONNECT', 'failed to connect to ' + displayUrl + (detail ? ': ' + detail : ''), { method }));
    });
    ws.addEventListener('close', (ev) => {
      if (settled) return;
      const detail = ev && ev.reason ? ': ' + ev.reason : '';
      finish(reject, new CliError('E_CONNECT', 'WebSocket closed before response from ' + displayUrl + detail, {
        method,
        closeCode: ev ? ev.code : null,
      }));
    });
  });
}

function errorPayload(err, secrets) {
  let code = 'E_INTERNAL';
  let message = 'unexpected error';
  let data = null;
  if (err instanceof CliError) {
    code = err.code;
    message = err.message;
    data = err.data === undefined ? null : err.data;
  } else if (err && typeof err === 'object') {
    if (typeof err.code === 'string' || typeof err.code === 'number') code = err.code;
    if (typeof err.message === 'string' && err.message) message = err.message;
    if (err.data !== undefined) data = err.data;
  }
  return {
    code,
    message: redactString(message, secrets),
    data: redactValue(data, secrets),
  };
}

function writeStream(stream, text) {
  return new Promise((resolve, reject) => {
    stream.write(text, (err) => {
      if (err) reject(err);
      else resolve();
    });
  });
}

async function main(argv, secrets) {
  const parsed = parseArgs(argv);
  const { flags, positionals } = parsed;
  if (flags.help) {
    await writeStream(process.stdout, USAGE + '\n');
    return 0;
  }
  const command = positionals[0];
  if (!command) {
    throw new CliError('E_USAGE', 'missing command (use --help for usage)', null);
  }
  if (command !== 'info' && command !== 'call' && command !== 'wait') {
    throw new CliError('E_USAGE', 'unknown command: ' + command, { command });
  }
  const timeoutMs = flags['timeout-ms'] !== undefined
    ? parseIntFlag(flags, 'timeout-ms', 1)
    : DEFAULT_TIMEOUT_MS;

  let method;
  let params;
  if (command === 'info') {
    if (positionals.length > 1) throw new CliError('E_USAGE', 'info takes no arguments', null);
    rejectWaitFlags(parsed);
    method = 'session.info';
    params = {};
  } else if (command === 'call') {
    if (positionals.length < 2) throw new CliError('E_USAGE', 'call requires <method>', null);
    if (positionals.length > 3) throw new CliError('E_USAGE', 'too many arguments for call', null);
    rejectWaitFlags(parsed);
    method = positionals[1];
    if (!method) throw new CliError('E_USAGE', 'call requires a non-empty method', null);
    params = await parseParams(positionals[2]);
  } else {
    if (positionals.length > 1) throw new CliError('E_USAGE', 'wait takes no positional arguments', null);
    method = 'events.poll';
    params = buildWaitParams(parsed);
  }

  const { url, displayUrl } = resolveConfig(parsed, secrets);
  const result = await rpcCall({ url, displayUrl, method, params, timeoutMs });
  const safeResult = redactValue(result, secrets);
  await writeStream(process.stdout, JSON.stringify(safeResult, null, 2) + '\n');
  return 0;
}

const secrets = new Set();
if (process.env.BEA_TOKEN) secrets.add(process.env.BEA_TOKEN);
preseedSecretsFromArgv(process.argv.slice(2), secrets);

let exitCode = 0;
try {
  exitCode = await main(process.argv.slice(2), secrets);
} catch (err) {
  exitCode = 1;
  const payload = errorPayload(err, secrets);
  try {
    await writeStream(process.stderr, JSON.stringify(payload) + '\n');
  } catch { /* ignore stderr failures */ }
}
process.exitCode = exitCode;
// Fail-safe if a WebSocket close handshake keeps the event loop alive.
setTimeout(() => process.exit(exitCode), 1000).unref();
