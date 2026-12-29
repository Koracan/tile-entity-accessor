import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import * as toolsPlugin from '../src/tools.js';
import { createMcSendMessageTool } from '../src/tools.js';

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

function createFakeService(options = {}) {
  const calls = [];
  return {
    calls,
    async sendMessage(texts) {
      calls.push(texts);
      if (options.error) throw options.error;
      return texts.map(() => ({ lines: 1, players: 1 }));
    },
  };
}

describe('createMcSendMessageTool', () => {
  it('declares the mc_send_message schema without a target parameter', () => {
    const service = createFakeService();
    const tool = createMcSendMessageTool(service);
    assert.equal(tool.name, 'mc_send_message');
    assert.match(tool.description, /Minecraft/i);
    assert.match(tool.description, /public chat/i);
    assert.match(tool.description, /all online players/i);
    assert.match(tool.description, /source is Minecraft/i);
    assert.match(tool.description, /final answer is not/i);
    assert.match(tool.description, /text.*array/i);
    assert.match(tool.description, /qqbot_send_message/);
    assert.match(tool.description, /no target/i);

    assert.equal(tool.parameters.type, 'object');
    assert.deepEqual(tool.parameters.properties.text.type, 'array');
    assert.deepEqual(tool.parameters.properties.text.items, { type: 'string' });
    assert.deepEqual(tool.parameters.required, ['text']);
    assert.equal(tool.parameters.additionalProperties, false);
    assert.equal(tool.parameters.properties.target, undefined);

    assert.deepEqual(tool.output.schema.required, ['channel', 'count', 'length']);
    assert.equal(tool.output.schema.properties.channel.type, 'string');
    assert.equal(tool.output.schema.properties.count.type, 'integer');
    assert.equal(tool.output.schema.properties.length.type, 'integer');
  });

  it('sends every text in one service call and renders Chinese output', async () => {
    const service = createFakeService();
    const tool = createMcSendMessageTool(service);
    const result = await tool.execute({ text: ['第一段', '第二段'] }, { signal: new AbortController().signal });
    assert.deepEqual(result, { channel: 'minecraft', count: 2, length: 6 });
    assert.deepEqual(service.calls, [['第一段', '第二段']]);
    const rendered = tool.output.render({}, result);
    assert.equal(rendered.length, 1);
    assert.equal(rendered[0].type, 'text');
    assert.match(rendered[0].text, /已发送 2 条消息/);
    assert.match(rendered[0].text, /Minecraft 公共聊天/);
    assert.match(rendered[0].text, /6 字/);
  });

  it('rejects invalid arguments without sending anything', async () => {
    const service = createFakeService();
    const tool = createMcSendMessageTool(service);
    const exec = { signal: new AbortController().signal };

    await assert.rejects(tool.execute({ text: '单条消息' }, exec), /bare string/);
    await assert.rejects(tool.execute({ text: '["第一段","第二段"]' }, exec), /JSON-encoded string/);
    await assert.rejects(tool.execute({ text: [] }, exec), /non-empty array/);
    await assert.rejects(tool.execute({ text: ['好的', '   '] }, exec), /text\[1\]/);
    await assert.rejects(tool.execute({}, exec), /non-empty array/);
    await assert.rejects(tool.execute({ text: ['好的'], target: 'group:1' }, exec), /target.*not supported/);
    assert.deepEqual(service.calls, []);
  });

  it('wraps service failures with the tool name', async () => {
    const service = createFakeService({ error: new Error('tea is not connected to the Minecraft server') });
    const tool = createMcSendMessageTool(service);
    await assert.rejects(
      tool.execute({ text: ['hello'] }, { signal: new AbortController().signal }),
      /mc_send_message: tea is not connected to the Minecraft server/,
    );
  });
});

describe('tools plugin entry', () => {
  it('exports the preset plugin metadata and registers mc_send_message', async () => {
    assert.equal(toolsPlugin.name, 'tea-tools');
    assert.deepEqual(toolsPlugin.inject, ['tea']);
    const { logger, logs } = createLoggerCapture();
    const service = createFakeService();
    const registered = [];
    const services = new Map([
      ['tea', service],
      ['tools', { register: (definition) => registered.push(definition) }],
    ]);
    const ctx = {
      logger,
      get: (key) => services.get(key),
    };
    await toolsPlugin.apply(ctx);
    assert.equal(registered.length, 1);
    assert.equal(registered[0].name, 'mc_send_message');
    assert.ok(logs.some((entry) => entry.level === 'info' && entry.text.includes('mc_send_message')));

    const result = await registered[0].execute({ text: ['hi'] }, { signal: new AbortController().signal });
    assert.deepEqual(result, { channel: 'minecraft', count: 1, length: 2 });
    assert.deepEqual(service.calls, [['hi']]);
  });

  it('warns without throwing when tea or tools is unavailable', async () => {
    const { logger, logs } = createLoggerCapture();
    const noTea = { logger, get: () => undefined };
    await toolsPlugin.apply(noTea);
    assert.ok(logs.some((entry) => entry.level === 'warn' && entry.text.includes('tea service is unavailable')));

    const noTools = {
      logger,
      get: (key) => (key === 'tea' ? createFakeService() : undefined),
    };
    await toolsPlugin.apply(noTools);
    assert.ok(logs.some((entry) => entry.level === 'warn' && entry.text.includes('tools service is unavailable')));
  });
});
