#!/usr/bin/env node
// Generate docs/protocol.md from src/main/resources/com/koracan/tea/protocol.json.
// Usage: node scripts/protocol.mjs [--check]

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const contractPath = path.join(root, 'src', 'main', 'resources', 'com', 'koracan', 'tea', 'protocol.json');
const outputPath = path.join(root, 'docs', 'protocol.md');
const primitiveTypes = new Set(['string', 'int', 'long', 'bool', 'object', 'array', 'string[]', 'int[3]']);

function fail(message) {
  throw new Error(message);
}

function validate(contract, typesByName, errorByCode, groupIds) {
  if (!contract || typeof contract !== 'object') fail('contract must be a JSON object');
  if (!Number.isInteger(contract.protocolVersion)) fail('protocolVersion must be an integer');
  if (typeof contract.title !== 'string' || !contract.title) fail('title is required');
  if (typeof contract.intro !== 'string' || !contract.intro) fail('intro is required');
  if (!Array.isArray(contract.errors) || contract.errors.length === 0) fail('errors must be a non-empty array');
  for (const error of contract.errors) {
    if (!Number.isInteger(error.code)) fail('error code must be an integer: ' + JSON.stringify(error));
    if (!error.name || !error.description) fail('error definition is incomplete: ' + error.code);
    if (errorByCode.has(error.code)) fail('duplicate error code: ' + error.code);
    errorByCode.set(error.code, error);
  }
  if (!Array.isArray(contract.types) || contract.types.length === 0) fail('types must be a non-empty array');
  for (const type of contract.types) {
    if (!type.name || typesByName.has(type.name)) fail('missing or duplicate type: ' + JSON.stringify(type.name));
    if (!Array.isArray(type.fields)) fail('type fields must be an array: ' + type.name);
    typesByName.set(type.name, type);
  }
  for (const type of contract.types) {
    const fieldNames = new Set();
    for (const field of type.fields) {
      if (!field.name || fieldNames.has(field.name)) {
        fail('type ' + type.name + ' has missing/duplicate field ' + JSON.stringify(field.name));
      }
      fieldNames.add(field.name);
      if (typeof field.required !== 'boolean') fail('field ' + type.name + '.' + field.name + ' required must be boolean');
      if (typeof field.type !== 'string' || !field.type) {
        fail('field ' + type.name + '.' + field.name + ' type is required');
      }
      for (const part of field.type.split('|')) {
        const typeName = part.trim();
        if (!primitiveTypes.has(typeName) && !typesByName.has(typeName)) {
          fail('field ' + type.name + '.' + field.name + ' references unknown type ' + typeName);
        }
      }
    }
  }
  if (!Array.isArray(contract.groups) || contract.groups.length === 0) fail('groups must be a non-empty array');
  for (const group of contract.groups) {
    if (!group.id || groupIds.has(group.id)) fail('missing or duplicate group: ' + JSON.stringify(group.id));
    groupIds.add(group.id);
  }
  if (!Array.isArray(contract.concepts)) fail('concepts must be an array');
  const conceptIds = new Set();
  for (const concept of contract.concepts) {
    if (!concept.id || !concept.title || !Array.isArray(concept.markdown)) {
      fail('concept entry is incomplete: ' + JSON.stringify(concept && concept.id));
    }
    if (conceptIds.has(concept.id)) fail('duplicate concept id: ' + concept.id);
    conceptIds.add(concept.id);
  }
  const methodNames = new Set();
  if (!Array.isArray(contract.methods) || contract.methods.length === 0) fail('methods must be a non-empty array');
  for (const method of contract.methods) {
    if (!method.name || methodNames.has(method.name)) fail('missing or duplicate method: ' + JSON.stringify(method.name));
    methodNames.add(method.name);
    if (!groupIds.has(method.group)) fail('method ' + method.name + ' references unknown group ' + method.group);
    if (!method.summary || !method.result) fail('method ' + method.name + ' needs summary and result');
    if (!Array.isArray(method.params)) fail('method ' + method.name + ' params must be an array');
    const paramNames = new Set();
    for (const param of method.params) {
      if (!param.name || paramNames.has(param.name)) fail('method ' + method.name + ' has missing/duplicate param ' + param.name);
      paramNames.add(param.name);
      if (typeof param.required !== 'boolean') fail('param ' + method.name + '.' + param.name + ' required must be boolean');
      if (typeof param.type !== 'string' || !param.type) fail('param ' + method.name + '.' + param.name + ' type is required');
      for (const part of param.type.split('|')) {
        const typeName = part.trim();
        if (!primitiveTypes.has(typeName) && !typesByName.has(typeName)) {
          fail('param ' + method.name + '.' + param.name + ' references unknown type ' + typeName);
        }
      }
    }
    if (!Array.isArray(method.errors)) fail('method ' + method.name + ' errors must be an array');
    for (const code of method.errors) {
      if (!errorByCode.has(code)) fail('method ' + method.name + ' references unknown error code ' + code);
    }
    if (method.concepts !== undefined) {
      if (!Array.isArray(method.concepts)) fail('method ' + method.name + ' concepts must be an array');
      for (const id of method.concepts) {
        if (!conceptIds.has(id)) fail('method ' + method.name + ' references unknown concept ' + id);
      }
    }
  }
}

