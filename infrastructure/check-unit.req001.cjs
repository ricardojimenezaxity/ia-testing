'use strict';
// Local, bounded verification only. No service startup or integration/network probes.
const { spawnSync } = require('node:child_process');
const { mkdirSync, writeFileSync, readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { createHash, randomUUID } = require('node:crypto');
const root = resolve(__dirname, '..');
const cwd = resolve(root, 'Backend/aiagent-service');
const directory = resolve(root, '.tmp/req001', 'unit-' + randomUUID());
mkdirSync(directory, { recursive: true, mode: 0o700 });
const jobs = [
  ['legacy-typecheck', ['node_modules/typescript/bin/tsc', '--noEmit']],
  ['req001-build', ['node_modules/typescript/bin/tsc', '-p', 'tsconfig.mcp-validation.json']],
  ['req001-unit', ['node_modules/mocha/bin/mocha.js', '--no-config', '--no-package', '.tmp/req001/build/tests/mcp-validation/**/*.spec.js']],
  ['sdk-imports', ['-e', "require('@modelcontextprotocol/sdk/validation/ajv-provider.js');require('./.tmp/req001/build/src/services/mcp-validation/client.js')"]]
];
let failure = false;
const report = { node: process.version, browserStarted: false, integration: 'NOT_RUN', checks: [] };
for (const [name, args] of jobs) {
  const result = spawnSync(process.execPath, args, { cwd, encoding: 'utf8', timeout: 120000, maxBuffer: 2000000 });
  const output = (result.stdout || '') + (result.stderr || '');
  writeFileSync(resolve(directory, name + '.txt'), output, { flag: 'wx', mode: 0o600 });
  report.checks.push({ name, command: [process.execPath, ...args], status: result.status === 0 ? 'PASS' : 'FAIL', exitCode: result.status,
    sha256: createHash('sha256').update(output).digest('hex') });
  console.log(name + ': ' + (result.status === 0 ? 'PASS' : 'FAIL'));
  if (result.status !== 0) { console.log(output); failure = true; break; }
}
for (const file of ['package.json', 'package-lock.json', 'tsconfig.mcp-validation.json']) {
  report.checks.push({ file, sha256: createHash('sha256').update(readFileSync(resolve(cwd, file))).digest('hex') });
}
writeFileSync(resolve(directory, 'report.json'), JSON.stringify(report, null, 2), { flag: 'wx', mode: 0o600 });
console.log('Evidence: ' + directory);
process.exitCode = failure ? 1 : 0;
