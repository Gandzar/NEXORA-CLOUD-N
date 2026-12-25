package com.nexoracloud.app.data.engines

/**
 * Port 1:1 dari `src/crossFolderScanner.ts`.
 * Mendeteksi file identik yang berada di folder berbeda antara lokal dan cloud,
 * lalu menawarkan aksi selaras non-menimpa ("Selaraskan Folder di Cloud" / "Biarkan").
 */
object CrossFolderScanner {

    data class ScanResult(
        val mismatches: List<LocationMismatch>,
        val failures: List<EngineFailure>,
    )

    suspend fun scanLocations(
        adapters: AdapterMap,
        rules: List<FolderMappingRule>,
        ctl: TaskControl = TaskControl(),
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): ScanResult {
        val mismatches = ArrayList<LocationMismatch>()
        val failures = ArrayList<EngineFailure>()
        val hashCache = HashMap<String, String>()

        suspend fun hashOf(f: FileEntry): String {
            val k = "${f.provider.key}:${f.path}"
            hashCache[k]?.let { return it }
            val adapter = adapters[f.provider]
                ?: throw IllegalStateException("Adapter \"${f.provider.key}\" belum aktif")
            val h = (f.sha256 ?: digestFile(adapter, f.path, ctl).sha256).lowercase()
            hashCache[k] = h
            return h
        }

        val seen = HashSet<String>()
        val claimed = HashSet<String>()

        for (rule in rules.filter { it.enabled }) {
            val localAdapter = adapters[rule.source.provider]
            val remoteAdapter = adapters[rule.target.provider]
            if (localAdapter == null || remoteAdapter == null) {
                failures += EngineFailure(
                    rule.target.provider,
                    rule.target.root,
                    "Adapter untuk aturan ${rule.label.ifBlank { rule.id }} belum aktif/terhubung",
                )
                continue
            }
            val locals = collectEntries(localAdapter, rule.source.root, ctl).filter { f ->
                val hit = FolderMirrorEngine.matchRule(rules, f)
                hit != null && hit.first.id == rule.id && !FolderMirrorEngine.isIgnored(hit.second, rule.ignore)
            }
            val remotes = collectEntries(remoteAdapter, rule.target.root, ctl).filter { f ->
                !FolderMirrorEngine.isIgnored(f.path, rule.ignore)
            }
            val byPath = remotes.associateBy { it.path }

            runQueue(
                items = locals,
                ctl = ctl,
                concurrency = 1,
                onProgress = onProgress,
                onError = { f, err ->
                    failures += EngineFailure(f.provider, f.path, err.shortMsg())
                },
            ) { local ->
                val id = "${local.provider.key}:${local.path}>${remoteAdapter.provider.key}"
                if (id in seen || local.size == 0L) return@runQueue
                seen.add(id)
                val hit = FolderMirrorEngine.matchRule(rules, local) ?: return@runQueue
                val expected = FolderMirrorEngine.mapTargetPath(rule, local, hit.second)
                val sha256 = hashOf(local)
                val there = byPath[expected]
                if (there != null && there.size == local.size && hashOf(there) == sha256) {
                    claimed.add("${remoteAdapter.provider.key}:${there.path}")
                    return@runQueue
                }
                for (remote in remotes) {
                    val key = "${remoteAdapter.provider.key}:${remote.path}"
                    if (remote.path == expected || remote.size != local.size || key in claimed) continue
                    if (hashOf(remote) != sha256 || key in claimed) continue
                    claimed.add(key)
                    val actions = ArrayList<AlignAction>()
                    if (there == null) {
                        actions += AlignAction(
                            type = AlignActionType.MOVE_REMOTE,
                            provider = remoteAdapter.provider,
                            from = remote.path,
                            to = expected,
                            label = "Selaraskan di ${remoteAdapter.provider.label} ke $expected",
                        )
                    }
                    // Arah sebaliknya hanya bisa dihitung tanpa auto-sort.
                    if (rule.autoSort == AutoSort.NONE) {
                        val root = joinPath(rule.target.root)
                        if (root.isEmpty() || remote.path.startsWith("$root/")) {
                            val rel = if (root.isNotEmpty()) remote.path.substring(root.length + 1) else remote.path
                            val to = joinPath(rule.source.root, rel)
                            if (to != local.path) {
                                actions += AlignAction(
                                    type = AlignActionType.MOVE_LOCAL,
                                    provider = localAdapter.provider,
                                    from = local.path,
                                    to = to,
                                    label = "Pindahkan ${baseName(local.path)} di lokal ke $to",
                                )
                            }
                        }
                    }
                    mismatches += LocationMismatch(
                        local = local,
                        remote = remote,
                        sha256 = sha256,
                        expectedRemotePath = expected,
                        actions = actions,
                        ruleId = rule.id,
                    )
                    break
                }
            }
        }
        return ScanResult(mismatches, failures)
    }

    data class AlignRunResult(
        val applied: List<AlignAction>,
        val failures: List<EngineFailure>,
    )

    /** Jalankan aksi yang DIPILIH pengguna. Tidak pernah menimpa. */
    suspend fun applyAlignments(
        adapters: AdapterMap,
        actions: List<AlignAction>,
        ctl: TaskControl = TaskControl(),
    ): AlignRunResult {
        val applied = ArrayList<AlignAction>()
        val failures = ArrayList<EngineFailure>()
        runQueue(
            items = actions,
            ctl = ctl,
            concurrency = 1,
            onError = { a, err ->
                failures += EngineFailure(a.provider, a.from, err.shortMsg())
            },
        ) { a ->
            val adapter = adapters[a.provider]
                ?: throw IllegalStateException("Adapter \"${a.provider.key}\" belum aktif")
            if (adapter.stat(a.from, ctl) == null) throw IllegalStateException("File asal sudah tidak ada")
            if (adapter.stat(a.to, ctl) != null) throw IllegalStateException("Tujuan sudah terisi (batal menimpa)")
            adapter.move(a.from, a.to, ctl)
            applied += a
        }
        return AlignRunResult(applied, failures)
    }
}
