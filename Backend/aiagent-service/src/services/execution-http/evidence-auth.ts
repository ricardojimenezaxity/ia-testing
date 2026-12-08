import { constants, closeSync, fstatSync, lstatSync, openSync, readSync } from 'node:fs';
import { posix } from 'node:path';
import { z } from 'zod';
import { AgentError } from '../aiagent-execution/types';

function endpointAllowed(value: string, loopback: boolean): boolean {
  try {
    const u = new URL(value);
    return u.href === value && !u.username && !u.password && !u.search && !u.hash &&
      (u.protocol === 'https:' || (loopback && u.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(u.hostname)));
  } catch { return false; }
}
export const evidenceAuthSchema = z.object({
  type: z.literal('oauth2-client-credentials'),
  tokenEndpoint: z.string().min(1).max(2048),
  clientId: z.string().regex(/^[a-zA-Z0-9._-]{1,128}$/),
  clientSecretFile: z.string().regex(/^\/run\/req006\/secrets\/[a-zA-Z0-9_-]{1,80}$/),
  allowHttpLoopback: z.boolean().optional()
}).strict().refine(c => endpointAllowed(c.tokenEndpoint, c.allowHttpLoopback === true), { message: 'TOKEN_ENDPOINT_CONFIG' });
export type EvidenceAuthConfig = z.infer<typeof evidenceAuthSchema>;

/** Root-controlled directories; no symlink components, bounded read from the opened inode. */
export function readClientSecret(path: string): string {
  let fd: number | undefined;
  try {
    if (!/^\/run\/req006\/secrets\/[a-zA-Z0-9_-]{1,80}$/.test(path)) throw new Error();
    let parent = posix.dirname(path);
    while (true) {
      const s = lstatSync(parent);
      if (!s.isDirectory() || s.isSymbolicLink() || s.uid !== 0 || (s.mode & 0o022)) throw new Error();
      if (parent === '/') break;
      parent = posix.dirname(parent);
    }
    fd = openSync(path, constants.O_RDONLY | constants.O_NOFOLLOW | constants.O_NONBLOCK);
    const s = fstatSync(fd);
    if (!s.isFile() || s.uid !== 0 || (s.mode & 0o337) || s.size < 1 || s.size > 4096) throw new Error();
    const buffer = Buffer.alloc(4097);
    try {
      let size = 0, count: number;
      while ((count = readSync(fd, buffer, size, buffer.length - size, null)) > 0) {
        size += count;
        if (size > 4096) throw new Error();
      }
      const value = buffer.subarray(0, size).toString('utf8');
      // Deliberately no trim: an accidental newline is not silently a different credential.
      if (!value || Buffer.byteLength(value) !== size || /[\s\x00-\x1f\x7f\ufffd]/u.test(value)) throw new Error();
      return value;
    } finally { buffer.fill(0); }
  } catch { throw new AgentError('EVIDENCE_AUTH_SECRET'); }
  finally {
    if (fd !== undefined) {
      try { closeSync(fd); } catch { throw new AgentError('EVIDENCE_AUTH_SECRET'); }
    }
  }
}

export function evidenceBase(value: string): URL {
  try {
    const u = new URL(value);
    if (u.href !== value || !['https:', 'http:'].includes(u.protocol) || u.username || u.password || u.search || u.hash ||
      !u.pathname.endsWith('/') || !/^\/(?:[a-zA-Z0-9_-]+\/)*$/.test(u.pathname)) throw new Error();
    return u;
  } catch { throw new AgentError('EVIDENCE_CONFIG'); }
}

export interface EvidenceAuthorization {
  headerFor(url: URL): Promise<string>;
  invalidate(rejectedHeader: string): void;
}

/** Opaque access token: issuer/aud/azp/signature validation belongs to Evidence Java. */
export class ClientCredentialsProvider implements EvidenceAuthorization {
  private readonly config: EvidenceAuthConfig;
  private readonly base: URL;
  private cached?: { header: string; usableUntil: number };
  private pending?: Promise<string>;
  constructor(config: EvidenceAuthConfig, baseUrl: string, private readonly transport: typeof fetch = fetch,
    private readonly secret: (path: string) => string = readClientSecret, private readonly now: () => number = Date.now) {
    const parsed = evidenceAuthSchema.safeParse(config);
    if (!parsed.success) throw new AgentError('EVIDENCE_AUTH_CONFIG');
    this.config = parsed.data;
    this.base = evidenceBase(baseUrl);
    if (this.base.protocol !== 'https:' && !(config.allowHttpLoopback && ['localhost', '127.0.0.1', '[::1]'].includes(this.base.hostname))) {
      throw new AgentError('EVIDENCE_AUTH_TLS');
    }
  }
  validateSecret(): void { this.secret(this.config.clientSecretFile); }
  async headerFor(url: URL): Promise<string> {
    const suffix = url.href.slice(this.base.href.length);
    const uuid = '[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}';
    if (!url.href.startsWith(this.base.href) || !new RegExp(`^api/v1/projects/${uuid}/executions/${uuid}/evidences$`).test(suffix)) {
      throw new AgentError('EVIDENCE_AUTH_DESTINATION');
    }
    if (this.cached && this.cached.usableUntil > this.now()) return this.cached.header;
    if (!this.pending) {
      this.cached = undefined;
      this.pending = this.acquire().finally(() => { this.pending = undefined; });
    }
    return this.pending;
  }
  invalidate(rejectedHeader: string): void {
    if (this.cached?.header === rejectedHeader) this.cached = undefined;
  }
  private async acquire(): Promise<string> {
    const started = this.now();
    try {
      const body = new URLSearchParams({ grant_type: 'client_credentials', client_id: this.config.clientId,
        client_secret: this.secret(this.config.clientSecretFile) });
      const response = await this.transport(this.config.tokenEndpoint, { method: 'POST', body,
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' },
        redirect: 'error', signal: AbortSignal.timeout(8000) });
      if (response.status !== 200) { await response.body?.cancel(); throw new Error(); }
      const reader = response.body?.getReader();
      if (!reader) throw new Error();
      const chunks: Buffer[] = []; let size = 0;
      try {
        while (true) {
          const part = await reader.read(); if (part.done) break;
          size += part.value.byteLength; if (size > 16000) throw new Error();
          chunks.push(Buffer.from(part.value));
        }
      } catch { await reader.cancel().catch(() => undefined); throw new Error(); }
      const token = z.object({ access_token: z.string().min(1).max(8192).regex(/^[a-zA-Z0-9\-._~+/]+=*$/),
        token_type: z.string().refine(v => v.toLowerCase() === 'bearer'), expires_in: z.number().int().positive().max(86400) })
        .parse(JSON.parse(Buffer.concat(chunks).toString('utf8')) as unknown);
      const usableUntil = started + token.expires_in * 1000 - Math.min(30000, token.expires_in * 100);
      if (usableUntil <= this.now()) throw new Error();
      this.cached = { header: `Bearer ${token.access_token}`, usableUntil };
      return this.cached.header;
    } catch { throw new AgentError('EVIDENCE_AUTH_UNAVAILABLE'); }
  }
}
