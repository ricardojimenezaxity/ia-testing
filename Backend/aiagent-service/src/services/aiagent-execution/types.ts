import { z } from 'zod';

const identifier = z.string().regex(/^[a-zA-Z0-9_-]{1,80}$/);
export const caseSchema = z.object({
  schemaVersion: z.literal(1), executionId: identifier, caseId: identifier.optional(), environmentId: identifier,
  instructions: z.string().min(1).max(8000).refine(s => !/(?:https?:|file:|javascript:|<script|api[_ -]?key|bearer\s)/i.test(s), 'Instructions must not contain endpoints, credentials or scripts'),
  expected: z.array(z.object({ kind: z.literal('semanticTextEquals'), target: z.object({ role: z.literal('status'), occurrence: z.literal('unique') }).strict(), value: z.string().min(1).max(1000) }).strict()).min(1).max(10)
}).strict();
export type AgentCase = z.infer<typeof caseSchema>;
export class AgentError extends Error {
  constructor(public readonly code: string, public readonly blocked = false) { super(code); }
}
export type State = 'PASSED' | 'FAILED' | 'BLOCKED' | 'ERROR';
export interface AgentResult {
  schemaVersion: 1; executionId: string; caseId: string | null; environmentId: string;
  state: State; functionalStatus: 'PASSED' | 'FAILED' | null;
  expected: AgentCase['expected']; observed: (string | null)[];
  actions: { tool: string; effect: 'CONFIRMED' | 'UNKNOWN' | 'REJECTED' }[];
  errors: string[]; evidence: { file: string; sha256: string; bytes: number } | null;
  durationMs: number; modelRequests: number; toolCalls: number;
  usage: { status: 'complete' | 'partial' | 'missing'; providerTokens: number | null; reservedTokens: number; cost: null };
  cleanup: 'CONFIRMED' | 'FAILED'; modelMode: 'LITELLM' | 'MOCK';
}
