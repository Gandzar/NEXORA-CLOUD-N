package com.nexoracloud.app.data.engines

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class EngineQueueState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val title: String = "",
    val detail: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val lastSummary: String = "",
    val error: String = "",
)

/**
 * Penyimpanan lokal persisten untuk aturan Folder Mapping, manifest BackupRecord,
 * root SAF (SD Card / USB OTG), daftar mismatch yang diabaikan ("Biarkan"),
 * dan pengendali antrean latar belakang (Pause / Resume / Cancel).
 */
object EngineStore {
    private const val PREF_NAME = "nexora_engine_prefs"
    private const val KEY_RULES = "folder_rules_v1"
    private const val KEY_SAF_SD = "saf_uri_sdcard"
    private const val KEY_SAF_USB = "saf_uri_usb"
    private const val KEY_IGNORED_MISMATCH = "ignored_mismatches"
    private const val KEY_IGNORED_CLEAN_FOLDERS = "safe_clean_ignored_folders"
    private const val KEY_IGNORED_CLEAN_FILES = "safe_clean_ignored_files"
    private const val KEY_PREF_CONCURRENCY = "engine_concurrency"
    private const val KEY_PREF_RESTORE_MODE = "engine_default_restore_mode"
    private const val KEY_PREF_CONFLICT = "engine_default_conflict"
    private const val MANIFEST_FILE = "nexora_backup_manifest_v1.json"

    val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var initialized = false
    private lateinit var appCtx: Context

    private val _rules = MutableStateFlow<List<FolderMappingRule>>(emptyList())
    val rules: StateFlow<List<FolderMappingRule>> = _rules.asStateFlow()

    private val _manifest = MutableStateFlow<List<BackupRecord>>(emptyList())
    val manifest: StateFlow<List<BackupRecord>> = _manifest.asStateFlow()

    private val _safUris = MutableStateFlow<Map<ProviderId, String>>(emptyMap())
    val safUris: StateFlow<Map<ProviderId, String>> = _safUris.asStateFlow()

    private val _ignoredMismatches = MutableStateFlow<Set<String>>(emptySet())
    val ignoredMismatches: StateFlow<Set<String>> = _ignoredMismatches.asStateFlow()

    private val _ignoredCleanFolders = MutableStateFlow<Set<String>>(emptySet())
    val ignoredCleanFolders: StateFlow<Set<String>> = _ignoredCleanFolders.asStateFlow()

    private val _ignoredCleanFiles = MutableStateFlow<Set<String>>(emptySet())
    val ignoredCleanFiles: StateFlow<Set<String>> = _ignoredCleanFiles.asStateFlow()

    private val _queue = MutableStateFlow(EngineQueueState())
    val queue: StateFlow<EngineQueueState> = _queue.asStateFlow()

    @Volatile
    private var activeControl: TaskControl? = null

