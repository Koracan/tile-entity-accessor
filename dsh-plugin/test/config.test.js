import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import {
  DEFAULT_URL,
  buildWsUrl,
  formatChatMessage,
  parseBeaCfgToken,
  parseBind,
  parseConfig,
  readTokenFromConfig,
  redactSecrets,
  redactUrl,
} from '../src/index.js';

describe('parseBind', () => {
  it('accepts group/c2c strings and objects', () => {
    assert.deepEqual(parseBind('group:12345'), { scope: 'group', targetId: '12345' });
    assert.deepEqual(parseBind(' c2c:openid-1 '), { scope: 'c2c', targetId: 'openid-1' });
    assert.deepEqual(parseBind({ scope: 'group', targetId: 'g1' }), { scope: 'group', targetId: 'g1' });
  });

  it('treats empty values as idle', () => {
    assert.equal(parseBind(undefined), null);
    assert.equal(parseBind(null), null);
    assert.equal(parseBind(''), null);
    assert.equal(parseBind('   '), null);
    assert.equal(parseBind({}), null);
  });

  it('rejects malformed binds', () => {
    assert.throws(() => parseBind('group:'), /invalid bea bind/);
    assert.throws(() => parseBind('channel:1'), /invalid bea bind/);
    assert.throws(() => parseBind('group'), /invalid bea bind/);
    assert.throws(() => parseBind({ scope: 'group', targetId: '' }), /invalid bea bind/);
    assert.throws(() => parseBind({ scope: 'bad', targetId: 'x' }), /invalid bea bind/);
    assert.throws(() => parseBind(42), /invalid bea bind/);
  });
});

describe('parseConfig', () => {
  it('applies defaults', () => {
    assert.deepEqual(parseConfig(), {
      url: DEFAULT_URL,
      token: undefined,
      configPath: undefined,
      bind: null,
      serverName: 'minecraft',
      pollTimeoutTicks: 100,
    });
  });

  it('parses all fields', () => {
    assert.deepEqual(parseConfig({
      url: 'ws://127.0.0.1:25599/',
      token: 'tok',
      configPath: '/tmp/bea.cfg',
      bind: 'group:g1',
      serverName: 'GTNH',
      pollTimeoutTicks: 40,
    }), {
      url: 'ws://127.0.0.1:25599/',
      token: 'tok',
      configPath: '/tmp/bea.cfg',
      bind: { scope: 'group', targetId: 'g1' },
      serverName: 'GTNH',
      pollTimeoutTicks: 40,
    });
  });

  it('rejects invalid url and pollTimeoutTicks', () => {
    assert.throws(() => parseConfig({ url: 'not a url' }), /invalid bea url/);
    assert.throws(() => parseConfig({ url: 'http://127.0.0.1:25580/' }), /invalid bea url protocol/);
    assert.throws(() => parseConfig({ pollTimeoutTicks: -1 }), /invalid bea pollTimeoutTicks/);
    assert.throws(() => parseConfig({ pollTimeoutTicks: 1.5 }), /invalid bea pollTimeoutTicks/);
  });
});

describe('bea.cfg token', () => {
  it('parses S:token from bea.cfg content', () => {
    const cfg = [
      '# Configuration file',
      'server {',
      '    S:bindAddress=127.0.0.1',
      '    I:port=25580',
      '    S:token=cfg-token-987',
      '}',
    ].join('\r\n');
    assert.equal(parseBeaCfgToken(cfg), 'cfg-token-987');
    assert.equal(parseBeaCfgToken('server {\n  S:token = "quoted"\n}\n'), 'quoted');
    assert.equal(parseBeaCfgToken('server {\n  S:port=25580\n}\n'), null);
    assert.equal(parseBeaCfgToken(null), null);
  });

  it('reads token from a bea.cfg file and reports missing files', async () => {
    const dir = await mkdtemp(join(tmpdir(), 'bea-dsh-cfg-'));
    try {
      const cfgPath = join(dir, 'bea.cfg');
      await writeFile(cfgPath, 'server {\n    S:token=file-token-123\n}\n', 'utf8');
      assert.equal(await readTokenFromConfig(cfgPath), 'file-token-123');
      await assert.rejects(readTokenFromConfig(join(dir, 'missing.cfg')), /ENOENT/);
    } finally {
      await rm(dir, { recursive: true, force: true });
    }
  });
});

describe('URL building and redaction', () => {
  it('builds the token URL preserving existing query parameters', () => {
    const url = buildWsUrl('ws://127.0.0.1:25580/?foo=1', 'a b&c');
    const parsed = new URL(url);
    assert.equal(parsed.searchParams.get('foo'), '1');
    assert.equal(parsed.searchParams.get('token'), 'a b&c');
  });

  it('redacts token query parameters and raw secrets', () => {
    const redacted = redactUrl('ws://127.0.0.1:25580/?token=super-secret&x=1');
    assert.ok(!redacted.includes('super-secret'));
    assert.match(redacted, /token=/);
    assert.ok(!redactSecrets('failed with super-secret and super-secret%2B', ['super-secret']).includes('super-secret'));
  });
});

describe('formatChatMessage', () => {
  it('formats source header, reply hint and message', () => {
    const message = {
      id: 'm-1',
      seq: 1,
      time: 1730000000000,
      tick: 123456,
      player: { name: 'Steve', uuid: 'u-1' },
      text: '帮我看下箱子',
    };
    assert.equal(formatChatMessage(message), [
      '[来源: Minecraft | 服务器 minecraft | 玩家 Steve]',
      '（这是 Minecraft 公共聊天消息，不是 QQ 消息。回复请调用 mc_send_message；只有确实要在 QQ 说话时才用 qqbot_send_message。最终回复不会自动发出。）',
      'Steve: 帮我看下箱子',
    ].join('\n'));
  });

  it('uses serverName and appends position when present', () => {
    const text = formatChatMessage({
      player: { name: 'Alex' },
      pos: { dim: 0, x: 12.5, y: 64, z: -3.5 },
      text: 'hello',
    }, { serverName: 'GTNH' });
    assert.equal(text, [
      '[来源: Minecraft | 服务器 GTNH | 玩家 Alex | 维度 0 | 坐标 (12.5, 64, -3.5)]',
      '（这是 Minecraft 公共聊天消息，不是 QQ 消息。回复请调用 mc_send_message；只有确实要在 QQ 说话时才用 qqbot_send_message。最终回复不会自动发出。）',
      'Alex: hello',
    ].join('\n'));
  });

  it('handles missing player and pos', () => {
    const text = formatChatMessage({ text: 'raw' });
    assert.ok(text.startsWith('[来源: Minecraft | 服务器 minecraft | 玩家 未知玩家]\n'));
    assert.ok(text.endsWith('未知玩家: raw'));
  });
});
