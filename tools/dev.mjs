#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { RpcClient, wsUrl, token, sleep, waitForAsync, createDebug } from './lib/rpc.mjs';

const args = process.argv.slice(2);
const cmd = args[0];

function parseJsonArg(raw) {
  if (!raw) return {};
  const text = raw.startsWith('@') ? fs.readFileSync(raw.slice(1), 'utf8') : raw;
  return JSON.parse(text);
}

async function withRpc(fn) {
  const rpc = new RpcClient(wsUrl());
  await rpc.connect(10000);
  try {
    return await fn(rpc);
  } finally {
    rpc.close();
  }
}

async function main() {
  if (!cmd || cmd === 'info' || cmd === 'status') {
    const info = await withRpc((rpc) => rpc.call('session.info', {}));
    console.log(JSON.stringify(info, null, 2));
    return;
  }
  if (cmd === 'call') {
    const method = args[1];
    if (!method) throw new Error('usage: node tools/dev.mjs call <method> [json]');
    const params = parseJsonArg(args[2]);
    const result = await withRpc((rpc) => rpc.call(method, params, 180000));
    console.log(JSON.stringify(result, null, 2));
    return;
  }
  if (cmd === 'debug') {
    const command = args.slice(1).join(' ').replace(/^\//, '');
    if (!command) throw new Error('usage: node tools/dev.mjs debug "<bea debug ...>"');
    const result = await withRpc((rpc) => rpc.call('debug.command', { command }, 120000));
    if (result.lines && result.lines.length) console.log(result.lines.join('\n'));
    console.log('[debug result=' + result.result + ']');
    return;
  }
  if (cmd === 'run') {
    const script = args[1];
    if (!script) throw new Error('usage: node tools/dev.mjs run <script.mjs> [args...]');
    const abs = path.resolve(script);
    if (!fs.existsSync(abs)) throw new Error('script not found: ' + abs);
    const mod = await import(pathToFileURL(abs).href);
    if (typeof mod.default !== 'function') throw new Error('script must default-export an async function(ctx)');
    await withRpc(async (rpc) => {
      const ctx = {
        rpc,
        call: (method, params, timeoutMs) => rpc.call(method, params, timeoutMs),
        debug: createDebug(rpc),
        log: (...a) => console.log(...a),
        sleep,
        waitForAsync,
        args: args.slice(2),
        wsUrl: wsUrl(),
        token: token(),
      };
      const result = await mod.default(ctx);
      if (result !== undefined) console.log(JSON.stringify(result, null, 2));
    });
    return;
  }
  console.error('usage: node tools/dev.mjs info | call <method> [json] | debug "<command>" | run <script.mjs> [args...]');
  process.exit(2);
}

main().catch((e) => {
  console.error('[dev] ' + (e && e.message || e));
  if (process.env.BEA_DEBUG_STACK) console.error(e && e.stack || e);
  process.exit(1);
});
