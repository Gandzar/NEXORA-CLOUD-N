import { LOCAL_PROVIDERS, type AdapterMap, type DuplicateGroup, type Failure, type FileEntry, type ProviderId } from './types';
import { TaskControl, baseName, collect, digestFile, message, relativeTo, runQueue } from './core';
import { isIgnored } from './folderMirrorEngine';

export interface ScanRoot { provider: ProviderId; root: string }
export interface DuplicateOptions {
  roots: ScanRoot[];
  /** Urutan = prioritas. File di folder ini dipertahankan. */
  primaryFolders?: ScanRoot[];
  concurrency?: number;
  onProgress?: (done: number, total: number) => void;
}

const isLocal = (p: ProviderId) => LOCAL_PROVIDERS.includes(p);
const COPY_NAME = /(\(\d+\)|[-_ ](copy|salinan)\b)/i;
const LOW_VALUE = /(^|\/)(download|downloads|sent|\.trash|backup lama)(\/|$)/i;

/** Skor lebih kecil = lebih layak dipertahankan. Duplikat identik byte, jadi resolusi/ukurannya sama. */
function score(f: FileEntry, primary: ScanRoot[]): number[] {
  const i = primary.findIndex(r => r.provider === f.provider && relativeTo(r.root, f.path) !== null);
  return [i < 0 ? primary.length : i, COPY_NAME.test(baseName(f.path)) ? 1 : 0, LOW_VALUE.test(f.path) ? 1 : 0,
    f.modifiedAt, f.path.split('/').length];
}
const compare = (a: number[], b: number[]) => { for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return a[i] - b[i]; return 0; };

export async function findDuplicates(adapters: AdapterMap, o: DuplicateOptions, ctl = new TaskControl()) {
  const files = new Map<string, FileEntry>(), failures: Failure[] = [];
  for (const r of o.roots) {
    const a = adapters[r.provider];
    if (!a) throw new Error(`Adapter "${r.provider}" belum didaftarkan`);
    for (const f of await collect(a, r.root, ctl)) if (f.size > 0 && !isIgnored(f.path)) files.set(`${f.provider}:${f.path}`, f);
  }
  // Saring dulu berdasarkan ukuran agar tidak meng-hash (atau mengunduh) file yang pasti unik.
  const bySize = new Map<number, FileEntry[]>();
  files.forEach(f => bySize.set(f.size, [...(bySize.get(f.size) ?? []), f]));
  const candidates = [...bySize.values()].filter(g => g.length > 1).flat();

  const byHash = new Map<string, FileEntry[]>();
  await runQueue(candidates, async f => {
    const sha256 = (f.sha256 ?? (await digestFile(adapters[f.provider]!, f.path, ctl)).sha256).toLowerCase();
    const key = `${sha256}:${f.size}`;
    byHash.set(key, [...(byHash.get(key) ?? []), { ...f, sha256 }]);
  }, ctl, { concurrency: o.concurrency, onProgress: o.onProgress,
    onError: (f, e) => failures.push({ provider: f.provider, path: f.path, error: message(e) }) });

  const groups: DuplicateGroup[] = [];
  for (const [key, list] of byHash) {
    if (list.length < 2) continue;
    const primary = o.primaryFolders ?? [];
    list.sort((a, b) => compare(score(a, primary), score(b, primary)) || a.path.localeCompare(b.path));
    const kept = new Set<string>();
    const locations = list.map(file => {
      // Simpan satu salinan lokal DAN satu per cloud: membersihkan duplikat tidak boleh menghilangkan backup.
      const scope = isLocal(file.provider) ? 'lokal' : file.provider;
      if (!kept.has(scope)) {
        kept.add(scope);
        return { file, recommendation: 'keep' as const, reason: `Salinan utama di ${scope}` };
      }
      return { file, recommendation: 'delete' as const, reason: `Identik dengan salinan yang dipertahankan di ${scope}` };
    });
    const extra = locations.filter(l => l.recommendation === 'delete');
    if (!extra.length) continue; // hanya pasangan lokal + backup: bukan duplikat yang perlu dibersihkan
    const size = list[0].size;
    groups.push({ key, sha256: list[0].sha256!, size, locations, reclaimableBytes: size * extra.length });
  }
  groups.sort((a, b) => b.reclaimableBytes - a.reclaimableBytes);
  return { groups, failures };
}
