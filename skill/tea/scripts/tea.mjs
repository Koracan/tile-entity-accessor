#!/usr/bin/env node
// tea.mjs - Tile Entity Accessor JSON-RPC CLI.
// Zero dependencies; requires Node >= 22 (global WebSocket).

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import process from 'node:process';

const DEFAULT_URL = 'ws://127.0.0.1:25580/';
const DEFAULT_TIMEOUT_MS = 180000;

const USAGE = [
  'Usage:',
  '  node tea.mjs info [options]',
  '  node tea.mjs list [options]',
  '  node tea.mjs help <name> [options]',
  '  node tea.mjs call <method> [json | @file | -] [options]',
  '  node tea.mjs wait [options]',
  '',
  'Commands:',
  '  info                       Call session.info',
  '  list                       Call help.list and print the capability list',
  '    --group ID               Show only methods in one group',
  '    --search TEXT            Filter methods/types/concepts by text',
  '    --errors                 Also show the error code table',
  '  help <name>                Call help.get and print one method, type or concept',
  '    --include-types          Also print referenced type definitions',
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
  '  --url URL                  tea WebSocket URL (default ' + DEFAULT_URL + ')',
  '  --token TOKEN              Auth token (prefer --cfg / env / config files)',
  '  --cfg PATH                 tea.cfg; reads S:token=...',
  '  --timeout-ms N             Connect/RPC timeout in ms (default ' + DEFAULT_TIMEOUT_MS + ')',
  '  --json                     Print raw JSON instead of text for list/help',
  '  -h, --help                 Show this help',
  '',
  'Config precedence (per field): --url/--token > TEA_WS_URL/TEA_TOKEN >',
  '  --cfg/TEA_CFG > ./.tea.json > ~/.tea.json > default URL.',
  'JSON config: {"url":"ws://127.0.0.1:25580/","token":"..."}',
  '             or {"url":"...","cfg":"path/to/tea.cfg"} (reads S:token=...)',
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
  '--group', '--search',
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
    if (arg === '--json') {
      flags.json = true;
      continue;
    }
    if (arg === '--errors') {
      flags.errors = true;
      continue;
    }
    if (arg === '--include-types') {
      flags['include-types'] = true;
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

function readTeaCfg(file) {
  if (!fs.existsSync(file)) {
    throw new CliError('E_CONFIG', 'tea.cfg not found: ' + file, { path: file });
  }
  let text;
  try {
    text = fs.readFileSync(file, 'utf8');
  } catch {
    throw new CliError('E_CONFIG', 'failed to read tea.cfg: ' + file, { path: file });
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
    const fromCfg = readTeaCfg(json.cfg);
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
  const homeConfig = readJsonConfig(path.join(os.homedir(), '.tea.json'), false);
  applyJson(homeConfig);

  const cwdConfig = readJsonConfig(path.resolve(process.cwd(), '.tea.json'), false);
  applyJson(cwdConfig);

  const cfgPath = flags.cfg !== undefined ? flags.cfg : (env.TEA_CFG || '');
  if (cfgPath) {
    const fromCfg = readTeaCfg(cfgPath);
    if (fromCfg.token) secrets.add(fromCfg.token);
    mergeConfig(config, fromCfg);
  }

  if (env.TEA_WS_URL && env.TEA_WS_URL.trim()) config.url = env.TEA_WS_URL;
  if (env.TEA_TOKEN) {
    secrets.add(env.TEA_TOKEN);
    config.token = env.TEA_TOKEN;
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

function rejectHelpFlags(parsed) {
  if (parsed.flags.group !== undefined || parsed.flags.search !== undefined) {
    throw new CliError('E_USAGE', '--group/--search are only valid with list', null);
  }
  if (parsed.flags.errors) {
    throw new CliError('E_USAGE', '--errors is only valid with list', null);
  }
  if (parsed.flags.json) {
    throw new CliError('E_USAGE', '--json is only valid with list/help', null);
  }
}

function rejectIncludeTypes(parsed) {
  if (parsed.flags['include-types']) {
    throw new CliError('E_USAGE', '--include-types is only valid with help', null);
  }
}

function formatField(field, indent) {
  let type = String(field.type || '');
  if (Array.isArray(field.enum) && field.enum.length > 0) {
    type += '（' + field.enum.join(' | ') + '）';
  }
  let line = indent + field.name + ': ' + type + (field.required ? '（必填）' : '（可选）');
  if (Object.prototype.hasOwnProperty.call(field, 'default')) {
    line += ' 默认=' + JSON.stringify(field.default);
  }
  if (field.description) line += ' — ' + field.description;
  return line;
}

function appendReferencedTypes(lines, types) {
  if (!Array.isArray(types) || types.length === 0) return;
  lines.push('引用的类型:');
  for (const type of types) {
    lines.push('  ' + type.name + (type.description ? ' — ' + type.description : ''));
    for (const field of type.fields || []) lines.push(formatField(field, '    '));
  }
}

function renderHelp(entry) {
  if (!entry || typeof entry !== 'object') return JSON.stringify(entry, null, 2);
  const lines = [];
  if (entry.kind === 'method') {
    lines.push(entry.name + ' — ' + (entry.summary || ''));
    lines.push('分组: ' + entry.group + (entry.groupTitle ? '（' + entry.groupTitle + '）' : ''));
    lines.push('参数:');
    if (!Array.isArray(entry.params) || entry.params.length === 0) {
      lines.push('  无');
    } else {
      for (const param of entry.params) lines.push(formatField(param, '  '));
    }
    lines.push('返回: ' + (entry.result || ''));
    if (Array.isArray(entry.notes) && entry.notes.length > 0) {
      lines.push('说明:');
      for (const note of entry.notes) lines.push('- ' + note);
    }
    if (Array.isArray(entry.errors) && entry.errors.length > 0) {
      lines.push('错误码:');
      for (const error of entry.errors) {
        lines.push('  ' + error.code + (error.name ? ' ' + error.name : '') + (error.description ? ' — ' + error.description : ''));
      }
    }
    appendReferencedTypes(lines, entry.types);
    if (Array.isArray(entry.concepts) && entry.concepts.length > 0) {
      lines.push('相关概念（help <id> 查看正文）:');
      for (const concept of entry.concepts) lines.push('  ' + concept.id + ' — ' + concept.title);
    }
    return lines.join('\n');
  }
  if (entry.kind === 'type') {
    lines.push(entry.name + ' — ' + (entry.description || ''));
    lines.push('字段:');
    if (!Array.isArray(entry.fields) || entry.fields.length === 0) {
      lines.push('  无');
    } else {
      for (const field of entry.fields) lines.push(formatField(field, '  '));
    }
    appendReferencedTypes(lines, entry.types);
    return lines.join('\n');
  }
  if (entry.kind === 'concept') {
    lines.push(entry.title + '（' + entry.id + '）');
    lines.push('');
    for (const line of entry.markdown || []) lines.push(line);
    return lines.join('\n');
  }
  return JSON.stringify(entry, null, 2);
}

function normalizeList(data) {
  const groups = (Array.isArray(data.groups) ? data.groups : []).map((group) => ({
    id: Array.isArray(group) ? group[0] : String(group),
    title: Array.isArray(group) && group[1] !== undefined && group[1] !== null ? String(group[1]) : '',
  }));
  const methods = (Array.isArray(data.methods) ? data.methods : []).map((method) => ({
    name: Array.isArray(method) ? method[0] : String(method && method.name || ''),
    group: Array.isArray(method) ? method[1] : String(method && method.group || ''),
    brief: Array.isArray(method) && method[2] !== undefined && method[2] !== null ? String(method[2]) : '',
  }));
  const types = (Array.isArray(data.types) ? data.types : []).map((type) => Array.isArray(type)
    ? { name: type[0], description: type[1] !== undefined && type[1] !== null ? String(type[1]) : '' }
    : { name: String(type), description: '' });
  const concepts = (Array.isArray(data.concepts) ? data.concepts : []).map((concept) => ({
    id: Array.isArray(concept) ? concept[0] : String(concept),
    title: Array.isArray(concept) && concept[1] !== undefined && concept[1] !== null ? String(concept[1]) : '',
  }));
  const errors = (Array.isArray(data.errors) ? data.errors : []).map((error) => ({
    code: Array.isArray(error) ? error[0] : error && error.code,
    name: Array.isArray(error) && error[1] !== undefined && error[1] !== null ? String(error[1]) : '',
    description: Array.isArray(error) && error[2] !== undefined && error[2] !== null ? String(error[2]) : '',
  }));
  return { groups, methods, types, concepts, errors };
}

function renderList(data, flags) {
  const groupFilter = flags.group !== undefined ? String(flags.group) : null;
  const query = flags.search !== undefined ? String(flags.search).trim().toLowerCase() : '';
  const showErrors = Boolean(flags.errors);
  const matches = (text) => !query || String(text || '').toLowerCase().includes(query);
  const { groups, methods: allMethods, types: allTypes, concepts: allConcepts, errors: allErrors } = normalizeList(data);
  const groupTitles = new Map(groups.map((group) => [group.id, group.title]));
  const methods = allMethods.filter((method) => {
    if (groupFilter && method.group !== groupFilter) return false;
    if (!query) return true;
    return matches(method.name) || matches(method.brief) || matches(method.group) ||
      matches(groupTitles.get(method.group) || '');
  });
  const types = groupFilter ? [] : allTypes.filter((type) =>
    matches(type.name) || matches(type.description));
  const concepts = groupFilter ? [] : allConcepts.filter((concept) =>
    matches(concept.id) || matches(concept.title));
  const errors = allErrors.filter((error) =>
    matches(error.code) || matches(error.name) || matches(error.description));
  if (methods.length === 0 && types.length === 0 && concepts.length === 0 && !(showErrors && errors.length > 0)) {
    return '没有匹配的条目' + (groupFilter ? '（group=' + groupFilter + '）' : '');
  }
  const shownGroups = new Set(methods.map((method) => method.group));
  let header;
  if (groupFilter) {
    header = 'tea 协议 v' + data.protocolVersion + ' 分组 ' + groupFilter + ': ' + methods.length + ' 个方法';
  } else if (query) {
    header = 'tea 协议 v' + data.protocolVersion + ' 匹配: ' + methods.length + ' 个方法、' +
      types.length + ' 个类型、' + concepts.length + ' 个概念';
  } else {
    header = 'tea 协议 v' + data.protocolVersion + ': ' + methods.length + ' 个方法、' +
      types.length + ' 个类型、' + concepts.length + ' 个概念';
  }
  const lines = [header];
  for (const group of groups) {
    if (!shownGroups.has(group.id)) continue;
    const groupMethods = methods.filter((method) => method.group === group.id);
    lines.push('[' + group.id + '] ' + group.title);
    const width = Math.max(12, ...groupMethods.map((method) => method.name.length));
    for (const method of groupMethods) {
      lines.push('  ' + method.name.padEnd(width) + '  ' + method.brief);
    }
  }
  if (!groupFilter) {
    if (query) {
      if (types.length > 0) {
        lines.push('匹配的类型:');
        for (const type of types) lines.push('  ' + type.name + ' — ' + (type.description || ''));
      }
      if (concepts.length > 0) {
        lines.push('匹配的概念:');
        for (const concept of concepts) lines.push('  ' + concept.id + ' — ' + concept.title);
      }
    } else {
      if (allTypes.length > 0) {
        lines.push('公共类型（help <名称>）: ' + allTypes.map((type) => type.name).join(', '));
      }
      if (allConcepts.length > 0) {
        lines.push('概念主题（help <id>）: ' + allConcepts.map((concept) => concept.id).join(', '));
      }
    }
  }
  if (showErrors) {
    lines.push('错误码:');
    for (const error of errors) {
      lines.push('  ' + error.code + ' ' + error.name + (error.description ? ' — ' + error.description : ''));
    }
  } else if (!query && allErrors.length > 0) {
    lines.push('错误码: ' + allErrors.length + ' 个（list --errors 查看）');
  }
  lines.push('查看单项帮助: node scripts/tea.mjs help <方法名|类型名|概念id>');
  return lines.join('\n');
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
  if (command !== 'info' && command !== 'call' && command !== 'wait' && command !== 'list' && command !== 'help') {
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
    rejectHelpFlags(parsed);
    rejectIncludeTypes(parsed);
    method = 'session.info';
    params = {};
  } else if (command === 'call') {
    if (positionals.length < 2) throw new CliError('E_USAGE', 'call requires <method>', null);
    if (positionals.length > 3) throw new CliError('E_USAGE', 'too many arguments for call', null);
    rejectWaitFlags(parsed);
    rejectHelpFlags(parsed);
    rejectIncludeTypes(parsed);
    method = positionals[1];
    if (!method) throw new CliError('E_USAGE', 'call requires a non-empty method', null);
    params = await parseParams(positionals[2]);
  } else if (command === 'list') {
    if (positionals.length > 1) throw new CliError('E_USAGE', 'list takes no positional arguments', null);
    rejectWaitFlags(parsed);
    rejectIncludeTypes(parsed);
    method = 'help.list';
    params = { details: true };
  } else if (command === 'help') {
    if (positionals.length !== 2 || !positionals[1]) {
      throw new CliError('E_USAGE', 'help requires <method|type|concept>', null);
    }
    rejectWaitFlags(parsed);
    if (flags.group !== undefined || flags.search !== undefined || flags.errors) {
      throw new CliError('E_USAGE', '--group/--search/--errors are only valid with list', null);
    }
    method = 'help.get';
    params = { name: positionals[1] };
    if (flags['include-types']) params.includeTypes = true;
  } else {
    if (positionals.length > 1) throw new CliError('E_USAGE', 'wait takes no positional arguments', null);
    rejectHelpFlags(parsed);
    rejectIncludeTypes(parsed);
    method = 'events.poll';
    params = buildWaitParams(parsed);
  }

  const { url, displayUrl } = resolveConfig(parsed, secrets);
  const result = await rpcCall({ url, displayUrl, method, params, timeoutMs });
  const safeResult = redactValue(result, secrets);
  if (command === 'list' || command === 'help') {
    if (flags.json) {
      await writeStream(process.stdout, JSON.stringify(safeResult, null, 2) + '\n');
    } else {
      const text = command === 'list' ? renderList(safeResult, flags) : renderHelp(safeResult);
      await writeStream(process.stdout, redactString(text, secrets) + '\n');
    }
    return 0;
  }
  await writeStream(process.stdout, JSON.stringify(safeResult, null, 2) + '\n');
  return 0;
}

const secrets = new Set();
if (process.env.TEA_TOKEN) secrets.add(process.env.TEA_TOKEN);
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