function escapeCell(text) {
  return String(text).replace(/\|/g, '\\|');
}

function formatType(field) {
  let text = '`' + escapeCell(field.type) + '`';
  if (Array.isArray(field.enum) && field.enum.length > 0) {
    text += '（' + field.enum.map((value) => '`' + escapeCell(value) + '`').join(' \\| ') + '）';
  }
  return text;
}

function formatDefault(param) {
  if (!Object.prototype.hasOwnProperty.call(param, 'default')) return '-';
  return '`' + escapeCell(JSON.stringify(param.default)) + '`';
}

function render(contract) {
  const errorByCode = new Map(contract.errors.map((error) => [error.code, error]));
  const conceptById = new Map(contract.concepts.map((concept) => [concept.id, concept]));
  const lines = [];
  lines.push('# ' + contract.title);
  lines.push('');
  lines.push(contract.intro);
  lines.push('');
  lines.push('## 错误码');
  lines.push('');
  lines.push('| 码 | 名称 | 说明 |');
  lines.push('| --- | --- | --- |');
  for (const error of contract.errors) {
    lines.push('| `' + error.code + '` | `' + error.name + '` | ' + escapeCell(error.description) + ' |');
  }
  lines.push('');
  lines.push('## 公共类型');
  lines.push('');
  for (const type of contract.types) {
    lines.push('### `' + type.name + '`');
    lines.push('');
    lines.push(type.description);
    lines.push('');
    lines.push('| 字段 | 类型 | 必填 | 说明 |');
    lines.push('| --- | --- | --- | --- |');
    for (const field of type.fields) {
      let description = field.description || '';
      if (Object.prototype.hasOwnProperty.call(field, 'default')) {
        description += (description ? ' ' : '') + '默认 `' + escapeCell(JSON.stringify(field.default)) + '`。';
      }
      lines.push('| `' + field.name + '` | ' + formatType(field) + ' | ' + (field.required ? '是' : '否') + ' | ' + escapeCell(description) + ' |');
    }
    lines.push('');
  }
  for (const concept of contract.concepts) {
    lines.push('## ' + concept.title);
    lines.push('');
    for (const line of concept.markdown) lines.push(line);
    lines.push('');
  }
  lines.push('## 方法');
  lines.push('');
  for (const group of contract.groups) {
    lines.push('### ' + group.title);
    lines.push('');
    for (const method of contract.methods.filter((item) => item.group === group.id)) {
      lines.push('#### `' + method.name + '`');
      lines.push('');
      lines.push(method.summary);
      lines.push('');
      lines.push('**参数**');
      lines.push('');
      if (method.params.length === 0) {
        lines.push('无。');
      } else {
        lines.push('| 参数 | 类型 | 必填 | 默认 | 说明 |');
        lines.push('| --- | --- | --- | --- | --- |');
        for (const param of method.params) {
          lines.push(
            '| `' + param.name + '` | ' + formatType(param) + ' | ' + (param.required ? '是' : '否') + ' | '
              + formatDefault(param) + ' | ' + escapeCell(param.description) + ' |'
          );
        }
      }
      lines.push('');
      lines.push('**返回**：' + method.result);
      lines.push('');
      if (method.notes && method.notes.length > 0) {
        lines.push('**说明**：');
        lines.push('');
        for (const note of method.notes) lines.push('- ' + note);
        lines.push('');
      }
      if (Array.isArray(method.concepts) && method.concepts.length > 0) {
        lines.push(
          '**相关概念**：' + method.concepts.map((id) => '`' + id + '` ' + conceptById.get(id).title).join('、')
        );
        lines.push('');
      }
      if (method.errors.length > 0) {
        const codes = method.errors.map((code) => {
          const error = errorByCode.get(code);
          return error ? '`' + code + '` ' + error.name : '`' + code + '`';
        });
        lines.push('**错误码**：' + codes.join('、'));
      } else {
        lines.push('**错误码**：仅标准 JSON-RPC 错误。');
      }
      lines.push('');
    }
  }
  while (lines.length > 0 && lines[lines.length - 1] === '') lines.pop();
  return lines.join('\n') + '\n';
}

