'use strict';
const { randomUUID } = require('node:crypto');
const { readFileSync, writeFileSync } = require('node:fs');
const assert = require('node:assert/strict');
async function main() {
  const c = JSON.parse(readFileSync('/run/req005/config.json', 'utf8'));
  const seed = JSON.parse(readFileSync('/tmp/req005-seed.json', 'utf8'));
  const base = `http://${c.bindAddress}:3000/internal/v1`;
  const health = await (await fetch(base + '/health')).json();
  const executionId = randomUUID(), attemptId = randomUUID();
  const body = { schemaVersion: 1, projectId: seed.projectId, attemptId, instanceId: health.instanceId, caseRevision: seed.cases[0].revision,
    case: { schemaVersion: 1, executionId, caseId: seed.cases[0].id, environmentId: seed.environmentId,
      instructions: seed.cases[0].instructions, expected: [{ kind: 'semanticTextEquals', target: { role: 'status', occurrence: 'unique' }, value: seed.cases[0].expectedText }] } };
  const url = base + '/executions/' + executionId;
  const post = value => fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(value), signal: AbortSignal.timeout(5000) });
  assert.equal((await post(body)).status, 202);
  assert.equal((await post(body)).status, 200);
  assert.equal((await post({ ...body, caseRevision: 2 })).status, 409);
  let value;
  const until = Date.now() + 150000;
  do { value = await (await fetch(url + '?attemptId=' + attemptId)).json(); if (value.status === 'RUNNING') await new Promise(r => setTimeout(r, 100)); }
  while (value.status === 'RUNNING' && Date.now() < until);
  assert.equal(value.status, 'COMPLETED'); assert.equal(value.result.state, 'PASSED');
  const again = await post(body); assert.equal(again.status, 200);
  assert.deepEqual(await again.json(), value);
  assert.equal(value.result.actions.filter(a => a.tool === 'browser_navigate').length, 1);
  const result = { status: 'PASS', executionId, attemptId, instanceId: health.instanceId,
    postStatuses: [202, 200, 409, 200], browserNavigations: 1, result: value };
  writeFileSync('/tmp/node-repeat.json', JSON.stringify(result, null, 2), { mode: 0o600, flag: 'wx' });
  console.log(JSON.stringify({ status: 'PASS', executionId, attemptId, browserNavigations: 1, evidence: value.evidence }));
}
main().catch(() => { console.error('{"status":"FAIL","code":"NODE_REPEAT_ASSERTION"}'); process.exitCode = 2; });
