package com.nexoracloud.app.ai

import android.content.Context
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.AppMode
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.PerformancePreset
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.automation.AutoOrganizer
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.data.vault.SafeEntry
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.util.LocalMediaActions
import com.nexoracloud.app.util.WakeLockManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class AiActionOutcome(
    val ok: Boolean,
    val message: String,
    val navigateRoute: String? = null,
    val searchQuery: String? = null,
    val pendingDeleteItems: List<MediaItem> = emptyList(),
    val bypassConfirmationRequested: Boolean = false,
    val undoLabel: String? = null,
    val undoBlock: (suspend () -> String)? = null,
)

/**
 * Eksekutor nyata perintah AI di dalam Nexora Cloud ID (mendukung Superuser Authority,
 * konfirmasi aksi sensitif, hapus duplikat, pindah ke brankas, & Undo).
 */
object AiCommandExecutor {

    private val allowedRoutes = setOf(
        "settings", "ai_hub", "performance", "appearance", "app_identity", "cloud",
        "transfers", "sources", "api_scopes", "duplicates", "trash", "activity",
        "storage", "sync_scan", "backup", "general", "behavior", "privacy",
        "memory", "about", "debug", "orbit_settings",
    )

    private val settingsControlActions = setOf(
        "SET_WAKE_LOCK", "SET_KEEP_SCREEN_ON", "SET_WAKE_TIMEOUT",
        "SET_AI_OPTION", "SET_APP_MODE", "SET_PERF_PRESET",
        "SET_DARK_MODE", "SET_SETTINGS_GRID",
    )

    private val mediaFileActions = setOf(
        "RENAME_MEDIA", "DELETE_DUPLICATES", "DELETE_MEDIA",
        "MOVE_TO_VAULT", "ORGANIZE_DOWNLOADS",
    )

    private val sensitiveActions = setOf(
        "DELETE_DUPLICATES", "DELETE_MEDIA", "MOVE_TO_VAULT",
        "RENAME_MEDIA", "RENAME_FACE_CLUSTER",
        "RUN_AUTO_BACKUP", "ORGANIZE_DOWNLOADS",
    )

    fun isSensitive(action: AiCommandAction): Boolean =
        action.requiresConfirmation || action.type.uppercase(Locale.ROOT) in sensitiveActions

    fun requiresUserConfirmation(action: AiCommandAction, settings: SettingsStore): Boolean {
        val sensitive = isSensitive(action)
        if (!sensitive) return false
        if (settings.aiBypassDirect) return false
        return settings.aiConfirmSensitive || action.requiresConfirmation
    }

