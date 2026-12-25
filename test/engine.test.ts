import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import * as E from '../src/index';
import type { FileEntry, ProviderId, StorageAdapter, FolderMappingRule } from '../src/types';

// Adapter memori KHUSUS TES.
function mem(provider: ProviderId, init: Record<string, Uint8Array> = {}) {
  const files = new Map(Object.entries(init));
  const entry = (p: string): FileEntry => ({ provider, path: p, size: files.get(p)!.length, modifiedAt: Date.UTC(2026, 0, 15) });
  const a: StorageAdapter = {
    provider,
    async *list(dir) { for (const p of files.keys()) if (!dir || p.startsWith(dir + '/')) yield entry(p); },
    async stat(p) { return files.has(p) ? entry(p) : null; },
    async *openRead(p) { const d = files.get(p); if (!d) throw new Error('tidak ada'); for (let i = 0; i < d.length; i += 7) yield d.subarray(i, i + 7); },
    async write(p, data) { if (files.has(p)) throw new Error('sudah ada'); const c: Uint8Array[] = []; for await (const x of data) c.push(x.slice()); files.set(p, Buffer.concat(c)); return entry(p); },
    async delete(p) { files.delete(p); },
    async move(f, t) { files.set(t, files.get(f)!); files.delete(f); },
  };
  return { a, files };
}
const jpg = (s: string) => Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), Buffer.from(s)]);
const rule: FolderMappingRule = { id: 'r', enabled: true, autoSort: 'none', ignore: [],
  source: { provider: 'local', root: 'DCIM' }, target: { provider: 'gdrive', root: 'NX' } };

test('SHA-256 sama dengan node:crypto', () => {
  for (const n of [0, 1, 55, 56, 63, 64, 65, 1000, 100003]) {
    const d = randomBytes(n);
    assert.equal(new E.Sha256().update(d.subarray(0, n >> 1)).update(d.subarray(n >> 1)).digestHex(), createHash('sha256').update(d).digest('hex'));
  }
});

test('backup, restore, dan ignore', async () => {
  const l = mem('local', { 'DCIM/a/x.jpg': jpg('1'), 'DCIM/.nomedia': jpg('n'), 'DCIM/cache/y.jpg': jpg('c') }), g = mem('gdrive');
  const m = { local: l.a, gdrive: g.a };
  const plan = await E.previewBackup(m, [rule]);
  assert.equal(plan.length, 1); assert.equal(g.files.size, 0);
  const b = await E.runBackup(m, plan, new E.TaskControl());
  assert.ok(g.files.has('NX/a/x.jpg'));
  assert.equal((await E.previewBackup(m, [rule]))[0].action, 'skip_identical');
  l.files.delete('DCIM/a/x.jpg');
  const r = await E.restore(m, b.records, { mode: 'restore_original', conflict: 'skip' }, new E.TaskControl());
  assert.equal(r.restored[0].path, 'DCIM/a/x.jpg');
  assert.deepEqual(E.importRules(E.exportRules([rule])), [rule]);
  assert.throws(() => E.normalizePath('../x'));
});

test('duplikat: cadangan cloud tidak disarankan dihapus', async () => {
  const l = mem('local', { 'DCIM/x.jpg': jpg('1'), 'Download/x (1).jpg': jpg('1') }), g = mem('gdrive', { 'NX/x.jpg': jpg('1') });
  const { groups } = await E.findDuplicates({ local: l.a, gdrive: g.a }, { roots: [{ provider: 'local', root: '' }, { provider: 'gdrive', root: '' }] });
  assert.deepEqual(groups[0].locations.filter(x => x.recommendation === 'delete').map(x => x.file.path), ['Download/x (1).jpg']);
});

test('Safe Clean mengunci file bermasalah dan menolak vonis palsu', async () => {
  const l = mem('local', { 'ok.jpg': jpg('1'), 'beda.jpg': jpg('2'), 'bad.jpg': Buffer.from('xxxx'), 'nol.jpg': Buffer.alloc(0) });
  const g = mem('gdrive', { 'ok.jpg': jpg('1'), 'beda.jpg': jpg('3'), 'bad.jpg': Buffer.from('xxxx'), 'nol.jpg': Buffer.alloc(0) });
  const m = { local: l.a, gdrive: g.a };
  const items = await Promise.all([...l.files.keys()].map(async p => ({ local: (await l.a.stat(p))!, cloud: { provider: 'gdrive' as const, path: p } })));
  const res = await E.verifyBatch(m, items, new E.TaskControl());
  assert.deepEqual(res.map(r => r.failure), [undefined, 'HASH_MISMATCH', 'BAD_HEADER', 'ZERO_BYTE']);
  assert.equal((await E.deleteVerified(m, [{ ...res[0] }], new E.TaskControl())).deleted.length, 0);
  g.files.set('ok.jpg', jpg('9')); // cloud berubah setelah verifikasi
  assert.equal((await E.deleteVerified(m, [res[0]], new E.TaskControl())).deleted.length, 0);
  g.files.set('ok.jpg', jpg('1'));
  assert.deepEqual((await E.deleteVerified(m, res, new E.TaskControl())).deleted, ['ok.jpg']);
});

test('lokasi beda terdeteksi dan diselaraskan', async () => {
  const l = mem('local', { 'DCIM/a/x.jpg': jpg('1') }), g = mem('gdrive', { 'NX/lain/x.jpg': jpg('1') });
  const m = { local: l.a, gdrive: g.a };
  const { mismatches } = await E.scanLocations(m, [rule]);
  assert.equal(mismatches[0].expectedRemotePath, 'NX/a/x.jpg');
  await E.applyAlignments(m, [mismatches[0].actions[0]]);
  assert.ok(g.files.has('NX/a/x.jpg'));
});

test('pause, resume, abort', async () => {
  const ctl = new E.TaskControl(); let n = 0;
  ctl.pause();
  const p = E.runQueue([1, 2, 3], async () => { n++; }, ctl);
  await new Promise(r => setTimeout(r, 20)); assert.equal(n, 0);
  ctl.resume(); await p; assert.equal(n, 3);
  const c2 = new E.TaskControl(); c2.pause();
  const q = E.runQueue([1], async () => {}, c2); c2.abort();
  await assert.rejects(q, { name: 'AbortError' });
});

test('backup ulang file bentrok tidak membuat salinan baru', async () => {
  const m = { local: mem('local', { 'DCIM/x.jpg': jpg('baru') }).a, gdrive: mem('gdrive', { 'NX/x.jpg': jpg('lama') }).a };
  await E.runBackup(m, await E.previewBackup(m, [rule]), new E.TaskControl());
  const [again] = await E.previewBackup(m, [rule]);
  assert.equal(again.action, 'skip_identical'); assert.equal(again.target.path, 'NX/x (1).jpg');
});
