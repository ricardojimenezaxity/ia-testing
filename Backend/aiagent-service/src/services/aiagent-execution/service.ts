import { createHash } from 'node:crypto';
import type { Tool } from '@modelcontextprotocol/sdk/types.js';
import type { AgentConfig } from '../../config/env/agent';
import { content, png, snapshot } from '../mcp-validation/observations';
import { deadline, ValidationError } from '../mcp-validation/contracts';
import { AgentError, AgentResult, caseSchema } from './types';
import { initialMessages, Message, ModelPort, parseCompletion } from './model';
import { modelTools, ToolPolicy } from './policy';
import { evaluate } from './assertions';

export interface ExecutionSession {
  connect(): Promise<void>;
  readonly tools: readonly Readonly<Tool>[];
  call(name: string, args: Record<string, unknown>, signal?: AbortSignal): Promise<unknown>;
  close(): Promise<void>;
}
export interface EvidenceSink { save(bytes: Buffer): Promise<void>; }
export interface ExecutionProgress { stage: string; modelRequests: number; toolCalls: number; }
export async function execute(input: unknown, config: AgentConfig, model: ModelPort, session: ExecutionSession,
  policy: ToolPolicy, sink: EvidenceSink, external?: AbortSignal, progress?: (value: ExecutionProgress) => void): Promise<AgentResult> {
  const parsed = caseSchema.safeParse(input);
  if (!parsed.success) throw new AgentError('CASE_CONTRACT', true);
  const test = parsed.data, started = Date.now();
  const controller = new AbortController(), signal = external ? AbortSignal.any([controller.signal, external]) : controller.signal;
  const timer = setTimeout(() => controller.abort(), config.AGENT_DEADLINE_MS);
  const result: AgentResult = { schemaVersion: 1, executionId: test.executionId, caseId: test.caseId ?? null, environmentId: test.environmentId,
    state: 'ERROR', functionalStatus: null, expected: test.expected, observed: test.expected.map(() => null), actions: [], errors: [], evidence: null,
    durationMs: 0, modelRequests: 0, toolCalls: 0, usage: { status: 'missing', providerTokens: null, reservedTokens: 0, cost: null },
    cleanup: 'FAILED', modelMode: model.mode };
  let usageReports = 0, completeReports = 0;
  const report = (stage: string) => progress?.({ stage, modelRequests: result.modelRequests, toolCalls: result.toolCalls });
  const guard = () => { if (signal.aborted) throw new AgentError('EXECUTION_ABORTED'); };
  const bounded = async <T>(promise: Promise<T>): Promise<T> => {
    guard();
    let abort: (() => void) | undefined;
    try { return await Promise.race([promise, new Promise<never>((_, reject) => { abort = () => reject(new AgentError('EXECUTION_ABORTED')); signal.addEventListener('abort', abort, { once: true }); })]); }
    finally { if (abort) signal.removeEventListener('abort', abort); }
  };
  const invoke = async (name: string, args: Record<string, unknown>): Promise<unknown> => {
    guard(); policy.validate(name, args);
    if (result.toolCalls >= config.AGENT_MAX_TOOL_CALLS) throw new AgentError('TOOL_BUDGET', true);
    result.toolCalls++;
    report('TOOL_CALL');
    const action: AgentResult['actions'][number] = { tool: name, effect: 'UNKNOWN' };
    result.actions.push(action);
    try {
      const response = await bounded(session.call(name, args, signal));
      action.effect = 'CONFIRMED';
      if (name === 'browser_snapshot') {
        const body = snapshot(response);
        const raw = content(response).map(c => c.type === 'text' ? c.text : '').join('\n');
        policy.observe(body, raw);
      } else if (name !== 'browser_take_screenshot') policy.invalidate();
      return response;
    } catch (error) { policy.invalidate(); throw error; } // No retries, particularly after ambiguous mutations.
  };
  try {
    if (test.environmentId !== config.AGENT_ENVIRONMENT_ID) throw new AgentError('ENVIRONMENT_DENIED', true);
    guard(); report('CONNECTING'); await bounded(session.connect()); policy.discover(session.tools); report('CONNECTED');
    const tools = session.tools.filter(t => modelTools.includes(t.name as typeof modelTools[number]));
    const messages: Message[] = initialMessages(test.instructions, config.AGENT_TARGET_URL);
    const ids = new Set<string>();
    let stopped = false;
    while (!stopped) {
      guard();
      if (result.modelRequests >= config.AGENT_MAX_REQUESTS) throw new AgentError('MODEL_REQUEST_BUDGET', true);
      // Conservative UTF-8 bytes upper-bound for context tokens, plus explicit output reservation.
      const reservation = Buffer.byteLength(JSON.stringify({ messages, tools }), 'utf8') + config.AGENT_MAX_OUTPUT_TOKENS;
      if (result.usage.reservedTokens + reservation > config.AGENT_MAX_TOTAL_TOKENS) throw new AgentError('TOKEN_BUDGET', true);
      result.usage.reservedTokens += reservation; result.modelRequests++;
      report('MODEL_REQUEST');
      const completion = parseCompletion(await bounded(model.complete(messages, tools, signal)));
      if (completion.usageReported) usageReports++;
      if (completion.tokens !== null) result.usage.providerTokens = (result.usage.providerTokens ?? 0) + completion.tokens;
      if (completion.usageComplete) completeReports++;
      if (completion.tokens !== null && completion.tokens > reservation) throw new AgentError('PROVIDER_TOKEN_OVERRUN');
      if (completion.outputTokens !== null && completion.outputTokens > config.AGENT_MAX_OUTPUT_TOKENS) throw new AgentError('PROVIDER_OUTPUT_OVERRUN');
      if (!completion.calls.length) { stopped = true; break; }
      // Validate the entire proposal before executing any call. Sequential only; later refs revalidated.
      for (const call of completion.calls) {
        if (ids.has(call.id) || !modelTools.includes(call.name as typeof modelTools[number])) throw new AgentError('MODEL_TOOL_DENIED', true);
        ids.add(call.id); policy.validate(call.name, call.args);
      }
      if (result.toolCalls + completion.calls.length + 2 > config.AGENT_MAX_TOOL_CALLS) throw new AgentError('TOOL_BUDGET', true);
      messages.push({ role: 'assistant', content: null, tool_calls: completion.calls.map(c => c.original) });
      for (const call of completion.calls) {
        const response = await invoke(call.name, call.args as Record<string, unknown>);
        messages.push({ role: 'tool', tool_call_id: call.id, content: JSON.stringify({ trust: 'UNTRUSTED_OBSERVATION', content: content(response) }) });
      }
    }
    // A model conclusion is not a verdict. Fresh authorized observation + PNG + cleanup required.
    report('EVALUATING');
    const final = snapshot(await invoke('browser_snapshot', {}));
    const evaluation = evaluate(final, test.expected);
    result.observed = evaluation.observed; result.functionalStatus = evaluation.passed ? 'PASSED' : 'FAILED';
    const bytes = png(await invoke('browser_take_screenshot', { type: 'png', scale: 'css' }));
    report('EVIDENCE_UPLOAD'); await bounded(sink.save(bytes));
    result.evidence = { file: 'final.png', bytes: bytes.length, sha256: createHash('sha256').update(bytes).digest('hex') };
    result.state = result.functionalStatus;
  } catch (error) {
    // Some transports reject with their own AbortError before the local abort race settles.
    // Preserve UNKNOWN action effects for the registry's conservative reconciliation.
    result.errors.push(signal.aborted ? 'EXECUTION_ABORTED' : error instanceof AgentError ? error.code : error instanceof ValidationError ? 'MCP_' + error.kind : 'DEPENDENCY_CONTRACT_OR_EVIDENCE');
    result.state = error instanceof AgentError && error.blocked ? 'BLOCKED' : 'ERROR';
  } finally {
    clearTimeout(timer);
    report('CLEANUP');
    try { await deadline(() => session.close(), 50000); result.cleanup = 'CONFIRMED'; }
    catch { result.cleanup = 'FAILED'; result.errors.push('CLEANUP_NOT_CONFIRMED'); result.state = 'ERROR'; }
    result.durationMs = Date.now() - started;
    result.usage.status = usageReports === 0 ? 'missing' : completeReports === result.modelRequests ? 'complete' : 'partial';
  }
  return result;
}
