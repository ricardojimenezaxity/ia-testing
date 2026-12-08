import { expect } from 'chai';
import { randomUUID } from 'node:crypto';
import { ExecutionRegistry, AttemptRunner } from '../../src/services/execution-http/registry';
import { ExecutionRequest, EvidenceReference } from '../../src/services/execution-http/contracts';
import { AgentResult } from '../../src/services/aiagent-execution/types';
import { createApp } from '../../src/api/execution-http/app';
import { ExecutionFacade } from '../../src/facade/execution-http/facade';

export function request(instanceId: string): ExecutionRequest {
  return { schemaVersion: 1, projectId: randomUUID(), attemptId: randomUUID(), instanceId, caseRevision: 1,
    case: { schemaVersion: 1, executionId: randomUUID(), caseId: randomUUID(), environmentId: randomUUID(), instructions: 'Escribe Ana y pulsa Enviar.',
      expected: [{ kind: 'semanticTextEquals', target: { role: 'status', occurrence: 'unique' }, value: 'Hola, Ana.' }] } };
}
export function result(r: ExecutionRequest): AgentResult {
  return { schemaVersion: 1, executionId: r.case.executionId, caseId: r.case.caseId, environmentId: r.case.environmentId,
    state: 'PASSED', functionalStatus: 'PASSED', expected: r.case.expected, observed: ['Hola, Ana.'], actions: [], errors: [],
    evidence: { file: 'final.png', bytes: 8, sha256: 'a'.repeat(64) }, durationMs: 1, modelRequests: 7, toolCalls: 8,
    usage: { status: 'missing', providerTokens: null, reservedTokens: 10, cost: null }, cleanup: 'CONFIRMED', modelMode: 'MOCK' };
}
const ref = (r: ExecutionRequest): EvidenceReference => ({ id: randomUUID(), projectId: r.projectId, executionId: r.case.executionId,
  caseId: r.case.caseId, sha256: 'a'.repeat(64), sizeBytes: 8, mediaType: 'image/png', state: 'AVAILABLE' });
