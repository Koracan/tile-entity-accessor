import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import {
  TeaService,
  applyWithDeps,
  formatChatMessage,
  parseConfig,
} from '../src/index.js';

class FakeWebSocket {
  static instances = [];

  static reset() {
    FakeWebSocket.instances = [];
  }

  constructor(url) {
    this.url = url;
    this.onopen = null;
    this.onmessage = null;
    this.onerror = null;
    this.onclose = null;
    this.sent = [];
    this.closed = false;
    FakeWebSocket.instances.push(this);
  }

  send(data) {
    if (this.closed) throw new Error('fake socket is closed');
    this.sent.push(JSON.parse(data));
  }

  close() {
    if (this.closed) return;
    this.closed = true;
    if (typeof this.onclose === 'function') this.onclose({ code: 1000, reason: '' });
  }

  open() {
    if (typeof this.onopen === 'function') this.onopen({});
  }

  message(payload) {
    if (typeof this.onmessage !== 'function') return;
    this.onmessage({ data: typeof payload === 'string' ? payload : JSON.stringify(payload) });
  }

  respond(id, result) {
    this.message({ jsonrpc: '2.0', id, result });
  }

  respondError(id, code, message, data) {
    const error = { code, message };
    if (data !== undefined) error.data = data;
    this.message({ jsonrpc: '2.0', id, error });
  }

  failConnection(code = 1006, reason = '') {
    this.closed = true;
    if (typeof this.onclose === 'function') this.onclose({ code, reason });
  }

  requests(method) {
    return this.sent.filter((request) => request.method === method);
  }
}

function createLoggerCapture() {
  const logs = [];
  const push = (level) => (...args) => {
    logs.push({ level, text: args.map((arg) => String(arg)).join(' ') });
  };
  return {
    logs,
    logger: { info: push('info'), warn: push('warn'), error: push('error'), debug: push('debug') },
  };
}

async function waitFor(predicate, label = 'condition', timeoutMs = 1500) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (await predicate()) return;
    await delay(2);
  }
  throw new Error(`timed out waiting for ${label}`);
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function createService(overrides = {}, options = {}) {
  const config = parseConfig({
    url: 'ws://example.test:25580/',
    token: 'secret-token-123',
    bind: 'group:g1',
    serverName: 'TestSrv',
    ...overrides,
  });
  const qqbot = options.qqbot ?? { submitInbound: async () => ({ sessionId: 's1', messageId: 'm1' }) };
  const logger = options.logger ?? createLoggerCapture().logger;
  const service = new TeaService(config, {
    qqbot,
    logger,
    WebSocketImpl: FakeWebSocket,
    requestTimeoutMs: 500,
    minReconnectDelayMs: 10,
    maxReconnectDelayMs: 30,
    injectRetryDelayMs: 5,
    pollRetryDelayMs: 5,
    ...options.deps,
  });
  return { service, qqbot, config };
}

function createFakeCtx({ logger, qqbot, tools } = {}) {
  const services = new Map();
  if (qqbot !== undefined) services.set('qqbot', qqbot);
  if (tools !== undefined) services.set('tools', tools);
  const disposers = [];
  const ctx = {
    logger,
    get(key) {
      return services.get(key);
    },
    provide(key, value) {
      services.set(key, value);
      return () => services.delete(key);
    },
    effect(execute) {
      const dispose = execute();
      disposers.push(dispose);
      return dispose;
    },
  };
  return { ctx, services, disposers };
}

const SAMPLE_MESSAGE = {
  id: 'm-1',
  seq: 1,
  time: 1730000000000,
  tick: 123456,
  player: { name: 'Steve', uuid: 'u-1' },
  pos: { dim: 0, x: 12.5, y: 64, z: -3.5 },
  text: '帮我看下箱子',
};

