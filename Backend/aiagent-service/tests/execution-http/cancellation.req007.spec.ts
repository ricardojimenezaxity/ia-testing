import { expect } from 'chai';
import { randomUUID } from 'node:crypto';
import { execute, ExecutionSession } from '../../src/services/aiagent-execution/service';
import { ToolPolicy, sessionTools } from '../../src/services/aiagent-execution/policy';
import { AgentConfig } from '../../src/config/env/agent';
import { ExecutionRegistry } from '../../src/services/execution-http/registry';
import { request } from './registry.spec';
import { result } from './registry.spec';
import { createApp } from '../../src/api/execution-http/app';
import { ExecutionFacade } from '../../src/facade/execution-http/facade';

describe('REQ007 cancellation at a controlled model boundary (real engine, no browser)', () => {
  it('real HTTP v2 rejects expired new dispatch 409 without invoking runner', async () => {
    let calls = 0; const environment = randomUUID();
    const registry = new ExecutionRegistry(async () => { calls++; throw Error(); }, environment, 1000, 2);
    const server = createApp(new ExecutionFacade(registry)).listen(0, '127.0.0.1');
    await new Promise<void>(resolve => server.once('listening', resolve));
    const address = server.address(); if (!address || typeof address === 'string') throw Error();
    try {
      const r = request(registry.instanceId); r.case.environmentId = environment; r.dispatchDeadline = new Date(Date.now() - 1000).toISOString();
      const response = await fetch(`http://127.0.0.1:${address.port}/internal/v1/executions/${r.case.executionId}`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(r) });
      expect(response.status).eq(409); expect(await response.json()).deep.eq({ errorCode: 'DISPATCH_EXPIRED' }); expect(calls).eq(0);
    } finally { await registry.drain(); server.closeAllConnections(); await new Promise<void>(resolve => server.close(() => resolve())); }
  });
  it('idle before mutations confirms cleanup and CANCELLED, one invocation only', async () => {
    const environment = randomUUID(); let modelCalls = 0, closed = 0;
    let entered!: () => void;
    const idle = new Promise<void>(resolve => { entered = resolve; });
    const config: AgentConfig = { AGENT_BASE_URL: 'http://127.0.0.1:1/v1', AGENT_API_KEY: 'synthetic-unused', AGENT_MODEL: 'MOCK',
      AGENT_TARGET_URL: 'http://test-fixture:8080/', AGENT_ENVIRONMENT_ID: environment, AGENT_MAX_REQUESTS: 5,
      AGENT_MAX_OUTPUT_TOKENS: 1024, AGENT_MAX_TOTAL_TOKENS: 100000, AGENT_MAX_TOOL_CALLS: 10,
      AGENT_DEADLINE_MS: 10000, AGENT_PARALLEL_PARAMETER: 'false' };
    const session: ExecutionSession = { tools: sessionTools.map(name => ({ name, inputSchema: { type: 'object' } })), connect: async () => undefined,
      call: async () => { throw new Error('No tool may be called'); }, close: async () => { closed++; } };
    const registry = new ExecutionRegistry(async (r, signal, progress) => ({ evidence: [], result: await execute(r.case, config,
      { mode: 'MOCK', complete: async (_messages, _tools, s) => { modelCalls++; entered();
        return new Promise((_resolve, reject) => { s.addEventListener('abort', () => reject(new Error('aborted')), { once: true }); }); } },
      session, new ToolPolicy(config.AGENT_TARGET_URL), { save: async () => { throw new Error('No evidence expected'); } }, signal, progress) }), environment, 1000, 2);
    const r = request(registry.instanceId); r.case.environmentId = environment;
    registry.start(r.case.executionId, r);
    await idle;
    expect(registry.get(r.case.executionId, r.attemptId).progress.stage).eq('MODEL_REQUEST');
    expect(registry.start(r.case.executionId, r).created).eq(false);
    registry.cancel(r.case.executionId, r.attemptId);
    await registry.drain();
    const view = registry.get(r.case.executionId, r.attemptId);
    expect(view.status).eq('CANCELLED'); expect(view.cleanupConfirmed).eq(true);
    expect(view.cancellation).deep.eq({ requested: true, stopped: true, uncertainActions: false });
    expect(view.result?.actions).deep.eq([]); expect(closed).eq(1); expect(modelCalls).eq(1);
  });
  it('expired new dispatch never invokes runner; known duplicate survives deadline without replay', async () => {
    const environment = randomUUID(); let calls = 0;
    const registry = new ExecutionRegistry(async () => { calls++; throw new Error('controlled runner'); }, environment, 1000, 2);
    const r = request(registry.instanceId); r.case.environmentId = environment;
    r.dispatchDeadline = new Date(Date.now() - 1000).toISOString();
    expect(() => registry.start(r.case.executionId, r)).throws('DISPATCH_EXPIRED'); expect(calls).eq(0);
    r.dispatchDeadline = new Date(Date.now() + 1000).toISOString();
    registry.start(r.case.executionId, r); await registry.drain();
    expect(registry.start(r.case.executionId, r).created).eq(false); expect(calls).eq(1);
  });
  for (const failure of ['ambiguous', 'cleanup', 'rejection']) it('v2 cancellation fails closed: ' + failure, async () => {
    const environment = randomUUID(); let entered!: () => void, release!: () => void;
    const started = new Promise<void>(resolve => { entered = resolve; });
    const gate = new Promise<void>(resolve => { release = resolve; });
    const registry = new ExecutionRegistry(async r => {
      entered(); await gate;
      if (failure === 'rejection') throw new Error('controlled');
      const out = result(r); out.state = 'ERROR'; out.errors = ['EXECUTION_ABORTED'];
      if (failure === 'ambiguous') out.actions = [{ tool: 'browser_click', effect: 'UNKNOWN' }];
      if (failure === 'cleanup') out.cleanup = 'FAILED';
      return { result: out, evidence: [] };
    }, environment, 1000, 2);
    const r = request(registry.instanceId); r.case.environmentId = environment;
    registry.start(r.case.executionId, r); await started; registry.cancel(r.case.executionId, r.attemptId); release(); await registry.drain();
    const view = registry.get(r.case.executionId, r.attemptId);
    expect(view.status).eq('ERROR'); expect(view.errorCode).eq('CANCELLATION_UNCERTAIN');
    expect(view.cancellation?.requested).eq(true); expect(view.cancellation?.stopped).eq(false);
  });
});