    suspend fun execute(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        val type = action.type.uppercase(Locale.ROOT)
        if (type in settingsControlActions && !settings.aiAuthAppSettings) {
            return AiActionOutcome(
                ok = false,
                message = "Ditolak: \"Otoritas Setelan Aplikasi\" sedang dinonaktifkan di Pusat Otoritas AI.",
            )
        }
        if (type in mediaFileActions && !settings.aiAuthMediaFs) {
            return AiActionOutcome(
                ok = false,
                message = "Ditolak: \"Kendali Media & File Sistem\" sedang dinonaktifkan di Pusat Otoritas AI.",
            )
        }

        return when (type) {
            "SEARCH_MEDIA" -> {
                val q = action.value.ifBlank { action.target }.trim()
                if (q.isEmpty()) {
                    AiActionOutcome(false, "Kata kunci pencarian kosong.")
                } else {
                    val hits = withContext(Dispatchers.IO) { Graph.indexDb.search(q, limit = 50) }
                    val preview = hits.take(4).joinToString(", ") { it.name }
                    val suffix = if (hits.isNotEmpty()) " (contoh: $preview)" else ""
                    AiActionOutcome(
                        ok = true,
                        message = "Menemukan ${hits.size} berkas untuk \"$q\"$suffix.",
                        searchQuery = q,
                    )
                }
            }
            "OPEN_ALBUM" -> {
                val album = action.target.ifBlank { action.value }.trim()
                if (album.isEmpty()) {
                    AiActionOutcome(false, "Nama folder/album kosong.")
                } else {
                    val hits = withContext(Dispatchers.IO) {
                        MediaRepository.load(ctx).filter {
                            it.bucket.contains(album, ignoreCase = true) ||
                                it.name.contains(album, ignoreCase = true)
                        }
                    }
                    AiActionOutcome(
                        ok = true,
                        message = "Membuka hasil album \"$album\" (${hits.size} media ditemukan).",
                        searchQuery = album,
                    )
                }
            }
            "DELETE_DUPLICATES" -> {
                val folderFilter = action.target.ifBlank { action.value }.trim()
                val dupes = AiLocalCommandPlanner.findLocalDuplicates(ctx, folderFilter)
                val folderNote = if (folderFilter.isNotBlank()) " di folder \"$folderFilter\"" else ""
                if (dupes.isEmpty()) {
                    AiActionOutcome(true, "Tidak ditemukan foto/video duplikat$folderNote.")
                } else {
                    AiActionOutcome(
                        ok = true,
                        message = "Menyiapkan penghapusan ${dupes.size} berkas duplikat$folderNote.",
                        pendingDeleteItems = dupes,
                        bypassConfirmationRequested = settings.aiBypassDirect,
                    )
                }
            }
            "DELETE_MEDIA" -> {
                val query = action.target.ifBlank { action.value }.trim()
                if (query.isEmpty()) {
                    return AiActionOutcome(false, "Target media yang ingin dihapus belum disebutkan.")
                }
                val matched = AiLocalCommandPlanner.findLocalMediaMatches(ctx, query, limit = 30)
                if (matched.isEmpty()) {
                    AiActionOutcome(false, "Tidak ditemukan media lokal yang cocok dengan \"$query\".")
                } else {
                    AiActionOutcome(
                        ok = true,
                        message = "Menyiapkan penghapusan ${matched.size} media untuk \"$query\".",
                        pendingDeleteItems = matched,
                        bypassConfirmationRequested = settings.aiBypassDirect,
                    )
                }
            }
            "MOVE_TO_VAULT" -> {
                val query = action.target.ifBlank { action.value }.trim()
                if (query.isEmpty()) {
                    return AiActionOutcome(false, "Target media untuk dipindah ke Brankas belum disebutkan.")
                }
                val matched = AiLocalCommandPlanner.findLocalMediaMatches(ctx, query, limit = 25)
                if (matched.isEmpty()) {
                    return AiActionOutcome(false, "Tidak ditemukan media lokal untuk \"$query\".")
                }
                val created = ArrayList<SafeEntry>()
                matched.forEach { m ->
                    runCatching { created += Graph.safeRegistry.protectLocalMedia(m) }
                }
                if (created.isEmpty()) {
                    AiActionOutcome(false, "Gagal mengenkripsi media ke Brankas Aman.")
                } else {
                    AiActionOutcome(
                        ok = true,
                        message = "${created.size} media \"$query\" dipindahkan ke Brankas Aman.",
                        undoLabel = "Urungkan Brankas",
                        undoBlock = {
                            val restored = Graph.safeRegistry.deleteEntries(created, settings)
                            "$restored media dikembalikan dari Brankas Aman ke galeri."
                        },
                    )
                }
            }
            "RUN_LOCAL_INDEX" -> {
                settings.put("smart_gallery_ai_indexing", true)
                com.nexoracloud.app.data.FeatureSwitches.syncFrom(settings)
                SmartGalleryIndexer.schedule(ctx, settings, immediate = true)
                AiActionOutcome(true, "Indeks AI Lokal (ML Kit) dijalankan di latar belakang.")
            }
            "RUN_AUTO_BACKUP" -> {
                AutoBackup.runNow(ctx)
                AiActionOutcome(true, "Auto-backup dimulai di latar belakang.")
            }
            "ORGANIZE_DOWNLOADS" -> {
                val res = AutoOrganizer.organizeDownloads(ctx, dryRun = false)
                AiActionOutcome(
                    true,
                    if (res.totalFound == 0) "Folder Downloads sudah rapi."
                    else "Dirapikan ${res.totalMoved}/${res.totalFound} berkas (APK ${res.apkCount}, Foto ${res.photoCount}, Dok ${res.docCount}).",
                )
            }
            "OPEN_SCREEN" -> {
                val route = action.target.ifBlank { action.value }.trim().lowercase(Locale.ROOT)
                if (route in allowedRoutes) {
                    AiActionOutcome(true, "Membuka layar $route.", navigateRoute = route)
                } else {
                    AiActionOutcome(false, "Layar \"$route\" tidak dikenali.")
                }
            }
            "SET_WAKE_LOCK" -> {
                val prev = settings.wakeCpuGlobal
                val on = parseBool(action.value.ifBlank { action.target })
                if (on != null) {
                    settings.setWakeCpuGlobal(on)
                    AiActionOutcome(
                        ok = true,
                        message = "WakeLock CPU Global ${if (on) "diaktifkan" else "dimatikan"}.",
                        undoLabel = "Urungkan WakeLock",
                        undoBlock = {
                            settings.setWakeCpuGlobal(prev)
                            "WakeLock CPU dikembalikan ke ${if (prev) "Aktif" else "Mati"}."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Nilai WakeLock tidak valid: ${action.value}")
                }
            }
            "SET_KEEP_SCREEN_ON" -> {
                val prev = settings.keepScreenOnMode
                val mode = when (action.value.ifBlank { action.target }.trim().lowercase(Locale.ROOT)) {
                    "off", "mati", "false", "0" -> SettingsStore.KEEP_SCREEN_OFF
                    "media", "viewer", "pratinjau", "foto", "video" -> SettingsStore.KEEP_SCREEN_MEDIA
                    "always", "selalu", "on", "true" -> SettingsStore.KEEP_SCREEN_ALWAYS
                    else -> null
                }
                if (mode != null) {
                    settings.setKeepScreenOnMode(mode)
                    val label = when (mode) {
                        SettingsStore.KEEP_SCREEN_MEDIA -> "Saat Pratinjau Media"
                        SettingsStore.KEEP_SCREEN_ALWAYS -> "Seluruh Aplikasi"
                        else -> "Mati"
                    }
                    AiActionOutcome(
                        ok = true,
                        message = "Layar Tetap Menyala diatur ke: $label.",
                        undoLabel = "Urungkan Layar",
                        undoBlock = {
                            settings.setKeepScreenOnMode(prev)
                            "Layar Tetap Menyala dikembalikan ke $prev."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Mode layar tidak dikenali: ${action.value}")
                }
            }
            "SET_WAKE_TIMEOUT" -> {
                val prev = settings.wakeTimeoutMinutes
                val mins = when (action.value.ifBlank { action.target }.trim().lowercase(Locale.ROOT)) {
                    "10", "10m" -> 10
                    "30", "30m" -> 30
                    "60", "60m", "1h" -> 60
                    "-1", "charge", "charging", "cas" -> -1
                    else -> action.value.filter { it.isDigit() || it == '-' }.toIntOrNull()
                }
                if (mins in setOf(10, 30, 60, -1)) {
                    settings.setWakeTimeoutMinutes(mins!!)
                    AiActionOutcome(
                        ok = true,
                        message = if (mins == -1) "Timeout WakeLock diatur ke: Hanya saat diisi daya."
                        else "Timeout WakeLock diatur ke: $mins menit.",
                        undoLabel = "Urungkan Timeout",
                        undoBlock = {
                            settings.setWakeTimeoutMinutes(prev)
                            "Timeout WakeLock dikembalikan."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Timeout harus 10, 30, 60 menit, atau -1 (khusus cas).")
                }
            }
            "SET_AI_OPTION" -> {
                val key = action.target.trim().lowercase(Locale.ROOT)
                val valStr = action.value.trim().lowercase(Locale.ROOT)
                when (key) {
                    "engine_mode", "mode", "engine" -> {
                        val prev = settings.aiEngineMode
                        val m = when (valStr) {
                            "local", "lokal", "mlkit" -> SettingsStore.AI_MODE_LOCAL
                            "hybrid", "hibrida" -> SettingsStore.AI_MODE_HYBRID
                            "cloud", "gemini" -> SettingsStore.AI_MODE_CLOUD
                            else -> null
                        }
                        if (m != null) {
                            settings.setAiEngineMode(m)
                            AiActionOutcome(
                                ok = true,
                                message = "Mesin AI diubah ke: $m.",
                                undoLabel = "Urungkan Mesin AI",
                                undoBlock = {
                                    settings.setAiEngineMode(prev)
                                    "Mesin AI dikembalikan ke $prev."
                                },
                            )
                        } else {
                            AiActionOutcome(false, "Mesin AI tidak valid: $valStr")
                        }
                    }
                    else -> {
                        val b = parseBool(valStr) ?: return AiActionOutcome(false, "Nilai on/off tidak valid.")
                        val prefKey = when (key) {
                            "face", "wajah" -> SettingsStore.KEY_AI_FACE_ENABLED
                            "face_cloud", "wajah_cloud" -> SettingsStore.KEY_AI_FACE_CLOUD_ASSIST
                            "filename", "nama_file" -> SettingsStore.KEY_AI_FILENAME_SUGGEST
                            "identity", "identitas" -> SettingsStore.KEY_AI_IDENTITY_ENABLED
                            "identity_cloud", "identitas_cloud" -> SettingsStore.KEY_AI_IDENTITY_ALLOW_CLOUD
                            "folder" -> SettingsStore.KEY_AI_FOLDER_SUGGEST
                            "wifi_only", "wifi" -> SettingsStore.KEY_AI_WIFI_ONLY
                            "auto_safe" -> SettingsStore.KEY_AI_COMMAND_AUTO_SAFE
                            "confirm_sensitive" -> SettingsStore.KEY_AI_CONFIRM_SENSITIVE
                            "bypass_direct" -> SettingsStore.KEY_AI_BYPASS_DIRECT
                            else -> return AiActionOutcome(false, "Opsi AI tidak dikenal: $key")
                        }
                        val prev = settings.bool(prefKey, true)
                        settings.put(prefKey, b)
                        AiActionOutcome(
                            ok = true,
                            message = "Opsi AI '$key' diatur ke ${if (b) "Aktif" else "Mati"}.",
                            undoLabel = "Urungkan Opsi",
                            undoBlock = {
                                settings.put(prefKey, prev)
                                "Opsi AI '$key' dikembalikan."
                            },
                        )
                    }
                }
            }
            "SET_APP_MODE" -> {
                val prev = settings.appMode
                val m = AppMode.selectableModes.firstOrNull {
                    it.id.equals(action.value, true) || it.label.equals(action.value, true)
                }
                if (m != null) {
                    settings.applyAppMode(m)
                    AiActionOutcome(
                        ok = true,
                        message = "Mode Aplikasi diubah ke ${m.label}.",
                        undoLabel = "Urungkan Mode",
                        undoBlock = {
                            settings.applyAppMode(prev)
                            "Mode Aplikasi dikembalikan ke ${prev.label}."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Mode Aplikasi tidak valid: ${action.value}")
                }
            }
            "SET_PERF_PRESET" -> {
                val prev = settings.performancePreset
                val p = PerformancePreset.entries.firstOrNull {
                    it != PerformancePreset.CUSTOM &&
                        (it.id.equals(action.value, true) || it.label.equals(action.value, true))
                }
                if (p != null) {
                    settings.applyPerformancePreset(p)
                    AiActionOutcome(
                        ok = true,
                        message = "Mode Performa diubah ke ${p.label}.",
                        undoLabel = "Urungkan Performa",
                        undoBlock = {
                            settings.applyPerformancePreset(prev)
                            "Mode Performa dikembalikan ke ${prev.label}."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Preset performa tidak valid: ${action.value}")
                }
            }
            "SET_DARK_MODE" -> {
                val prev = settings.darkMode
                val d = when (action.value.trim().lowercase(Locale.ROOT)) {
                    "light", "terang" -> DarkMode.LIGHT
                    "dark", "gelap" -> DarkMode.DARK
                    "system", "sistem" -> DarkMode.SYSTEM
                    else -> null
                }
                if (d != null) {
                    settings.setDarkMode(d)
                    AiActionOutcome(
                        ok = true,
                        message = "Tema gelap/terang diubah ke ${d.name}.",
                        undoLabel = "Urungkan Tema",
                        undoBlock = {
                            settings.setDarkMode(prev)
                            "Tema dikembalikan ke ${prev.name}."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Pilihan dark mode tidak valid.")
                }
            }
            "SET_SETTINGS_GRID" -> {
                val prev = settings.settingsGridMode
                val b = parseBool(action.value)
                if (b != null) {
                    settings.setSettingsGridMode(b)
                    AiActionOutcome(
                        ok = true,
                        message = "Tata letak Setelan diubah ke ${if (b) "Grid 2 kolom" else "Daftar"}.",
                        undoLabel = "Urungkan Grid",
                        undoBlock = {
                            settings.setSettingsGridMode(prev)
                            "Tata letak Setelan dikembalikan."
                        },
                    )
                } else {
                    AiActionOutcome(false, "Nilai tidak valid.")
                }
            }
            "RENAME_MEDIA" -> {
                val query = action.target.trim()
                val newName = action.value.trim()
                if (query.isEmpty() || newName.isEmpty()) {
                    return AiActionOutcome(false, "Nama file lama atau baru kosong.")
                }
                val hit = withContext(Dispatchers.IO) {
                    MediaRepository.load(ctx).firstOrNull {
                        it.name.equals(query, ignoreCase = true) || it.name.contains(query, ignoreCase = true)
                    }
                } ?: return AiActionOutcome(false, "Berkas lokal \"$query\" tidak ditemukan.")
                val res = LocalMediaActions.renameMedia(ctx, hit, newName)
                res.fold(
                    onSuccess = {
                        val oldName = hit.name
                        runCatching { Graph.indexDb.updateItemName(NexoraIndexDb.localItemKey(hit.id), newName) }
                        AiActionOutcome(
                            ok = true,
                            message = "Berhasil mengganti nama \"$oldName\" → \"$newName\".",
                            undoLabel = "Urungkan Ganti Nama",
                            undoBlock = {
                                val undoRes = LocalMediaActions.renameMedia(ctx, hit.copy(name = newName), oldName)
                                undoRes.fold(
                                    onSuccess = {
                                        runCatching { Graph.indexDb.updateItemName(NexoraIndexDb.localItemKey(hit.id), oldName) }
                                        "Nama berkas dikembalikan ke \"$oldName\"."
                                    },
                                    onFailure = { e -> "Gagal mengembalikan nama: ${e.message}" },
                                )
                            },
                        )
                    },
                    onFailure = { e -> AiActionOutcome(false, e.message ?: "Gagal mengganti nama.") },
                )
            }
            "RENAME_FACE_CLUSTER" -> {
                val oldName = action.target.trim()
                val newName = action.value.trim()
                if (oldName.isEmpty() || newName.isEmpty()) {
                    return AiActionOutcome(false, "Nama wajah lama/baru kosong.")
                }
                val cluster = withContext(Dispatchers.IO) {
                    Graph.indexDb.getFaceClusters().firstOrNull {
                        it.displayName.equals(oldName, ignoreCase = true) ||
                            it.clusterId.equals(oldName, ignoreCase = true) ||
                            it.displayName.contains(oldName, ignoreCase = true)
                    }
                } ?: return AiActionOutcome(false, "Klaster wajah \"$oldName\" tidak ditemukan.")
                val prevName = cluster.displayName
                withContext(Dispatchers.IO) {
                    Graph.indexDb.renameFaceCluster(cluster.clusterId, newName)
                }
                AiActionOutcome(
                    ok = true,
                    message = "Klaster wajah \"$prevName\" diganti menjadi \"$newName\".",
                    undoLabel = "Urungkan Nama Wajah",
                    undoBlock = {
                        withContext(Dispatchers.IO) {
                            Graph.indexDb.renameFaceCluster(cluster.clusterId, prevName)
                        }
                        "Nama klaster wajah dikembalikan ke \"$prevName\"."
                    },
                )
            }
            "REPORT_STATS" -> {
                val st = withContext(Dispatchers.IO) { Graph.indexDb.stats() }
                val wl = WakeLockManager.status.value
                AiActionOutcome(
                    true,
                    "Indeks: ${st.totalIndexed} berkas (${st.aiIndexedCount} AI), ${st.faceClusterCount} wajah, ${st.identityCount} identitas, ${st.locationCount} lokasi, ${st.tagCount} tag. WakeLock: ${wl.statusText}.",
                )
            }
            "GALLERY_BRIEFING" -> {
                val briefing = withContext(Dispatchers.IO) {
                    val st = Graph.indexDb.stats()
                    val hidden = Graph.safeRegistry.hiddenLocalIds()
                    val local = MediaRepository.load(ctx).filter { it.id !in hidden }
                    val approxDupeGroups = local.filter { it.size > 0L }.groupBy { it.size }.values.count { it.size > 1 }
                    val unindexed = (local.count { !it.isVideo } - st.aiIndexedCount).coerceAtLeast(0)
                    val clouds = SettingsStore.allCloudProviders
                        .plus(SettingsStore.PROVIDER_TELEGRAM)
                        .count { settings.isProviderConnected(it) }
                    "Ringkasan Galeri Nexora: ${local.size} media lokal (${st.aiIndexedCount} terindeks AI, ~$unindexed menunggu indeks), ${st.faceClusterCount} klaster wajah, ${st.identityCount} dokumen identitas, ~$approxDupeGroups kelompok ukuran mirip/duplikat, $clouds cloud terhubung."
                }
                AiActionOutcome(true, briefing)
            }
            "ANSWER_ONLY" -> AiActionOutcome(true, "Informasi ditampilkan.")
            else -> AiActionOutcome(false, "Jenis perintah belum didukung: $type")
        }
    }

    /** Parser perintah cepat offline ketika pengguna berada di mode Lokal Saja. */
    fun planLocalCommand(raw: String, ctx: Context): AiCommandPlan =
        AiLocalCommandPlanner.planLocalCommand(raw, ctx)

    private fun parseBool(raw: String): Boolean? = when (raw.trim().lowercase(Locale.ROOT)) {
        "on", "true", "1", "aktif", "nyala", "enable", "yes", "ya" -> true
        "off", "false", "0", "mati", "nonaktif", "disable", "no", "tidak" -> false
        else -> null
    }
}
