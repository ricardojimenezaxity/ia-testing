import { createHash, randomUUID } from 'node:crypto';
import { AgentResult } from '../aiagent-execution/types';
import { ExecutionProgress } from '../aiagent-execution/service';
import { AttemptView, EvidenceReference, ExecutionRequest, HttpError, requestSchema, uuid } from './contracts';

export type AttemptRunner = (request: ExecutionRequest, signal: AbortSignal, progress: (value: ExecutionProgress) => void) => Promise<{ result: AgentResult; evidence: EvidenceReference[] }>;
interface Entry { hash: string; controller: AbortController; view: AttemptView; completion: Promise<void>; }
// Parsed schemas establish key order recursively before hashing, independent of JSON property order.
export class ExecutionRegistry {
  readonly instanceId = randomUUID();
  private readonly entries = new Map<string, Entry>();
  private readonly attempts = new Set<string>();
  private active = false;
  private draining = false;
  constructor(private readonly runner: AttemptRunner, private readonly environmentId: string, private readonly capacity = 1000,
    readonly contractVersion: 1 | 2 = 1) {
    if (!Number.isInteger(capacity) || capacity < 1 || capacity > 10000) throw new Error('REGISTRY_CAPACITY');
  }
  start(executionId: string, raw: unknown): { created: boolean; view: AttemptView } {
    const parsed = requestSchema.safeParse(raw);
    if (!uuid.safeParse(executionId).success || !parsed.success) throw new HttpError(400, 'REQUEST_CONTRACT');
    const request = parsed.data;
    if (request.instanceId !== this.instanceId || executionId !== request.case.executionId) throw new HttpError(409, 'IDENTITY_CONFLICT');
    if (request.case.environmentId !== this.environmentId) throw new HttpError(422, 'ENVIRONMENT_DENIED');
    const hash = createHash('sha256').update(JSON.stringify(request)).digest('hex');
    const existing = this.entries.get(executionId);
    if (existing) {
      if (existing.hash !== hash) throw new HttpError(409, 'REQUEST_CONFLICT');
      return { created: false, view: structuredClone(existing.view) };
    }
    if (request.dispatchDeadline && Date.parse(request.dispatchDeadline) <= Date.now()) throw new HttpError(409, 'DISPATCH_EXPIRED');
    if (this.attempts.has(request.attemptId)) throw new HttpError(409, 'ATTEMPT_CONFLICT');
    // Never evict outcomes: a full registry requires coordinated draining/restart, not unsafe replay.
    if (this.draining || this.active || this.entries.size >= this.capacity) throw new HttpError(409, 'CAPACITY');
    this.active = true;
    const view: AttemptView = { executionId, attemptId: request.attemptId, instanceId: this.instanceId, status: 'RUNNING',
      progress: { sequence: 1, stage: 'RUNNING', modelRequests: 0, toolCalls: 0 }, cleanupConfirmed: false, result: null, evidence: [], errorCode: null };
    if (this.contractVersion === 2) view.cancellation = { requested: false, stopped: false, uncertainActions: false };
    const entry: Entry = { hash, controller: new AbortController(), view, completion: Promise.resolve() };
    this.entries.set(executionId, entry); this.attempts.add(request.attemptId);
    entry.completion = Promise.resolve().then(() => {
      if (request.dispatchDeadline && Date.parse(request.dispatchDeadline) <= Date.now()) throw new HttpError(409, 'DISPATCH_EXPIRED');
      return this.runner(request, entry.controller.signal, p => {
      view.progress = { ...p, sequence: view.progress.sequence + 1 };
      });
    }).then(({ result, evidence }) => {
      view.result = result; view.evidence = evidence; view.cleanupConfirmed = result.cleanup === 'CONFIRMED';
      const ambiguous = result.actions.some(a => a.effect === 'UNKNOWN' && ['browser_click', 'browser_fill_form', 'browser_navigate'].includes(a.tool));
      if (view.cancellation) view.cancellation = { requested: entry.controller.signal.aborted,
        stopped: entry.controller.signal.aborted && view.cleanupConfirmed && !ambiguous && result.errors.some(e => ['EXECUTION_ABORTED', 'MODEL_ABORTED'].includes(e)), uncertainActions: ambiguous };
      if (view.cancellation?.requested && (!view.cancellation.stopped || ambiguous || !view.cleanupConfirmed) && result.state === 'ERROR') {
        view.status = 'ERROR'; view.errorCode = 'CANCELLATION_UNCERTAIN';
      }
      else if (ambiguous) { view.status = 'ERROR'; view.errorCode = 'ACTION_OUTCOME_UNCERTAIN'; }
      else if (!view.cleanupConfirmed) { view.status = 'ERROR'; view.errorCode = 'CLEANUP_NOT_CONFIRMED'; }
      else if (result.errors.includes('EXECUTION_ABORTED') || result.errors.includes('MODEL_ABORTED')) {
        view.status = entry.controller.signal.aborted && (!view.cancellation || view.cancellation.stopped) ? 'CANCELLED' : 'ERROR';
        view.errorCode = view.status === 'ERROR' ? entry.controller.signal.aborted ? 'CANCELLATION_UNCERTAIN' : 'DEADLINE_EXCEEDED' : null;
      } else if (result.state === 'ERROR') { view.status = 'ERROR'; view.errorCode = result.errors[0] ?? 'ENGINE_ERROR'; }
      else if ((result.state === 'PASSED' || result.state === 'FAILED') && evidence.length !== 1) { view.status = 'ERROR'; view.errorCode = 'EVIDENCE_NOT_CONFIRMED'; }
      else { view.status = 'COMPLETED'; }
    }).catch((error: unknown) => { view.status = 'ERROR'; view.errorCode = error instanceof HttpError ? error.code : 'ENGINE_FAILURE_UNCERTAIN';
      if (view.cancellation?.requested) { view.cancellation.uncertainActions = true; view.errorCode = 'CANCELLATION_UNCERTAIN'; } })
      .finally(() => { this.active = false; view.progress = { ...view.progress, sequence: view.progress.sequence + 1, stage: view.status }; });
    return { created: true, view: structuredClone(view) };
  }
  get(executionId: string, attemptId: unknown): AttemptView {
    if (!uuid.safeParse(executionId).success || !uuid.safeParse(attemptId).success) throw new HttpError(400, 'IDENTITY_CONTRACT');
    const entry = this.entries.get(executionId);
    if (!entry || entry.view.attemptId !== attemptId) throw new HttpError(404, 'ATTEMPT_NOT_FOUND');
    return structuredClone(entry.view);
  }
  cancel(executionId: string, attemptId: unknown): AttemptView {
    this.get(executionId, attemptId);
    const entry = this.entries.get(executionId)!;
    if (entry.view.status === 'RUNNING') {
      entry.view.status = 'CANCEL_REQUESTED'; entry.controller.abort();
      if (entry.view.cancellation) entry.view.cancellation.requested = true;
      entry.view.progress = { ...entry.view.progress, sequence: entry.view.progress.sequence + 1, stage: 'CANCEL_REQUESTED' };
    }
    return structuredClone(entry.view);
  }
  async drain(): Promise<void> {
    this.draining = true;
    for (const [id, e] of this.entries) if (e.view.status === 'RUNNING') this.cancel(id, e.view.attemptId);
    await Promise.all([...this.entries.values()].map(e => e.completion));
  }
}
