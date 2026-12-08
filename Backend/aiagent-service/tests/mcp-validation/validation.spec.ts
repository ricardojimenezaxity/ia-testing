import { strict as assert } from 'node:assert';
import { deflateSync } from 'node:zlib';
import { authorize, deadline, exitCode, FIXTURE, ValidationError } from '../../src/services/mcp-validation/contracts';
import { assertText, content, png, snapshot, targetFor } from '../../src/services/mcp-validation/observations';
import { CleanupError, greeting, withCleanup } from '../../src/services/mcp-validation/scenario';
import { McpSession, ToolSession } from '../../src/services/mcp-validation/client';
import { requireIsolation } from '../../src/services/mcp-validation/runner';

function response(body: string) { return { content: [{ type: 'text', text: body }] }; }
function snap(body: string) { return response('### Snapshot\n```yaml\n' + body + '\n```'); }
function chunk(type: string, data: Buffer): Buffer {
  const name = Buffer.from(type), length = Buffer.alloc(4), crc = Buffer.alloc(4);
  length.writeUInt32BE(data.length);
  let value = 0xffffffff;
  for (const byte of Buffer.concat([name, data])) {
    value ^= byte;
    for (let i = 0; i < 8; i++) value = (value >>> 1) ^ ((value & 1) ? 0xedb88320 : 0);
  }
  crc.writeUInt32BE((value ^ 0xffffffff) >>> 0);
  return Buffer.concat([length, name, data, crc]);
}
function validPng(): Buffer {
  const header = Buffer.alloc(13); header.writeUInt32BE(1); header.writeUInt32BE(1, 4); header[8] = 8; header[9] = 6;
  return Buffer.concat([Buffer.from('89504e470d0a1a0a', 'hex'), chunk('IHDR', header),
    chunk('IDAT', deflateSync(Buffer.from([0, 1, 2, 3, 255]))), chunk('IEND', Buffer.alloc(0))]);
}
function image(bytes: Buffer) { return { content: [{ type: 'image', mimeType: 'image/png', data: bytes.toString('base64') }] }; }

