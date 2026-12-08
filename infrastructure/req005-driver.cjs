'use strict';
// Synthetic API integration driver. Never inserts business rows through SQL.
const { createHash, randomUUID } = require('node:crypto');
const assert = require('node:assert/strict');
const { setTimeout: sleep } = require('node:timers/promises');
const { mkdir, writeFile } = require('node:fs/promises');
const output = process.env.REQ007_REPORT_DIR === '/tmp/req007-report' ? '/tmp/req007-report' : '/tmp/req005-report';
let authorizationProvider;
function setAuthorizationProvider(provider) {
  if (typeof provider !== 'function') throw Error('AUTHORIZATION_PROVIDER_REQUIRED');
  authorizationProvider = provider;
}
async function authorization() { return authorizationProvider ? { Authorization: await authorizationProvider() } : {}; }
const management = 'http://management:9090/api/v1/projects';
const execution = 'http://execution:9092/api/v1/projects';
const evidence = 'http://evidence:9091/api/v1/projects';
async function json(url, { method = 'GET', body, key, allowed = [200] } = {}) {
  const r = await fetch(url, { method, redirect: 'error', signal: AbortSignal.timeout(15000),
    headers: { ...await authorization(), ...(body ? { 'Content-Type': 'application/json' } : {}), ...(key ? { 'Idempotency-Key': key } : {}) },
    ...(body ? { body: JSON.stringify(body) } : {}) });
  assert(allowed.includes(r.status), `Unexpected HTTP ${r.status} on ${method} ${new URL(url).pathname}`);
  const raw = await r.text(); assert(Buffer.byteLength(raw) < 1000000, 'response size');
  return { status: r.status, value: raw ? JSON.parse(raw) : null };
}
async function seed() {
  const runId = randomUUID();
  const post = async (url, body) => (await json(url, { method: 'POST', body, allowed: [201] })).value;
  const project = await post(management, { code: 'req005-' + runId, name: 'Fixture sintético REQ005' });
  const apps = `${management}/${project.id}/applications`;
  const application = await post(apps, { code: 'fixture', name: 'Formulario sintético' });
  const root = `${apps}/${application.id}`;
  const environment = await post(root + '/environments', { code: 'local', name: 'Solo fixture aislado', baseUrl: 'http://test-fixture:8080/' });
  const cases = [];
  for (const [code, instructions, expectedText] of [
    ['ana', 'Escribe Ana en Nombre y pulsa Enviar.', 'Hola, Ana.'],
    ['mismatch', 'Escribe Ana en Nombre y pulsa Enviar.', 'Hola, Incorrecto.'],
    ['luis', 'Introduce Luis en el campo Nombre; después presiona Enviar.', 'Hola, Luis.']
  ]) cases.push(await post(root + '/cases', { code, title: 'Caso sintético ' + code, instructions, expectedText }));
  return { runId, projectId: project.id, applicationId: application.id, environmentId: environment.id, cases };
}
async function terminal(root, id) {
  const until = Date.now() + 180000;
  while (Date.now() < until) {
    const { value } = await json(root + '/' + id);
    if (['COMPLETED', 'CANCELLED', 'ERROR'].includes(value.status)) return value;
    await sleep(300);
  }
  throw new Error('EXECUTION_POLL_DEADLINE');
}
async function verifyReference(seed, executionId, caseId, ref) {
  assert.equal(ref.projectId, seed.projectId); assert.equal(ref.executionId, executionId); assert.equal(ref.caseId, caseId);
  const root = `${evidence}/${seed.projectId}/executions/${executionId}/evidences/${ref.id}`;
  const { value: metadata } = await json(root);
  assert.equal(metadata.state, 'AVAILABLE'); assert.equal(metadata.mediaType, 'image/png');
  const response = await fetch(root + '/content', { headers: await authorization(), redirect: 'error', signal: AbortSignal.timeout(10000) });
  assert.equal(response.status, 200); const bytes = Buffer.from(await response.arrayBuffer());
  assert(bytes.length <= 5242880); assert.equal(bytes.subarray(0, 8).toString('hex'), '89504e470d0a1a0a');
  const sha256 = createHash('sha256').update(bytes).digest('hex');
  assert.equal(sha256, metadata.sha256); assert.equal(sha256, ref.sha256); assert.equal(bytes.length, metadata.sizeBytes);
  await mkdir(output, { recursive: true, mode: 0o700 });
  await writeFile(`${output}/${executionId}.png`, bytes, { flag: 'wx', mode: 0o600 });
  await writeFile(`${output}/${executionId}.evidence.json`, JSON.stringify(metadata, null, 2), { flag: 'wx', mode: 0o600 });
  return { id: metadata.id, projectId: metadata.projectId, executionId, caseId, sha256, sizeBytes: bytes.length, state: metadata.state };
}
async function run(seed) {
  const root = `${execution}/${seed.projectId}/executions`, results = [];
  for (const test of seed.cases) {
    const body = { applicationId: seed.applicationId, caseId: test.id, environmentId: seed.environmentId, expectedCaseRevision: test.revision };
    const key = seed.runId + '_' + test.code;
    const started = await json(root, { method: 'POST', key, body, allowed: [202] });
    const id = started.value.id;
    const repeated = await json(root, { method: 'POST', key, body });
    assert.equal(repeated.value.id, id);
    await json(root, { method: 'POST', key, body: { ...body, expectedCaseRevision: test.revision + 1 }, allowed: [409] });
    const value = await terminal(root, id);
    await mkdir(output, { recursive: true, mode: 0o700 });
    await writeFile(`${output}/${id}.execution.json`, JSON.stringify(value, null, 2), { flag: 'wx', mode: 0o600 });
    assert.equal(value.status, 'COMPLETED', 'technical error is not functional success');
    assert.equal(value.verdict, test.code === 'mismatch' ? 'FAILED' : 'PASSED');
    assert.equal(value.result.modelMode, 'MOCK');
    assert.equal(value.result.cleanup, 'CONFIRMED');
    const refs = value.evidence;
    assert(Array.isArray(refs) && refs.length === 1, 'one final remote evidence');
    const verified = await verifyReference(seed, id, test.id, refs[0]);
    const history = (await json(root + '/' + id + '/history?size=100')).value;
    await writeFile(`${output}/${id}.history.json`, JSON.stringify(history, null, 2), { flag: 'wx', mode: 0o600 });
    assert(history.items.length >= 3); assert(history.items.some(h => h.status === 'RUNNING' || h.toStatus === 'RUNNING'));
    const sequence = history.items.map(h => h.sequence);
    assert(sequence.every((n, i) => Number.isInteger(n) && (i === 0 || n > sequence[i - 1])));
    const afterCancel = await json(root + '/' + id + '/cancel', { method: 'POST' });
    assert.equal(afterCancel.value.status, 'COMPLETED');
    const list = (await json(root + '?size=100')).value; assert(list.items.some(item => item.id === id));
    results.push({ code: test.code, executionId: id, caseId: test.id, status: value.status, verdict: value.verdict,
      modelMode: value.result.modelMode, evidence: verified, historyEntries: history.items.length });
  }
  return { status: 'PASS', runId: seed.runId, projectId: seed.projectId, realModelInference: false, results,
    notRun: ['queued/running cancellation reported separately when executed', 'worker restart uncertainty', 'Kafka rebalance/invalid-transfer fault injection'] };
}
async function cancellations(seed) {
    const root = `${execution}/${seed.projectId}/executions`;
    const body = { applicationId: seed.applicationId, caseId: seed.cases[0].id, environmentId: seed.environmentId };
    const outcomes = [];
    for (const mode of ['immediate', 'running']) {
      const key = 'cancel_' + randomUUID();
      const created = (await json(root, { method: 'POST', body, key, allowed: [202] })).value;
      let before = created;
      if (mode === 'running') {
        const until = Date.now() + 30000;
        while (Date.now() < until && before.status === 'QUEUED') {
          await sleep(50); before = (await json(root + '/' + created.id)).value;
        }
      }
      const requested = await json(root + '/' + created.id + '/cancel', { method: 'POST', allowed: [200, 202] });
      const final = await terminal(root, created.id);
      assert(['CANCELLED', 'COMPLETED', 'ERROR'].includes(final.status));
      if (final.status === 'CANCELLED') assert.equal(final.verdict, null);
      if (before.status === 'QUEUED' && requested.value.status === 'CANCELLED') assert.equal(final.status, 'CANCELLED');
      const history = (await json(root + '/' + created.id + '/history?size=100')).value;
      await writeFile(`${output}/${created.id}.execution.json`, JSON.stringify(final, null, 2), { flag: 'wx', mode: 0o600 });
      await writeFile(`${output}/${created.id}.history.json`, JSON.stringify(history, null, 2), { flag: 'wx', mode: 0o600 });
      outcomes.push({ mode, executionId: created.id, observedBefore: before.status, cancelHttp: requested.status,
        requestedStatus: requested.value.status, finalStatus: final.status, verdict: final.verdict, errorCode: final.errorCode,
        historyStatuses: history.items.map(h => h.status) });
    }
    const result = { status: 'PASS', outcomes, note: 'Observed state and race outcome only; no artificial hold or production test bypass.' };
    await writeFile(`${output}/cancellation.json`, JSON.stringify(result, null, 2), { flag: 'wx', mode: 0o600 });
    return result;
  }
