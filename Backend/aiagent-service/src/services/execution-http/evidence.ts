import { createHash } from 'node:crypto';
import { EvidenceSink } from '../aiagent-execution/service';
import { AgentError } from '../aiagent-execution/types';
import { evidenceSchema, EvidenceReference, ExecutionRequest } from './contracts';
import { evidenceBase, EvidenceAuthorization } from './evidence-auth';

/** One final artifact per attempt. Retries repeat identical bytes, never browser actions. */
export class RemoteEvidenceSink implements EvidenceSink {
  reference?: EvidenceReference;
  private bytes?: Buffer;
  constructor(private readonly baseUrl: string, private readonly request: ExecutionRequest,
    private readonly transport: typeof fetch = fetch, private readonly auth?: EvidenceAuthorization) {
    evidenceBase(baseUrl);
  }
  async save(input: Buffer): Promise<void> {
    const bytes = Buffer.from(input);
    if (this.bytes && !bytes.equals(this.bytes)) throw new AgentError('EVIDENCE_CONTENT_CHANGED');
    if (!bytes.length || bytes.length > 5242880 || !bytes.subarray(0, 8).equals(Buffer.from('89504e470d0a1a0a', 'hex'))) throw new AgentError('EVIDENCE_PNG');
    this.bytes = bytes;
    const r = this.request, sha256 = createHash('sha256').update(bytes).digest('hex');
    const url = new URL(`api/v1/projects/${r.projectId}/executions/${r.case.executionId}/evidences`, this.baseUrl);
    // Reuse the serialized multipart body too, not only the PNG and idempotency key.
    const form = new FormData();
    form.set('caseId', r.case.caseId);
    form.set('file', new Blob([new Uint8Array(bytes)], { type: 'image/png' }), 'final.png');
    const serialized = new Response(form);
    const contentType = serialized.headers.get('Content-Type')!;
    const body = new Uint8Array(await serialized.arrayBuffer());
    let refreshed = false;
    for (let attempt = 0; attempt < 3; attempt++) {
      // Outside upload catch: auth failures never trigger anonymous upload/retry.
      const authorization = this.auth ? await this.auth.headerFor(url) : undefined;
      let response: Response;
      try {
        response = await this.transport(url, { method: 'POST', body, redirect: 'error',
          headers: { 'Idempotency-Key': r.attemptId, 'Content-Type': contentType, ...(authorization ? { Authorization: authorization } : {}) }, signal: AbortSignal.timeout(8000) });
      } catch { if (attempt < 2) continue; throw new AgentError('EVIDENCE_UPLOAD_UNCERTAIN'); }
      if (response.status !== 200 && response.status !== 201) {
        await response.body?.cancel();
        if (response.status === 401 && this.auth && authorization) {
          this.auth.invalidate(authorization);
          if (!refreshed && attempt < 2) { refreshed = true; continue; }
        }
        if (response.status >= 500 && attempt < 2) continue;
        throw new AgentError('EVIDENCE_UPLOAD_REJECTED');
      }
      // Bounded response, including chunked responses with no content-length.
      const reader = response.body?.getReader();
      if (!reader) throw new AgentError('EVIDENCE_RESPONSE');
      let raw = '', size = 0;
      try {
        while (true) {
          const part = await reader.read(); if (part.done) break;
          size += part.value.byteLength; if (size > 16000) throw new AgentError('EVIDENCE_RESPONSE');
          raw += Buffer.from(part.value).toString('utf8');
        }
      } catch { await reader.cancel().catch(() => undefined); throw new AgentError('EVIDENCE_RESPONSE'); }
      const parsed = evidenceSchema.safeParse(JSON.parse(raw) as unknown);
      if (!parsed.success) throw new AgentError('EVIDENCE_RESPONSE');
      const e = parsed.data;
      if (e.projectId !== r.projectId || e.executionId !== r.case.executionId || e.caseId !== r.case.caseId || e.sha256 !== sha256 || e.sizeBytes !== bytes.length) throw new AgentError('EVIDENCE_SCOPE_OR_INTEGRITY');
      this.reference = e;
      return;
    }
  }
}
