import type { AdapterMap, AlignAction, Failure, FileEntry, FolderMappingRule, LocationMismatch } from './types';
import { TaskControl, baseName, collect, digestFile, joinPath, message, runQueue } from './core';
import { isIgnored, mapTargetPath, matchRule } from './folderMirrorEngine';

export async function scanLocations(adapters: AdapterMap, rules: FolderMappingRule[], ctl = new TaskControl(),
  opts: { concurrency?: number; onProgress?: (d: number, t: number) => void } = {}) {
  const mismatches: LocationMismatch[] = [], failures: Failure[] = [];
  const hashes = new Map<string, string>();
  const hashOf = async (f: FileEntry) => {
    const k = `${f.provider}:${f.path}`;
    let h = hashes.get(k);
    if (!h) { h = (f.sha256 ?? (await digestFile(adapters[f.provider]!, f.path, ctl)).sha256).toLowerCase(); hashes.set(k, h); }
    return h;
  };
  const seen = new Set<string>(), claimed = new Set<string>();

  for (const rule of rules.filter(r => r.enabled)) {
    const L = adapters[rule.source.provider], R = adapters[rule.target.provider];
    if (!L || !R) throw new Error(`Adapter untuk aturan ${rule.id} belum lengkap`);
    const locals = (await collect(L, rule.source.root, ctl)).filter(f => {
      const hit = matchRule(rules, f);
      return hit?.rule.id === rule.id && !isIgnored(hit.relativePath, rule.ignore);
    });
    const remotes = (await collect(R, rule.target.root, ctl)).filter(f => !isIgnored(f.path, rule.ignore));
    const byPath = new Map(remotes.map(f => [f.path, f]));

    await runQueue(locals, async local => {
      const id = `${local.provider}:${local.path}>${R.provider}`;
      if (seen.has(id) || local.size === 0) return;
      seen.add(id);
      const expected = mapTargetPath(rule, local, matchRule(rules, local)!.relativePath);
      const sha256 = await hashOf(local);
      const there = byPath.get(expected);
      if (there && there.size === local.size && (await hashOf(there)) === sha256) { claimed.add(`${R.provider}:${there.path}`); return; }
      for (const remote of remotes) {
        const key = `${R.provider}:${remote.path}`;
        if (remote.path === expected || remote.size !== local.size || claimed.has(key)) continue;
        if ((await hashOf(remote)) !== sha256 || claimed.has(key)) continue;
        claimed.add(key);
        const actions: AlignAction[] = [];
        if (!there) actions.push({ type: 'move_remote', provider: R.provider, from: remote.path, to: expected,
          label: `Pindahkan di cloud ke ${expected}` });
        // Arah sebaliknya hanya bisa dihitung tanpa auto-sort.
        if (rule.autoSort === 'none') {
          const root = joinPath(rule.target.root);
          if (!root || remote.path.startsWith(root + '/')) {
            const to = joinPath(rule.source.root, root ? remote.path.slice(root.length + 1) : remote.path);
            if (to !== local.path) actions.push({ type: 'move_local', provider: L.provider, from: local.path, to,
              label: `Pindahkan ${baseName(local.path)} di lokal ke ${to}` });
          }
        }
        mismatches.push({ local, remote, sha256, expectedRemotePath: expected, actions });
        break;
      }
    }, ctl, { ...opts, concurrency: 1,
      onError: (f, e) => failures.push({ provider: f.provider, path: f.path, error: message(e) }) });
  }
  return { mismatches, failures };
}

/** Jalankan aksi yang DIPILIH pengguna. Tidak pernah menimpa. */
export async function applyAlignments(adapters: AdapterMap, actions: AlignAction[], ctl = new TaskControl()) {
  const applied: AlignAction[] = [], failures: Failure[] = [];
  await runQueue(actions, async a => {
    const s = adapters[a.provider];
    if (!s) throw new Error('Adapter belum didaftarkan');
    if (!(await s.stat(a.from, ctl.signal))) throw new Error('File asal sudah tidak ada');
    if (await s.stat(a.to, ctl.signal)) throw new Error('Tujuan sudah terisi');
    await s.move(a.from, a.to, ctl.signal);
    applied.push(a);
  }, ctl, { concurrency: 1, onError: (a, e) => failures.push({ provider: a.provider, path: a.from, error: message(e) }) });
  return { applied, failures };
}