    fun ensureInit(ctx: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appCtx = ctx.applicationContext
            val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedRules = prefs.getString(KEY_RULES, null)
            _rules.value = if (!savedRules.isNullOrBlank()) {
                runCatching { FolderMirrorEngine.importRules(savedRules) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val map = HashMap<ProviderId, String>()
            prefs.getString(KEY_SAF_SD, null)?.takeIf { it.isNotBlank() }?.let { map[ProviderId.SDCARD] = it }
            prefs.getString(KEY_SAF_USB, null)?.takeIf { it.isNotBlank() }?.let { map[ProviderId.USB] = it }
            _safUris.value = map
            _ignoredMismatches.value = prefs.getStringSet(KEY_IGNORED_MISMATCH, emptySet())?.toSet().orEmpty()
            _ignoredCleanFolders.value = prefs.getStringSet(KEY_IGNORED_CLEAN_FOLDERS, emptySet())?.toSet().orEmpty()
            _ignoredCleanFiles.value = prefs.getStringSet(KEY_IGNORED_CLEAN_FILES, emptySet())?.toSet().orEmpty()
            _manifest.value = loadManifestFromDisk()
            initialized = true
        }
    }

    private fun prefs() = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    var defaultConcurrency: Int
        get() = if (initialized) prefs().getInt(KEY_PREF_CONCURRENCY, 2).coerceIn(1, 4) else 2
        set(value) {
            if (initialized) prefs().edit().putInt(KEY_PREF_CONCURRENCY, value.coerceIn(1, 4)).apply()
        }

    var defaultRestoreMode: RestoreMode
        get() = if (initialized) {
            val k = prefs().getString(KEY_PREF_RESTORE_MODE, RestoreMode.RESTORE_ORIGINAL.key)
            RestoreMode.entries.firstOrNull { it.key == k } ?: RestoreMode.RESTORE_ORIGINAL
        } else RestoreMode.RESTORE_ORIGINAL
        set(value) {
            if (initialized) prefs().edit().putString(KEY_PREF_RESTORE_MODE, value.key).apply()
        }

    var defaultConflictPolicy: ConflictPolicy
        get() = if (initialized) {
            val k = prefs().getString(KEY_PREF_CONFLICT, ConflictPolicy.RENAME.key)
            ConflictPolicy.entries.firstOrNull { it.key == k } ?: ConflictPolicy.RENAME
        } else ConflictPolicy.RENAME
        set(value) {
            if (initialized) prefs().edit().putString(KEY_PREF_CONFLICT, value.key).apply()
        }

    fun newRuleId(): String = "rule_${UUID.randomUUID().toString().take(8)}"

    fun saveRule(ctx: Context, rule: FolderMappingRule) {
        ensureInit(ctx)
        val cur = _rules.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == rule.id }
        if (idx >= 0) cur[idx] = rule else cur.add(rule)
        _rules.value = cur
        persistRules()
    }

    fun toggleRule(ctx: Context, id: String, enabled: Boolean) {
        ensureInit(ctx)
        _rules.value = _rules.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        persistRules()
    }

    fun deleteRule(ctx: Context, id: String) {
        ensureInit(ctx)
        _rules.value = _rules.value.filterNot { it.id == id }
        persistRules()
    }

    fun setSafUri(ctx: Context, provider: ProviderId, uriString: String?) {
        ensureInit(ctx)
        val key = when (provider) {
            ProviderId.SDCARD -> KEY_SAF_SD
            ProviderId.USB -> KEY_SAF_USB
            else -> return
        }
        val next = _safUris.value.toMutableMap()
        if (uriString.isNullOrBlank()) {
            next.remove(provider)
            prefs().edit().remove(key).apply()
        } else {
            next[provider] = uriString
            prefs().edit().putString(key, uriString).apply()
        }
        _safUris.value = next
    }

    fun ignoreMismatch(ctx: Context, stableId: String) {
        ensureInit(ctx)
        val next = _ignoredMismatches.value + stableId
        _ignoredMismatches.value = next
        prefs().edit().putStringSet(KEY_IGNORED_MISMATCH, next).apply()
    }

    fun clearIgnoredMismatches(ctx: Context) {
        ensureInit(ctx)
        _ignoredMismatches.value = emptySet()
        prefs().edit().remove(KEY_IGNORED_MISMATCH).apply()
    }

    fun addIgnoredCleanFolder(ctx: Context, folderName: String) {
        ensureInit(ctx)
        val norm = folderName.trim().lowercase()
        if (norm.isBlank()) return
        val next = _ignoredCleanFolders.value + norm
        _ignoredCleanFolders.value = next
        prefs().edit().putStringSet(KEY_IGNORED_CLEAN_FOLDERS, next).apply()
    }

    fun removeIgnoredCleanFolder(ctx: Context, folderName: String) {
        ensureInit(ctx)
        val norm = folderName.trim().lowercase()
        val next = _ignoredCleanFolders.value - norm
        _ignoredCleanFolders.value = next
        prefs().edit().putStringSet(KEY_IGNORED_CLEAN_FOLDERS, next).apply()
    }

