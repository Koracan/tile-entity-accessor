/**
 * @local/dsh-bea host plugin.
 *
 * Connects to the bea mod's WebSocket JSON-RPC endpoint, polls chat.next,
 * injects Minecraft chat messages into the shared QQ session through
 * qqbot.submitInbound, and provides the `bea` service used by mc_send_message.
 */
import { readFile } from 'node:fs/promises';

export const name = 'bea';
export const inject = ['qqbot'];

export const DEFAULT_URL = 'ws://127.0.0.1:25580/';
export const DEFAULT_SERVER_NAME = 'minecraft';
export const DEFAULT_POLL_TIMEOUT_TICKS = 100;
export const POLL_LIMIT = 8;
export const MIN_RECONNECT_DELAY_MS = 1000;
export const MAX_RECONNECT_DELAY_MS = 30000;
export const INJECT_RETRY_DELAY_MS = 5000;
export const REQUEST_TIMEOUT_MS = 30000;
export const RECENT_ID_LIMIT = 512;

function invalidBindError(input) {
  let shown;
  try {
    shown = JSON.stringify(input);
  } catch {
    shown = String(input);
  }
  return new Error(
    `invalid bea bind ${shown}: expected "group:<targetId>", "c2c:<targetId>", `
    + 'or { scope: "group"|"c2c", targetId: "<targetId>" }',
  );
}

/** Parse bind config into {scope, targetId}; empty values mean idle. */
export function parseBind(input) {
  if (input === undefined || input === null) return null;
  if (typeof input === 'string') {
    const value = input.trim();
    if (!value) return null;
    const sep = value.indexOf(':');
    if (sep <= 0) throw invalidBindError(input);
    const scope = value.slice(0, sep).trim();
    const targetId = value.slice(sep + 1).trim();
    if ((scope !== 'group' && scope !== 'c2c') || !targetId) throw invalidBindError(input);
    return { scope, targetId };
  }
  if (typeof input === 'object' && !Array.isArray(input)) {
    const scope = typeof input.scope === 'string' ? input.scope.trim() : '';
    const targetId = typeof input.targetId === 'string' ? input.targetId.trim() : '';
    if (!scope && !targetId) return null;
    if ((scope !== 'group' && scope !== 'c2c') || !targetId) throw invalidBindError(input);
    return { scope, targetId };
  }
  throw invalidBindError(input);
}

/** Normalize plugin config, applying defaults and validating values. */
export function parseConfig(input) {
  const raw = input && typeof input === 'object' && !Array.isArray(input) ? input : {};
  const url = typeof raw.url === 'string' && raw.url.trim() ? raw.url.trim() : DEFAULT_URL;
  let parsedUrl;
  try {
    parsedUrl = new URL(url);
  } catch {
    throw new Error(`invalid bea url: ${JSON.stringify(url)}`);
  }
  if (parsedUrl.protocol !== 'ws:' && parsedUrl.protocol !== 'wss:') {
    throw new Error(`invalid bea url protocol "${parsedUrl.protocol}" (expected ws: or wss:)`);
  }
  const token = typeof raw.token === 'string' && raw.token.length > 0 ? raw.token : undefined;
  const configPath = typeof raw.configPath === 'string' && raw.configPath.trim()
    ? raw.configPath.trim()
    : undefined;
  const bind = parseBind(raw.bind);
  const serverName = typeof raw.serverName === 'string' && raw.serverName.trim()
    ? raw.serverName.trim()
    : DEFAULT_SERVER_NAME;
  let pollTimeoutTicks = DEFAULT_POLL_TIMEOUT_TICKS;
  if (raw.pollTimeoutTicks !== undefined && raw.pollTimeoutTicks !== null) {
    const n = Number(raw.pollTimeoutTicks);
    if (!Number.isInteger(n) || n < 0) {
      throw new Error(`invalid bea pollTimeoutTicks: ${JSON.stringify(raw.pollTimeoutTicks)}`);
    }
    pollTimeoutTicks = n;
  }
  return { url, token, configPath, bind, serverName, pollTimeoutTicks };
}

