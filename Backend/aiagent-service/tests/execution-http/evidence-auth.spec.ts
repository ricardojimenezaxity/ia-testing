import { expect } from 'chai';
import { randomUUID, createHash } from 'node:crypto';
import { createServer, Server } from 'node:http';
import { AddressInfo } from 'node:net';
import { ClientCredentialsProvider, EvidenceAuthConfig, readClientSecret } from '../../src/services/execution-http/evidence-auth';
import { parseRuntimeConfig } from '../../src/services/execution-http/config';
import { RemoteEvidenceSink } from '../../src/services/execution-http/evidence';
import { request } from './registry.spec';

const base = 'https://gateway.example/evidence/';
const destination = new URL(`api/v1/projects/${randomUUID()}/executions/${randomUUID()}/evidences`, base);
const config: EvidenceAuthConfig = { type: 'oauth2-client-credentials', tokenEndpoint: 'https://identity.example/realms/qa/protocol/openid-connect/token',
  clientId: 'node-evidence', clientSecretFile: '/run/req006/secrets/node-evidence' };
const token = () => Response.json({ access_token: 'synthetic.access-token', token_type: 'Bearer', expires_in: 60 });
async function failure(work: () => Promise<unknown>, code: string): Promise<void> {
  let message = ''; try { await work(); } catch (e) { message = (e as Error).message; }
  expect(message).eq(code);
}
describe('REQ006 technical Evidence auth (controlled doubles, no Keycloak)', () => {
  it('uploads to the exact configured gateway prefix with bearer, never the origin root', async () => {
    const r = request(randomUUID());
    const png = Buffer.from('89504e470d0a1a0a', 'hex');
    let uploads = 0, acquisitions = 0;
    const p = new ClientCredentialsProvider(config, base, async () => { acquisitions++; return token(); }, () => 'synthetic');
    const sink = new RemoteEvidenceSink(base, r, async (url, init) => {
      uploads++;
      expect(String(url)).eq(`https://gateway.example/evidence/api/v1/projects/${r.projectId}/executions/${r.case.executionId}/evidences`);
      expect(init?.method).eq('POST'); expect(init?.redirect).eq('error');
      const headers = new Headers(init?.headers);
      expect(headers.get('Authorization')).eq('Bearer synthetic.access-token');
      expect(headers.get('Idempotency-Key')).eq(r.attemptId);
      return Response.json({ id: randomUUID(), projectId: r.projectId, executionId: r.case.executionId, caseId: r.case.caseId,
        sha256: createHash('sha256').update(png).digest('hex'), sizeBytes: png.length, mediaType: 'image/png', state: 'AVAILABLE' });
    }, p);
    await sink.save(png); expect(uploads).eq(1); expect(acquisitions).eq(1); expect(sink.reference?.state).eq('AVAILABLE');
  });
  for (const value of ['https://gateway.example/evidence', 'https://gateway.example/evidence/?callback=x',
    'https://gateway.example/evidence/#fragment', 'https://gateway.example/evidence/%2e%2e/', 'https://gateway.example/evidence/../',
    'https://user:password@gateway.example/evidence/']) {
    it('rejects noncanonical or arbitrary base URL components: ' + value, () => {
      expect(() => new RemoteEvidenceSink(value, request(randomUUID()))).throws('EVIDENCE_CONFIG');
    });
  }
  it('caches with skew, expires and singleflights concurrent requests; secret is reacquired', async () => {
    let clock = 0, calls = 0, reads = 0;
    const p = new ClientCredentialsProvider(config, base, async () => { calls++; return token(); }, () => { reads++; return 'synthetic-test-only'; }, () => clock);
    expect(await Promise.all(Array.from({ length: 20 }, () => p.headerFor(destination)))).length(20);
    expect(calls).eq(1); expect(reads).eq(1);
    clock = 53999; await p.headerFor(destination); expect(calls).eq(1);
    clock = 54000; await Promise.all([p.headerFor(destination), p.headerFor(destination)]); expect(calls).eq(2); expect(reads).eq(2);
    p.invalidate('Bearer stale-other-token'); await p.headerFor(destination); expect(calls).eq(2);
    p.invalidate('Bearer synthetic.access-token'); await p.headerFor(destination); expect(calls).eq(3);
  });
  for (const url of ['https://evil.example/', base + 'api/v1/projects/x/executions/x/evidences', destination.href + '?callback=https://evil.example',
    destination.href + '/extra', destination.href.replace('/evidence/', '/evidence-other/')]) {
    it('denies wrong destination before acquiring credentials: ' + url, async () => {
      let calls = 0;
      const p = new ClientCredentialsProvider(config, base, async () => { calls++; return token(); }, () => { throw new Error('must not read'); });
      await failure(() => p.headerFor(new URL(url)), 'EVIDENCE_AUTH_DESTINATION'); expect(calls).eq(0);
    });
  }
  for (const patch of [{ access_token: '' }, { access_token: 'bad\r\nheader' }, { access_token: 'x'.repeat(8193) }, { access_token: null },
    { token_type: 'Basic' }, { expires_in: 0 }, { expires_in: -1 }, { expires_in: '60' }, { expires_in: 86401 }]) {
    it('rejects invalid token response without exposing payload: ' + Object.keys(patch)[0], async () => {
      const p = new ClientCredentialsProvider(config, base, async () => Response.json({ access_token: 'synthetic', token_type: 'Bearer', expires_in: 60, ...patch }), () => 'synthetic');
      await failure(() => p.headerFor(destination), 'EVIDENCE_AUTH_UNAVAILABLE');
    });
  }
  for (const response of [() => new Response('invalid JSON'), () => new Response('x'.repeat(16001)), () => Response.json({ token_type: 'Bearer', expires_in: 60 }),
    () => new Response(null, { status: 302, headers: { Location: 'https://evil.example/' } }), () => new Response(null, { status: 401 })]) {
    it('fails closed on missing/malformed/oversized or rejected response; no retry', async () => {
      let calls = 0;
      const p = new ClientCredentialsProvider(config, base, async () => { calls++; return response(); }, () => 'synthetic');
      await failure(() => p.headerFor(destination), 'EVIDENCE_AUTH_UNAVAILABLE'); expect(calls).eq(1);
    });
  }
  it('uses fixed endpoint, bounded timeout, form credentials and safe error codes, clears failed singleflight', async () => {
    let calls = 0;
    const p = new ClientCredentialsProvider(config, base, async (url, init) => {
      calls++; expect(url).eq(config.tokenEndpoint); expect(init?.redirect).eq('error'); expect(init?.signal).instanceOf(AbortSignal);
      const body = init?.body as URLSearchParams;
      expect(body.get('grant_type')).eq('client_credentials'); expect(body.get('client_id')).eq(config.clientId);
      expect(body.get('client_secret')).eq('synthetic-not-a-real-secret');
      if (calls === 1) throw new Error('synthetic-not-a-real-secret'); return token();
    }, () => 'synthetic-not-a-real-secret');
    await failure(() => p.headerFor(destination), 'EVIDENCE_AUTH_UNAVAILABLE');
    expect(await p.headerFor(destination)).eq('Bearer synthetic.access-token'); expect(calls).eq(2);
  });
  for (const endpoint of ['http://keycloak:8080/token', 'http://identity.example/token', 'https://u:p@identity.example/token',
    'https://identity.example/token?secret=x', 'https://identity.example/token#x']) {
    it('rejects untrusted endpoint configuration ' + endpoint, () => {
      expect(() => new ClientCredentialsProvider({ ...config, tokenEndpoint: endpoint, allowHttpLoopback: true }, base)).throws('EVIDENCE_AUTH_CONFIG');
    });
  }
  it('requires explicit loopback opt-in and authenticated TLS Evidence', () => {
    expect(() => new ClientCredentialsProvider({ ...config, tokenEndpoint: 'http://127.0.0.1:8080/token' }, base)).throws();
    expect(() => new ClientCredentialsProvider(config, 'http://evidence:9091/')).throws('EVIDENCE_AUTH_TLS');
    expect(() => new ClientCredentialsProvider({ ...config, clientSecretFile: '/run/req006/secrets/../secret' }, base)).throws();
    expect(() => readClientSecret('/not-an-authorized-secret')).throws('EVIDENCE_AUTH_SECRET');
  });
  it('rejects incomplete auth and auth in old profile; preserves anonymous REQ005 schema', () => {
    const old = { mode: 'MOCK', runId: randomUUID(), environmentId: randomUUID(), targetUrl: 'http://test-fixture:8080/',
      mcpEndpoint: 'http://playwright-mcp:8931/mcp', evidenceUrl: 'http://evidence:9091/', bindAddress: '172.20.0.2' };
    expect(parseRuntimeConfig(old).profile).eq(undefined);
    expect(() => parseRuntimeConfig({ ...old, evidenceAuth: config })).throws('RUNTIME_CONFIG');
    expect(() => parseRuntimeConfig({ ...old, profile: 'req006' })).throws('RUNTIME_CONFIG');
    expect(() => parseRuntimeConfig({ ...old, profile: 'req006', evidenceAuth: { ...config, clientSecret: 'forbidden' } })).throws('RUNTIME_CONFIG');
    expect(parseRuntimeConfig({ ...old, profile: 'req006', evidenceUrl: base, evidenceAuth: config }).profile).eq('req006');
  });
  it('does not upload on secret/token failure and never falls back anonymously', async () => {
    let uploads = 0;
    const p = new ClientCredentialsProvider(config, base, async () => { throw new Error('not available'); }, () => 'synthetic');
    const sink = new RemoteEvidenceSink(base, request(randomUUID()), async () => { uploads++; return token(); }, p);
    await failure(() => sink.save(Buffer.from('89504e470d0a1a0a', 'hex')), 'EVIDENCE_AUTH_UNAVAILABLE'); expect(uploads).eq(0);
  });
});