    fun addIgnoredCleanFile(ctx: Context, entryId: String) {
        ensureInit(ctx)
        if (entryId.isBlank()) return
        val next = _ignoredCleanFiles.value + entryId
        _ignoredCleanFiles.value = next
        prefs().edit().putStringSet(KEY_IGNORED_CLEAN_FILES, next).apply()
    }

    fun removeIgnoredCleanFile(ctx: Context, entryId: String) {
        ensureInit(ctx)
        val next = _ignoredCleanFiles.value - entryId
        _ignoredCleanFiles.value = next
        prefs().edit().putStringSet(KEY_IGNORED_CLEAN_FILES, next).apply()
    }

    fun clearAllIgnoredClean(ctx: Context) {
        ensureInit(ctx)
        _ignoredCleanFolders.value = emptySet()
        _ignoredCleanFiles.value = emptySet()
        prefs().edit()
            .remove(KEY_IGNORED_CLEAN_FOLDERS)
            .remove(KEY_IGNORED_CLEAN_FILES)
            .apply()
    }

    private fun persistRules() {
        val json = FolderMirrorEngine.exportRules(_rules.value)
        prefs().edit().putString(KEY_RULES, json).apply()
    }

    fun recordBackup(ctx: Context, record: BackupRecord) {
        ensureInit(ctx)
        synchronized(this) {
            val cur = _manifest.value.toMutableList()
            cur.removeAll {
                it.source.provider == record.source.provider &&
                    it.source.path == record.source.path &&
                    it.target.provider == record.target.provider
            }
            cur.add(0, record)
            if (cur.size > 5000) {
                _manifest.value = cur.take(5000)
            } else {
                _manifest.value = cur
            }
            saveManifestToDisk(_manifest.value)
        }
    }

    fun removeManifestEntries(ctx: Context, predicate: (BackupRecord) -> Boolean) {
        ensureInit(ctx)
        synchronized(this) {
            _manifest.value = _manifest.value.filterNot(predicate)
            saveManifestToDisk(_manifest.value)
        }
    }

    private fun manifestFile(): File = File(appCtx.filesDir, MANIFEST_FILE)

