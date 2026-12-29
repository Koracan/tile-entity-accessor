import net from 'node:net';

export const DEFAULT_TOKEN = 'e2e-token-1234567890';

export function token() {
  return process.env.TEA_TOKEN || DEFAULT_TOKEN;
}

export function wsUrl() {
  if (process.env.TEA_WS_URL) return process.env.TEA_WS_URL;
  const port = process.env.TEA_WS_PORT || '25580';
  return 'ws://127.0.0.1:' + port + '/?token=' + encodeURIComponent(token());
}

export function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

export class RpcClient {
  constructor(url = wsUrl()) {
    this.url = url;
    this.nextId = 1;
    this.pending = new Map();
    this.ws = null;
    this.notifications = [];
  }

  connect(timeoutMs = 10000) {
    return new Promise((resolve, reject) => {
      let settled = false;
      const timer = setTimeout(() => {
        if (settled) return;
        settled = true;
        try { this.ws && this.ws.close(); } catch (e) {}
        reject(new Error('timeout connecting to ' + this.url));
      }, timeoutMs);
      this.ws = new WebSocket(this.url);
      this.ws.onopen = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        resolve();
      };
      this.ws.onerror = (e) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        reject(new Error('ws error ' + (e.message || e)));
      };
      this.ws.onclose = () => {
        for (const p of this.pending.values()) p.reject(new Error('ws closed'));
        this.pending.clear();
      };
      this.ws.onmessage = (ev) => {
        let m;
        try { m = JSON.parse(ev.data); } catch (e) { return; }
        if (m.id !== undefined && this.pending.has(m.id)) {
          const p = this.pending.get(m.id);
          this.pending.delete(m.id);
          if (m.error) {
            const err = new Error('rpc error ' + m.error.code + ': ' + m.error.message + (m.error.data !== undefined ? ' ' + JSON.stringify(m.error.data) : ''));
            err.code = m.error.code;
            err.data = m.error.data;
            p.reject(err);
          } else {
            p.resolve(m.result);
          }
        } else if (m.method) {
          this.notifications.push(m);
        }
      };
    });
  }

  call(method, params, timeoutMs = 180000) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error('rpc timeout ' + method));
      }, timeoutMs);
      this.pending.set(id, {
        resolve: (v) => { clearTimeout(timer); resolve(v); },
        reject: (e) => { clearTimeout(timer); reject(e); },
      });
      try {
        this.ws.send(JSON.stringify({ jsonrpc: '2.0', id, method, params: params || {} }));
      } catch (e) {
        clearTimeout(timer);
        this.pending.delete(id);
        reject(e);
      }
    });
  }

  close() {
    try { this.ws && this.ws.close(); } catch (e) {}
  }
}

export async function connectRpc(opts = {}) {
  const client = new RpcClient(opts.url || wsUrl());
  await client.connect(opts.timeoutMs || 10000);
  return client;
}

export function tcpOpen(host, port, timeoutMs = 800) {
  return new Promise((resolve) => {
    const sock = net.connect({ host, port });
    let done = false;
    const finish = (value) => {
      if (done) return;
      done = true;
      try { sock.destroy(); } catch (e) {}
      resolve(value);
    };
    sock.setTimeout(timeoutMs, () => finish(false));
    sock.on('connect', () => finish(true));
    sock.on('error', () => finish(false));
  });
}

export async function waitTcp(port, timeoutMs, host = '127.0.0.1') {
  const end = Date.now() + timeoutMs;
  while (Date.now() < end) {
    if (await tcpOpen(host, port)) return;
    await sleep(500);
  }
  throw new Error('timeout waiting for tcp ' + host + ':' + port);
}

export async function waitForAsync(pred, timeoutMs, intervalMs, label) {
  const end = Date.now() + timeoutMs;
  let lastErr = null;
  while (Date.now() < end) {
    try { if (await pred()) return; } catch (e) { lastErr = e; }
    await sleep(intervalMs);
  }
  throw new Error('timeout waiting for ' + label + (lastErr ? ' (' + lastErr.message + ')' : ''));
}

export function createDebug(rpc) {
  return async (command) => {
    const res = await rpc.call('debug.command', { command }, 120000);
    return res;
  };
}
