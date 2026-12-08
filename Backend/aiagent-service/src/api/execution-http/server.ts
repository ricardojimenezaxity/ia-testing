import { createApp } from './app';
import { ExecutionFacade } from '../../facade/execution-http/facade';
import { ExecutionRegistry } from '../../services/execution-http/registry';
import { RemoteEvidenceSink } from '../../services/execution-http/evidence';
import { loadConfig, requireIsolation } from '../../services/execution-http/config';
import { startMockProvider } from '../../services/execution-http/mock-model';
import { execute } from '../../services/aiagent-execution/service';
import { LiteLlmModel } from '../../services/aiagent-execution/model';
import { ToolPolicy, sessionTools } from '../../services/aiagent-execution/policy';
import { McpSession } from '../../services/mcp-validation/client';
import { AgentConfig } from '../../config/env/agent';
import { ClientCredentialsProvider } from '../../services/execution-http/evidence-auth';
import { HttpError } from '../../services/execution-http/contracts';

export async function start(): Promise<void> {
  const config = loadConfig(); // No dotenv, legacy startup, DB, Kafka, Elastic or real provider credentials.
  const evidenceAuth = config.profile === 'req006' || config.profile === 'req007' ? new ClientCredentialsProvider(config.evidenceAuth, config.evidenceUrl) : undefined;
  evidenceAuth?.validateSecret(); // Fail startup closed, before starting any provider or listener.
  const mock = await startMockProvider();
  const engineConfig: AgentConfig = { AGENT_BASE_URL: mock.baseUrl, AGENT_MODEL: 'scripted-mock-NOT-LLM', AGENT_API_KEY: 'synthetic-unused',
    AGENT_TARGET_URL: config.targetUrl, AGENT_ENVIRONMENT_ID: config.environmentId, AGENT_MAX_REQUESTS: 20,
    AGENT_MAX_OUTPUT_TOKENS: 1024, AGENT_MAX_TOTAL_TOKENS: 100000, AGENT_MAX_TOOL_CALLS: 30,
    AGENT_DEADLINE_MS: config.deadlineMs, AGENT_PARALLEL_PARAMETER: 'false' };
  const adapter = new LiteLlmModel(engineConfig);
  const registry: ExecutionRegistry = new ExecutionRegistry(async (request, signal, progress) => {
    requireIsolation(config, registry.instanceId);
    if (request.dispatchDeadline && Date.parse(request.dispatchDeadline) <= Date.now()) throw new HttpError(409, 'DISPATCH_EXPIRED');
    const policy = new ToolPolicy(config.targetUrl);
    const session = new McpSession({ endpoint: config.mcpEndpoint, authorize: policy.authorize, toolNames: sessionTools,
      maxCalls: engineConfig.AGENT_MAX_TOOL_CALLS, durationMs: config.deadlineMs, signal });
    const sink = new RemoteEvidenceSink(config.evidenceUrl, request, fetch, evidenceAuth);
    const result = await execute(request.case, engineConfig, { mode: 'MOCK', complete: adapter.complete.bind(adapter) }, session, policy, sink, signal, progress);
    return { result, evidence: sink.reference ? [sink.reference] : [] };
  }, config.environmentId, config.registryCapacity, config.profile === 'req007' ? 2 : 1);
  // Control API is not bound on the interface shared with the untrusted browser.
  const server = createApp(new ExecutionFacade(registry)).listen(config.port, config.bindAddress);
  server.requestTimeout = 15000; server.headersTimeout = 10000;
  server.on('error', () => { void registry.drain().finally(() => mock.server.close()).catch(() => undefined); process.exitCode = 2; });
  let stopping = false;
  const shutdown = () => {
    if (stopping) return; stopping = true;
    server.close();
    const timer = setTimeout(() => { process.exitCode = 2; server.closeAllConnections(); mock.server.closeAllConnections(); }, 60000);
    void registry.drain().finally(() => { clearTimeout(timer); mock.server.close(); }).catch(() => { process.exitCode = 2; });
  };
  process.once('SIGTERM', shutdown); process.once('SIGINT', shutdown);
}
if (require.main === module) void start().catch(() => { console.error('{"errorCode":"REQ005_STARTUP_CONFIG"}'); process.exitCode = 2; });
