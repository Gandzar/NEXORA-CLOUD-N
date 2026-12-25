import type { FileEntry, StorageAdapter } from './types';

/* ---------- Batal / jeda ---------- */
export class TaskControl {
  private ac = new AbortController();
  private waiters: Array<() => void> = [];
  private _paused = false;
  get signal(): AbortSignal { return this.ac.signal; }
  get paused(): boolean { return this._paused; }
  pause(): void { this._paused = true; }
  resume(): void { this._paused = false; this.wake(); }
  abort(): void { this.ac.abort(); this.wake(); }
  private wake(): void { this.waiters.splice(0).forEach(w => w()); }
  /** Dipanggil di antara file DAN di antara chunk. Melempar AbortError bila dibatalkan. */
  async checkpoint(): Promise<void> {
    while (this._paused && !this.signal.aborted) await new Promise<void>(r => this.waiters.push(r));
    if (this.signal.aborted) throw abortError();
  }
}
export function abortError(): Error { const e = new Error('Dibatalkan'); e.name = 'AbortError'; return e; }
export const isAbort = (e: unknown): boolean => e instanceof Error && e.name === 'AbortError';
export const message = (e: unknown): string => (e instanceof Error ? e.message : String(e));

/* ---------- Path ---------- */
export function normalizePath(p: string): string {
  const out: string[] = [];
  for (const s of p.replace(/\\/g, '/').split('/')) {
    if (s === '' || s === '.') continue;
    if (s === '..' || s.includes('\0')) throw new Error(`Path tidak aman: ${p}`);
    out.push(s);
  }
  return out.join('/');
}
export const joinPath = (...p: string[]): string => normalizePath(p.join('/'));
export const baseName = (p: string): string => p.slice(p.lastIndexOf('/') + 1);
export function relativeTo(root: string, path: string): string | null {
  const r = normalizePath(root), p = normalizePath(path);
  if (!r) return p;
  return p.startsWith(r + '/') ? p.slice(r.length + 1) : null;
}
export function numbered(path: string, n: number): string {
  const slash = path.lastIndexOf('/'), dot = path.lastIndexOf('.');
  return dot > slash + 1 ? `${path.slice(0, dot)} (${n})${path.slice(dot)}` : `${path} (${n})`;
}

/* ---------- SHA-256 inkremental (tanpa memuat file penuh ke memori) ---------- */
const K = new Uint32Array([
  0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
  0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
  0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
  0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
  0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
  0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
  0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
  0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2]);
const rot = (x: number, n: number) => (x >>> n) | (x << (32 - n));

export class Sha256 {
  private h = new Uint32Array([0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19]);
  private buf = new Uint8Array(64);
  private w = new Uint32Array(64);
  private fill = 0;
  private total = 0;
  private done = false;
  update(data: Uint8Array): this {
    if (this.done) throw new Error('Sha256 sudah difinalisasi');
    this.total += data.length;
    let i = 0;
    while (i < data.length) {
      const n = Math.min(64 - this.fill, data.length - i);
      this.buf.set(data.subarray(i, i + n), this.fill);
      this.fill += n; i += n;
      if (this.fill === 64) { this.block(); this.fill = 0; }
    }
    return this;
  }
  private block(): void {
    const w = this.w, b = this.buf, h = this.h;
    for (let i = 0; i < 16; i++) w[i] = (b[i*4] << 24) | (b[i*4+1] << 16) | (b[i*4+2] << 8) | b[i*4+3];
    for (let i = 16; i < 64; i++) {
      const s0 = rot(w[i-15], 7) ^ rot(w[i-15], 18) ^ (w[i-15] >>> 3);
      const s1 = rot(w[i-2], 17) ^ rot(w[i-2], 19) ^ (w[i-2] >>> 10);
      w[i] = w[i-16] + s0 + w[i-7] + s1;
    }
    let [a, bb, c, d, e, f, g, hh] = h;
    for (let i = 0; i < 64; i++) {
      const t1 = (hh + (rot(e,6) ^ rot(e,11) ^ rot(e,25)) + ((e & f) ^ (~e & g)) + K[i] + w[i]) | 0;
      const t2 = ((rot(a,2) ^ rot(a,13) ^ rot(a,22)) + ((a & bb) ^ (a & c) ^ (bb & c))) | 0;
      hh = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = bb; bb = a; a = (t1 + t2) >>> 0;
    }
    [a, bb, c, d, e, f, g, hh].forEach((v, i) => { h[i] += v; });
  }
  digestHex(): string {
    const bits = this.total * 8;
    const pad = new Uint8Array(((this.fill < 56 ? 56 : 120) - this.fill) + 8);
    pad[0] = 0x80;
    const view = new DataView(pad.buffer);
    view.setUint32(pad.length - 8, Math.floor(bits / 2 ** 32));
    view.setUint32(pad.length - 4, bits >>> 0);
    this.update(pad);
    this.done = true;
    return Array.from(this.h, v => v.toString(16).padStart(8, '0')).join('');
  }
}

export interface Digest { sha256: string; size: number; head: Uint8Array }
/** Membaca isi asli file (untuk cloud berarti mengunduh), menghitung hash, ukuran, dan header. */
export async function digestFile(a: StorageAdapter, path: string, ctl: TaskControl): Promise<Digest> {
  const sha = new Sha256(), head = new Uint8Array(16);
  let size = 0;
  await ctl.checkpoint();
  for await (const chunk of a.openRead(path, undefined, ctl.signal)) {
    await ctl.checkpoint();
    if (size < 16) head.set(chunk.subarray(0, 16 - size), size);
    size += chunk.length;
    sha.update(chunk);
  }
  return { sha256: sha.digestHex(), size, head: head.slice(0, Math.min(size, 16)) };
}

export async function collect(a: StorageAdapter, root: string, ctl: TaskControl): Promise<FileEntry[]> {
  const out: FileEntry[] = [];
  await ctl.checkpoint();
  for await (const f of a.list(root, ctl.signal)) { await ctl.checkpoint(); out.push(f); }
  return out;
}

/** Antrean dengan konkurensi terbatas; satu file gagal tidak menghentikan yang lain. */
export async function runQueue<T>(
  items: readonly T[], worker: (item: T) => Promise<void>, ctl: TaskControl,
  opts: { concurrency?: number; onError?: (item: T, e: unknown) => void; onProgress?: (done: number, total: number) => void } = {},
): Promise<void> {
  let next = 0, done = 0;
  const lane = async () => {
    while (next < items.length) {
      await ctl.checkpoint();
      if (next >= items.length) return;
      const item = items[next++];
      try { await worker(item); }
      catch (e) { if (isAbort(e) || ctl.signal.aborted) throw abortError(); opts.onError?.(item, e); }
      opts.onProgress?.(++done, items.length);
    }
  };
  const n = Math.max(1, Math.min(opts.concurrency ?? 2, items.length));
  const results = await Promise.allSettled(Array.from({ length: n }, lane));
  const failed = results.find((r): r is PromiseRejectedResult => r.status === 'rejected');
  if (failed) throw failed.reason;
}