describe('TeaService WebSocket client', () => {
  it('connects with token, polls chat.next, injects and acks', async (t) => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    const injections = [];
    const qqbot = {
      async submitInbound(input) {
        injections.push(input);
        return { sessionId: 's1', messageId: 'm1' };
      },
    };
    const { service } = createService({ pollTimeoutTicks: 7 }, { qqbot, logger });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1, 'WebSocket creation');
    const ws = FakeWebSocket.instances[0];
    assert.equal(new URL(ws.url).searchParams.get('token'), 'secret-token-123');
    assert.equal(service.connected, false);

    ws.open();
    await waitFor(() => service.connected, 'connected state');
    await waitFor(() => ws.requests('chat.next').length === 1, 'first chat.next');
    const nextRequest = ws.requests('chat.next')[0];
    assert.equal(nextRequest.jsonrpc, '2.0');
    assert.equal(typeof nextRequest.id, 'number');
    assert.deepEqual(nextRequest.params, { timeoutTicks: 7, limit: 8 });

    ws.respond(nextRequest.id, { messages: [SAMPLE_MESSAGE], timedOut: false });
    await waitFor(() => injections.length === 1, 'submitInbound call');
    assert.deepEqual(injections[0], {
      channel: 'minecraft',
      text: formatChatMessage(SAMPLE_MESSAGE, { serverName: 'TestSrv' }),
      bind: { scope: 'group', targetId: 'g1' },
      senderId: '',
    });
    await waitFor(() => ws.requests('chat.ack').length === 1, 'chat.ack request');
    assert.deepEqual(ws.requests('chat.ack')[0].params, { ids: ['m-1'] });

    assert.ok(logs.some((entry) => entry.level === 'info' && entry.text.includes('connected')));
    assert.ok(logs.every((entry) => !entry.text.includes('secret-token-123')), 'token must be redacted in logs');
  });

  it('does not ack until submitInbound succeeds', async (t) => {
    FakeWebSocket.reset();
    const gate = deferred();
    let submits = 0;
    const qqbot = {
      async submitInbound() {
        submits += 1;
        await gate.promise;
        return { sessionId: 's1', messageId: 'm1' };
      },
    };
    const { service } = createService({}, { qqbot });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws = FakeWebSocket.instances[0];
    ws.open();
    await waitFor(() => ws.requests('chat.next').length === 1);
    ws.respond(ws.requests('chat.next')[0].id, { messages: [SAMPLE_MESSAGE], timedOut: false });
    await waitFor(() => submits === 1, 'submitInbound start');
    assert.equal(ws.requests('chat.ack').length, 0);

    gate.resolve();
    await waitFor(() => ws.requests('chat.ack').length === 1, 'delayed chat.ack');
    assert.deepEqual(ws.requests('chat.ack')[0].params, { ids: ['m-1'] });
  });

  it('does not ack on injection failure and reconnects to retry', async (t) => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    let fail = true;
    let attempts = 0;
    const injected = [];
    const qqbot = {
      async submitInbound(input) {
        attempts += 1;
        if (fail) throw new Error('QQ runtime is not ready');
        injected.push(input);
        return { sessionId: 's1', messageId: 'm1' };
      },
    };
    const { service } = createService({}, { qqbot, logger });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws1 = FakeWebSocket.instances[0];
    ws1.open();
    await waitFor(() => ws1.requests('chat.next').length === 1);
    ws1.respond(ws1.requests('chat.next')[0].id, { messages: [SAMPLE_MESSAGE], timedOut: false });
    await waitFor(() => attempts === 1, 'failed injection');
    assert.equal(ws1.requests('chat.ack').length, 0);
    assert.equal(ws1.closed, true);
    assert.equal(service.connected, false);
    assert.ok(logs.some((entry) => entry.level === 'warn' && entry.text.includes('not acknowledging')));

    await waitFor(() => FakeWebSocket.instances.length === 2, 'reconnect after injection failure');
    const ws2 = FakeWebSocket.instances[1];
    fail = false;
    ws2.open();
    await waitFor(() => ws2.requests('chat.next').length === 1);
    ws2.respond(ws2.requests('chat.next')[0].id, { messages: [SAMPLE_MESSAGE], timedOut: false });
    await waitFor(() => injected.length === 1, 'retry injection');
    await waitFor(() => ws2.requests('chat.ack').length === 1, 'ack after retry');
    assert.deepEqual(ws2.requests('chat.ack')[0].params, { ids: ['m-1'] });
    assert.equal(attempts, 2);
  });

  it('deduplicates recently processed message ids without re-injecting', async (t) => {
    FakeWebSocket.reset();
    const injectedTexts = [];
    const qqbot = {
      async submitInbound(input) {
        injectedTexts.push(input.text);
        return { sessionId: 's1', messageId: 'm1' };
      },
    };
    const { service } = createService({}, { qqbot });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws = FakeWebSocket.instances[0];
    ws.open();
    await waitFor(() => ws.requests('chat.next').length === 1);
    ws.respond(ws.requests('chat.next')[0].id, { messages: [SAMPLE_MESSAGE], timedOut: false });
    await waitFor(() => ws.requests('chat.ack').length === 1);
    ws.respond(ws.requests('chat.ack')[0].id, { acked: 1 });
    await waitFor(() => ws.requests('chat.next').length === 2, 'second chat.next');

    const second = { ...SAMPLE_MESSAGE, id: 'm-2', text: '第二条' };
    ws.respond(ws.requests('chat.next')[1].id, { messages: [SAMPLE_MESSAGE, second], timedOut: false });
    await waitFor(() => ws.requests('chat.ack').length === 2, 'second chat.ack');
    assert.equal(injectedTexts.length, 2);
    assert.equal(injectedTexts[0], formatChatMessage(SAMPLE_MESSAGE, { serverName: 'TestSrv' }));
    assert.equal(injectedTexts[1], formatChatMessage(second, { serverName: 'TestSrv' }));
    assert.deepEqual(ws.requests('chat.ack')[1].params, { ids: ['m-1', 'm-2'] });
  });

  it('sendMessage sends each text with chat.send and matches request ids', async (t) => {
    FakeWebSocket.reset();
    const { service } = createService();
    t.after(() => service.stop());

    await assert.rejects(service.sendMessage(['too early']), /not connected/);

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws = FakeWebSocket.instances[0];
    ws.open();
    await waitFor(() => service.connected);

    const resultPromise = service.sendMessage(['first', 'second']);
    await waitFor(() => ws.requests('chat.send').length === 1, 'first chat.send');
    const first = ws.requests('chat.send')[0];
    assert.deepEqual(first.params, { text: 'first' });
    // A response with a different id must not resolve the pending request.
    ws.message({ jsonrpc: '2.0', id: first.id + 999, result: { lines: 99, players: 99 } });
    ws.respond(first.id, { lines: 1, players: 2 });
    await waitFor(() => ws.requests('chat.send').length === 2, 'second chat.send');
    const second = ws.requests('chat.send')[1];
    assert.deepEqual(second.params, { text: 'second' });
    ws.respond(second.id, { lines: 2, players: 1 });
    const results = await resultPromise;
    assert.deepEqual(results, [
      { lines: 1, players: 2 },
      { lines: 2, players: 1 },
    ]);

    service.stop();
    await assert.rejects(service.sendMessage(['after stop']), /not connected/);
  });

  it('reports RPC errors and request timeouts clearly', async (t) => {
    FakeWebSocket.reset();
    const { service } = createService({}, { deps: { requestTimeoutMs: 30 } });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws = FakeWebSocket.instances[0];
    ws.open();
    await waitFor(() => service.connected);

    const failed = service.sendMessage(['bad']);
    await waitFor(() => ws.requests('chat.send').length === 1);
    ws.respondError(ws.requests('chat.send')[0].id, -32002, 'agentChat disabled');
    await assert.rejects(failed, /chat\.send failed \(-32002\): agentChat disabled/);

    const timedOut = service.sendMessage(['slow']);
    await waitFor(() => ws.requests('chat.send').length === 2);
    await assert.rejects(timedOut, /timeout after 30ms: chat\.send/);
    assert.equal(service.connected, true);
  });

  it('reconnects with capped exponential backoff and redacts the token', async (t) => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    const { service } = createService({}, {
      logger,
      deps: { minReconnectDelayMs: 10, maxReconnectDelayMs: 30, requestTimeoutMs: 500 },
    });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    const ws1 = FakeWebSocket.instances[0];
    ws1.open();
    await waitFor(() => service.connected);
    await waitFor(() => ws1.requests('chat.next').length === 1);

    ws1.failConnection(1006, 'gone');
    assert.equal(service.connected, false);
    assert.ok(logs.some((entry) => entry.text.includes('reconnecting in 10ms')));
    await waitFor(() => FakeWebSocket.instances.length === 2, 'first reconnect');
    const ws2 = FakeWebSocket.instances[1];
    ws2.failConnection(1006, 'gone');
    assert.ok(logs.some((entry) => entry.text.includes('reconnecting in 20ms')));
    await waitFor(() => FakeWebSocket.instances.length === 3, 'second reconnect');
    const ws3 = FakeWebSocket.instances[2];
    ws3.failConnection(1006, 'gone');
    assert.ok(logs.some((entry) => entry.text.includes('reconnecting in 30ms')));
    assert.ok(logs.every((entry) => !entry.text.includes('secret-token-123')), 'token must never be logged');
    assert.ok(logs.some((entry) => entry.text.includes('connected to') && entry.text.includes('token=')));
  });

  it('reads the token from configPath on each connection attempt', async (t) => {
    FakeWebSocket.reset();
    const dir = await mkdtemp(join(tmpdir(), 'tea-dsh-token-'));
    const cfgPath = join(dir, 'tea.cfg');
    t.after(() => rm(dir, { recursive: true, force: true }));
    await writeFile(cfgPath, 'server {\n    S:token=file-token-A\n}\n', 'utf8');

    const { logger, logs } = createLoggerCapture();
    const config = parseConfig({
      url: 'ws://example.test:25580/',
      configPath: cfgPath,
      bind: 'group:g1',
    });
    const service = new TeaService(config, {
      qqbot: { submitInbound: async () => ({}) },
      logger,
      WebSocketImpl: FakeWebSocket,
      requestTimeoutMs: 200,
      minReconnectDelayMs: 10,
      maxReconnectDelayMs: 30,
      injectRetryDelayMs: 5,
    });
    t.after(() => service.stop());

    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 1);
    assert.equal(new URL(FakeWebSocket.instances[0].url).searchParams.get('token'), 'file-token-A');
    service.stop();

    await writeFile(cfgPath, 'server {\n    S:token=file-token-B\n}\n', 'utf8');
    service.start();
    await waitFor(() => FakeWebSocket.instances.length === 2);
    assert.equal(new URL(FakeWebSocket.instances[1].url).searchParams.get('token'), 'file-token-B');
    assert.ok(logs.every((entry) => !entry.text.includes('file-token-A') && !entry.text.includes('file-token-B')));
  });

  it('falls back to a clear idle service when bind is empty', async () => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    const qqbot = { submitInbound: async () => ({}) };
    const { ctx, services, disposers } = createFakeCtx({ logger, qqbot });
    await applyWithDeps(ctx, { bind: '' }, { logger, WebSocketImpl: FakeWebSocket });
    const service = services.get('tea');
    assert.ok(service, 'tea service is still provided');
    assert.equal(FakeWebSocket.instances.length, 0);
    assert.ok(logs.some((entry) => entry.level === 'warn' && entry.text.includes('bind is empty')));
    await assert.rejects(service.sendMessage(['hello']), /tea is not connected: bind is empty/);
    assert.equal(disposers.length, 1);
    disposers[0]();
  });

  it('provides the service with ctx and cleans up the connection through ctx.effect', async () => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    const qqbot = { submitInbound: async () => ({}) };
    const { ctx, services, disposers } = createFakeCtx({ logger, qqbot });
    await applyWithDeps(ctx, {
      url: 'ws://127.0.0.1:25580/',
      token: 'apply-secret-token',
      bind: 'group:room1',
      serverName: 'minecraft',
    }, {
      logger,
      WebSocketImpl: FakeWebSocket,
      requestTimeoutMs: 500,
      minReconnectDelayMs: 10,
      maxReconnectDelayMs: 30,
      injectRetryDelayMs: 5,
    });
    const service = services.get('tea');
    assert.ok(service);
    assert.equal(service.connected, false);

    await waitFor(() => FakeWebSocket.instances.length === 1, 'plugin connection');
    const ws = FakeWebSocket.instances[0];
    assert.equal(new URL(ws.url).searchParams.get('token'), 'apply-secret-token');
    ws.open();
    await waitFor(() => service.connected, 'plugin connected');
    await waitFor(() => ws.requests('chat.next').length === 1);
    assert.ok(logs.every((entry) => !entry.text.includes('apply-secret-token')));

    assert.equal(disposers.length, 1);
    disposers[0]();
    assert.equal(ws.closed, true);
    assert.equal(service.connected, false);
    await delay(50);
    assert.equal(FakeWebSocket.instances.length, 1, 'disposed plugin must not reconnect');
    assert.equal(service.connected, false);
  });

  it('logs invalid config and stays idle without connecting', async () => {
    FakeWebSocket.reset();
    const { logger, logs } = createLoggerCapture();
    const qqbot = { submitInbound: async () => ({}) };
    const { ctx, services, disposers } = createFakeCtx({ logger, qqbot });
    await applyWithDeps(ctx, { bind: 'invalid-bind' }, { logger, WebSocketImpl: FakeWebSocket });
    const service = services.get('tea');
    assert.ok(service);
    assert.equal(FakeWebSocket.instances.length, 0);
    assert.ok(logs.some((entry) => entry.level === 'error' && entry.text.includes('invalid config')));
    await assert.rejects(service.sendMessage(['hello']), /not connected/);
    disposers[0]();
  });
});
