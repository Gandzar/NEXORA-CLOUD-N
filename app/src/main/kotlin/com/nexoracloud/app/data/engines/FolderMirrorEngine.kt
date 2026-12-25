package com.nexoracloud.app.data.engines

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Collections
import java.util.TimeZone

/**
 * Port 1:1 dari `src/folderMirrorEngine.ts`.
 * Mendukung Mirroring 1:1, Smart Folder Mapping, Auto-Sort (tipe/YYYY-MM), Ignore List,
 * Dry-Run Preview, copyVerified dengan manifest callback, Restore 3 mode, dan ekspor/impor rules.json v1.
 */
object FolderMirrorEngine {
    const val RULES_PATH = ".nexora/rules.json"

    val DEFAULT_IGNORE: List<String> = listOf(
        ".nomedia", ".thumbnails", ".trashed-*", ".pending-*",
        "cache", ".cache", "temp", "tmp",
        "*.tmp", "*.temp", "*.part", "*.crdownload",
        "Thumbs.db", ".DS_Store", ".nexora",
    )

    private val TYPE_EXTS: Map<String, Set<String>> = mapOf(
        "Gambar" to setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "bmp"),
        "Video" to setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v"),
        "Audio" to setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac"),
        "Dokumen" to setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md"),
        "Arsip" to setOf("zip", "rar", "7z", "tar", "gz"),
        "APK" to setOf("apk", "apks", "xapk"),
    )

    private fun globToRegex(pattern: String): Regex {
        val sb = StringBuilder("^")
        for (ch in pattern) {
            when (ch) {
                '*' -> sb.append("[^/]*")
                '?' -> sb.append("[^/]")
                '.', '+', '^', '$', '{', '}', '(', ')', '|', '[', ']', '\\' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    fun isIgnored(path: String, extra: List<String> = emptyList()): Boolean {
        val safe = runCatching { normalizePath(path) }.getOrDefault(path)
        val regexes = (DEFAULT_IGNORE + extra).filter { it.isNotBlank() }.map { globToRegex(it.trim()) }
        return safe.split('/').any { seg -> regexes.any { r -> r.matches(seg) } }
    }

    fun fileCategory(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return TYPE_EXTS.entries.firstOrNull { ext in it.value }?.key ?: "Lainnya"
    }

    /** Path tujuan relatif. relativePath selalu dipertahankan di bawah folder auto-sort. */
    fun mapTargetPath(rule: FolderMappingRule, file: FileEntry, relativePath: String): String {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = file.modifiedAt.coerceAtLeast(0L) }
        val year = cal.get(Calendar.YEAR).toString()
        val month = (cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
        val prefix: List<String> = when (rule.autoSort) {
            AutoSort.TYPE -> listOf(fileCategory(relativePath))
            AutoSort.DATE -> listOf(year, month)
            AutoSort.TYPE_DATE -> listOf(fileCategory(relativePath), year, month)
            AutoSort.NONE -> emptyList()
        }
        val parts = ArrayList<String>(prefix.size + 2)
        parts.add(rule.target.root)
        parts.addAll(prefix)
        parts.add(relativePath)
        return joinPath(*parts.toTypedArray())
    }

    /** Aturan dengan root paling spesifik yang cocok. */
    fun matchRule(rules: List<FolderMappingRule>, file: FileEntry): Pair<FolderMappingRule, String>? {
        return rules.asSequence()
            .filter { it.enabled && it.source.provider == file.provider }
            .mapNotNull { rule ->
                val rel = relativeTo(rule.source.root, file.path)
                if (!rel.isNullOrEmpty()) rule to rel else null
            }
            .sortedByDescending { (rule, _) -> normalizePath(rule.source.root).length }
            .firstOrNull()
    }

    private fun need(adapters: AdapterMap, provider: ProviderId): StorageAdapter {
        return adapters[provider]
            ?: throw IllegalStateException("Adapter \"${provider.key}\" belum aktif/terhubung")
    }

    private suspend fun freePath(
        adapter: StorageAdapter,
        path: String,
        taken: Set<String>,
        ctl: TaskControl,
    ): String {
        for (n in 0 until 10_000) {
            val candidate = if (n == 0) path else numbered(path, n)
            val key = "${adapter.provider.key}:$candidate"
            if (key !in taken && adapter.stat(candidate, ctl) == null) {
                return candidate
            }
        }
        throw IllegalStateException("Tidak menemukan nama kosong untuk $path")
    }

    /** Dry-run: tidak menulis apa pun ke lokal maupun cloud. */
    suspend fun previewBackup(
        adapters: AdapterMap,
        rules: List<FolderMappingRule>,
        ctl: TaskControl = TaskControl(),
        onProgress: ((done: Int, total: Int, current: String) -> Unit)? = null,
    ): List<PlanItem> {
        val plan = ArrayList<PlanItem>()
        val taken = HashSet<String>()
        val seen = HashSet<String>()
        val activeRules = rules.filter { it.enabled }
        var scanned = 0
        for (r in activeRules) {
            val src = need(adapters, r.source.provider)
            val entries = collectEntries(src, normalizePath(r.source.root), ctl)
            val totalEst = scanned + entries.size
            for (file in entries) {
                scanned++
                ctl.checkpoint()
                onProgress?.invoke(scanned, totalEst, file.path)
                val id = "${file.provider.key}:${file.path}"
                val hit = matchRule(rules, file) ?: continue
                val (rule, relPath) = hit
                if (id in seen || isIgnored(relPath, rule.ignore)) continue
                seen.add(id)
                val dst = need(adapters, rule.target.provider)
                var path = mapTargetPath(rule, file, relPath)
                var action = PlanAction.UPLOAD
                val existing = dst.stat(path, ctl)
                if (existing != null || "${dst.provider.key}:$path" in taken) {
                    val same = existing != null && existing.size == file.size && run {
                        val localSha = (file.sha256 ?: digestFile(src, file.path, ctl).sha256).lowercase()
                        val remoteSha = (existing.sha256 ?: digestFile(dst, path, ctl).sha256).lowercase()
                        localSha == remoteSha
                    }
                    if (same) {
                        action = PlanAction.SKIP_IDENTICAL
                    } else {
                        var match: String? = null
                        var localHash: String? = null
                        for (n in 1 until 10_000) {
                            val p = numbered(path, n)
                            val e = dst.stat(p, ctl) ?: break
                            if (e.size != file.size || "${dst.provider.key}:$p" in taken) continue
                            if (localHash == null) {
                                localHash = (file.sha256 ?: digestFile(src, file.path, ctl).sha256).lowercase()
                            }
                            val eHash = (e.sha256 ?: digestFile(dst, p, ctl).sha256).lowercase()
                            if (eHash == localHash) {
                                match = p
                                break
                            }
                        }
                        if (match != null) {
                            path = match
                            action = PlanAction.SKIP_IDENTICAL
                        } else {
                            path = freePath(dst, path, taken, ctl)
                            action = PlanAction.RENAME
                        }
                    }
                }
                taken.add("${dst.provider.key}:$path")
                plan += PlanItem(
                    source = file,
                    relativePath = relPath,
                    target = RecordSource(dst.provider, path),
                    action = action,
                )
            }
        }
        return plan
    }

    private data class CopyResult(val written: FileEntry, val digest: FileDigest)

    /** Salin lalu baca ulang hasilnya. Sumber tidak pernah diubah. */
    private suspend fun copyVerified(
        src: StorageAdapter,
        from: String,
        dst: StorageAdapter,
        to: String,
        ctl: TaskControl,
    ): CopyResult {
        val before = digestFile(src, from, ctl)
        val stream: Flow<ByteArray> = flow {
            src.openRead(from, null, ctl).collect { chunk ->
                ctl.checkpoint()
                emit(chunk)
            }
        }
        val written = dst.write(to, stream, before.size, ctl)
        val after = digestFile(dst, written.path, ctl)
        if (after.size != before.size || after.sha256 != before.sha256) {
            throw IllegalStateException("Hasil salin tidak cocok di ${written.path} (file tujuan dibiarkan untuk diperiksa)")
        }
        return CopyResult(written, before)
    }

    data class BackupRunResult(
        val records: List<BackupRecord>,
        val failures: List<EngineFailure>,
    )

    suspend fun runBackup(
        adapters: AdapterMap,
        plan: List<PlanItem>,
        ctl: TaskControl,
        concurrency: Int = 2,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        onRecord: (suspend (BackupRecord) -> Unit)? = null,
    ): BackupRunResult {
        val records = Collections.synchronizedList(ArrayList<BackupRecord>())
        val failures = Collections.synchronizedList(ArrayList<EngineFailure>())
        val executable = plan.filter { it.action != PlanAction.SKIP_CONFLICT }
        runQueue(
            items = executable,
            ctl = ctl,
            concurrency = concurrency,
            onProgress = onProgress,
            onError = { item, err ->
                failures += EngineFailure(item.source.provider, item.source.path, err.shortMsg())
            },
        ) { item ->
            val src = need(adapters, item.source.provider)
            val dst = need(adapters, item.target.provider)
            val digest: FileDigest
            var path = item.target.path
            val remoteId: String?
            if (item.action == PlanAction.SKIP_IDENTICAL) {
                digest = digestFile(src, item.source.path, ctl)
                remoteId = dst.stat(path, ctl)?.remoteId
            } else {
                val res = copyVerified(src, item.source.path, dst, path, ctl)
                digest = res.digest
                path = res.written.path
                remoteId = res.written.remoteId
            }
            val record = BackupRecord(
                source = RecordSource(item.source.provider, item.source.path),
                relativePath = item.relativePath,
                target = RecordTarget(dst.provider, path, remoteId),
                size = digest.size,
                sha256 = digest.sha256,
            )
            records += record
            onRecord?.invoke(record)
        }
        return BackupRunResult(records.toList(), failures.toList())
    }

    data class RestoredEntry(val record: BackupRecord, val path: String)

    data class RestoreRunResult(
        val restored: List<RestoredEntry>,
        val skipped: List<BackupRecord>,
        val failures: List<EngineFailure>,
    )

    suspend fun restore(
        adapters: AdapterMap,
        records: List<BackupRecord>,
        options: RestoreOptions,
        ctl: TaskControl,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): RestoreRunResult {
        if (options.mode != RestoreMode.RESTORE_ORIGINAL && options.destination == null) {
            throw IllegalArgumentException("Folder tujuan wajib diisi untuk mode ${options.mode.label}")
        }
        val restored = ArrayList<RestoredEntry>()
        val skipped = ArrayList<BackupRecord>()
        val failures = ArrayList<EngineFailure>()
        val taken = HashSet<String>()

        // Konkurensi 1 agar penentuan nama tidak saling balapan.
        runQueue(
            items = records,
            ctl = ctl,
            concurrency = 1,
            onProgress = onProgress,
            onError = { rec, err ->
                failures += EngineFailure(rec.target.provider, rec.target.path, err.shortMsg())
            },
        ) { rec ->
            val dest = options.destination
            val provider = if (options.mode == RestoreMode.RESTORE_ORIGINAL) rec.source.provider else dest!!.provider
            var path = when (options.mode) {
                RestoreMode.RESTORE_ORIGINAL -> normalizePath(rec.source.path)
                RestoreMode.PRESERVE_IN_NEW_FOLDER -> joinPath(dest!!.root, rec.relativePath)
                RestoreMode.FLAT -> joinPath(dest!!.root, baseName(rec.relativePath))
            }
            val src = need(adapters, rec.target.provider)
            val dst = need(adapters, provider)
            val cloud = digestFile(src, rec.target.path, ctl)
            if (cloud.size != rec.size || cloud.sha256 != rec.sha256.lowercase()) {
                throw IllegalStateException("File cloud tidak sesuai manifest (korup atau berubah)")
            }
            if (dst.stat(path, ctl) != null || "${provider.key}:$path" in taken) {
                if (options.conflict == ConflictPolicy.SKIP) {
                    skipped += rec
                    return@runQueue
                }
                path = freePath(dst, path, taken, ctl)
            }
            taken.add("${provider.key}:$path")
            val res = copyVerified(src, rec.target.path, dst, path, ctl)
            restored += RestoredEntry(rec, res.written.path)
        }
        return RestoreRunResult(restored, skipped, failures)
    }

    /* ---------- Ekspor / impor .nexora/rules.json (v1, tanpa kredensial) ---------- */

    fun exportRules(rules: List<FolderMappingRule>): String {
        val arr = JSONArray()
        for (r in rules) {
            val ignoreArr = JSONArray()
            r.ignore.forEach { ignoreArr.put(it) }
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("enabled", r.enabled)
                    .put("autoSort", r.autoSort.key)
                    .put("ignore", ignoreArr)
                    .put(
                        "source",
                        JSONObject()
                            .put("provider", r.source.provider.key)
                            .put("root", normalizePath(r.source.root)),
                    )
                    .put(
                        "target",
                        JSONObject()
                            .put("provider", r.target.provider.key)
                            .put("root", normalizePath(r.target.root)),
                    )
                    .apply { if (r.label.isNotBlank()) put("label", r.label) },
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("rules", arr)
            .toString(2)
    }

    fun importRules(json: String): List<FolderMappingRule> {
        val data = JSONObject(json)
        if (data.optInt("version", -1) != 1 || !data.has("rules")) {
            throw IllegalArgumentException("Format aturan tidak dikenali (butuh version: 1 dan rules)")
        }
        val arr = data.optJSONArray("rules")
            ?: throw IllegalArgumentException("Format rules harus berupa array")
        val out = ArrayList<FolderMappingRule>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: throw IllegalArgumentException("Aturan #${i + 1} tidak valid")
            val id = r.optString("id").takeIf { r.has("id") && it.isNotBlank() }
                ?: throw IllegalArgumentException("Aturan #${i + 1}: id tidak valid")
            if (!r.has("enabled") || r.opt("enabled") !is Boolean) {
                throw IllegalArgumentException("Aturan #${i + 1}: enabled tidak valid")
            }
            val enabled = r.getBoolean("enabled")
            val autoSort = AutoSort.fromKey(r.optString("autoSort"))
                ?: throw IllegalArgumentException("Aturan #${i + 1}: autoSort tidak valid")
            val igArr = r.optJSONArray("ignore")
                ?: throw IllegalArgumentException("Aturan #${i + 1}: ignore harus array")
            val ignore = ArrayList<String>(igArr.length())
            for (j in 0 until igArr.length()) {
                val raw = igArr.opt(j)
                if (raw !is String) throw IllegalArgumentException("Aturan #${i + 1}: pola ignore tidak valid")
                ignore += raw
            }
            fun parseEnd(obj: JSONObject?): EndpointRef {
                if (obj == null || !obj.has("root") || obj.opt("root") !is String) {
                    throw IllegalArgumentException("Aturan #${i + 1}: endpoint tidak valid")
                }
                val prov = ProviderId.fromKey(obj.optString("provider"))
                    ?: throw IllegalArgumentException("Aturan #${i + 1}: provider tidak dikenal")
                return EndpointRef(prov, normalizePath(obj.getString("root")))
            }
            out += FolderMappingRule(
                id = id,
                enabled = enabled,
                source = parseEnd(r.optJSONObject("source")),
                target = parseEnd(r.optJSONObject("target")),
                autoSort = autoSort,
                ignore = ignore,
                label = r.optString("label", ""),
            )
        }
        return out
    }
}