async function main() {
  if (process.argv[2] === 'seed') { console.log(JSON.stringify(await seed())); return; }
  if (['run', 'cancel', 'persist'].includes(process.argv[2])) {
    let raw = ''; for await (const chunk of process.stdin) { raw += chunk; if (raw.length > 100000) throw new Error('SEED_LIMIT'); }
    if (process.argv[2] === 'cancel') { console.log(JSON.stringify(await cancellations(JSON.parse(raw)))); return; }
    if (process.argv[2] === 'persist') {
      const summary = JSON.parse(await require('node:fs/promises').readFile(`${output}/summary.json`, 'utf8'));
      for (const item of summary.results) {
        const url = `${evidence}/${summary.projectId}/executions/${item.executionId}/evidences/${item.evidence.id}`;
        const metadata = (await json(url)).value;
        assert.equal(metadata.state, 'AVAILABLE'); assert.equal(metadata.sha256, item.evidence.sha256);
        const response = await fetch(url + '/content', { headers: await authorization(), redirect: 'error', signal: AbortSignal.timeout(10000) });
        assert.equal(response.status, 200); const bytes = Buffer.from(await response.arrayBuffer());
        assert.equal(createHash('sha256').update(bytes).digest('hex'), item.evidence.sha256);
      }
      const check = { status: 'PASS', references: summary.results.map(r => r.evidence.id), note: 'Metadata and original content revalidated after Evidence JVM restart against same volume/database.' };
      await writeFile(`${output}/persistence.json`, JSON.stringify(check, null, 2), { flag: 'wx', mode: 0o600 });
      console.log(JSON.stringify(check)); return;
    }
    const summary = await run(JSON.parse(raw));
    await writeFile(`${output}/summary.json`, JSON.stringify(summary, null, 2), { flag: 'wx', mode: 0o600 });
    console.log(JSON.stringify(summary)); return;
  }
  throw new Error('DRIVER_ACTION');
}
module.exports = { seed, run, cancellations, setAuthorizationProvider };
if (require.main === module) main().catch(error => { console.error(JSON.stringify({ status: 'FAIL', code: error.code || 'REQ005_INTEGRATION_ASSERTION', message: String(error.message).slice(0, 300) })); process.exitCode = 2; });