const settle = () => new Promise<void>(resolve => setImmediate(resolve));
function setup(runner?: AttemptRunner, capacity = 1000) {
  const environment = randomUUID(); let calls = 0;
  const registry = new ExecutionRegistry(runner ?? (async r => { calls++; return { result: result(r), evidence: [ref(r)] }; }), environment, capacity);
  const r = request(registry.instanceId); r.case.environmentId = environment;
  return { registry, r, calls: () => calls };
}
describe('REQ005 local execution registry (no real browser)', () => {
  it('new attempt is immediately RUNNING; duplicate has no additional side effect', async () => {
    const { registry, r, calls } = setup();
    expect(registry.start(r.case.executionId, r).view.status).eq('RUNNING');
    expect(registry.start(r.case.executionId, r).created).eq(false);
    await settle(); expect(calls()).eq(1);
    expect(registry.start(r.case.executionId, r).view.status).eq('COMPLETED');
    expect(calls()).eq(1);
  });
  it('hash ignores JSON property order and does not mutate expected values', async () => {
    const { registry, r } = setup(); registry.start(r.case.executionId, r);
    const reordered = Object.fromEntries(Object.entries(r).reverse());
    expect(registry.start(r.case.executionId, reordered).created).eq(false);
    await settle(); expect(registry.get(r.case.executionId, r.attemptId).result?.expected).deep.eq(r.case.expected);
  });
  for (const field of ['attemptId', 'projectId', 'caseRevision', 'instanceId', 'case'] as const) {
    it('conflicts on changed ' + field, async () => {
      const { registry, r } = setup(); registry.start(r.case.executionId, r);
      const changed = { ...r, [field]: field === 'caseRevision' ? 2 : field === 'case' ? { ...r.case, instructions: 'Otra acción' } : randomUUID() };
      expect(() => registry.start(r.case.executionId, changed)).throws(); await settle();
    });
  }
  it('rejects unknown schema fields and non-UUID identity', () => {
    const { registry, r } = setup();
    expect(() => registry.start(r.case.executionId, { ...r, extra: true })).throws('REQUEST_CONTRACT');
    expect(() => registry.start('bad', r)).throws('REQUEST_CONTRACT');
    expect(() => registry.start(r.case.executionId, { ...r, case: { ...r.case, extra: true } })).throws('REQUEST_CONTRACT');
  });
  it('denies wrong environment and path mismatch before runner', () => {
    const { registry, r } = setup();
    expect(() => registry.start(randomUUID(), r)).throws('IDENTITY_CONFLICT');
    expect(() => registry.start(r.case.executionId, { ...r, case: { ...r.case, environmentId: randomUUID() } })).throws('ENVIRONMENT_DENIED');
  });
  it('retains terminal entries at capacity instead of evicting and replaying', async () => {
    const { registry, r } = setup(undefined, 1); registry.start(r.case.executionId, r); await settle();
    const other = request(registry.instanceId); other.case.environmentId = r.case.environmentId;
    expect(() => registry.start(other.case.executionId, other)).throws('CAPACITY');
    expect(registry.start(r.case.executionId, r).created).eq(false);
  });
  it('one active attempt; reuse of attemptId under another execution denied', async () => {
    let release!: () => void; const wait = new Promise<void>(resolve => { release = resolve; });
    const { registry, r } = setup(async input => { await wait; return { result: result(input), evidence: [ref(input)] }; });
    registry.start(r.case.executionId, r);
    const other = { ...r, attemptId: randomUUID(), case: { ...r.case, executionId: randomUUID() } };
    expect(() => registry.start(other.case.executionId, other)).throws('CAPACITY');
    release(); await settle();
    expect(() => registry.start(other.case.executionId, { ...other, attemptId: r.attemptId })).throws('ATTEMPT_CONFLICT');
  });
  it('returns a detached view, unknown/mismatched attempt is not permission to run', async () => {
    const { registry, r } = setup(); registry.start(r.case.executionId, r);
    const view = registry.get(r.case.executionId, r.attemptId); view.status = 'CANCELLED';
    expect(registry.get(r.case.executionId, r.attemptId).status).eq('RUNNING');
    expect(() => registry.get(r.case.executionId, randomUUID())).throws('ATTEMPT_NOT_FOUND'); await settle();
  });
  it('observes rejection as terminal ERROR without unhandled rejection', async () => {
    const { registry, r } = setup(async () => { throw new Error('sensitive dependency'); });
    registry.start(r.case.executionId, r); await settle();
    const view = registry.get(r.case.executionId, r.attemptId);
    expect(view.status).eq('ERROR'); expect(JSON.stringify(view)).not.contains('sensitive');
  });
  it('reports actual stage and counters with monotonically increasing sequence', async () => {
    const { registry, r } = setup(async (input, _signal, progress) => { progress({ stage: 'CONNECTED', modelRequests: 0, toolCalls: 0 }); return { result: result(input), evidence: [ref(input)] }; });
    registry.start(r.case.executionId, r); await settle();
    const view = registry.get(r.case.executionId, r.attemptId); expect(view.progress.sequence).eq(3); expect(view.progress.stage).eq('COMPLETED');
    expect(view.progress).not.have.property('percent');
  });
  for (const ambiguous of [false, true]) it('cancellation waits for cleanup; uncertainty=' + ambiguous, async () => {
    let release!: () => void; const wait = new Promise<void>(resolve => { release = resolve; });
    const { registry, r } = setup(async (input, signal) => {
      await wait; expect(signal.aborted).eq(true); const out = result(input); out.state = 'ERROR'; out.errors = ['EXECUTION_ABORTED'];
      if (ambiguous) out.actions = [{ tool: 'browser_click', effect: 'UNKNOWN' }];
      return { result: out, evidence: [] };
    });
    registry.start(r.case.executionId, r); await settle();
    expect(registry.cancel(r.case.executionId, r.attemptId).status).eq('CANCEL_REQUESTED');
    expect(registry.get(r.case.executionId, r.attemptId).cleanupConfirmed).eq(false);
    release(); await settle();
    expect(registry.get(r.case.executionId, r.attemptId).status).eq(ambiguous ? 'ERROR' : 'CANCELLED');
  });
  it('completion race is real completion, not fabricated cancellation', async () => {
    const { registry, r } = setup(); registry.start(r.case.executionId, r); registry.cancel(r.case.executionId, r.attemptId); await settle();
    expect(registry.get(r.case.executionId, r.attemptId).status).eq('COMPLETED');
    expect(registry.cancel(r.case.executionId, r.attemptId).status).eq('COMPLETED');
  });
  for (const failure of ['cleanup', 'evidence', 'engine', 'deadline']) it('technical ' + failure + ' never becomes success', async () => {
    const { registry, r } = setup(async input => {
      const out = result(input);
      if (failure === 'cleanup') out.cleanup = 'FAILED';
      if (failure === 'engine' || failure === 'deadline') { out.state = 'ERROR'; out.errors = [failure === 'deadline' ? 'EXECUTION_ABORTED' : 'EVIDENCE_UPLOAD_UNCERTAIN']; }
      return { result: out, evidence: failure === 'evidence' ? [] : [ref(input)] };
    });
    registry.start(r.case.executionId, r); await settle(); expect(registry.get(r.case.executionId, r.attemptId).status).eq('ERROR');
  });
  it('functional mismatch is COMPLETED/FAILED and drain refuses new attempts', async () => {
    const { registry, r } = setup(async input => { const out = result(input); out.state = 'FAILED'; out.functionalStatus = 'FAILED'; return { result: out, evidence: [ref(input)] }; });
    registry.start(r.case.executionId, r); await registry.drain();
    const view = registry.get(r.case.executionId, r.attemptId); expect(view.status).eq('COMPLETED'); expect(view.result?.functionalStatus).eq('FAILED');
    const other = request(registry.instanceId); other.case.environmentId = r.case.environmentId;
    expect(() => registry.start(other.case.executionId, other)).throws('CAPACITY');
  });
});
describe('REQ005 Express contract over isolated loopback', () => {
  it('health, 202, repeat 200, conflict 409, lookup 404 and malformed JSON', async function () {
    this.timeout(15000);
    const { registry, r } = setup(); const server = createApp(new ExecutionFacade(registry)).listen(0, '127.0.0.1');
    await new Promise<void>(resolve => server.once('listening', resolve)); const address = server.address();
    if (!address || typeof address === 'string') throw Error(); const base = `http://127.0.0.1:${address.port}`;
    try {
      expect(await (await fetch(base + '/internal/v1/health')).json()).deep.eq({ instanceId: registry.instanceId, mode: 'MOCK' });
      const path = base + '/internal/v1/executions/' + r.case.executionId;
      const post = (body: unknown) => fetch(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
      expect((await post(r)).status).eq(202); expect((await post(r)).status).eq(200);
      expect((await post({ ...r, caseRevision: 2 })).status).eq(409);
      expect((await fetch(path + '?attemptId=' + randomUUID())).status).eq(404);
      expect((await fetch(path + '?attemptId=' + r.attemptId)).status).eq(200);
      expect((await fetch(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{' })).status).eq(400);
    } finally { await registry.drain(); server.closeAllConnections(); await new Promise<void>(resolve => server.close(() => resolve())); }
  });
});