    private fun loadManifestFromDisk(): List<BackupRecord> {
        val f = manifestFile()
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = ArrayList<BackupRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val src = o.optJSONObject("source") ?: continue
                val dst = o.optJSONObject("target") ?: continue
                val sp = ProviderId.fromKey(src.optString("provider")) ?: continue
                val dp = ProviderId.fromKey(dst.optString("provider")) ?: continue
                val rel = o.optString("relativePath")
                val sha = o.optString("sha256")
                if (rel.isBlank() || sha.isBlank()) continue
                out += BackupRecord(
                    source = RecordSource(sp, src.optString("path")),
                    relativePath = rel,
                    target = RecordTarget(dp, dst.optString("path"), dst.optString("remoteId").ifBlank { null }),
                    size = o.optLong("size", 0L),
                    sha256 = sha,
                    savedAt = o.optLong("savedAt", 0L),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun saveManifestToDisk(list: List<BackupRecord>) {
        runCatching {
            val arr = JSONArray()
            for (r in list) {
                arr.put(
                    JSONObject()
                        .put("relativePath", r.relativePath)
                        .put("size", r.size)
                        .put("sha256", r.sha256)
                        .put("savedAt", r.savedAt)
                        .put("source", JSONObject().put("provider", r.source.provider.key).put("path", r.source.path))
                        .put(
                            "target",
                            JSONObject()
                                .put("provider", r.target.provider.key)
                                .put("path", r.target.path)
                                .apply { if (!r.target.remoteId.isNullOrBlank()) put("remoteId", r.target.remoteId) },
                        ),
                )
            }
            val tmp = File(appCtx.filesDir, "$MANIFEST_FILE.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(manifestFile())) {
                manifestFile().writeText(arr.toString())
                tmp.delete()
            }
        }
    }

    /* ---------- Ekspor / Impor konfigurasi ---------- */

    fun exportRulesJson(ctx: Context): String {
        ensureInit(ctx)
        return FolderMirrorEngine.exportRules(_rules.value)
    }

    fun importRulesJson(ctx: Context, json: String, replace: Boolean = false): Int {
        ensureInit(ctx)
        val parsed = FolderMirrorEngine.importRules(json)
        val next = if (replace) parsed else {
            val map = LinkedHashMap<String, FolderMappingRule>()
            _rules.value.forEach { map[it.id] = it }
            parsed.forEach { map[it.id] = it }
            map.values.toList()
        }
        _rules.value = next
        persistRules()
        return parsed.size
    }

    fun exportBackupJson(ctx: Context): JSONObject {
        ensureInit(ctx)
        return JSONObject()
            .put("rules", JSONObject(FolderMirrorEngine.exportRules(_rules.value)))
            .put("concurrency", defaultConcurrency)
            .put("defaultRestoreMode", defaultRestoreMode.key)
            .put("defaultConflict", defaultConflictPolicy.key)
            .put("ignoredMismatches", JSONArray(_ignoredMismatches.value.toList()))
    }

    fun importBackupJson(ctx: Context, obj: JSONObject): Int {
        ensureInit(ctx)
        var count = 0
        obj.optJSONObject("rules")?.let { rulesObj ->
            count = importRulesJson(ctx, rulesObj.toString(), replace = false)
        }
        if (obj.has("concurrency")) defaultConcurrency = obj.optInt("concurrency", 2)
        obj.optString("defaultRestoreMode").takeIf { it.isNotBlank() }?.let { k ->
            RestoreMode.entries.firstOrNull { it.key == k }?.let { defaultRestoreMode = it }
        }
        obj.optString("defaultConflict").takeIf { it.isNotBlank() }?.let { k ->
            ConflictPolicy.entries.firstOrNull { it.key == k }?.let { defaultConflictPolicy = it }
        }
        obj.optJSONArray("ignoredMismatches")?.let { arr ->
            val set = HashSet<String>(_ignoredMismatches.value)
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(set::add)
            _ignoredMismatches.value = set
            prefs().edit().putStringSet(KEY_IGNORED_MISMATCH, set).apply()
        }
        return count
    }

    /* ---------- Antrean latar belakang (Pause / Resume / Cancel) ---------- */

    fun beginQueueTask(title: String, total: Int = 0): TaskControl {
        activeControl?.abort()
        val ctl = TaskControl()
        activeControl = ctl
        _queue.value = EngineQueueState(running = true, paused = false, title = title, total = total)
        return ctl
    }

    fun updateQueue(done: Int, total: Int, detail: String = "") {
        _queue.update {
            it.copy(done = done, total = total, detail = detail, paused = activeControl?.paused == true)
        }
    }

    fun finishQueue(summary: String, error: String = "") {
        activeControl = null
        _queue.value = EngineQueueState(running = false, paused = false, lastSummary = summary, error = error)
    }

    fun pauseActive() {
        val ctl = activeControl ?: return
        ctl.pause()
        _queue.update { it.copy(paused = true) }
    }

    fun resumeActive() {
        val ctl = activeControl ?: return
        ctl.resume()
        _queue.update { it.copy(paused = false) }
    }

    fun abortActive() {
        val ctl = activeControl ?: return
        ctl.abort()
        _queue.update { it.copy(paused = false, detail = "Membatalkan...") }
    }

    fun clearAll(ctx: Context) {
        ensureInit(ctx)
        abortActive()
        _rules.value = emptyList()
        _manifest.value = emptyList()
        _safUris.value = emptyMap()
        _ignoredMismatches.value = emptySet()
        prefs().edit().clear().apply()
        manifestFile().delete()
    }
}