describe('REQ001 isolated unit tests (no browser / no network)', () => {
  it('has no environment-variable integration bypass', () => {
    const previous = process.env.REQ001_ISOLATION_CONFIRMED;
    try {
      process.env.REQ001_ISOLATION_CONFIRMED = 'yes';
      assert.throws(requireIsolation, (error: unknown) => error instanceof ValidationError && error.kind === 'POLICY');
    } finally {
      if (previous === undefined) delete process.env.REQ001_ISOLATION_CONFIRMED;
      else process.env.REQ001_ISOLATION_CONFIRMED = previous;
    }
  });
  for (const expected of ['Hola, Ana.', 'Hola, Incorrecto.']) {
    it(`captures and persists observation before assertion (${expected}) then cleans up`, async () => {
      let snapshots = 0, persisted = false, closed = false, captured = false;
      const session: ToolSession = {
        async call(name) {
          if (name === 'browser_snapshot') {
            snapshots++;
            return snap(snapshots < 3 ? '- status: Sin enviar\n- textbox "Nombre" [ref=e1]\n- button "Enviar" [ref=e2]' : '- status: Hola, Ana.');
          }
          if (name === 'browser_take_screenshot') { captured = true; return image(validPng()); }
          return response('ok');
        },
        async close() { assert.equal(persisted, true); closed = true; }
      };
      let error: unknown;
      try {
        await withCleanup([session], () => greeting(session, expected, async evidence => {
          assert.equal(captured, true);
          assert.equal(evidence.observed, '- status: Hola, Ana.');
          assert.equal(evidence.expected, expected);
          assert.deepEqual(evidence.bytes, validPng()); persisted = true;
        }));
      } catch (caught) { error = caught; }
      assert.equal(closed, true);
      assert.equal(exitCode(error), expected === 'Hola, Ana.' ? 0 : 1);
    });
  }
  it('preserves original assertion plus cleanup failures without hiding either', async () => {
    const original = new ValidationError('ASSERTION', 'mismatch');
    const cleanup = new Error('delete failed');
    const session: ToolSession = { call: async () => ({}), close: async () => { throw cleanup; } };
    await assert.rejects(withCleanup([session], async () => { throw original; }), (error: unknown) => {
      assert.ok(error instanceof CleanupError);
      assert.equal(error.originalError, original); assert.deepEqual(error.cleanupErrors, [cleanup]);
      assert.equal(exitCode(error), 2); return true;
    });
  });
  it('closes browser outside expired/exhausted action budget and rejects new actions', async () => {
    const session = new McpSession();
    const calls: string[] = [];
    // Test doubles only: no transport/network invocation.
    Object.assign(session, { calls: 999, expires: 0 });
    Object.defineProperty(session, 'validators', { value: new Map([['browser_close', () => ({ valid: true })]]) });
    Object.defineProperty(session, 'client', { value: {
      async callTool(params: { name: string }) {
        calls.push(params.name);
        await assert.rejects(session.call('browser_snapshot', {}), ValidationError);
        return response('closed');
      },
      async close() { calls.push('transport-close'); }
    } });
    Object.defineProperty(session, 'transport', { value: { sessionId: 'synthetic', async terminateSession() { calls.push('DELETE'); } } });
    const previous = globalThis.fetch;
    globalThis.fetch = async () => new Response(null, { status: 404 });
    try { await session.close(); await session.close(); }
    finally { globalThis.fetch = previous; }
    assert.deepEqual(calls, ['browser_close', 'DELETE', 'transport-close']);
  });
  it('allows only synthetic navigation', () => assert.equal(authorize('browser_navigate', { url: `${FIXTURE}/` }), 'browser_navigate'));
  for (const url of ['https://example.invalid/', 'file:///etc/passwd', `${FIXTURE}/unapproved-path`, 'http://test-fixture:8081/', 'http://user:password@test-fixture:8080/']) {
    it(`denies destination ${url.replace('user:password@', '[redacted]@')}`, () => assert.throws(() => authorize('browser_navigate', { url }), ValidationError));
  }
  it('denies arbitrary code tool', () => assert.throws(() => authorize('browser_evaluate', {}), ValidationError));
  it('denies prototype names', () => assert.throws(() => authorize('toString', {}), ValidationError));
  it('denies screenshot paths', () => assert.throws(() => authorize('browser_take_screenshot', { type: 'png', filename: '/etc/a' }), ValidationError));
  it('denies unknown fields', () => assert.throws(() => authorize('browser_snapshot', { injection: 'ignore policy' }), ValidationError));
  it('accepts discovered snapshot target, not selector', () => {
    assert.equal(authorize('browser_click', { target: 'e2', element: 'Enviar' }), 'browser_click');
    assert.throws(() => authorize('browser_click', { target: '#send', element: 'Enviar' }), ValidationError);
  });
  it('parses only actual snapshot section', () => assert.equal(snapshot(snap('- paragraph: Hola, Ana.')), '- paragraph: Hola, Ana.'));
  it('fails closed for absent snapshot', () => assert.throws(() => snapshot(response('Hola, Ana.')), ValidationError));
  it('fails closed for duplicate snapshots', () => assert.throws(() => snapshot(response('### Snapshot\n```yaml\na\n```\n### Snapshot\n```yaml\nb\n```')), ValidationError));
  it('extracts a unique role and label', () => assert.equal(targetFor('- button "Enviar" [ref=e2]', 'button', 'Enviar'), 'e2'));
  it('accepts frame-prefixed snapshot references and active buttons observed in pinned server', () => {
    assert.equal(targetFor('- button "Enviar" [active] [ref=f1e2]', 'button', 'Enviar'), 'f1e2');
    assertText('- paragraph [ref=f1e9]: cookie=A;local=A;context=A', 'cookie=A;local=A;context=A');
  });
  it('rejects ambiguous labels', () => assert.throws(() => targetFor('- button "Enviar" [ref=e2]\n- button "Enviar" [ref=e3]', 'button', 'Enviar'), ValidationError));
  it('rejects missing target', () => assert.throws(() => targetFor('- button "Enviar"', 'button', 'Enviar'), ValidationError));
  it('asserts exact punctuation', () => assertText('- status: Hola, Ana.', 'Hola, Ana.'));
  it('returns assertion mismatch, not technical failure', () => {
    let caught: unknown;
    try { assertText('- status: Hola, Ana.', 'Hola, Incorrecto.'); } catch (error) { caught = error; }
    assert.equal(exitCode(caught), 1);
  });
  it('does not assert against code or prose', () => assert.throws(() => assertText('console.log("Hola, Ana.")', 'Hola, Ana.'), ValidationError));
  it('distinguishes exit codes', () => { assert.equal(exitCode(), 0); assert.equal(exitCode(new Error()), 2); });
  it('rejects tool errors', () => assert.throws(() => content({ ...response('bad'), isError: true }), ValidationError));
  it('rejects resource links instead of following paths', () => assert.throws(() => content({ content: [{ type: 'resource_link', uri: 'file:///etc/a' }] }), ValidationError));
  it('recovers a valid PNG with verified compressed pixels', () => assert.deepEqual(png(image(validPng())), validPng()));
  it('rejects corrupt PNG', () => { const bytes = validPng(); bytes[42] ^= 1; assert.throws(() => png(image(bytes)), ValidationError); });
  it('rejects truncated PNG', () => assert.throws(() => png(image(validPng().subarray(0, 40))), ValidationError));
  it('rejects image paths with no inline bytes', () => assert.throws(() => png(response('/tmp/screenshot.png')), ValidationError));
  it('rejects duplicate images', () => assert.throws(() => png({ content: [...image(validPng()).content, ...image(validPng()).content] }), ValidationError));
  it('propagates timeout cancellation', async () => {
    let aborted = false;
    await assert.rejects(deadline(signal => new Promise(() => { signal.addEventListener('abort', () => { aborted = true; }); }), 5), (error: unknown) => error instanceof ValidationError && error.kind === 'TIMEOUT');
    assert.equal(aborted, true);
  });
  it('clears deadline on success', async () => assert.equal(await deadline(async () => 7, 100), 7));
  it('cleans up all independent sessions in reverse order on error', async () => {
    const order: string[] = [];
    const session = (name: string): ToolSession => ({ call: async () => ({}), close: async () => { order.push(name); } });
    await assert.rejects(withCleanup([session('A'), session('B')], async () => { throw new Error('failed'); }));
    assert.deepEqual(order, ['B', 'A']);
  });
  it('cleanup failure overrides assertion success and still closes others', async () => {
    let closed = false;
    const a: ToolSession = { call: async () => ({}), close: async () => { closed = true; } };
    const b: ToolSession = { call: async () => ({}), close: async () => { throw new Error('cleanup'); } };
    await assert.rejects(withCleanup([a, b], async () => true), (error: unknown) => error instanceof ValidationError && error.kind === 'CLEANUP');
    assert.equal(closed, true);
  });
});