describe('REQ006 loopback HTTP token + Evidence servers (not real OAuth integration)', function () {
  this.timeout(15000);
  let server: Server, local: string, acquisitions: number, uploads: Buffer[], authHeaders: string[], status: number;
  const png = Buffer.from('89504e470d0a1a0a', 'hex');
  const r = request(randomUUID());
  beforeEach(async () => {
    acquisitions = 0; uploads = []; authHeaders = []; status = 401;
    server = createServer((req, res) => {
      const chunks: Buffer[] = [];
      req.on('data', (chunk: Buffer) => chunks.push(chunk));
      req.on('end', () => {
        if (req.url === '/token') {
          acquisitions++;
          const fields = new URLSearchParams(Buffer.concat(chunks).toString());
          if (fields.get('grant_type') !== 'client_credentials' || fields.get('client_secret') !== 'synthetic') { res.writeHead(400).end(); return; }
          res.setHeader('Content-Type', 'application/json');
          res.end(JSON.stringify({ access_token: `synthetic-${acquisitions}`, token_type: 'Bearer', expires_in: 60 })); return;
        }
        uploads.push(Buffer.concat(chunks)); authHeaders.push(req.headers.authorization ?? '');
        if (uploads.length === 1 || status !== 401) { res.writeHead(status).end(); return; }
        res.setHeader('Content-Type', 'application/json');
        res.end(JSON.stringify({ id: randomUUID(), projectId: r.projectId, executionId: r.case.executionId, caseId: r.case.caseId,
          sha256: createHash('sha256').update(png).digest('hex'), sizeBytes: png.length, mediaType: 'image/png', state: 'AVAILABLE' }));
      });
    });
    await new Promise<void>(resolve => server.listen(0, '127.0.0.1', resolve));
    local = `http://127.0.0.1:${(server.address() as AddressInfo).port}/`;
  });
  afterEach(async () => { server.closeAllConnections(); await new Promise<void>((resolve, reject) => server.close(e => e ? reject(e) : resolve())); });
  function sink(): RemoteEvidenceSink {
    const p = new ClientCredentialsProvider({ ...config, tokenEndpoint: local + 'token', allowHttpLoopback: true }, local, fetch, () => 'synthetic');
    return new RemoteEvidenceSink(local, r, fetch, p);
  }
  it('401 invalidates and reacquires once, same exact multipart bytes; no user token', async () => {
    const s = sink(); await s.save(png);
    expect(acquisitions).eq(2); expect(uploads.length).eq(2); expect(uploads[0].equals(uploads[1])).eq(true);
    expect(authHeaders).deep.eq(['Bearer synthetic-1', 'Bearer synthetic-2']); expect(s.reference?.state).eq('AVAILABLE');
  });
  it('403 never refreshes or retries', async () => {
    status = 403; await failure(() => sink().save(png), 'EVIDENCE_UPLOAD_REJECTED'); expect(uploads.length).eq(1); expect(acquisitions).eq(1);
  });
  it('persistent 401 allows only one refresh', async () => {
    const p = new ClientCredentialsProvider({ ...config, tokenEndpoint: local + 'token', allowHttpLoopback: true }, local, fetch, () => 'synthetic');
    let calls = 0;
    const s = new RemoteEvidenceSink(local, r, async () => { calls++; return new Response(null, { status: 401 }); }, p);
    await failure(() => s.save(png), 'EVIDENCE_UPLOAD_REJECTED'); expect(calls).eq(2); expect(acquisitions).eq(2);
  });
  it('does not follow token endpoint redirects over real HTTP', async () => {
    let redirected = 0;
    server.removeAllListeners('request');
    server.on('request', (req, res) => {
      if (req.url === '/token') { res.writeHead(302, { Location: local + 'unexpected' }).end(); }
      else { redirected++; res.end(); }
    });
    await failure(() => sink().save(png), 'EVIDENCE_AUTH_UNAVAILABLE'); expect(redirected).eq(0);
  });
  it('bounds a stalled token response body by the network timeout', async function () {
    this.timeout(12000);
    server.removeAllListeners('request');
    server.on('request', (_req, res) => { res.writeHead(200, { 'Content-Type': 'application/json' }); res.write('{'); });
    await failure(() => sink().save(png), 'EVIDENCE_AUTH_UNAVAILABLE'); expect(uploads.length).eq(0);
  });
});