function checkSkillReferences(contract) {
  const skillPath = path.join(root, 'skill', 'tea', 'SKILL.md');
  let text;
  try {
    text = fs.readFileSync(skillPath, 'utf8');
  } catch {
    fail('cannot read skill file: ' + skillPath);
  }
  for (const match of text.matchAll(/protocolVersion\s*===\s*(\d+)/g)) {
    if (Number(match[1]) !== contract.protocolVersion) {
      fail('skill SKILL.md checks protocolVersion ' + match[1] + ', contract is ' + contract.protocolVersion);
    }
  }
  const names = new Set([
    ...contract.methods.map((method) => method.name),
    ...contract.types.map((type) => type.name),
    ...contract.concepts.map((concept) => concept.id),
  ]);
  const unknown = new Set();
  for (const match of text.matchAll(/(?:^|[^A-Za-z0-9_.-])help\s+([A-Za-z][A-Za-z0-9_.-]*)/g)) {
    if (!names.has(match[1])) unknown.add(match[1]);
  }
  if (unknown.size > 0) {
    fail('skill SKILL.md references unknown help names: ' + [...unknown].sort().join(', '));
  }
}

function main() {
  const args = process.argv.slice(2);
  const check = args.includes('--check');
  const unknown = args.filter((arg) => arg !== '--check');
  if (unknown.length > 0) fail('unknown argument: ' + unknown.join(' '));
  const contract = JSON.parse(fs.readFileSync(contractPath, 'utf8'));
  const typesByName = new Map();
  const errorByCode = new Map();
  const groupIds = new Set();
  validate(contract, typesByName, errorByCode, groupIds);
  const text = render(contract);
  if (check) {
    checkSkillReferences(contract);
    let current = null;
    try {
      current = fs.readFileSync(outputPath, 'utf8');
    } catch {
      current = null;
    }
    if (current !== text) {
      console.error('[protocol] docs/protocol.md is out of date: run node scripts/protocol.mjs');
      process.exitCode = 1;
    } else {
      console.log('[protocol] docs/protocol.md is up to date (' + contract.methods.length + ' methods)');
    }
    return;
  }
  fs.mkdirSync(path.dirname(outputPath), { recursive: true });
  fs.writeFileSync(outputPath, text);
  const lineCount = text.split('\n').length - 1;
  console.log('[protocol] wrote docs/protocol.md (' + lineCount + ' lines, ' + contract.methods.length + ' methods)');
}

try {
  main();
} catch (error) {
  console.error('[protocol] ' + (error && error.message ? error.message : String(error)));
  process.exitCode = 1;
}
