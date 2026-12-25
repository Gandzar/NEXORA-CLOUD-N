import type { AdapterMap, BackupRecord, Failure, FileEntry, FolderMappingRule, PlanItem, ProviderId, RestoreOptions, StorageAdapter } from './types';
import { TaskControl, baseName, collect, digestFile, joinPath, message, normalizePath, numbered, relativeTo, runQueue } from './core';

export const DEFAULT_IGNORE = ['.nomedia', '.thumbnails', '.trashed-*', '.pending-*', 'cache', '.cache', 'temp', 'tmp', '*.tmp', '*.temp', '*.part', '*.crdownload', 'Thumbs.db', '.DS_Store', '.nexora'];

const glob = (p: string) => new RegExp('^' + p.replace(/[.+^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '[^/]*').replace(/\?/g, '[^/]') + '$', 'i');
export function isIgnored(path: string, extra: string[] = []): boolean {
  const rules = [...DEFAULT_IGNORE, ...extra].map(glob);
  return normalizePath(path).split('/').some(seg => rules.some(r => r.test(seg)));
}

const TYPES: Record<string, string[]> = {
  Gambar: ['jpg','jpeg','png','gif','webp','heic','bmp'], Video: ['mp4','mkv','mov','avi','webm','3gp'],
  Audio: ['mp3','m4a','flac','wav','ogg','opus','aac'], Dokumen: ['pdf','doc','docx','xls','xlsx','ppt','pptx','txt','md'],
  Arsip: ['zip','rar','7z','tar','gz'], APK: ['apk','apks','xapk'],
};
export function fileCategory(path: string): string {
  const ext = path.slice(path.lastIndexOf('.') + 1).toLowerCase();
  return Object.keys(TYPES).find(k => TYPES[k].includes(ext)) ?? 'Lainnya';
}

/** Path tujuan relatif. relativePath selalu dipertahankan di bawah folder auto-sort. */
export function mapTargetPath(rule: FolderMappingRule, file: FileEntry, relativePath: string): string {
  const d = new Date(file.modifiedAt);
  const ym = [String(d.getFullYear()), String(d.getMonth() + 1).padStart(2, '0')];
  const prefix = rule.autoSort === 'type' ? [fileCategory(relativePath)]
    : rule.autoSort === 'date' ? ym
    : rule.autoSort === 'type_date' ? [fileCategory(relativePath), ...ym] : [];
  return joinPath(rule.target.root, ...prefix, relativePath);
}

/** Aturan dengan root paling spesifik yang cocok. */
export function matchRule(rules: FolderMappingRule[], file: FileEntry): { rule: FolderMappingRule; relativePath: string } | null {
  const hits = rules.filter(r => r.enabled && r.source.provider === file.provider)
    .map(rule => ({ rule, relativePath: relativeTo(rule.source.root, file.path) }))
    .filter((h): h is { rule: FolderMappingRule; relativePath: string } => !!h.relativePath)
    .sort((a, b) => normalizePath(b.rule.source.root).length - normalizePath(a.rule.source.root).length);
  return hits[0] ?? null;
}

const need = (m: AdapterMap, p: ProviderId): StorageAdapter => {
  const a = m[p];
  if (!a) throw new Error(`Adapter "${p}" belum didaftarkan`);
  return a;
};

async function freePath(a: StorageAdapter, path: string, taken: Set<string>, ctl: TaskControl): Promise<string> {
  for (let n = 0; n < 10000; n++) {
    const p = n ? numbered(path, n) : path;
    const key = `${a.provider}:${p}`;
    if (!taken.has(key) && !(await a.stat(p, ctl.signal))) return p;
  }
  throw new Error(`Tidak menemukan nama kosong untuk ${path}`);
}

/** Dry-run: tidak menulis apa pun. */
export async function previewBackup(adapters: AdapterMap, rules: FolderMappingRule[], ctl = new TaskControl()): Promise<PlanItem[]> {
  const plan: PlanItem[] = [], taken = new Set<string>(), seen = new Set<string>();
  for (const r of rules.filter(x => x.enabled)) {
    const src = need(adapters, r.source.provider);
    for (const file of await collect(src, normalizePath(r.source.root), ctl)) {
      const id = `${file.provider}:${file.path}`;
      const hit = matchRule(rules, file);
      if (!hit || seen.has(id) || isIgnored(hit.relativePath, hit.rule.ignore)) continue;
      seen.add(id);
      await ctl.checkpoint();
      const dst = need(adapters, hit.rule.target.provider);
      let path = mapTargetPath(hit.rule, file, hit.relativePath);
      let action: PlanItem['action'] = 'upload';
      const existing = await dst.stat(path, ctl.signal);
      if (existing || taken.has(`${dst.provider}:${path}`)) {
        const same = existing && existing.size === file.size &&
          (await digestFile(src, file.path, ctl)).sha256 === (existing.sha256 ?? (await digestFile(dst, path, ctl)).sha256);
        if (same) action = 'skip_identical';
        else {
          // Backup ulang: pakai salinan bernomor yang sudah identik, jangan unggah lagi.
          let match: string | undefined, localHash: string | undefined;
          for (let n = 1; n < 10000 && !match; n++) {
            const p = numbered(path, n), e = await dst.stat(p, ctl.signal);
            if (!e) break;
            if (e.size !== file.size || taken.has(`${dst.provider}:${p}`)) continue;
            localHash ??= (await digestFile(src, file.path, ctl)).sha256;
            if ((e.sha256 ?? (await digestFile(dst, p, ctl)).sha256) === localHash) match = p;
          }
          if (match) { path = match; action = 'skip_identical'; }
          else { path = await freePath(dst, path, taken, ctl); action = 'rename'; }
        }
      }
      taken.add(`${dst.provider}:${path}`);
      plan.push({ source: file, relativePath: hit.relativePath, target: { provider: dst.provider, path }, action });
    }
  }
  return plan;
}

/** Salin lalu baca ulang hasilnya. Sumber tidak pernah diubah. */
async function copyVerified(src: StorageAdapter, from: string, dst: StorageAdapter, to: string, ctl: TaskControl) {
  const before = await digestFile(src, from, ctl);
  async function* stream() {
    for await (const c of src.openRead(from, undefined, ctl.signal)) { await ctl.checkpoint(); yield c; }
  }
  const written = await dst.write(to, stream(), before.size, ctl.signal);
  const after = await digestFile(dst, written.path, ctl);
  if (after.size !== before.size || after.sha256 !== before.sha256) {
    throw new Error(`Hasil salin tidak cocok di ${written.path} (file tujuan dibiarkan untuk diperiksa)`);
  }
  return { written, digest: before };
}

export interface RunOptions { concurrency?: number; onProgress?: (done: number, total: number) => void }

export async function runBackup(
  adapters: AdapterMap, plan: PlanItem[], ctl: TaskControl,
  opts: RunOptions & { onRecord?: (r: BackupRecord) => void | Promise<void> } = {},
) {
  const records: BackupRecord[] = [], failures: Failure[] = [];
  await runQueue(plan.filter(p => p.action !== 'skip_conflict'), async item => {
    const src = need(adapters, item.source.provider), dst = need(adapters, item.target.provider);
    let digest, path = item.target.path, remoteId: string | undefined;
    if (item.action === 'skip_identical') {
      digest = await digestFile(src, item.source.path, ctl);
      remoteId = (await dst.stat(path, ctl.signal))?.remoteId;
    } else {
      const r = await copyVerified(src, item.source.path, dst, path, ctl);
      digest = r.digest; path = r.written.path; remoteId = r.written.remoteId;
    }
    const record: BackupRecord = {
      source: { provider: item.source.provider, path: item.source.path }, relativePath: item.relativePath,
      target: { provider: dst.provider, path, remoteId }, size: digest.size, sha256: digest.sha256,
    };
    records.push(record);
    await opts.onRecord?.(record); // simpan manifest segera, agar aman bila aplikasi ditutup
  }, ctl, { ...opts, onError: (i, e) => failures.push({ provider: i.source.provider, path: i.source.path, error: message(e) }) });
  return { records, failures };
}

export async function restore(adapters: AdapterMap, records: BackupRecord[], options: RestoreOptions, ctl: TaskControl, run: RunOptions = {}) {
  if (options.mode !== 'restore_original' && !options.destination) throw new Error('destination wajib diisi');
  const restored: Array<{ record: BackupRecord; path: string }> = [], skipped: BackupRecord[] = [], failures: Failure[] = [];
  const taken = new Set<string>();
  // Konkurensi 1 agar penentuan nama tidak saling balapan.
  await runQueue(records, async rec => {
    const d = options.destination;
    const provider = options.mode === 'restore_original' ? rec.source.provider : d!.provider;
    let path = options.mode === 'restore_original' ? normalizePath(rec.source.path)
      : joinPath(d!.root, options.mode === 'flat' ? baseName(rec.relativePath) : rec.relativePath);
    const src = need(adapters, rec.target.provider), dst = need(adapters, provider);
    const cloud = await digestFile(src, rec.target.path, ctl);
    if (cloud.size !== rec.size || cloud.sha256 !== rec.sha256) throw new Error('File cloud tidak sesuai manifest (korup/berubah)');
    if (await dst.stat(path, ctl.signal) || taken.has(`${provider}:${path}`)) {
      if (options.conflict === 'skip') { skipped.push(rec); return; }
      path = await freePath(dst, path, taken, ctl);
    }
    taken.add(`${provider}:${path}`);
    const { written } = await copyVerified(src, rec.target.path, dst, path, ctl);
    restored.push({ record: rec, path: written.path });
  }, ctl, { ...run, concurrency: 1, onError: (r, e) => failures.push({ provider: r.target.provider, path: r.target.path, error: message(e) }) });
  return { restored, skipped, failures };
}

/* ---------- Ekspor / impor .nexora/rules.json ---------- */
export const RULES_PATH = '.nexora/rules.json';
const PROVIDERS = ['local','sdcard','usb','telegram','gdrive','github','webdav','ftp'];
export function exportRules(rules: FolderMappingRule[]): string {
  // Hanya field yang dikenal: token/kredensial tidak ikut terekspor.
  const clean = rules.map(r => ({ id: r.id, enabled: r.enabled, autoSort: r.autoSort, ignore: r.ignore,
    source: { provider: r.source.provider, root: r.source.root }, target: { provider: r.target.provider, root: r.target.root } }));
  return JSON.stringify({ version: 1, rules: clean }, null, 2);
}
export function importRules(json: string): FolderMappingRule[] {
  const data = JSON.parse(json);
  if (data?.version !== 1 || !Array.isArray(data.rules)) throw new Error('Format aturan tidak dikenali');
  return data.rules.map((r: any, i: number): FolderMappingRule => {
    const end = (e: any) => {
      if (!PROVIDERS.includes(e?.provider) || typeof e.root !== 'string') throw new Error(`Aturan #${i + 1} tidak valid`);
      return { provider: e.provider as ProviderId, root: normalizePath(e.root) };
    };
    if (typeof r?.id !== 'string' || typeof r.enabled !== 'boolean' || !['none','type','date','type_date'].includes(r.autoSort)
      || !Array.isArray(r.ignore) || !r.ignore.every((x: unknown) => typeof x === 'string')) throw new Error(`Aturan #${i + 1} tidak valid`);
    return { id: r.id, enabled: r.enabled, autoSort: r.autoSort, ignore: r.ignore, source: end(r.source), target: end(r.target) };
  });
}
