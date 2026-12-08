import { z } from 'zod';
import { caseSchema, AgentResult } from '../aiagent-execution/types';

export const uuid = z.string().uuid();
export const requestSchema = z.object({
  schemaVersion: z.literal(1), projectId: uuid, attemptId: uuid, instanceId: uuid,
  caseRevision: z.number().int().positive(),
  dispatchDeadline: z.string().datetime().optional(),
  case: caseSchema.extend({ executionId: uuid, caseId: uuid, environmentId: uuid })
}).strict();
export type ExecutionRequest = z.infer<typeof requestSchema>;
export const evidenceSchema = z.object({
  id: uuid, projectId: uuid, executionId: uuid, caseId: uuid,
  sha256: z.string().regex(/^[0-9a-f]{64}$/), sizeBytes: z.number().int().positive().max(5242880),
  mediaType: z.literal('image/png'), state: z.literal('AVAILABLE')
});
export type EvidenceReference = z.infer<typeof evidenceSchema>;
export interface AttemptView {
  executionId: string; attemptId: string; instanceId: string;
  status: 'RUNNING' | 'CANCEL_REQUESTED' | 'COMPLETED' | 'CANCELLED' | 'ERROR';
  progress: { sequence: number; stage: string; modelRequests: number; toolCalls: number };
  cleanupConfirmed: boolean; result: AgentResult | null; evidence: EvidenceReference[]; errorCode: string | null;
  cancellation?: { requested: boolean; stopped: boolean; uncertainActions: boolean };
}
export class HttpError extends Error {
  constructor(readonly status: number, readonly code: string) { super(code); }
}
