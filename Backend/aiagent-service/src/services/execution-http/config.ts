import { lstatSync, readFileSync } from 'node:fs';
import { hostname } from 'node:os';
import { z } from 'zod';
import { evidenceAuthSchema, evidenceBase } from './evidence-auth';
const commonSchema = z.object({
  mode: z.literal('MOCK'), runId: z.string().uuid(), environmentId: z.string().uuid(),
  targetUrl: z.literal('http://test-fixture:8080/'), mcpEndpoint: z.literal('http://playwright-mcp:8931/mcp'),
  port: z.number().int().min(1024).max(65535).default(3000),
  bindAddress: z.string().ip({ version: 'v4' }).refine(s => s !== '0.0.0.0' && !s.startsWith('127.')),
  deadlineMs: z.number().int().min(1000).max(300000).default(120000),
  registryCapacity: z.number().int().min(1).max(10000).default(1000)
}).strict();
const configSchema = z.union([
  commonSchema.extend({ profile: z.literal('req005').optional(), evidenceUrl: z.literal('http://evidence:9091/') }).strict(),
  commonSchema.extend({ profile: z.enum(['req006', 'req007']), evidenceUrl: z.string().max(2048).refine(value => {
    try { evidenceBase(value); return true; } catch { return false; }
  }), evidenceAuth: evidenceAuthSchema }).strict()
]);
export type HttpConfig = z.infer<typeof configSchema>;
function trustedJson(path: string): unknown {
  const parent = lstatSync('/run/req005'), stat = lstatSync(path);
  if (parent.uid !== 0 || parent.isSymbolicLink() || (parent.mode & 0o022) || stat.uid !== 0 || !stat.isFile() || stat.isSymbolicLink() || (stat.mode & 0o222) || stat.size > 16000) throw new Error('UNTRUSTED_RUNTIME_CONFIG');
  return JSON.parse(readFileSync(path, 'utf8')) as unknown;
}
export function parseRuntimeConfig(input: unknown): HttpConfig {
  const parsed = configSchema.safeParse(input);
  if (!parsed.success) throw new Error('RUNTIME_CONFIG');
  return parsed.data;
}
export function loadConfig(): HttpConfig { return parseRuntimeConfig(trustedJson('/run/req005/config.json')); }
export function requireIsolation(config: HttpConfig, instanceId: string): void {
  const a = z.object({ profile: z.literal(config.profile === 'req007' ? 'req007' : 'req005'), status: z.literal('PASS'), runId: z.literal(config.runId),
    clientHostname: z.literal(hostname()), instanceId: z.literal(instanceId), issuedAt: z.number(), expiresAt: z.number(),
    browserPrivate: z.literal(true), rolesVerified: z.literal(true) }).strict().parse(trustedJson('/run/req005/isolation.json'));
  if (a.issuedAt > Date.now() || a.expiresAt <= Date.now() || a.expiresAt - a.issuedAt > 3600000) throw new Error('ISOLATION_EXPIRED');
}
