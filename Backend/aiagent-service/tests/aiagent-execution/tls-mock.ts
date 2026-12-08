// Integration-only synthetic Chat Completions server. This is NOT a model and does not interpret language.
import { createServer } from 'node:https';
import { readFileSync, existsSync } from 'node:fs';
import { setTimeout as sleep } from 'node:timers/promises';
async function start() {
  while (!existsSync('/run/req002/tls-ready')) await sleep(100);
  createServer({ key: readFileSync('/run/req002/tls.key'), cert: readFileSync('/run/req002/tls.pem') }, (req, res) => {
    let raw = '';
    req.on('data', b => { raw += b; if (raw.length > 200000) req.destroy(); });
    req.on('end', () => {
      if (req.method === 'GET' && req.url === '/health') { res.end('synthetic TLS mock'); return; }
      if (req.url !== '/v1/chat/completions' || req.method !== 'POST') { res.writeHead(404); res.end(); return; }
      try {
        const body = JSON.parse(raw), messages = body.messages as { role: string; content: string }[];
        const count = messages.filter(m => m.role === 'tool').length;
        const user = messages.find(m => m.role === 'user');
        const task = JSON.parse(user?.content ?? '{}').authorizedTask as string;
        const name = task.includes('Luis') ? 'Luis' : 'Ana'; // Scripted fixture only, never engine behavior.
        let tool = '', args: unknown = {};
        const toolMessages = messages.filter(m => m.role === 'tool');
        const lastRaw = toolMessages[toolMessages.length - 1]?.content;
        const last = lastRaw ? (JSON.parse(lastRaw).content as { text?: string }[]).map(c => c.text ?? '').join('\n') : '';
        const target = (role: string) => { const match = last.match(new RegExp(role + ' \\"[^\\"]+\\"(?: \\[active\\])? \\[ref=((?:f[0-9]+)?e[0-9]+)\\]')); if (!match) throw Error('missing mock target'); return match[1]; };
        if (count === 0) { tool = 'browser_navigate'; args = { url: 'http://test-fixture:8080/' }; }
        if ([1,3,5].includes(count)) { tool = 'browser_snapshot'; }
        if (count === 2) { tool = 'browser_fill_form'; args = { fields: [{ name: 'Nombre', type: 'textbox', target: target('textbox'), value: name }] }; }
        if (count === 4) { tool = 'browser_click'; args = { target: target('button'), element: 'Enviar' }; }
        const response = { id: 'synthetic-' + count, object: 'chat.completion', created: 0, model: 'scripted-mock-NOT-LLM',
          choices: [{ index: 0, finish_reason: tool ? 'tool_calls' : 'stop', message: { role: 'assistant', content: null,
            ...(tool ? { tool_calls: [{ id: 'mock_' + count, type: 'function', function: { name: tool, arguments: JSON.stringify(args) } }] } : {}) } }] };
        res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify(response));
      } catch { res.writeHead(400, { 'content-type': 'application/json' }); res.end('{"error":{"message":"Synthetic mock contract"}}'); }
    });
  }).listen(8443, '0.0.0.0');
}
void start();