/** Parse `S:token=...` from bea.cfg content; returns null when absent. */
export function parseBeaCfgToken(content) {
  if (typeof content !== 'string') return null;
  const lines = content.split(/\r?\n/);
  for (const line of lines) {
    const match = /^\s*S:token\s*=\s*(.*?)\s*$/.exec(line);
    if (!match) continue;
    let value = match[1];
    if (value.length >= 2 && ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'")))) {
      value = value.slice(1, -1);
    }
    return value || null;
  }
  return null;
}

/** Read the token from a bea.cfg file (called on every connection attempt). */
export async function readTokenFromConfig(filePath) {
  const content = await readFile(filePath, 'utf8');
  return parseBeaCfgToken(content);
}

/** Build the WebSocket URL with the token query parameter. */
export function buildWsUrl(baseUrl, token) {
  const url = new URL(baseUrl);
  if (token) url.searchParams.set('token', token);
  return url.toString();
}

export function redactSecrets(text, secrets = []) {
  let out = String(text);
  for (const secret of secrets) {
    if (!secret) continue;
    const variants = new Set([String(secret), encodeURIComponent(String(secret))]);
    for (const variant of variants) {
      if (variant) out = out.split(variant).join('***');
    }
  }
  return out.replace(/([?&]token=)[^&\s"']+/gi, '$1***');
}

export function redactUrl(rawUrl, secrets = []) {
  let out = String(rawUrl);
  try {
    const url = new URL(out);
    if (url.searchParams.has('token')) url.searchParams.set('token', '***');
    out = url.toString();
  } catch {
    // fall through to generic redaction
  }
  return redactSecrets(out, secrets);
}

/** Build the model-visible text for one Minecraft chat message. */
export function formatChatMessage(message, { serverName = DEFAULT_SERVER_NAME } = {}) {
  const server = serverName || DEFAULT_SERVER_NAME;
  const rawName = message && message.player && typeof message.player.name === 'string'
    ? message.player.name
    : '';
  const playerName = rawName.trim() ? rawName : '未知玩家';
  const text = message && typeof message.text === 'string'
    ? message.text
    : String(message && message.text !== undefined && message.text !== null ? message.text : '');
  let header = `[来源: Minecraft | 服务器 ${server} | 玩家 ${playerName}`;
  const pos = message && message.pos;
  if (pos && typeof pos === 'object') {
    if (pos.dim !== undefined && pos.dim !== null && pos.dim !== '') {
      header += ` | 维度 ${pos.dim}`;
    }
    if ([pos.x, pos.y, pos.z].every((v) => typeof v === 'number' && Number.isFinite(v))) {
      header += ` | 坐标 (${pos.x}, ${pos.y}, ${pos.z})`;
    }
  }
  header += ']';
  const hint = '（这是 Minecraft 公共聊天消息，不是 QQ 消息。回复请调用 mc_send_message；'
    + '只有确实要在 QQ 说话时才用 qqbot_send_message。最终回复不会自动发出。）';
  return `${header}\n${hint}\n${playerName}: ${text}`;
}

function errorMessage(error) {
  if (error instanceof Error) return error.message;
  if (typeof error === 'string') return error;
  try {
    return JSON.stringify(error);
  } catch {
    return String(error);
  }
}

function rawMessageText(data) {
  if (typeof data === 'string') return data;
  if (data instanceof ArrayBuffer) return new TextDecoder().decode(data);
  if (ArrayBuffer.isView(data)) return new TextDecoder().decode(data);
  return String(data);
}

export class BeaRpcError extends Error {
  constructor(method, error) {
    const code = error && error.code;
    const message = error && error.message !== undefined ? String(error.message) : 'unknown error';
    super(`bea RPC ${method} failed${code !== undefined ? ` (${code})` : ''}: ${message}`);
    this.name = 'BeaRpcError';
    this.code = code;
    this.data = error ? error.data : undefined;
  }
}

function createLogger(base, getSecrets) {
  const target = base && (typeof base === 'object' || typeof base === 'function') ? base : console;
  const fallback = console;
  const emit = (level, message) => {
    const secrets = typeof getSecrets === 'function' ? getSecrets() : [];
    const text = `bea: ${redactSecrets(message, secrets)}`;
    const method = typeof target[level] === 'function' ? target[level] : fallback[level];
    if (typeof method !== 'function') return;
    try {
      method.call(target, text);
    } catch {
      // Logging must never break the plugin.
    }
  };
  return {
    info: (message) => emit('info', message),
    warn: (message) => emit('warn', message),
    error: (message) => emit('error', message),
    debug: (message) => emit('debug', message),
  };
}

/**
 * bea service: WebSocket JSON-RPC client + chat.next poll loop.
 *
 * `connected` and `sendMessage(texts)` are the public surface used by tools;
 * the remaining methods are lifecycle hooks owned by the plugin context.
 */
export class BeaService {
  constructor(config, options = {}) {
    this.config = config;
    this.qqbot = options.qqbot;
    this.idleReason = options.idleReason;
    this.recentIdLimit = options.recentIdLimit ?? RECENT_ID_LIMIT;
    this.requestTimeoutMs = options.requestTimeoutMs ?? REQUEST_TIMEOUT_MS;
    this.minReconnectDelayMs = options.minReconnectDelayMs ?? MIN_RECONNECT_DELAY_MS;
    this.maxReconnectDelayMs = options.maxReconnectDelayMs ?? MAX_RECONNECT_DELAY_MS;
    this.injectRetryDelayMs = options.injectRetryDelayMs ?? INJECT_RETRY_DELAY_MS;
    this.pollRetryDelayMs = options.pollRetryDelayMs ?? INJECT_RETRY_DELAY_MS;
    this.WebSocketImpl = options.WebSocketImpl;
    this.setTimeoutFn = options.setTimeout ?? ((fn, ms) => setTimeout(fn, ms));
    this.clearTimeoutFn = options.clearTimeout ?? ((handle) => clearTimeout(handle));

    this.timers = new Set();
    this.sleepers = new Set();
    this.pending = new Map();
    this.recentIds = new Set();
    this.nextId = 1;
    this.connection = null;
    this.reconnectTimer = null;
    this.reconnectDelayMs = this.minReconnectDelayMs;
    this.connecting = false;
    this.started = false;
    this.stopped = true;
    this.currentToken = undefined;
    this.log = createLogger(options.logger ?? console, () => [this.config.token, this.currentToken]);
  }

  get connected() {
    return !!(this.connection && this.connection.connected);
  }

  start() {
    if (this.started) return;
    this.started = true;
    this.stopped = false;
    if (!this.config || !this.config.bind) {
      this.log.warn('bind is empty; not connecting (configure bind as "group:<targetId>" or "c2c:<targetId>")');
      return;
    }
    if (this.idleReason) {
      this.log.warn(`not connecting: ${this.idleReason}`);
      return;
    }
    if (!this.qqbot || typeof this.qqbot.submitInbound !== 'function') {
      this.log.warn('qqbot.submitInbound is unavailable; not connecting');
      return;
    }
    this.#launchConnect();
  }

  stop() {
    this.stopped = true;
    this.started = false;
    this.connecting = false;
    const conn = this.connection;
    this.connection = null;
    if (conn) {
      this.#detachSocket(conn);
      conn.connected = false;
      try {
        conn.ws.close();
      } catch {
        // already closed
      }
    }
    this.#rejectPending(null, new Error('bea client stopped'));
    this.#clearAllTimers();
    this.reconnectTimer = null;
  }

  async sendMessage(texts) {
    if (!Array.isArray(texts) || texts.length === 0) {
      throw new Error('bea.sendMessage: `texts` must be a non-empty array of strings');
    }
    for (const [index, text] of texts.entries()) {
      if (typeof text !== 'string' || text.trim().length === 0) {
        throw new Error(`bea.sendMessage: texts[${index}] must be a non-empty string`);
      }
    }
    if (!this.connected || !this.connection) throw this.#notConnectedError();
    const conn = this.connection;
    const results = [];
    for (const [index, text] of texts.entries()) {
      if (this.stopped || this.connection !== conn || !conn.connected) throw this.#notConnectedError();
      try {
        results.push(await this.#request(conn, 'chat.send', { text }));
      } catch (error) {
        const progress = index === 0 ? 'none delivered' : `${index}/${texts.length} delivered`;
        throw new Error(
          `bea.sendMessage: message ${index + 1}/${texts.length} failed (${progress}): ${errorMessage(error)}`,
        );
      }
    }
    return results;
  }

  #notConnectedError() {
    if (this.idleReason) return new Error(`bea is not connected: ${this.idleReason}`);
    if (!this.config || !this.config.bind) return new Error('bea is not connected: bind is not configured');
    return new Error('bea is not connected to the Minecraft server');
  }

  #launchConnect() {
    void this.#connect().catch((error) => {
      this.connecting = false;
      this.log.error(`connection setup failed: ${errorMessage(error)}`);
      if (!this.stopped && !this.connection) this.#scheduleReconnect(undefined, true);
    });
  }

  async #connect() {
    if (this.stopped || this.connection || this.connecting) return;
    this.connecting = true;
    try {
      let token = this.config.token;
      if (!token && this.config.configPath) {
        try {
          token = (await readTokenFromConfig(this.config.configPath)) || undefined;
        } catch (error) {
          this.log.warn(`could not read token from ${this.config.configPath}: ${errorMessage(error)}`);
        }
        if (this.stopped) return;
      }
      this.currentToken = token || undefined;
      const url = buildWsUrl(this.config.url, token);
      const displayUrl = redactUrl(url, [token]);
      const WebSocketCtor = this.WebSocketImpl ?? globalThis.WebSocket;
      if (typeof WebSocketCtor !== 'function') {
        this.log.error('WebSocket is not available in this Node runtime');
        return;
      }
      let ws;
      try {
        ws = new WebSocketCtor(url);
      } catch (error) {
        this.log.warn(`failed to open WebSocket to ${displayUrl}: ${errorMessage(error)}`);
        this.#scheduleReconnect(undefined, true);
        return;
      }
      const conn = { ws, connected: false, polling: false };
      this.connection = conn;
      ws.onopen = () => {
        if (this.stopped || this.connection !== conn) {
          try {
            ws.close();
          } catch {
            // already closed
          }
          return;
        }
        conn.connected = true;
        this.reconnectDelayMs = this.minReconnectDelayMs;
        this.log.info(`connected to ${displayUrl}`);
        this.#launchPoll(conn);
      };
      ws.onmessage = (event) => {
        if (this.connection === conn) this.#onMessage(conn, event);
      };
      ws.onerror = (event) => {
        if (this.connection !== conn) return;
        const detail = event && (event.message || (event.error && event.error.message));
        this.log.warn(`WebSocket error (${displayUrl})${detail ? `: ${detail}` : ''}`);
      };
      ws.onclose = (event) => {
        if (this.connection !== conn) return;
        this.connection = null;
        conn.connected = false;
        this.#rejectPending(conn, new Error('bea WebSocket connection closed'));
        const code = event && event.code;
        const reason = event && event.reason;
        const detail = [code !== undefined ? `code ${code}` : '', reason ? String(reason) : '']
          .filter(Boolean)
          .join(' ');
        this.log.warn(`disconnected from ${displayUrl}${detail ? ` (${detail})` : ''}`);
        if (!this.stopped) this.#scheduleReconnect(undefined, true);
      };
    } finally {
      this.connecting = false;
    }
  }

  #launchPoll(conn) {
    if (conn.polling) return;
    conn.polling = true;
    void this.#runPollLoop(conn)
      .catch((error) => {
        this.log.error(`poll loop failed: ${errorMessage(error)}`);
        if (this.connection === conn) {
          this.#disconnect(conn);
          if (!this.stopped) this.#scheduleReconnect(undefined, true);
        }
      })
      .finally(() => {
        conn.polling = false;
      });
  }

  async #runPollLoop(conn) {
    while (!this.stopped && this.connection === conn && conn.connected) {
      let batch;
      try {
        batch = await this.#request(conn, 'chat.next', {
          timeoutTicks: this.config.pollTimeoutTicks,
          limit: POLL_LIMIT,
        });
      } catch (error) {
        if (this.stopped || this.connection !== conn || !conn.connected) break;
        this.log.warn(`chat.next failed: ${errorMessage(error)}; retrying`);
        await this.#sleep(this.pollRetryDelayMs);
        continue;
      }
      if (this.stopped || this.connection !== conn || !conn.connected) break;
      const messages = batch && Array.isArray(batch.messages) ? batch.messages : [];
      if (messages.length === 0) continue;
      await this.#processMessages(conn, messages);
    }
  }

  async #processMessages(conn, messages) {
    const ackIds = [];
    const ackSeen = new Set();
    const queueAck = (id) => {
      const key = String(id);
      if (ackSeen.has(key)) return;
      ackSeen.add(key);
      ackIds.push(id);
    };
    for (const message of messages) {
      if (this.stopped || this.connection !== conn || !conn.connected) break;
      if (!message || typeof message !== 'object') continue;
      if (message.id === undefined || message.id === null) continue;
      const idKey = String(message.id);
      if (this.recentIds.has(idKey)) {
        queueAck(message.id);
        continue;
      }
      const text = formatChatMessage(message, { serverName: this.config.serverName });
      try {
        await this.qqbot.submitInbound({
          channel: 'minecraft',
          text,
          bind: this.config.bind,
          senderId: '',
        });
      } catch (error) {
        this.log.warn(`failed to inject Minecraft message ${idKey}: ${errorMessage(error)}; not acknowledging`);
        if (ackIds.length > 0 && this.connection === conn && conn.connected) {
          await this.#sendAck(conn, ackIds);
        }
        if (this.connection === conn) {
          this.#disconnect(conn);
          if (!this.stopped) {
            this.log.info(`will reconnect in ${this.injectRetryDelayMs}ms to retry unacknowledged messages`);
            this.#scheduleReconnect(this.injectRetryDelayMs, false);
          }
        }
        return;
      }
      if (this.stopped || this.connection !== conn) return;
      this.#rememberId(idKey);
      queueAck(message.id);
    }
    if (ackIds.length > 0 && this.connection === conn && conn.connected) {
      await this.#sendAck(conn, ackIds);
    }
  }

  async #sendAck(conn, ids) {
    try {
      await this.#request(conn, 'chat.ack', { ids });
    } catch (error) {
      this.log.warn(`chat.ack failed: ${errorMessage(error)}`);
    }
  }

  #rememberId(idKey) {
    if (this.recentIds.has(idKey)) this.recentIds.delete(idKey);
    this.recentIds.add(idKey);
    while (this.recentIds.size > this.recentIdLimit) {
      const oldest = this.recentIds.values().next().value;
      this.recentIds.delete(oldest);
    }
  }

  #onMessage(conn, event) {
    if (this.stopped || this.connection !== conn) return;
    let message;
    try {
      message = JSON.parse(rawMessageText(event && event.data));
    } catch {
      return;
    }
    if (!message || typeof message !== 'object') return;
    if (message.id === undefined || message.id === null) return;
    const entry = this.pending.get(message.id);
    if (!entry || entry.conn !== conn) return;
    if (message.error) entry.reject(new BeaRpcError(entry.method, message.error));
    else entry.resolve(message.result);
  }

  #request(conn, method, params) {
    return new Promise((resolve, reject) => {
      if (this.stopped || !conn || this.connection !== conn || !conn.connected) {
        reject(new Error('bea is not connected'));
        return;
      }
      const id = this.nextId++;
      const timeoutMs = method === 'chat.next'
        ? Math.max(this.requestTimeoutMs, this.config.pollTimeoutTicks * 50 + 5000)
        : this.requestTimeoutMs;
      const entry = { conn, method, timer: null, resolve: null, reject: null };
      const finish = () => {
        this.pending.delete(id);
        if (entry.timer) {
          this.#clearTimer(entry.timer);
          entry.timer = null;
        }
      };
      entry.resolve = (value) => {
        finish();
        resolve(value);
      };
      entry.reject = (error) => {
        finish();
        reject(error);
      };
      entry.timer = this.#setTimer(() => {
        entry.timer = null;
        if (!this.pending.has(id)) return;
        entry.reject(new Error(`bea RPC timeout after ${timeoutMs}ms: ${method}`));
      }, timeoutMs);
      this.pending.set(id, entry);
      try {
        conn.ws.send(JSON.stringify({ jsonrpc: '2.0', id, method, params }));
      } catch (error) {
        entry.reject(new Error(`bea send failed: ${errorMessage(error)}`));
      }
    });
  }

  #rejectPending(conn, error) {
    for (const entry of [...this.pending.values()]) {
      if (conn && entry.conn !== conn) continue;
      entry.reject(error);
    }
  }

  #detachSocket(conn) {
    try {
      conn.ws.onopen = null;
      conn.ws.onmessage = null;
      conn.ws.onerror = null;
      conn.ws.onclose = null;
    } catch {
      // ignore
    }
  }

  #disconnect(conn) {
    if (this.connection === conn) this.connection = null;
    conn.connected = false;
    this.#detachSocket(conn);
    try {
      conn.ws.close();
    } catch {
      // already closed
    }
    this.#rejectPending(conn, new Error('bea WebSocket disconnected'));
  }

  #scheduleReconnect(delayMs, advanceBackoff) {
    if (this.stopped || this.reconnectTimer) return;
    const ms = delayMs === undefined ? this.reconnectDelayMs : Math.max(0, delayMs);
    if (delayMs === undefined && advanceBackoff) {
      this.reconnectDelayMs = Math.min(this.reconnectDelayMs * 2, this.maxReconnectDelayMs);
    }
    this.log.info(`reconnecting in ${ms}ms`);
    const timer = this.#setTimer(() => {
      if (this.reconnectTimer === timer) this.reconnectTimer = null;
      if (this.stopped) return;
      this.#launchConnect();
    }, ms);
    this.reconnectTimer = timer;
  }

  #setTimer(fn, ms) {
    const timer = { id: null, active: true };
    timer.id = this.setTimeoutFn(() => {
      timer.active = false;
      this.timers.delete(timer);
      fn();
    }, Math.max(0, ms));
    this.timers.add(timer);
    return timer;
  }

  #clearTimer(timer) {
    if (!timer) return;
    this.timers.delete(timer);
    if (!timer.active) return;
    timer.active = false;
    this.clearTimeoutFn(timer.id);
  }

  #sleep(ms) {
    return new Promise((resolve) => {
      const sleeper = { timer: null, resolve: null };
      sleeper.resolve = () => {
        this.sleepers.delete(sleeper);
        resolve();
      };
      sleeper.timer = this.#setTimer(() => {
        this.sleepers.delete(sleeper);
        resolve();
      }, ms);
      this.sleepers.add(sleeper);
    });
  }

  #clearAllTimers() {
    for (const sleeper of [...this.sleepers]) {
      this.sleepers.delete(sleeper);
      if (sleeper.timer) this.#clearTimer(sleeper.timer);
      sleeper.resolve();
    }
    for (const timer of [...this.timers]) this.#clearTimer(timer);
  }
}

