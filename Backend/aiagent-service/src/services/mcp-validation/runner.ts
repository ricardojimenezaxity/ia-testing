import { mkdir, writeFile } from 'node:fs/promises';
import { createHash, randomUUID } from 'node:crypto';
import { resolve } from 'node:path';
import { readFileSync, lstatSync } from 'node:fs';
import { hostname } from 'node:os';
import { z } from 'zod';
import { McpSession } from './client';
import { exitCode, ValidationError } from './contracts';
import { CleanupError, greeting, isolation, withCleanup } from './scenario';
import { assertText, snapshot } from './observations';

export function requireIsolation(): void {
  try {
    const path = '/run/req001/isolation.json';
    const parent = lstatSync('/run/req001'), file = lstatSync(path);
    if (parent.uid !== 0 || parent.isSymbolicLink() || (parent.mode & 0o022) || file.uid !== 0 || !file.isFile() || file.isSymbolicLink() || (file.mode & 0o222) || file.size > 32000) throw Error('Untrusted attestation');
    const attestation = z.object({ status: z.literal('PASS'), blocker: z.literal(''), clientHostname: z.literal(hostname()),
      containerIds: z.array(z.string().regex(/^[a-f0-9]{64}$/)).length(3), networkId: z.string().regex(/^[a-f0-9]{64}$/),
      issuedAt: z.number(), expiresAt: z.number() }).parse(JSON.parse(readFileSync(path, 'utf8').replace(/^\uFEFF/, '')));
    if (attestation.issuedAt > Date.now() || attestation.expiresAt <= Date.now() || attestation.expiresAt - attestation.issuedAt > 600000) throw Error('Attestation expired');
  } catch { throw new ValidationError('POLICY', 'Missing, invalid or expired root-owned Docker isolation attestation'); }
}

export async function run(): Promise<void> {
  requireIsolation();
  const expected = process.argv.includes('--mismatch') ? 'Hola, Incorrecto.' : 'Hola, Ana.';
  const directory = resolve('.tmp/req001/evidence', randomUUID());
  await mkdir(directory, { recursive: true, mode: 0o700 });
  const a = new McpSession(), b = new McpSession();
  let error: unknown;
  const report: Record<string, unknown> = { executionId: directory.split(/[\\/]/).pop(), expected,
    transport: 'StreamableHTTP', realIntegration: true, checks: {}, cleanup: 'NOT_CONFIRMED' };
  try {
    await withCleanup([a, b], async () => {
      await a.connect(); await b.connect();
      report.discovery = a.metadata;
      await greeting(a, expected, async ({ bytes, observed, expected: expectation }) => {
        await writeFile(resolve(directory, 'greeting.png'), bytes, { flag: 'wx', mode: 0o600 });
        report.observation = { snapshot: observed, expected: expectation };
        report.png = { file: 'greeting.png', bytes: bytes.length, sha256: createHash('sha256').update(bytes).digest('hex') };
      });
      await isolation(a, b);
      await b.call('browser_navigate', { url: 'http://test-fixture:8080/restrictions' });
      assertText(snapshot(await b.call('browser_snapshot', {})), 'Subresource denied');
      let redirectDenied = false;
      try { await b.call('browser_navigate', { url: 'http://test-fixture:8080/redirect-denied' }); }
      catch (error) { redirectDenied = error instanceof ValidationError && error.kind === 'TOOL'; }
      if (!redirectDenied) throw new ValidationError('CONTRACT', 'Controlled redirect unexpectedly accessible');
      for (const [name, args] of [['browser_navigate', { url: 'file:///etc/passwd' }], ['browser_navigate', { url: 'http://test-fixture:8081/' }], ['browser_evaluate', {}]] as const) {
        let denied = false;
        try { await a.call(name, args); } catch (error) { denied = error instanceof ValidationError && error.kind === 'POLICY'; }
        if (!denied) throw new ValidationError('CONTRACT', 'Denied action was accepted');
      }
      let timeout = false;
      try { await a.call('browser_navigate', { url: 'http://test-fixture:8080/slow' }); }
      catch (error) { timeout = error instanceof ValidationError && (error.kind === 'TOOL' || error.kind === 'TIMEOUT'); }
      if (!timeout) throw new ValidationError('CONTRACT', 'Expected remote navigation timeout');
      report.checks = { greeting: 'PASS', png: 'PASS', independentState: 'PASS',
        policyRestrictions: 'PASS', controlledRedirectAndSubresource: 'PASS', navigationTimeout: 'PASS', noRemoteResources: 'HOST_CHECK_REQUIRED' };
    });
    report.cleanup = 'DELETE_AND_STALE_SESSION_404_CONFIRMED';
  } catch (caught) {
    error = caught;
    report.cleanup = caught instanceof CleanupError ? 'NOT_CONFIRMED' : 'DELETE_AND_STALE_SESSION_404_CONFIRMED';
    if (caught instanceof CleanupError) {
      report.originalErrorKind = caught.originalError instanceof ValidationError ? caught.originalError.kind : caught.originalError ? 'TRANSPORT_OR_INTERNAL' : undefined;
      report.originalErrorMessage = caught.originalError instanceof Error ? caught.originalError.message : undefined;
      report.cleanupErrors = caught.cleanupErrors.map(item => item instanceof ValidationError ? item.kind : 'TRANSPORT_OR_INTERNAL');
      report.cleanupErrorMessages = caught.cleanupErrors.map(item => item instanceof Error ? item.message : 'unknown');
    }
  }
  report.exitCode = exitCode(error);
  report.errorKind = error instanceof ValidationError ? error.kind : error ? 'TRANSPORT_OR_INTERNAL' : undefined;
  report.errorMessage = error instanceof Error ? error.message.slice(0, 1000) : undefined;
  report.acceptance = 'NOT_VERIFIED'; // Runtime network restrictions and residual-process checks are mandatory separately.
  await writeFile(resolve(directory, 'report.json'), JSON.stringify(report, null, 2), { flag: 'wx', mode: 0o600 });
  console.log(JSON.stringify({ directory, exitCode: report.exitCode, errorKind: report.errorKind,
    errorMessage: report.errorMessage, originalErrorMessage: report.originalErrorMessage, cleanupErrorMessages: report.cleanupErrorMessages, checks: report.checks }));
  process.exitCode = exitCode(error);
}
if (require.main === module) void run().catch(error => {
  console.error(JSON.stringify({ errorKind: error instanceof ValidationError ? error.kind : 'INTERNAL', exitCode: exitCode(error) }));
  process.exitCode = exitCode(error);
});
