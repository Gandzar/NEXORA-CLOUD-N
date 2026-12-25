import { LOCAL_PROVIDERS, type AdapterMap, type Failure, type FileEntry, type ProviderId, type VerificationFailure, type VerificationResult } from './types';
import { TaskControl, digestFile, isAbort, message, runQueue } from './core';

type Sig = Array<[number, string]>; // [offset, hex]; salah satu harus cocok
const zip: Sig = [[0, '504b0304'], [0, '504b0506']];
const ftyp: Sig = [[4, '66747970']];
const MAGIC: Record<string, Sig> = {
  jpg: [[0, 'ffd8ff']], jpeg: [[0, 'ffd8ff']], png: [[0, '89504e470d0a1a0a']], gif: [[0, '47494638']],
  webp: [[8, '57454250']], pdf: [[0, '25504446']], zip, apk: zip, docx: zip, xlsx: zip, pptx: zip,
  mp4: ftyp, m4a: ftyp, mov: [...ftyp, [4, '6d6f6f76'], [4, '6d646174']], heic: ftyp,
  mp3: [[0, '494433'], [0, 'fffb'], [0, 'fff3'], [0, 'fff2']], mkv: [[0, '1a45dfa3']], webm: [[0, '1a45dfa3']],
  flac: [[0, '664c6143']], ogg: [[0, '4f676753']], wav: [[8, '57415645']], rar: [[0, '526172211a07']], '7z': [[0, '377abcaf271c']], gz: [[0, '1f8b']],
};
export function headerValid(path: string, head: Uint8Array): boolean {
  const sig = MAGIC[path.slice(path.lastIndexOf('.') + 1).toLowerCase()];
  if (!sig) return head.length > 0; // tipe tanpa signature: integritas dijamin hash
  const hex = Array.from(head, b => b.toString(16).padStart(2, '0')).join('');
  return sig.some(([off, s]) => hex.startsWith(s, off * 2));
}

export interface CleanCandidate { local: FileEntry; cloud: { provider: ProviderId; path: string } }

/** Hanya vonis yang diterbitkan modul ini yang boleh dipakai untuk menghapus. */
const issued = new WeakSet<VerificationResult>();

export async function verifyOne(adapters: AdapterMap, c: CleanCandidate, ctl = new TaskControl()): Promise<VerificationResult> {
  const fail = (failure: VerificationFailure, detail: string): VerificationResult =>
    ({ ...c, status: 'cloud_problem', locked: true, label: 'Cloud Bermasalah', failure, detail, checkedAt: Date.now() });
  try {
    await ctl.checkpoint();
    const L = adapters[c.local.provider], R = adapters[c.cloud.provider];
    if (!L || !R) return fail('READ_ERROR', 'Adapter belum didaftarkan');
    if (!LOCAL_PROVIDERS.includes(c.local.provider) || LOCAL_PROVIDERS.includes(c.cloud.provider))
      return fail('SAME_LOCATION', 'Butuh satu file lokal dan satu salinan di cloud');
    if (!(await L.stat(c.local.path, ctl.signal))) return fail('LOCAL_MISSING', 'File lokal tidak ada');
    const remote = await R.stat(c.cloud.path, ctl.signal);
    if (!remote) return fail('CLOUD_MISSING', 'File tidak ditemukan di cloud');
    const local = await digestFile(L, c.local.path, ctl);
    if (local.size === 0 || remote.size === 0) return fail('ZERO_BYTE', 'File 0 byte');
    if (remote.size !== local.size) return fail('SIZE_MISMATCH', `Lokal ${local.size} B, cloud ${remote.size} B`);
    // Isi cloud selalu dibaca ulang: checksum metadata saja tidak membuktikan file bisa diunduh.
    const cloud = await digestFile(R, c.cloud.path, ctl);
    if (cloud.size !== local.size) return fail('SIZE_MISMATCH', `Unduhan hanya ${cloud.size} B`);
    if (cloud.sha256 !== local.sha256 || (remote.sha256 && remote.sha256.toLowerCase() !== local.sha256))
      return fail('HASH_MISMATCH', 'SHA-256 berbeda');
    if (!headerValid(c.local.path, local.head) || !headerValid(c.local.path, cloud.head))
      return fail('BAD_HEADER', 'Header file tidak sesuai ekstensinya');
    const ok: VerificationResult = Object.freeze({ ...c, status: 'verified' as const, locked: false,
      label: 'Aman Dihapus' as const, sha256: local.sha256, checkedAt: Date.now() });
    issued.add(ok);
    return ok;
  } catch (e) {
    if (isAbort(e) || ctl.signal.aborted) throw e;
    return fail('READ_ERROR', message(e));
  }
}

export async function verifyBatch(adapters: AdapterMap, items: CleanCandidate[], ctl: TaskControl,
  opts: { concurrency?: number; onResult?: (r: VerificationResult) => void; onProgress?: (d: number, t: number) => void } = {}) {
  const results: VerificationResult[] = new Array(items.length);
  await runQueue(items.map((c, i) => [c, i] as const), async ([c, i]) => {
    results[i] = await verifyOne(adapters, c, ctl);
    opts.onResult?.(results[i]);
  }, ctl, opts);
  return results;
}

/**
 * Hapus file lokal. Panggil hanya setelah pengguna mengonfirmasi.
 * Setiap file diverifikasi ULANG tepat sebelum dihapus.
 */
export async function deleteVerified(adapters: AdapterMap, results: VerificationResult[], ctl: TaskControl) {
  const deleted: string[] = [], refused: VerificationResult[] = [], failures: Failure[] = [];
  await runQueue(results, async r => {
    if (!issued.has(r)) { refused.push(r); return; }
    const fresh = await verifyOne(adapters, { local: r.local, cloud: r.cloud }, ctl);
    if (fresh.status !== 'verified' || fresh.sha256 !== r.sha256) { refused.push(fresh); return; }
    await ctl.checkpoint();
    await adapters[r.local.provider]!.delete(r.local.path, ctl.signal);
    issued.delete(r);
    deleted.push(r.local.path);
  }, ctl, { concurrency: 1, onError: (r, e) => failures.push({ provider: r.local.provider, path: r.local.path, error: message(e) }) });
  return { deleted, refused, failures };
}
