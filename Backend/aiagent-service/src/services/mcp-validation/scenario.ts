import { ToolSession } from './client';
import { FIXTURE, ValidationError } from './contracts';
import { assertText, png, snapshot, targetFor } from './observations';

export interface GreetingEvidence { observed: string; expected: string; bytes: Buffer }
export async function greeting(session: ToolSession, expected: string,
  persist: (evidence: GreetingEvidence) => Promise<void> = async () => {}): Promise<Buffer> {
  await session.call('browser_navigate', { url: `${FIXTURE}/` });
  let observed = snapshot(await session.call('browser_snapshot', {}));
  assertText(observed, 'Sin enviar');
  await session.call('browser_fill_form', { fields: [{ name: 'Nombre', type: 'textbox',
    target: targetFor(observed, 'textbox', 'Nombre'), value: 'Ana' }] });
  observed = snapshot(await session.call('browser_snapshot', {}));
  await session.call('browser_click', { target: targetFor(observed, 'button', 'Enviar'), element: 'Enviar' });
  observed = snapshot(await session.call('browser_snapshot', {}));
  const bytes = png(await session.call('browser_take_screenshot', { type: 'png', scale: 'css' }));
  await persist({ observed, expected, bytes });
  assertText(observed, expected);
  return bytes;
}

export async function isolation(a: ToolSession, b: ToolSession): Promise<void> {
  await a.call('browser_navigate', { url: `${FIXTURE}/state` });
  let observed = snapshot(await a.call('browser_snapshot', {}));
  assertText(observed, 'cookie=empty;local=empty;context=empty');
  await a.call('browser_click', { target: targetFor(observed, 'button', 'Guardar estado'), element: 'Guardar estado' });
  observed = snapshot(await a.call('browser_snapshot', {}));
  assertText(observed, 'cookie=A;local=A;context=A');
  await b.call('browser_navigate', { url: `${FIXTURE}/state` });
  const fresh = snapshot(await b.call('browser_snapshot', {}));
  assertText(fresh, 'cookie=empty;local=empty;context=empty');
  assertText(fresh, 'Sin enviar');
  if (/textbox "Nombre"[^\n]*: Ana/.test(fresh)) throw new ValidationError('ASSERTION', 'Form leaked into new session');
  // Revisit A: cookies/localStorage must persist in A, and B must not mutate A.
  await a.call('browser_navigate', { url: `${FIXTURE}/state` });
  assertText(snapshot(await a.call('browser_snapshot', {})), 'cookie=A;local=A;context=A');
}

export class CleanupError extends ValidationError {
  constructor(public readonly originalError: unknown, public readonly cleanupErrors: unknown[]) {
    super('CLEANUP', 'At least one session cleanup remains uncertain');
  }
}
export async function withCleanup<T>(sessions: ToolSession[], work: () => Promise<T>): Promise<T> {
  let value: T | undefined;
  let originalError: unknown;
  let failed = false;
  const cleanupErrors: unknown[] = [];
  try { value = await work(); } catch (error) { originalError = error; failed = true; }
  for (const session of [...sessions].reverse()) {
    try { await session.close(); } catch (error) { cleanupErrors.push(error); }
  }
  if (cleanupErrors.length) throw new CleanupError(originalError, cleanupErrors);
  if (failed) throw originalError;
  return value as T;
}
