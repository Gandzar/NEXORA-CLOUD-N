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
import java.security.MessageDigest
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
                val dupes = findLocalDuplicates(ctx, folderFilter)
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
                val matched = findLocalMediaMatches(ctx, query, limit = 30)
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
                val matched = findLocalMediaMatches(ctx, query, limit = 25)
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

    private suspend fun findLocalMediaMatches(ctx: Context, query: String, limit: Int): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val all = MediaRepository.load(ctx)
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val visible = all.filter { it.id !in hidden }
            val byId = visible.associateBy { it.id }

            val idxHits = runCatching { Graph.indexDb.search(query, limit = limit) }.getOrDefault(emptyList())
            val fromIndex = idxHits.mapNotNull { rec ->
                if (rec.itemKey.startsWith("local:")) {
                    rec.itemKey.removePrefix("local:").toLongOrNull()?.let { id -> byId[id] }
                } else null
            }
            if (fromIndex.isNotEmpty()) return@withContext fromIndex.distinctBy { it.id }.take(limit)

            val tokens = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
            visible.filter { m ->
                val hay = "${m.name} ${m.bucket}".lowercase(Locale.ROOT)
                tokens.all { it in hay }
            }.take(limit)
        }

    private suspend fun findLocalDuplicates(ctx: Context, folderFilter: String): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val all = MediaRepository.load(ctx).filter { it.id !in hidden }
            val filtered = if (folderFilter.isBlank()) {
                all
            } else {
                all.filter {
                    it.bucket.contains(folderFilter, ignoreCase = true) ||
                        it.name.contains(folderFilter, ignoreCase = true)
                }
            }
            val sizeGroups = filtered.filter { it.size > 0L }.groupBy { it.size }.values.filter { it.size > 1 }
            val dupes = ArrayList<MediaItem>()
            for (group in sizeGroups) {
                val byHash = HashMap<String, MutableList<MediaItem>>()
                for (item in group) {
                    val h = sha256(ctx, item) ?: continue
                    byHash.getOrPut(h) { ArrayList() }.add(item)
                }
                for (hashGroup in byHash.values) {
                    if (hashGroup.size > 1) {
                        val sorted = hashGroup.sortedBy { it.dateMs }
                        dupes.addAll(sorted.drop(1))
                    }
                }
            }
            dupes
        }

    private fun sha256(ctx: Context, m: MediaItem): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        ctx.contentResolver.openInputStream(m.uri)?.use { i ->
            val b = ByteArray(64 * 1024)
            while (true) {
                val n = i.read(b)
                if (n <= 0) break
                md.update(b, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /** Parser perintah cepat offline ketika pengguna berada di mode Lokal Saja. */
    fun planLocalCommand(raw: String, ctx: Context): AiCommandPlan {
        val q = raw.trim()
        val low = q.lowercase(Locale.ROOT)
        val actions = ArrayList<AiCommandAction>()
        val reply: String
        when {
            ("hapus" in low || "bersih" in low || "buang" in low) && "duplikat" in low -> {
                val folder = extractFolderTarget(q)
                val suffix = if (folder.isNotBlank()) " di folder $folder" else ""
                actions += AiCommandAction(
                    type = "DELETE_DUPLICATES",
                    target = folder,
                    value = folder,
                    label = "Hapus Foto Duplikat$suffix",
                    requiresConfirmation = true,
                )
                reply = "Siap memindai dan menghapus foto duplikat$suffix."
            }
            low.startsWith("hapus ") || low.startsWith("delete ") -> {
                val target = q.substringAfter(' ').trim()
                actions += AiCommandAction("DELETE_MEDIA", target, target, "Hapus \"$target\"", true)
                reply = "Menyiapkan perintah hapus untuk media \"$target\"."
            }
            ("pindah" in low || "amankan" in low) && ("brankas" in low || "vault" in low || "aman" in low) -> {
                val target = q
                    .replace(Regex("(?i)pindahkan|pindah|amankan|ke brankas|ke vault|brankas|aman"), "")
                    .trim()
                actions += AiCommandAction("MOVE_TO_VAULT", target, target, "Pindah ke Brankas", true)
                reply = "Menyiapkan pemindahan media \"$target\" ke Brankas Aman."
            }
            "buka album " in low || "lihat album " in low || "buka folder " in low -> {
                val folder = extractFolderTarget(q).ifBlank { q.substringAfterLast(' ').trim() }
                actions += AiCommandAction("OPEN_ALBUM", folder, folder, "Lihat Album $folder", false)
                reply = "Membuka media dari album \"$folder\"."
            }
            ("wake" in low || "bangun" in low || "cpu" in low) && ("nyala" in low || "aktif" in low || "on" in low) -> {
                actions += AiCommandAction("SET_WAKE_LOCK", "", "on", "Aktifkan WakeLock CPU", false)
                reply = "Mengaktifkan WakeLock CPU global (berbatas waktu aman)."
            }
            ("wake" in low || "bangun" in low || "cpu" in low) && ("mati" in low || "nonaktif" in low || "off" in low) -> {
                actions += AiCommandAction("SET_WAKE_LOCK", "", "off", "Matikan WakeLock CPU", false)
                reply = "Mematikan WakeLock CPU global."
            }
            "layar" in low && ("media" in low || "pratinjau" in low || "foto" in low || "video" in low) -> {
                actions += AiCommandAction("SET_KEEP_SCREEN_ON", "", "media", "Layar aktif saat media", false)
                reply = "Mengatur Layar Tetap Menyala saat pratinjau media."
            }
            "layar" in low && ("selalu" in low || "always" in low) -> {
                actions += AiCommandAction("SET_KEEP_SCREEN_ON", "", "always", "Layar selalu aktif", false)
                reply = "Mengatur Layar Tetap Menyala di seluruh aplikasi."
            }
            "layar" in low && ("mati" in low || "off" in low) -> {
                actions += AiCommandAction("SET_KEEP_SCREEN_ON", "", "off", "Matikan Keep Screen On", false)
                reply = "Mematikan fitur Layar Tetap Menyala."
            }
            "tema gelap" in low || "dark mode" in low -> {
                actions += AiCommandAction("SET_DARK_MODE", "", "dark", "Aktifkan Tema Gelap", false)
                reply = "Mengaktifkan tema gelap Nexora Cloud."
            }
            "tema terang" in low || "light mode" in low -> {
                actions += AiCommandAction("SET_DARK_MODE", "", "light", "Aktifkan Tema Terang", false)
                reply = "Mengaktifkan tema terang Nexora Cloud."
            }
            "mode santai" in low -> {
                actions += AiCommandAction("SET_APP_MODE", "", "santai", "Mode Santai", false)
                reply = "Mengubah mode aplikasi ke Santai."
            }
            "mode privasi" in low -> {
                actions += AiCommandAction("SET_APP_MODE", "", "privasi", "Mode Privasi", false)
                reply = "Mengubah mode aplikasi ke Privasi."
            }
            "mode lengkap" in low -> {
                actions += AiCommandAction("SET_APP_MODE", "", "lengkap", "Mode Lengkap", false)
                reply = "Mengubah mode aplikasi ke Lengkap."
            }
            "indeks" in low || "index" in low || "scan wajah" in low -> {
                actions += AiCommandAction("RUN_LOCAL_INDEX", "", "", "Jalankan Indeks Lokal", false)
                reply = "Menjalankan indeks wajah & objek ML Kit lokal sekarang."
            }
            "backup" in low || "cadang" in low -> {
                actions += AiCommandAction("RUN_AUTO_BACKUP", "", "", "Jalankan Auto-Backup", true)
                reply = "Siap menjalankan Auto-Backup di latar belakang."
            }
            "rapikan" in low || "download" in low -> {
                actions += AiCommandAction("ORGANIZE_DOWNLOADS", "", "", "Rapikan Downloads", true)
                reply = "Siap merapikan APK, foto, dan dokumen di folder Downloads."
            }
            "audit" in low || "kesehatan galeri" in low || "ringkas galeri" in low -> {
                actions += AiCommandAction("GALLERY_BRIEFING", "", "", "Audit Galeri Pintar", false)
                reply = "Menyiapkan ringkasan & audit kesehatan galeri Nexora."
            }
            "stat" in low || "jumlah" in low || "berapa" in low || "ringkas" in low -> {
                actions += AiCommandAction("REPORT_STATS", "", "", "Tampilkan Statistik", false)
                reply = "Menampilkan statistik nyata indeks lokal & status WakeLock."
            }
            "grid" in low && ("setelan" in low || "menu" in low) -> {
                val on = !("mati" in low || "off" in low || "daftar" in low)
                actions += AiCommandAction("SET_SETTINGS_GRID", "", if (on) "on" else "off", "Ubah tata letak Setelan", false)
                reply = "Mengubah tata letak Setelan ke ${if (on) "Grid 2 kolom" else "Daftar"}."
            }
            low.startsWith("cari ") || low.startsWith("search ") || low.startsWith("temukan ") -> {
                val term = q.substringAfter(' ').trim()
                actions += AiCommandAction("SEARCH_MEDIA", "", term, "Cari \"$term\"", false)
                reply = "Mencari \"$term\" di indeks lokal (nama file, wajah, identitas, folder, tag, kota)."
            }
            low.startsWith("buka ") || low.startsWith("open ") -> {
                val targetRaw = q.substringAfter(' ').trim().lowercase(Locale.ROOT)
                val mapped = when {
                    "transfer" in targetRaw -> "transfers"
                    "backup" in targetRaw || "cadang" in targetRaw -> "backup"
                    "duplikat" in targetRaw -> "duplicates"
                    "sampah" in targetRaw || "trash" in targetRaw -> "trash"
                    "storage" in targetRaw || "penyimpanan" in targetRaw -> "storage"
                    "debug" in targetRaw -> "debug"
                    "tampil" in targetRaw || "tema" in targetRaw -> "appearance"
                    "performa" in targetRaw -> "performance"
                    "orbit" in targetRaw -> "orbit_settings"
                    "setelan" in targetRaw || "setting" in targetRaw -> "settings"
                    else -> "ai_hub"
                }
                actions += AiCommandAction("OPEN_SCREEN", mapped, "", "Buka $mapped", false)
                reply = "Membuka halaman $mapped."
            }
            else -> {
                actions += AiCommandAction("SEARCH_MEDIA", "", q, "Cari \"$q\"", false)
                reply = "Mencari \"$q\" di indeks lokal. Aktifkan mode Hibrida/Cloud Gemini untuk dialog & perintah bebas penuh."
            }
        }
        return AiCommandPlan(reply = reply, modelUsed = "Parser Lokal (Offline)", actions = actions)
    }

    private fun extractFolderTarget(raw: String): String {
        val m = Regex("(?i)(?:di\\s+folder|di\\s+album|folder|album)\\s+([\\p{L}0-9_\\- ]{2,40})").find(raw)
        return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun parseBool(raw: String): Boolean? = when (raw.trim().lowercase(Locale.ROOT)) {
        "on", "true", "1", "aktif", "nyala", "enable", "yes", "ya" -> true
        "off", "false", "0", "mati", "nonaktif", "disable", "no", "tidak" -> false
        else -> null
    }
}
