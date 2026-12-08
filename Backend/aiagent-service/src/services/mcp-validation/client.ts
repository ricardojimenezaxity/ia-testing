import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';
import { AjvJsonSchemaValidator } from '@modelcontextprotocol/sdk/validation/ajv-provider.js';
import type { JsonSchemaValidator } from '@modelcontextprotocol/sdk/validation/types.js';
import { CallToolResultSchema, Tool } from '@modelcontextprotocol/sdk/types.js';
import { authorize, deadline, ENDPOINT, policies, ValidationError } from './contracts';
import { content } from './observations';

export interface ToolSession {
  call(name: string, args: Record<string, unknown>): Promise<unknown>;
  close(): Promise<void>;
}

export interface SessionOptions {
  endpoint?: string;
  authorize?: (name: string, args: unknown) => string;
  toolNames?: readonly string[];
  maxCalls?: number;
  durationMs?: number;
  signal?: AbortSignal;
}

export class McpSession implements ToolSession {
  constructor(private readonly options: SessionOptions = {}) {}
  private get endpoint(): string { return this.options.endpoint ?? ENDPOINT; }
  private get authorize() { return this.options.authorize ?? authorize; }
  private inventory: Tool[] = [];
  get tools(): readonly Readonly<Tool>[] { return structuredClone(this.inventory); }
  private readonly client = new Client({ name: 'req001-validation', version: '1.0.0' }, { capabilities: {} });
  private get transport(): StreamableHTTPClientTransport { return this.transportInstance ??= this.createTransport(); }
  private transportInstance?: StreamableHTTPClientTransport;
  private createTransport(): StreamableHTTPClientTransport { return new StreamableHTTPClientTransport(new URL(this.endpoint), {
    reconnectionOptions: { maxRetries: 0, initialReconnectionDelay: 1000, maxReconnectionDelay: 1000, reconnectionDelayGrowFactor: 1 },
    fetch: async (input, init) => {
      const url = new URL(input instanceof Request ? input.url : String(input));
      if (url.href !== this.endpoint) throw new ValidationError('POLICY', 'MCP destination denied');
      // The GET is a session-long event stream, not a single RPC. RPCs retain independent deadlines.
      const response = await fetch(input, { ...init, redirect: 'error', signal: init?.method === 'GET' ? init.signal : AbortSignal.any([...(init?.signal ? [init.signal] : []), AbortSignal.timeout(12_000)]) });
      if (!response.body) return response;
      let size = 0;
      const bounded = response.body.pipeThrough(new TransformStream<Uint8Array, Uint8Array>({
        transform(chunk, controller) {
          size += chunk.byteLength;
          if (size > 6_000_000) { controller.error(new ValidationError('CONTRACT', 'HTTP response limit exceeded')); return; }
          controller.enqueue(chunk);
        }
      }));
      return new Response(bounded, { status: response.status, statusText: response.statusText, headers: response.headers });
    }
  }); }
  private readonly validators = new Map<string, JsonSchemaValidator<unknown>>();
  private calls = 0;
  private busy = false;
  private closed = false;
  private closing = false;
  private readonly started = Date.now();
  public metadata: unknown;

  async connect(): Promise<void> {
    await deadline(() => this.client.connect(this.transport), 12_000);
    if (!this.transport.sessionId || !this.client.getServerCapabilities()?.tools) throw new ValidationError('CONTRACT', 'Stateful tools session required');
    const found = await this.client.listTools({}, { timeout: 10_000 });
    if (found.nextCursor || found.tools.length > 150) throw new ValidationError('CONTRACT', 'Unexpected tool inventory');
    const validator = new AjvJsonSchemaValidator();
    for (const name of this.options.toolNames ?? Object.keys(policies)) {
      const matches = found.tools.filter(t => t.name === name);
      if (matches.length !== 1) throw new ValidationError('CONTRACT', 'Required tool missing or duplicated');
      this.validators.set(name, validator.getValidator(matches[0].inputSchema));
      this.inventory.push(matches[0]);
    }
    this.metadata = { server: this.client.getServerVersion(), protocol: this.transport.protocolVersion,
      capabilities: this.client.getServerCapabilities(), tools: found.tools.map(t => ({ name: t.name, inputSchema: t.inputSchema })) };
  }

  async call(name: string, args: Record<string, unknown>, signal?: AbortSignal): Promise<unknown> {
    const key = this.authorize(name, args);
    if (this.closed || this.closing || this.busy || ++this.calls > (this.options.maxCalls ?? 40) || Date.now() > this.started + (this.options.durationMs ?? 120_000) || this.options.signal?.aborted) throw new ValidationError('POLICY', 'Session budget exhausted or concurrent call denied');
    const validate = this.validators.get(key);
    if (!validate || !validate(args).valid) throw new ValidationError('CONTRACT', 'Discovered input schema rejected arguments');
    this.busy = true;
    try {
      const response = await deadline(local => this.client.callTool({ name, arguments: args }, CallToolResultSchema,
        { signal: AbortSignal.any([local, ...(this.options.signal ? [this.options.signal] : []), ...(signal ? [signal] : [])]), timeout: 10_000, maxTotalTimeout: 10_000 }), 11_000);
      content(response);
      return response;
    } finally { this.busy = false; }
  }

  async close(): Promise<void> {
    if (this.closed) return;
    if (this.closing) throw new ValidationError('CLEANUP', 'Cleanup already in progress');
    this.closing = true;
    const failures: string[] = [];
    const id = this.transport.sessionId;
    try {
      if (id) {
        // Cleanup-only path: no execution budget, no new browser actions, independent deadline.
        try {
          this.authorize('browser_close', {});
          const validate = this.validators.get('browser_close');
          if (!validate || !validate({}).valid) throw new ValidationError('CONTRACT', 'Cleanup schema unavailable');
          const result = await deadline(signal => this.client.callTool({ name: 'browser_close', arguments: {} },
            CallToolResultSchema, { signal, timeout: 20000, maxTotalTimeout: 20000 }), 21000);
          content(result);
        } catch (error) { failures.push('browser_close: ' + (error instanceof Error ? error.message : 'unknown')); }
        await deadline(() => this.transport.terminateSession(), 12_000);
        const response = await fetch(this.endpoint, { method: 'POST', redirect: 'error', signal: AbortSignal.timeout(5000),
          headers: { 'mcp-session-id': id, 'content-type': 'application/json', accept: 'application/json, text/event-stream' },
          body: JSON.stringify({ jsonrpc: '2.0', id: 999, method: 'tools/list', params: {} }) });
        await response.body?.cancel();
        if (response.status !== 404) failures.push('Stale session status: ' + response.status);
      }
    } catch (error) { failures.push(error instanceof Error ? error.message : 'unknown'); }
    finally { this.closed = true; await deadline(() => this.client.close(), 5000).catch(() => { failures.push('Client close failed'); }); }
    if (failures.length) throw new ValidationError('CLEANUP', 'Remote cleanup not confirmed: ' + failures.join('; ').slice(0, 1000));
  }
}
