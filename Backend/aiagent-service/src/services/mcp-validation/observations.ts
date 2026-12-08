import { inflateSync } from 'node:zlib';
import { z } from 'zod';
import { ValidationError } from './contracts';

const text = z.object({ type: z.literal('text'), text: z.string().max(256_000) });
const image = z.object({ type: z.literal('image'), mimeType: z.literal('image/png'), data: z.string().max(4_000_000) });
const result = z.object({ isError: z.boolean().optional(), content: z.array(z.union([text, image])).max(30) });
export function content(value: unknown) {
  const parsed = result.safeParse(value);
  if (!parsed.success) throw new ValidationError('CONTRACT', 'Unsupported or oversized tool result');
  if (parsed.data.isError) throw new ValidationError('TOOL', 'Remote tool returned an error');
  return parsed.data.content;
}
export function snapshot(value: unknown): string {
  const chunks = content(value);
  if (chunks.some(c => c.type !== 'text')) throw new ValidationError('CONTRACT', 'Expected text snapshot');
  const body = chunks.map(c => c.type === 'text' ? c.text : '').join('\n');
  // Only the YAML snapshot section is an observation. Code, logs and page metadata are not assertions.
  const sections = [...body.matchAll(/### Snapshot\s*\n```yaml\n([\s\S]*?)\n```/g)];
  if (sections.length !== 1 || sections[0][1].length > 128_000) throw new ValidationError('CONTRACT', 'Missing or ambiguous snapshot');
  return sections[0][1];
}
export function targetFor(body: string, role: 'textbox' | 'button', label: string): string {
  const escaped = label.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const matches = [...body.matchAll(new RegExp(`^\\s*- ${role} "${escaped}"(?: \\[(?:active|disabled)\\])* \\[ref=((?:f[1-9][0-9]{0,5})?e[1-9][0-9]{0,5})\\](?: \\[.*\\])*:?\\s*$`, 'gm'))];
  if (matches.length !== 1) throw new ValidationError('CONTRACT', 'Missing or ambiguous element');
  return matches[0][1];
}
export function assertText(body: string, expected: string): void {
  const values = [...body.matchAll(/^\s*- (?:status|generic|paragraph)(?: \[ref=(?:f[1-9][0-9]*)?e[1-9][0-9]*\])?: (.+)$/gm)]
    .map(m => m[1].startsWith('"') ? (() => { try { return JSON.parse(m[1]) as unknown; } catch { return undefined; } })() : m[1]);
  if (values.filter(v => v === expected).length !== 1) throw new ValidationError('ASSERTION', 'Observed text differs from expectation');
}

function crc32(bytes: Buffer): number {
  let crc = 0xffffffff;
  for (const byte of bytes) {
    crc ^= byte;
    for (let i = 0; i < 8; i++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0);
  }
  return (crc ^ 0xffffffff) >>> 0;
}
export function png(value: unknown): Buffer {
  const images = content(value).filter(c => c.type === 'image');
  if (images.length !== 1) throw new ValidationError('CONTRACT', 'Exactly one inline PNG required; paths are never fetched');
  const encoded = images[0].data;
  const bytes = Buffer.from(encoded, 'base64');
  if (bytes.toString('base64') !== encoded || bytes.length > 3_000_000 || !bytes.subarray(0, 8).equals(Buffer.from('89504e470d0a1a0a', 'hex')))
    throw new ValidationError('CONTRACT', 'Invalid PNG encoding');
  let offset = 8, width = 0, height = 0, ended = false;
  const data: Buffer[] = [];
  while (offset + 12 <= bytes.length) {
    const size = bytes.readUInt32BE(offset), end = offset + size + 12;
    if (end > bytes.length) throw new ValidationError('CONTRACT', 'Truncated PNG');
    const type = bytes.toString('ascii', offset + 4, offset + 8);
    if (crc32(bytes.subarray(offset + 4, end - 4)) !== bytes.readUInt32BE(end - 4)) throw new ValidationError('CONTRACT', 'PNG checksum mismatch');
    if (offset === 8 && (type !== 'IHDR' || size !== 13)) throw new ValidationError('CONTRACT', 'Missing PNG header');
    if (type === 'IHDR') {
      width = bytes.readUInt32BE(offset + 8); height = bytes.readUInt32BE(offset + 12);
      if (!width || !height || width > 1920 || height > 1080 || bytes[offset + 16] !== 8 || ![2, 6].includes(bytes[offset + 17]) || bytes[offset + 20] !== 0)
        throw new ValidationError('CONTRACT', 'Unsupported PNG dimensions or format');
    }
    if (type === 'IDAT') data.push(bytes.subarray(offset + 8, end - 4));
    if (type === 'IEND') { ended = size === 0 && end === bytes.length; break; }
    offset = end;
  }
  if (!ended || !data.length) throw new ValidationError('CONTRACT', 'Incomplete PNG');
  try {
    const inflated = inflateSync(Buffer.concat(data), { maxOutputLength: 1920 * 1080 * 4 + 1080 });
    const channels = bytes[25] === 6 ? 4 : 3;
    if (inflated.length !== (width * channels + 1) * height) throw new Error('size');
  } catch { throw new ValidationError('CONTRACT', 'Invalid compressed PNG pixels'); }
  return bytes;
}
