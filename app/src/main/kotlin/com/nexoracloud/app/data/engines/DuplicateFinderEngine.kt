package com.nexoracloud.app.data.engines

import java.util.Collections

/**
 * Port 1:1 dari `src/duplicateFinderEngine.ts`.
 * Pre-filter ukuran -> SHA-256 -> skor prioritas (keep 1 lokal DAN 1 per cloud).
 */
object DuplicateFinderEngine {

    data class ScanRoot(val provider: ProviderId, val root: String)

    data class DuplicateOptions(
        val roots: List<ScanRoot>,
        /** Urutan = prioritas. File di folder ini dipertahankan. */
        val primaryFolders: List<ScanRoot> = emptyList(),
        val concurrency: Int = 2,
        val onProgress: ((done: Int, total: Int) -> Unit)? = null,
    )

    data class DuplicateResult(
        val groups: List<DuplicateGroup>,
        val failures: List<EngineFailure>,
    )

    private val COPY_NAME = Regex("""(\(\d+\)|[-_ ](copy|salinan)\b)""", RegexOption.IGNORE_CASE)
    private val LOW_VALUE = Regex("""(^|/)(download|downloads|sent|\.trash|backup lama)(/|$)""", RegexOption.IGNORE_CASE)

    /** Skor lebih kecil = lebih layak dipertahankan. */
    private fun score(f: FileEntry, primary: List<ScanRoot>): LongArray {
        val idx = primary.indexOfFirst { r ->
            r.provider == f.provider && relativeTo(r.root, f.path) != null
        }
        return longArrayOf(
            if (idx < 0) primary.size.toLong() else idx.toLong(),
            if (COPY_NAME.containsMatchIn(baseName(f.path))) 1L else 0L,
            if (LOW_VALUE.containsMatchIn(f.path)) 1L else 0L,
            f.modifiedAt,
            f.path.split('/').size.toLong(),
        )
    }

    private fun compareScore(a: LongArray, b: LongArray): Int {
        for (i in a.indices) {
            if (a[i] != b[i]) return a[i].compareTo(b[i])
        }
        return 0
    }

    suspend fun findDuplicates(
        adapters: AdapterMap,
        options: DuplicateOptions,
        ctl: TaskControl = TaskControl(),
    ): DuplicateResult {
        val files = LinkedHashMap<String, FileEntry>()
        val failures = Collections.synchronizedList(ArrayList<EngineFailure>())

        for (r in options.roots) {
            val adapter = adapters[r.provider]
                ?: throw IllegalStateException("Adapter \"${r.provider.key}\" belum aktif/terhubung")
            for (f in collectEntries(adapter, r.root, ctl)) {
                if (f.size > 0 && !FolderMirrorEngine.isIgnored(f.path)) {
                    files["${f.provider.key}:${f.path}"] = f
                }
            }
        }

        // Saring dulu berdasarkan ukuran agar tidak meng-hash (atau mengunduh) file yang pasti unik.
        val bySize = HashMap<Long, MutableList<FileEntry>>()
        for (f in files.values) {
            bySize.getOrPut(f.size) { ArrayList() }.add(f)
        }
        val candidates = bySize.values.filter { it.size > 1 }.flatten()

        val byHash = Collections.synchronizedMap(HashMap<String, MutableList<FileEntry>>())
        runQueue(
            items = candidates,
            ctl = ctl,
            concurrency = options.concurrency,
            onProgress = options.onProgress,
            onError = { f, err ->
                failures += EngineFailure(f.provider, f.path, err.shortMsg())
            },
        ) { f ->
            val adapter = adapters[f.provider]!!
            val sha = (f.sha256 ?: digestFile(adapter, f.path, ctl).sha256).lowercase()
            val key = "$sha:${f.size}"
            val hashed = f.copy(sha256 = sha)
            synchronized(byHash) {
                byHash.getOrPut(key) { ArrayList() }.add(hashed)
            }
        }

        val groups = ArrayList<DuplicateGroup>()
        val primary = options.primaryFolders
        for ((key, rawList) in byHash) {
            if (rawList.size < 2) continue
            val sorted = rawList.sortedWith { a, b ->
                val cmp = compareScore(score(a, primary), score(b, primary))
                if (cmp != 0) cmp else a.path.compareTo(b.path)
            }
            val keptScopes = HashSet<String>()
            val locations = sorted.map { file ->
                // Simpan satu salinan lokal DAN satu per cloud: membersihkan duplikat tidak boleh menghilangkan backup.
                val scope = if (file.provider.isLocal) "lokal" else file.provider.label
                if (keptScopes.add(scope)) {
                    DuplicateLocation(
                        file = file,
                        recommendation = DuplicateRecommendation.KEEP,
                        reason = "Salinan utama di $scope",
                    )
                } else {
                    DuplicateLocation(
                        file = file,
                        recommendation = DuplicateRecommendation.DELETE,
                        reason = "Identik dengan salinan yang dipertahankan di $scope",
                    )
                }
            }
            val extra = locations.filter { it.recommendation == DuplicateRecommendation.DELETE }
            if (extra.isEmpty()) continue
            val size = sorted[0].size
            groups += DuplicateGroup(
                key = key,
                sha256 = sorted[0].sha256.orEmpty(),
                size = size,
                locations = locations,
                reclaimableBytes = size * extra.size,
            )
        }
        groups.sortByDescending { it.reclaimableBytes }
        return DuplicateResult(groups, failures.toList())
    }
}
