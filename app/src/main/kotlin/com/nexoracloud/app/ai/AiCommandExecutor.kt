package com.nexoracloud.app.ai

import android.content.Context
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.AppMode
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.PerformancePreset
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.automation.AutoOrganizer
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.index.SmartGalleryIndexer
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
)

/**
 * Eksekutor nyata perintah AI di dalam Nexora Cloud ID.
 * Mendukung perintah navigasi, pencarian indeks, Wake Lock, setelan AI/Mode/Performa,
 * indeks ML Kit, Auto-Backup, perapian Downloads, ganti nama berkas, & ganti nama wajah.
 */
object AiCommandExecutor {

    private val allowedRoutes = setOf(
        "settings", "ai_hub", "performance", "appearance", "app_identity", "cloud",
        "transfers", "sources", "api_scopes", "duplicates", "trash", "activity",
        "storage", "sync_scan", "backup", "general", "behavior", "privacy",
        "memory", "about", "debug", "orbit_settings",
    )

    suspend fun execute(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        return when (action.type.uppercase(Locale.ROOT)) {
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
                    message = "Ditemukan ${hits.size} berkas untuk \"$q\"$suffix.",
                    searchQuery = q,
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
            val on = parseBool(action.value.ifBlank { action.target })
            if (on != null) {
                settings.setWakeCpuGlobal(on)
                AiActionOutcome(true, "WakeLock CPU Global ${if (on) "diaktifkan" else "dimatikan"}.")
            } else {
                AiActionOutcome(false, "Nilai WakeLock tidak valid: ${action.value}")
            }
        }
        "SET_KEEP_SCREEN_ON" -> {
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
                AiActionOutcome(true, "Layar Tetap Menyala diatur ke: $label.")
            } else {
                AiActionOutcome(false, "Mode layar tidak dikenali: ${action.value}")
            }
        }
        "SET_WAKE_TIMEOUT" -> {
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
                    true,
                    if (mins == -1) "Timeout WakeLock diatur ke: Hanya saat diisi daya."
                    else "Timeout WakeLock diatur ke: $mins menit.",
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
                    val m = when (valStr) {
                        "local", "lokal", "mlkit" -> SettingsStore.AI_MODE_LOCAL
                        "hybrid", "hibrida" -> SettingsStore.AI_MODE_HYBRID
                        "cloud", "gemini" -> SettingsStore.AI_MODE_CLOUD
                        else -> null
                    }
                    if (m != null) {
                        settings.setAiEngineMode(m)
                        AiActionOutcome(true, "Mesin AI diubah ke: $m.")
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
                        else -> return AiActionOutcome(false, "Opsi AI tidak dikenal: $key")
                    }
                    settings.put(prefKey, b)
                    AiActionOutcome(true, "Opsi AI '$key' diatur ke ${if (b) "Aktif" else "Mati"}.")
                }
            }
        }
        "SET_APP_MODE" -> {
            val m = AppMode.selectableModes.firstOrNull {
                it.id.equals(action.value, true) || it.label.equals(action.value, true)
            }
            if (m != null) {
                settings.applyAppMode(m)
                AiActionOutcome(true, "Mode Aplikasi diubah ke ${m.label}.")
            } else {
                AiActionOutcome(false, "Mode Aplikasi tidak valid: ${action.value}")
            }
        }
        "SET_PERF_PRESET" -> {
            val p = PerformancePreset.entries.firstOrNull {
                it != PerformancePreset.CUSTOM &&
                    (it.id.equals(action.value, true) || it.label.equals(action.value, true))
            }
            if (p != null) {
                settings.applyPerformancePreset(p)
                AiActionOutcome(true, "Mode Performa diubah ke ${p.label}.")
            } else {
                AiActionOutcome(false, "Preset performa tidak valid: ${action.value}")
            }
        }
        "SET_DARK_MODE" -> {
            val d = when (action.value.trim().lowercase(Locale.ROOT)) {
                "light", "terang" -> DarkMode.LIGHT
                "dark", "gelap" -> DarkMode.DARK
                "system", "sistem" -> DarkMode.SYSTEM
                else -> null
            }
            if (d != null) {
                settings.setDarkMode(d)
                AiActionOutcome(true, "Tema gelap/terang diubah ke ${d.name}.")
            } else {
                AiActionOutcome(false, "Pilihan dark mode tidak valid.")
            }
        }
        "SET_SETTINGS_GRID" -> {
            val b = parseBool(action.value)
            if (b != null) {
                settings.setSettingsGridMode(b)
                AiActionOutcome(true, "Tata letak Setelan diubah ke ${if (b) "Grid 2 kolom" else "Daftar"}.")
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
                    runCatching { Graph.indexDb.updateItemName(NexoraIndexDb.localItemKey(hit.id), newName) }
                    AiActionOutcome(true, "Berhasil mengganti nama \"${hit.name}\" → \"$newName\".")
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
            withContext(Dispatchers.IO) {
                Graph.indexDb.renameFaceCluster(cluster.clusterId, newName)
            }
            AiActionOutcome(true, "Klaster wajah \"${cluster.displayName}\" diganti menjadi \"$newName\".")
        }
        "REPORT_STATS" -> {
            val st = withContext(Dispatchers.IO) { Graph.indexDb.stats() }
            val wl = WakeLockManager.status.value
            AiActionOutcome(
                true,
                "Indeks: ${st.totalIndexed} berkas (${st.aiIndexedCount} AI), ${st.faceClusterCount} wajah, ${st.identityCount} identitas, ${st.locationCount} lokasi, ${st.tagCount} tag. WakeLock: ${wl.statusText}.",
            )
        }
        "ANSWER_ONLY" -> AiActionOutcome(true, "Informasi ditampilkan.")
        else -> AiActionOutcome(false, "Jenis perintah belum didukung: ${action.type}")
        }
    }

    /** Parser perintah cepat offline ketika pengguna berada di mode Lokal Saja. */
    fun planLocalCommand(raw: String, ctx: Context): AiCommandPlan {
        val q = raw.trim()
        val low = q.lowercase(Locale.ROOT)
        val actions = ArrayList<AiCommandAction>()
        val reply: String
        when {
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
            "indeks" in low || "index" in low || "scan wajah" in low -> {
                actions += AiCommandAction("RUN_LOCAL_INDEX", "", "", "Jalankan Indeks Lokal", false)
                reply = "Menjalankan indeks wajah & objek ML Kit lokal sekarang."
            }
            "backup" in low || "cadang" in low -> {
                actions += AiCommandAction("RUN_AUTO_BACKUP", "", "", "Jalankan Auto-Backup", true)
                reply = "Siap menjalankan Auto-Backup di latar belakang. Konfirmasi tombol di bawah."
            }
            "rapikan" in low || "download" in low -> {
                actions += AiCommandAction("ORGANIZE_DOWNLOADS", "", "", "Rapikan Downloads", true)
                reply = "Siap merapikan APK, foto, dan dokumen di folder Downloads."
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
                reply = "Mode AI Lokal aktif: mencari \"$q\" di indeks. Aktifkan mode Hibrida/Cloud Gemini untuk perintah bebas yang lebih cerdas."
            }
        }
        return AiCommandPlan(reply = reply, modelUsed = "Parser Lokal (Offline)", actions = actions)
    }

    private fun parseBool(raw: String): Boolean? = when (raw.trim().lowercase(Locale.ROOT)) {
        "on", "true", "1", "aktif", "nyala", "enable", "yes", "ya" -> true
        "off", "false", "0", "mati", "nonaktif", "disable", "no", "tidak" -> false
        else -> null
    }
}
