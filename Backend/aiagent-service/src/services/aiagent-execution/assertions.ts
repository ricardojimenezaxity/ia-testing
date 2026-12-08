import { AgentCase, AgentError } from './types';

export function evaluate(body: string, expected: AgentCase['expected']): { observed: string[]; passed: boolean } {
  // Match semantic status only, never an arbitrary paragraph/text/code/log or hidden node.
  const candidates = body.split('\n').filter(s => /^\s*- status(?:[ :\[]|$)/.test(s));
  const lines = candidates.filter(s => /^\s*- status(?: \[ref=(?:f\d+)?e\d+\])?: /.test(s));
  if (candidates.length !== 1 || lines.length !== 1 || /\[(?:hidden|disabled)\]/.test(lines[0])) throw new AgentError('STATUS_NOT_UNIQUE');
  const raw = lines[0].replace(/^\s*- status(?: \[ref=(?:f\d+)?e\d+\])?: /, '');
  let value: unknown = raw;
  if (raw.startsWith('"')) { try { value = JSON.parse(raw); } catch { throw new AgentError('STATUS_ENCODING'); } }
  if (typeof value !== 'string' || !value.length || value.length > 1000) throw new AgentError('STATUS_ENCODING');
  return { observed: expected.map(() => value as string), passed: expected.every(e => e.value === value) };
}