export async function apply(ctx, config) {
  return applyWithDeps(ctx, config, {});
}

/** Same as apply(), with injectable dependencies for tests. */
export async function applyWithDeps(ctx, config, deps = {}) {
  const raw = config && typeof config === 'object' ? config : {};
  const baseLogger = deps.logger ?? (ctx && ctx.logger) ?? console;
  const log = createLogger(baseLogger, () => [typeof raw.token === 'string' ? raw.token : undefined]);
  let parsed;
  let configError;
  try {
    parsed = parseConfig(raw);
  } catch (error) {
    configError = error;
    parsed = {
      url: DEFAULT_URL,
      token: undefined,
      configPath: undefined,
      bind: null,
      serverName: DEFAULT_SERVER_NAME,
      pollTimeoutTicks: DEFAULT_POLL_TIMEOUT_TICKS,
    };
  }
  const get = typeof ctx.get === 'function' ? (key) => ctx.get(key) : (key) => ctx[key];
  const qqbot = get('qqbot');
  let idleReason;
  if (configError) {
    idleReason = `invalid config: ${configError.message}`;
    log.error(`${idleReason}; plugin is idle`);
  } else if (!parsed.bind) {
    idleReason = 'bind is empty';
    log.warn('bind is empty; plugin is idle and will not connect (set bind to "group:<targetId>" or "c2c:<targetId>")');
  } else if (!qqbot || typeof qqbot.submitInbound !== 'function') {
    idleReason = 'qqbot.submitInbound is unavailable';
    log.warn(`${idleReason}; plugin is idle and will not connect`);
  }
  const service = new BeaService(parsed, {
    ...deps,
    logger: baseLogger,
    qqbot,
    idleReason,
  });
  ctx.provide('bea', service);
  ctx.effect(() => {
    if (!idleReason) service.start();
    return () => service.stop();
  }, 'bea client');
}
