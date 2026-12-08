import { z } from 'zod';
import { AjvJsonSchemaValidator } from '@modelcontextprotocol/sdk/validation/ajv-provider.js';
import type { Tool } from '@modelcontextprotocol/sdk/types.js';
import { AgentError } from './types';

export const modelTools = ['browser_navigate', 'browser_snapshot', 'browser_fill_form', 'browser_click'] as const;
export const sessionTools = [...modelTools, 'browser_take_screenshot', 'browser_close'];
const ref = z.string().regex(/^(?:f[1-9][0-9]{0,5})?e[1-9][0-9]{0,5}$/);
const label = z.string().min(1).max(120);
const argumentsByTool = {
  browser_navigate: z.object({ url: z.string() }).strict(),
  browser_snapshot: z.object({}).strict(),
  browser_fill_form: z.object({ fields: z.array(z.object({ name: label, type: z.literal('textbox'), target: ref, value: z.string().max(200).refine(s => !/[\r\n\x00-\x1f]/.test(s)) }).strict()).min(1).max(5) }).strict(),
  browser_click: z.object({ target: ref, element: label }).strict(),
  browser_take_screenshot: z.object({ type: z.literal('png'), scale: z.literal('css') }).strict(),
  browser_close: z.object({}).strict()
};
export class ToolPolicy {
  private current = '';
  private observed = false;
  private schemas = new Map<string, ReturnType<AjvJsonSchemaValidator['getValidator']>>();
  constructor(readonly target: string) {}
  discover(tools: readonly Readonly<Tool>[]): void {
    const validator = new AjvJsonSchemaValidator();
    for (const name of sessionTools) {
      const found = tools.filter(t => t.name === name);
      if (found.length !== 1) throw new AgentError('TOOL_INVENTORY');
      this.schemas.set(name, validator.getValidator(found[0].inputSchema));
    }
  }
  observe(body: string, raw: string): void {
    // Metadata is outside the YAML assertion but proves the page being observed.
    const urls = [...raw.matchAll(/^[- ]*Page URL: (\S+)\s*$/gm)];
    if (urls.length !== 1 || urls[0][1] !== this.target) throw new AgentError('OBSERVATION_DESTINATION', true);
    this.current = body; this.observed = true;
  }
  invalidate(): void { this.current = ''; this.observed = false; }
  authorize = (name: string, args: unknown): string => {
    if (!Object.prototype.hasOwnProperty.call(argumentsByTool, name)) throw new AgentError('TOOL_DENIED', true);
    const key = name as keyof typeof argumentsByTool;
    if (!argumentsByTool[key].safeParse(args).success) throw new AgentError('ARGUMENTS_DENIED', true);
    const a = args as Record<string, unknown>;
    if (name === 'browser_navigate' && a.url !== this.target) throw new AgentError('DESTINATION_DENIED', true);
    if (name === 'browser_fill_form') {
      for (const field of a.fields as { target: string; name: string }[]) this.reference(field.target, 'textbox', field.name);
    }
    if (name === 'browser_click') this.reference(String(a.target), 'button', String(a.element));
    return name;
  };
  validate(name: string, args: unknown): void {
    this.authorize(name, args);
    if (!this.schemas.get(name)?.(args).valid) throw new AgentError('DISCOVERED_SCHEMA_REJECTED');
  }
  private reference(target: string, role: string, name: string): void {
    const lines = this.current.split('\n').filter(line => line.includes(`[ref=${target}]`));
    const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    if (!this.observed || lines.length !== 1 || !new RegExp(`^\\s*- ${role} "${escaped}"(?: \\[active\\])? \\[ref=${target}\\](?::.*)?$`).test(lines[0]) || /password|secret|token|credential|cookie|upload/i.test(name)) throw new AgentError('STALE_OR_UNAUTHORIZED_REFERENCE', true);
  }
}
