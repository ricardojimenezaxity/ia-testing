// Synthetic provider ONLY: no language inference. The production adapter and engine remain unchanged.
import { createServer, Server } from 'node:http';
import { z } from 'zod';
const requestSchema = z.object({ messages: z.array(z.object({ role: z.string(), content: z.unknown() })).max(100) });
export function scriptedCompletion(input: unknown): unknown {
  const { messages } = requestSchema.parse(input);
  const user = messages.find(m => m.role === 'user');
  const task = z.object({ authorizedTask: z.string(), trustedTarget: z.literal('http://test-fixture:8080/') }).parse(JSON.parse(String(user?.content)) as unknown);
  const name = task.authorizedTask.includes('Luis') ? 'Luis' : 'Ana';
  const observations = messages.filter(m => m.role === 'tool'), count = observations.length;
  const last = observations[observations.length - 1];
  const observation = last ? z.object({ content: z.array(z.object({ text: z.string().optional() })) }).parse(JSON.parse(String(last.content)) as unknown).content.map(c => c.text ?? '').join('\n') : '';
  const target = (role: string) => {
    const match = observation.match(new RegExp(role + ' \\"[^\\"]+\\"(?: \\[active\\])? \\[ref=((?:f[0-9]+)?e[0-9]+)\\]'));
    if (!match) throw new Error('MOCK_TARGET'); return match[1];
  };
  let tool = '', args: unknown = {};
  if (count === 0) { tool = 'browser_navigate'; args = { url: task.trustedTarget }; }
  if ([1, 3, 5].includes(count)) tool = 'browser_snapshot';
  if (count === 2) { tool = 'browser_fill_form'; args = { fields: [{ name: 'Nombre', type: 'textbox', target: target('textbox'), value: name }] }; }
  if (count === 4) { tool = 'browser_click'; args = { target: target('button'), element: 'Enviar' }; }
  return { choices: [{ finish_reason: tool ? 'tool_calls' : 'stop', message: { role: 'assistant', content: null,
    ...(tool ? { tool_calls: [{ id: 'mock_' + count, type: 'function', function: { name: tool, arguments: JSON.stringify(args) } }] } : {}) } }] };
}
export async function startMockProvider(): Promise<{ server: Server; baseUrl: string }> {
  const server = createServer((req, res) => {
    if (req.method !== 'POST' || req.url !== '/v1/chat/completions') { res.writeHead(404); res.end(); return; }
    let raw = '', size = 0;
    req.on('data', (chunk: Buffer) => { size += chunk.length; if (size > 256000) req.destroy(); else raw += chunk.toString('utf8'); });
    req.on('error', () => { res.destroy(); });
    req.on('end', () => {
      try { const response = scriptedCompletion(JSON.parse(raw) as unknown); res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify(response)); }
      catch { res.writeHead(400, { 'content-type': 'application/json' }); res.end('{"error":{"message":"MOCK_CONTRACT"}}'); }
    });
  });
  server.requestTimeout = 10000;
  await new Promise<void>((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', () => { server.removeListener('error', reject); resolve(); }); });
  const address = server.address();
  if (!address || typeof address === 'string') throw new Error('MOCK_LISTEN');
  return { server, baseUrl: `http://127.0.0.1:${address.port}/v1` };
}
