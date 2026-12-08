import { readFileSync, lstatSync } from 'node:fs';
import { parse } from 'dotenv';
import { z } from 'zod';
import { AgentError } from '../../services/aiagent-execution/types';

const positive = (max: number) => z.coerce.number().int().positive().max(max);
const schema = z.object({
  AGENT_BASE_URL: z.string().url(), AGENT_MODEL: z.string().min(1).max(150), AGENT_API_KEY: z.string().min(1).max(4096),
  AGENT_TARGET_URL: z.string().url(), AGENT_ENVIRONMENT_ID: z.string().regex(/^[a-zA-Z0-9_-]{1,80}$/),
  AGENT_MAX_REQUESTS: positive(50), AGENT_MAX_OUTPUT_TOKENS: positive(8192), AGENT_MAX_TOTAL_TOKENS: positive(1000000),
  AGENT_MAX_TOOL_CALLS: positive(100), AGENT_DEADLINE_MS: positive(300000), AGENT_PARALLEL_PARAMETER: z.enum(['true', 'false'])
});
export type AgentConfig = z.infer<typeof schema>;
export function loadAgentConfig(env: NodeJS.ProcessEnv, chosenFile?: string): AgentConfig {
  let selected = {};
  if (chosenFile) {
    const stat = lstatSync(chosenFile);
    if (!stat.isFile() || stat.isSymbolicLink() || stat.size > 32000) throw new AgentError('CONFIG_FILE', true);
    selected = parse(readFileSync(chosenFile));
  }
  const parsed = schema.safeParse({ ...selected, ...env });
  if (!parsed.success) throw new AgentError('CONFIG_REQUIRED_' + [...new Set(parsed.error.issues.map(i => i.path[0]))].join('_'), true);
  const c = parsed.data, base = new URL(c.AGENT_BASE_URL), target = new URL(c.AGENT_TARGET_URL);
  if (base.protocol !== 'https:' || base.username || base.password || base.search || base.hash || base.hostname.endsWith('.invalid') || /(?:^|\.)(?:openai\.com|anthropic\.com|googleapis\.com)$/.test(base.hostname)) throw new AgentError('LITELLM_TLS_ENDPOINT_REQUIRED', true);
  if (!['http:', 'https:'].includes(target.protocol) || target.username || target.password || target.search || target.hash) throw new AgentError('TARGET_CONFIG', true);
  return c;
}
