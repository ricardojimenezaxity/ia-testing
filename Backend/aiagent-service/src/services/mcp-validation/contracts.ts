import { z } from 'zod';

export type ErrorKind = 'POLICY' | 'CONTRACT' | 'TOOL' | 'TRANSPORT' | 'TIMEOUT' | 'CLEANUP' | 'ASSERTION';
export class ValidationError extends Error {
  constructor(public readonly kind: ErrorKind, message: string) { super(message); this.name = 'ValidationError'; }
}

export const FIXTURE = 'http://test-fixture:8080';
export const ENDPOINT = 'http://playwright-mcp:8931/mcp';
const target = z.string().regex(/^(?:f[1-9][0-9]{0,5})?e[1-9][0-9]{0,5}$/);
export const policies = {
  browser_navigate: z.object({ url: z.enum([`${FIXTURE}/`, `${FIXTURE}/state`, `${FIXTURE}/slow`, `${FIXTURE}/restrictions`, `${FIXTURE}/redirect-denied`]) }).strict(),
  browser_snapshot: z.object({}).strict(),
  browser_fill_form: z.object({ fields: z.array(z.object({
    name: z.literal('Nombre'), type: z.literal('textbox'), target, value: z.literal('Ana')
  }).strict()).length(1) }).strict(),
  browser_click: z.object({ target, element: z.enum(['Enviar', 'Guardar estado']) }).strict(),
  browser_take_screenshot: z.object({ type: z.literal('png'), scale: z.literal('css') }).strict(),
  browser_close: z.object({}).strict()
};
export type ToolName = keyof typeof policies;
export function authorize(name: string, args: unknown): ToolName {
  if (!Object.prototype.hasOwnProperty.call(policies, name)) throw new ValidationError('POLICY', 'Tool denied');
  const key = name as ToolName;
  if (!policies[key].safeParse(args).success) throw new ValidationError('POLICY', 'Arguments denied');
  return key;
}

export async function deadline<T>(work: (signal: AbortSignal) => Promise<T>, ms: number): Promise<T> {
  const controller = new AbortController();
  let timer: ReturnType<typeof setTimeout> | undefined;
  try {
    return await Promise.race([work(controller.signal), new Promise<never>((_, reject) => {
      timer = setTimeout(() => { controller.abort(); reject(new ValidationError('TIMEOUT', 'Deadline exceeded; remote effect requires cleanup')); }, ms);
    })]);
  } finally { if (timer) clearTimeout(timer); }
}

export function exitCode(error?: unknown): number {
  return error === undefined ? 0 : error instanceof ValidationError && error.kind === 'ASSERTION' ? 1 : 2;
}
