#!/usr/bin/env node
// Sync docs/protocol*.md into skill/tea/references/protocol*.md.
// Usage: node scripts/sync-skill-protocol.mjs [--check]

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const files = ['protocol.md', 'protocol-ae.md'];
const check = process.argv.includes('--check');

try {
  for (const name of files) {
    const source = path.join(root, 'docs', name);
    const target = path.join(root, 'skill', 'tea', 'references', name);
    const text = fs.readFileSync(source, 'utf8');
    if (check) {
      let current = null;
      try {
        current = fs.readFileSync(target, 'utf8');
      } catch { /* missing target counts as out of date */ }
      if (current !== text) {
        console.error('[sync-skill-protocol] out of date: run node scripts/sync-skill-protocol.mjs (' + name + ')');
        process.exitCode = 1;
      } else {
        console.log('[sync-skill-protocol] up to date (' + name + ')');
      }
    } else {
      fs.mkdirSync(path.dirname(target), { recursive: true });
      fs.writeFileSync(target, text);
      const lines = text.split('\n').length - (text.endsWith('\n') ? 1 : 0);
      console.log('[sync-skill-protocol] synced docs/' + name + ' -> skill/tea/references/' + name + ' (' + lines + ' lines)');
    }
  }
} catch (err) {
  console.error('[sync-skill-protocol] ' + (err && err.message ? err.message : String(err)));
  process.exitCode = 1;
}
