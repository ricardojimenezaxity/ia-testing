import { existsSync, lstatSync, readFileSync } from 'node:fs';
import { mkdir, writeFile, realpath } from 'node:fs/promises';
import { hostname } from 'node:os';
import { resolve, sep } from 'node:path';
import { z } from 'zod';
import { AgentConfig, loadAgentConfig } from '../../config/env/agent';
import { McpSession } from '../mcp-validation/client';
import { ENDPOINT } from '../mcp-validation/contracts';
import { AgentError, caseSchema } from './types';
import { LiteLlmModel } from './model';
import { ToolPolicy, sessionTools } from './policy';
import { execute } from './service';

export function requireAgentIsolation(config?: AgentConfig): 'mock' | 'real' {
  try {
    const parent = lstatSync('/run/req002'), file = lstatSync('/run/req002/isolation.json');
    if (parent.uid !== 0 || parent.isSymbolicLink() || (parent.mode & 0o022) || file.uid !== 0 || !file.isFile() || file.isSymbolicLink() || (file.mode & 0o222) || file.size > 32000) throw Error();
    const a = z.object({ status: z.literal('PASS'), clientHostname: z.literal(hostname()), profile: z.literal('req002'),
      issuedAt: z.number(), expiresAt: z.number(), tlsRouteConfirmed: z.literal(true), targetUrl: z.string(), baseUrl: z.string(), modelMode: z.enum(['mock', 'real']) })
      .parse(JSON.parse(readFileSync('/run/req002/isolation.json', 'utf8')));
    if (a.issuedAt > Date.now() || a.expiresAt <= Date.now() || a.expiresAt - a.issuedAt > 600000) throw Error();
    const c = config ?? loadAgentConfig(process.env);
    if (a.targetUrl !== c.AGENT_TARGET_URL || a.baseUrl !== c.AGENT_BASE_URL) throw Error();
    return a.modelMode;
  } catch { throw new AgentError('ISOLATION_OR_TLS_ROUTE_NOT_CONFIRMED', true); }
}
export async function run(): Promise<void> {
  const args = process.argv.slice(2), options = new Map<string, string>();
  for (let i = 0; i < args.length; i += 2) {
    if (!['--case', '--outdir', '--env-file'].includes(args[i]) || !args[i + 1] || options.has(args[i])) throw new AgentError('CLI_ARGUMENTS', true);
    options.set(args[i], args[i + 1]);
  }
  const config = loadAgentConfig(process.env, options.get('--env-file'));
  const mode = requireAgentIsolation(config);
  const path = options.get('--case'); if (!path) throw new AgentError('CASE_REQUIRED', true);
  const stat = lstatSync(path); if (!stat.isFile() || stat.isSymbolicLink() || stat.size > 20000) throw new AgentError('CASE_FILE', true);
  const test = caseSchema.parse(JSON.parse(readFileSync(path, 'utf8')));
  const root = resolve('.tmp/req002/evidence'); await mkdir(root, { recursive: true, mode: 0o700 });
  const requested = resolve(options.get('--outdir') ?? root);
  if (requested !== root && !requested.startsWith(root + sep)) throw new AgentError('OUTPUT_PATH', true);
  // Validate each existing component before creating children; never traverse a symlink first.
  const components = requested.slice(root.length).split(sep).filter(Boolean);
  let component = root;
  if (await realpath(root) !== root) throw new AgentError('OUTPUT_SYMLINK', true);
  for (const part of components) {
    component = resolve(component, part);
    if (existsSync(component)) { const s = lstatSync(component); if (s.isSymbolicLink() || !s.isDirectory()) throw new AgentError('OUTPUT_SYMLINK', true); }
    else await mkdir(component, { mode: 0o700 });
  }
  if (await realpath(requested) !== requested || await realpath(root) !== root) throw new AgentError('OUTPUT_SYMLINK', true);
  const directory = resolve(requested, test.executionId); await mkdir(directory, { mode: 0o700 });
  const controller = new AbortController();
  const cancel = () => controller.abort(); process.once('SIGINT', cancel); process.once('SIGTERM', cancel);
  const policy = new ToolPolicy(config.AGENT_TARGET_URL);
  const session = new McpSession({ endpoint: ENDPOINT, authorize: policy.authorize, toolNames: sessionTools,
    maxCalls: config.AGENT_MAX_TOOL_CALLS, durationMs: config.AGENT_DEADLINE_MS, signal: controller.signal });
  try {
    const adapter = new LiteLlmModel(config);
    const model = mode === 'mock' ? { mode: 'MOCK' as const, complete: adapter.complete.bind(adapter) } : adapter;
    const result = await execute(test, config, model, session, policy,
      { save: bytes => writeFile(resolve(directory, 'final.png'), bytes, { flag: 'wx', mode: 0o600 }) }, controller.signal);
    await writeFile(resolve(directory, 'result.json'), JSON.stringify(result, null, 2), { flag: 'wx', mode: 0o600 });
    console.log(JSON.stringify({ state: result.state, executionId: result.executionId, evidence: result.evidence }));
    process.exitCode = result.state === 'PASSED' ? 0 : result.state === 'FAILED' ? 1 : 2;
  } finally { process.removeListener('SIGINT', cancel); process.removeListener('SIGTERM', cancel); }
}
if (require.main === module) void run().catch(error => {
  console.error(JSON.stringify({ state: 'BLOCKED', code: error instanceof AgentError ? error.code : 'INPUT_OR_CONFIG_INVALID' })); process.exitCode = 2;
});
