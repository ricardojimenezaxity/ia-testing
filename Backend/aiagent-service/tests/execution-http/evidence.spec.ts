import { expect } from 'chai';
import { createHash, randomUUID } from 'node:crypto';
import { RemoteEvidenceSink } from '../../src/services/execution-http/evidence';
import { request } from './registry.spec';
import { scriptedCompletion } from '../../src/services/execution-http/mock-model';
const bytes = Buffer.from('89504e470d0a1a0a', 'hex');
describe('REQ005 Evidence transfer (HTTP doubles, not real custody)', () => {
  for (const status of [200, 201]) it('accepts only verified scoped AVAILABLE metadata HTTP ' + status, async () => {
    const r = request(randomUUID()); let calls = 0;
    const sink = new RemoteEvidenceSink('http://evidence:9091/', r, async (url, init) => {
      calls++; expect(String(url)).eq(`http://evidence:9091/api/v1/projects/${r.projectId}/executions/${r.case.executionId}/evidences`);
      const headers = new Headers(init?.headers);
      expect(headers.get('Idempotency-Key')).eq(r.attemptId); expect(headers.has('Authorization')).eq(false); expect(init?.redirect).eq('error');
      const form = await new Response(init?.body, { headers }).formData(); expect(form.get('caseId')).eq(r.case.caseId);
      expect(Buffer.from(await (form.get('file') as Blob).arrayBuffer())).deep.eq(bytes);
      return Response.json({ id: randomUUID(), projectId: r.projectId, executionId: r.case.executionId, caseId: r.case.caseId,
        sha256: createHash('sha256').update(bytes).digest('hex'), sizeBytes: bytes.length, mediaType: 'image/png', state: 'AVAILABLE' }, { status });
    });
    await sink.save(bytes); expect(calls).eq(1); expect(sink.reference?.state).eq('AVAILABLE');
  });
  for (const field of ['id', 'projectId', 'executionId', 'caseId', 'sha256', 'sizeBytes', 'mediaType', 'state']) it('rejects invalid evidence ' + field, async () => {
    const r = request(randomUUID());
    const sink = new RemoteEvidenceSink('http://evidence:9091/', r, async () => Response.json({ id: randomUUID(), projectId: r.projectId,
      executionId: r.case.executionId, caseId: r.case.caseId, sha256: createHash('sha256').update(bytes).digest('hex'), sizeBytes: bytes.length,
      mediaType: 'image/png', state: 'AVAILABLE', [field]: field === 'sizeBytes' ? 9 : 'wrong' }));
    let failed = false; try { await sink.save(bytes); } catch { failed = true; } expect(failed).eq(true); expect(sink.reference).eq(undefined);
  });
  it('ambiguous upload repeats exact immutable bytes at most three times', async () => {
    const r = request(randomUUID()); const received: Buffer[] = [];
    const sink = new RemoteEvidenceSink('http://evidence:9091/', r, async (_url, init) => {
      const form = await new Response(init?.body, { headers: init?.headers }).formData();
      received.push(Buffer.from(await (form.get('file') as Blob).arrayBuffer())); throw new Error('timeout');
    });
    try { await sink.save(bytes); } catch { /* expected uncertainty */ }
    expect(received.length).eq(3); expect(received.every(b => b.equals(bytes))).eq(true);
    let rejected = false; try { await sink.save(Buffer.concat([bytes, Buffer.from('different')])); } catch { rejected = true; } expect(rejected).eq(true);
  });
  for (const status of [302, 400, 409]) it('does not retry rejected status ' + status, async () => {
    let calls = 0; const sink = new RemoteEvidenceSink('http://evidence:9091/', request(randomUUID()), async () => { calls++; return new Response(null, { status }); });
    try { await sink.save(bytes); } catch { /* expected */ } expect(calls).eq(1);
  });
  it('bounds response and refuses invalid PNG before HTTP', async () => {
    let calls = 0; const sink = new RemoteEvidenceSink('http://evidence:9091/', request(randomUUID()), async () => { calls++; return new Response('x'.repeat(16001)); });
    try { await sink.save(Buffer.from('not PNG')); } catch { /* expected */ } expect(calls).eq(0);
    try { await sink.save(bytes); } catch { /* expected */ } expect(calls).eq(1); expect(sink.reference).eq(undefined);
  });
});
describe('REQ005 synthetic model remains distinct from engine and real inference', () => {
  for (const name of ['Ana', 'Luis']) it('selects ' + name + ' from instructions, not expected assertion', () => {
    const response = scriptedCompletion({ messages: [{ role: 'user', content: JSON.stringify({ authorizedTask: 'Escribe ' + name, trustedTarget: 'http://test-fixture:8080/' }) },
      { role: 'tool', content: '{"content":[]}' }, { role: 'tool', content: JSON.stringify({ content: [{ text: '- textbox "Nombre" [ref=e2]' }] }) }] });
    expect(JSON.stringify(response)).contains(name); expect(JSON.stringify(response)).contains('browser_fill_form');
  });
});
