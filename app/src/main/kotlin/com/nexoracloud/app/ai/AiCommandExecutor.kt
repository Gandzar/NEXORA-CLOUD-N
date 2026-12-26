package com.nexoracloud.app.ai

import android.content.Context
import android.os.Environment
import android.os.StatFs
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
import java.util.Calendar
import java.util.Locale

data class AiActionOutcome(
    val ok: Boolean,
    val message: String,
    val navigateRoute: String? = null,
    val searchQuery: String? = null,
    val pendingDeleteItems: List<MediaItem> = emptyList(),
    val smartPartition: SmartDeletePartition? = null,
    val requiresFaceRegister: Pair<String, Boolean>? = null,
    val errorKind: String? = null,
    val bypassConfirmationRequested: Boolean = false,
    val undoLabel: String? = null,
    val undoBlock: (suspend () -> String)? = null,
)

/**
 * Eksekutor nyata perintah AI di dalam Nexora Cloud ID (8 Tool Function Calling utama,
 * Smart Exclusion dengan OCR offline, Face Identity Registration, Konfirmasi 2 daftar & Undo).
 */
object AiCommandExecutor {

    private val queryNoiseRegex = Regex("(?i)\\b(semua|all|foto|gambar|video|screenshot|tangkapan layar|hari ini|kemarin|minggu ini|bulan ini|today|yesterday|file|berkas|yang|ada|di|dan|januari|februari|maret|april|mei|juni|juli|agustus|september|oktober|november|desember|january|february|march|may|june|july|august|october|december)\\b")
    private val whitespaceRegex = Regex("\\s+")
    private val monthPatterns = listOf(
        0 to Regex("\\b(januari|january|jan)\\b"),
        1 to Regex("\\b(februari|february|feb)\\b"),
        2 to Regex("\\b(maret|march|mar)\\b"),
        3 to Regex("\\b(april|apr)\\b"),
        4 to Regex("\\b(mei|may)\\b"),
        5 to Regex("\\b(juni|june|jun)\\b"),
        6 to Regex("\\b(juli|july|jul)\\b"),
        7 to Regex("\\b(agustus|august|agu|aug)\\b"),
        8 to Regex("\\b(september|sep|sept)\\b"),
        9 to Regex("\\b(oktober|october|okt|oct)\\b"),
        10 to Regex("\\b(november|nov)\\b"),
        11 to Regex("\\b(desember|december|des|dec)\\b"),
    )
    private val yearRegex = Regex("\\b(20\\d{2})\\b")

    private val allowedRoutes = setOf(
        "settings", "ai_hub", "performance", "appearance", "app_identity", "cloud",
        "transfers", "transfer_advanced", "sources", "api_scopes", "duplicates", "trash", "activity",
        "storage", "sync_scan", "backup", "general", "behavior", "privacy",
        "memory", "about", "debug", "orbit_settings",
    )

    private val settingsControlActions = setOf(
        "SET_WAKE_LOCK", "SET_KEEP_SCREEN_ON", "SET_WAKE_TIMEOUT",
        "SET_AI_OPTION", "SET_APP_MODE", "SET_PERF_PRESET",
        "SET_DARK_MODE", "SET_SETTINGS_GRID", "UPDATE_APP_SETTING",
    )

    private val mediaFileActions = setOf(
        "RENAME_MEDIA", "DELETE_DUPLICATES", "DELETE_MEDIA",
        "MOVE_TO_VAULT", "MOVE_OR_COPY_MEDIA", "MANAGE_DUPLICATES",
        "ORGANIZE_DOWNLOADS",
    )

    private val sensitiveActions = setOf(
        "DELETE_DUPLICATES", "DELETE_MEDIA", "MOVE_TO_VAULT",
        "MOVE_OR_COPY_MEDIA", "MANAGE_DUPLICATES",
        "RENAME_MEDIA", "RENAME_FACE_CLUSTER",
        "RUN_AUTO_BACKUP", "ORGANIZE_DOWNLOADS",
    )

    fun isSensitive(action: AiCommandAction): Boolean =
        action.requiresConfirmation || action.type.uppercase(Locale.ROOT) in sensitiveActions

    fun requiresUserConfirmation(action: AiCommandAction, settings: SettingsStore): Boolean {
        val type = action.type.uppercase(Locale.ROOT)
        // Penghapusan dengan pengecualian semantik selalu menampilkan kartu 2 daftar
        if (type == "DELETE_MEDIA" && action.excludeQuery.isNotBlank()) return true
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
        val subAction = if (type == "MANAGE_GALLERY_MEDIA") action.mediaAction.trim().lowercase(Locale.ROOT) else ""
        if ((type in settingsControlActions || subAction == "toggle_setting") && !settings.aiAuthAppSettings) {
            return AiActionOutcome(
                ok = false,
                message = "Ditolak: \"Otoritas Setelan Aplikasi\" sedang dinonaktifkan di Pusat Otoritas AI.",
            )
        }
        if ((type in mediaFileActions || subAction in setOf("delete", "move")) && !settings.aiAuthMediaFs) {
            return AiActionOutcome(
                ok = false,
                message = "Ditolak: \"Kendali Media & File Sistem\" sedang dinonaktifkan di Pusat Otoritas AI.",
                errorKind = "permission",
            )
        }

        return when (type) {
            "MANAGE_GALLERY_MEDIA" -> executeManageGalleryMedia(ctx, settings, action)
            "SEARCH_MEDIA" -> executeHybridSearch(ctx, action)
            "REGISTER_FACE_IDENTITY" -> executeRegisterFaceIdentity(ctx, action)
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
            "MANAGE_DUPLICATES" -> executeManageDuplicates(ctx, settings, action)
            "DELETE_DUPLICATES" -> executeManageDuplicates(
                ctx,
                settings,
                action.copy(value = "clean"),
            )
            "DELETE_MEDIA" -> executeDeleteMedia(ctx, settings, action)
            "MOVE_OR_COPY_MEDIA", "MOVE_TO_VAULT" -> executeMoveOrVault(ctx, settings, action)
            "TRIGGER_LOCAL_INDEXING", "RUN_LOCAL_INDEX" -> {
                settings.put("smart_gallery_ai_indexing", true)
                com.nexoracloud.app.data.FeatureSwitches.syncFrom(settings)
                SmartGalleryIndexer.schedule(ctx, settings, immediate = true)
                val scope = action.value.ifBlank { action.target }.ifBlank { "semua media & wajah baru" }
                AiActionOutcome(
                    ok = true,
                    message = "Pemindaian indeks lokal & klasterisasi wajah ML Kit dimulai untuk: $scope.",
                )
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
            "UPDATE_APP_SETTING" -> executeUpdateSetting(settings, action)
            "SET_WAKE_LOCK" -> executeUpdateSetting(settings, action.copy(target = "wakelock", value = action.value.ifBlank { action.target }))
            "SET_KEEP_SCREEN_ON" -> executeUpdateSetting(settings, action.copy(target = "keep_screen_on", value = action.value.ifBlank { action.target }))
            "SET_WAKE_TIMEOUT" -> executeUpdateSetting(settings, action.copy(target = "wake_timeout", value = action.value.ifBlank { action.target }))
            "SET_AI_OPTION" -> executeUpdateSetting(settings, action)
            "SET_APP_MODE" -> executeUpdateSetting(settings, action.copy(target = "app_mode"))
            "SET_PERF_PRESET" -> executeUpdateSetting(settings, action.copy(target = "perf_preset"))
            "SET_DARK_MODE" -> executeUpdateSetting(settings, action.copy(target = "dark_mode"))
            "SET_SETTINGS_GRID" -> executeUpdateSetting(settings, action.copy(target = "settings_grid"))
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
            "GET_STORAGE_AND_INDEX_STATS", "REPORT_STATS" -> executeStats(ctx)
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
                    "Ringkasan Galeri Nexora: ${local.size} media lokal (${st.aiIndexedCount} terindeks AI, ~$unindexed menunggu indeks), ${st.faceClusterCount} klaster wajah, ${st.identityCount} identitas, ~$approxDupeGroups kelompok ukuran mirip/duplikat, $clouds cloud terhubung."
                }
                AiActionOutcome(true, briefing)
            }
            "ANSWER_ONLY" -> AiActionOutcome(true, "Informasi ditampilkan.")
            else -> AiActionOutcome(false, "Jenis perintah belum didukung: $type")
        }
    }

    private suspend fun executeManageGalleryMedia(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        val sub = action.mediaAction.trim().lowercase(Locale.ROOT)
        return when (sub) {
            "search", "cari" -> executeHybridSearch(ctx, action)
            "delete", "hapus" -> executeDeleteMedia(ctx, settings, action)
            "move", "pindah" -> {
                val dest = action.targetFolder.ifBlank { action.value }.trim()
                if (dest.isBlank() || dest.equals("vault", true) || dest.equals("brankas", true) || dest.equals("aman", true)) {
                    executeMoveOrVault(ctx, settings, action)
                } else {
                    executePrepareFolderMove(ctx, action, dest)
                }
            }
            "group", "album" -> {
                val report = AiGalleryDiagnostics.buildSmartGroupReport(ctx, action.target.ifBlank { action.value })
                AiActionOutcome(ok = true, message = report)
            }
            "audit" -> {
                val audit = AiGalleryDiagnostics.runFullAudit(ctx, settings)
                val msg = buildString {
                    appendLine("Hasil Audit Indeks, Lokal & Cloud:")
                    appendLine("• Total media lokal: ${audit.totalLocal} (${audit.unindexedCount} menunggu indeks AI)")
                    appendLine("• Klaster wajah: ${audit.faceClusters} (${audit.identities} identitas bernama)")
                    appendLine("• Cloud terhubung: ${if (audit.connectedClouds.isEmpty()) "Belum ada" else audit.connectedClouds.joinToString(", ")}")
                    appendLine("• Foto buram terdeteksi: ${audit.blurry.size} (${AiGalleryDiagnostics.formatBytesMb(audit.blurry.sumOf { it.size })})")
                    appendLine("• Foto terlalu gelap: ${audit.dark.size}")
                    appendLine("• Duplikat SHA-256: ${audit.duplicates.size} (${AiGalleryDiagnostics.formatBytesMb(audit.duplicates.sumOf { it.size })})")
                    append("• Video/file korup & magic bytes tidak valid: ${audit.corrupt.size}")
                    if (audit.corrupt.isNotEmpty()) {
                        appendLine()
                        audit.corrupt.take(4).forEach { m ->
                            val r = audit.corruptReasons[m.id] ?: "Rusak"
                            appendLine("  - ${m.name}: $r")
                        }
                    }
                    if (audit.accessErrors.isNotEmpty()) {
                        appendLine()
                        append("Kendala akses (${audit.accessErrors.size}): ${audit.accessErrors.take(2).joinToString(" | ")}")
                    }
                }.trim()
                AiActionOutcome(ok = true, message = msg)
            }
            "backup_check", "backup" -> {
                val report = AiGalleryDiagnostics.buildBackupCheckReport(ctx, settings)
                AiActionOutcome(ok = true, message = report)
            }
            "storage_top", "largest" -> {
                val videosOnly = !action.mediaType.equals("all", true)
                val report = AiGalleryDiagnostics.buildStorageTopReport(ctx, action.limit.coerceIn(1, 50), videosOnly)
                AiActionOutcome(ok = true, message = report)
            }
            "toggle_setting", "setting" -> {
                val k = action.settingKey.ifBlank { action.target }
                val v = action.settingValue.ifBlank { action.value }
                executeUpdateSetting(settings, action.copy(target = k, value = v))
            }
            else -> executeHybridSearch(ctx, action)
        }
    }

    private suspend fun executePrepareFolderMove(
        ctx: Context,
        action: AiCommandAction,
        targetFolder: String,
    ): AiActionOutcome {
        val query = action.sourceFolder.ifBlank { action.target }.trim()
        val candidates = resolveLocalCandidates(
            ctx = ctx,
            query = query,
            personName = action.personName,
            objectLabel = action.objectLabel,
            mediaType = action.mediaType,
            dateRange = action.dateRange,
            limit = 160,
        )
        if (candidates.isEmpty()) {
            return AiActionOutcome(false, "Tidak ditemukan berkas lokal yang cocok untuk dipindahkan ke \"$targetFolder\".")
        }
        val partition = SmartExclusionEngine.partitionForSafeDelete(
            ctx = ctx,
            candidates = candidates,
            excludeQuery = action.excludeQuery,
            targetStorage = "local",
            alwaysProtectSensitive = action.excludeQuery.isNotBlank(),
        ).copy(
            isMoveOperation = true,
            moveTargetFolder = targetFolder,
        )
        val msg = buildString {
            append("Siap memindahkan ${partition.toDelete.size} berkas ke folder \"$targetFolder\"")
            if (partition.protected.isNotEmpty()) append(" (${partition.protected.size} file dilindungi/dikecualikan)")
            append(". Periksa daftar pada kartu konfirmasi.")
        }
        return AiActionOutcome(
            ok = true,
            message = msg,
            smartPartition = partition,
        )
    }

    private suspend fun executeHybridSearch(ctx: Context, action: AiCommandAction): AiActionOutcome {
        val rawQ = action.value.ifBlank { action.target }.trim()
        val person = action.personName.trim()
        val obj = action.objectLabel.trim()
        val mediaType = action.mediaType.trim().lowercase(Locale.ROOT)
        val dateRange = action.dateRange.trim().lowercase(Locale.ROOT)
        val excludeQ = action.excludeQuery.trim()

        val displayQuery = listOf(person, obj, rawQ).filter { it.isNotBlank() }.distinct().joinToString(" ").trim()
        if (displayQuery.isEmpty() && mediaType.isEmpty() && dateRange.isEmpty()) {
            return AiActionOutcome(false, "Kata kunci pencarian kosong.")
        }

        val (matches, totalIndexHits) = withContext(Dispatchers.IO) {
            val idxHits = if (displayQuery.isNotBlank()) Graph.indexDb.search(displayQuery, limit = 120) else emptyList()
            val faceKeys = if (person.isNotBlank()) Graph.indexDb.getItemKeysByFaceName(person) else emptySet()
            val localCandidates = resolveLocalCandidates(
                ctx = ctx,
                query = displayQuery,
                personName = person,
                objectLabel = obj,
                mediaType = mediaType,
                dateRange = dateRange,
                limit = 120,
            )
            val filtered = if (excludeQ.isNotBlank()) {
                localCandidates.filter { item ->
                    val rec = Graph.indexDb.getRecord(NexoraIndexDb.localItemKey(item.id))
                    SmartExclusionEngine.matchesExcludeQuery(item, rec, rec?.ocrText.orEmpty(), excludeQ) == null
                }
            } else localCandidates

            val count = maxOf(filtered.size, idxHits.size + faceKeys.size)
            filtered to count
        }

        val preview = matches.take(4).joinToString(", ") { it.name }
        val suffix = if (preview.isNotBlank()) " (contoh: $preview)" else ""
        val faceNote = if (person.isNotBlank()) " untuk identitas \"$person\"" else ""
        val dateNote = if (dateRange.isNotBlank()) " [$dateRange]" else ""
        val exclNote = if (excludeQ.isNotBlank()) " (mengecualikan: $excludeQ)" else ""
        val qOut = displayQuery.ifBlank { mediaType.ifBlank { dateRange } }

        return AiActionOutcome(
            ok = true,
            message = if (totalIndexHits > 0) {
                "Menemukan $totalIndexHits media$faceNote$dateNote$exclNote$suffix."
            } else {
                "Tidak ditemukan media$faceNote$dateNote$exclNote. Coba jalankan indeks wajah/OCR terlebih dahulu."
            },
            searchQuery = qOut,
        )
    }

    private suspend fun executeRegisterFaceIdentity(ctx: Context, action: AiCommandAction): AiActionOutcome {
        val person = action.personName.ifBlank { action.value }.trim()
        val mediaRef = action.target.trim()
        if (person.isEmpty()) {
            return AiActionOutcome(false, "Nama identitas wajah belum disebutkan.")
        }
        // Bila merujuk ke lampiran foto yang sedang dikirim pengguna
        if (mediaRef.isEmpty() || mediaRef.equals("attached", ignoreCase = true) || mediaRef.equals("lampiran", ignoreCase = true)) {
            return AiActionOutcome(
                ok = true,
                message = "Mendaftarkan wajah pada foto lampiran sebagai \"$person\"…",
                requiresFaceRegister = person to action.mergeSimilarFaces,
            )
        }
        // Coba cari media lokal berdasarkan id atau nama
        val targetItem = withContext(Dispatchers.IO) {
            val all = MediaRepository.load(ctx)
            val idLong = mediaRef.substringAfter("local:").toLongOrNull()
            if (idLong != null) all.firstOrNull { it.id == idLong }
            else all.firstOrNull { it.name.contains(mediaRef, ignoreCase = true) }
        } ?: return AiActionOutcome(false, "Foto \"$mediaRef\" tidak ditemukan untuk pendaftaran identitas.")

        val key = NexoraIndexDb.localItemKey(targetItem.id)
        val res = SmartGalleryIndexer.registerFaceIdentity(
            ctx = ctx,
            uri = targetItem.uri,
            itemKey = key,
            personName = person,
            mergeSimilar = action.mergeSimilarFaces,
        )
        return res.fold(
            onSuccess = { (_, mergedCount) ->
                val mergeText = if (mergedCount > 0) " ($mergedCount klaster mirip digabungkan)" else ""
                AiActionOutcome(
                    ok = true,
                    message = "Berhasil mendaftarkan identitas wajah \"$person\" dari \"${targetItem.name}\"$mergeText.",
                )
            },
            onFailure = { e ->
                AiActionOutcome(false, e.message ?: "Tidak dapat mendeteksi wajah jelas pada foto tersebut.")
            },
        )
    }

    private suspend fun executeManageDuplicates(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        val mode = action.value.trim().lowercase(Locale.ROOT)
        val folderFilter = if (mode in setOf("scan", "clean", "pindai", "bersihkan")) "" else action.target.ifBlank { action.value }.trim()
        val isScanOnly = mode in setOf("scan", "pindai", "cek", "check")
        val dupes = AiLocalCommandPlanner.findLocalDuplicates(ctx, folderFilter)
        val folderNote = if (folderFilter.isNotBlank()) " di folder \"$folderFilter\"" else ""

        if (dupes.isEmpty()) {
            return AiActionOutcome(true, "Tidak ditemukan foto/video duplikat$folderNote.")
        }
        val bytes = dupes.sumOf { it.size.coerceAtLeast(0L) }
        val mb = String.format(Locale.US, "%.1f", bytes / (1024f * 1024f))
        if (isScanOnly) {
            return AiActionOutcome(
                ok = true,
                message = "Ditemukan ${dupes.size} berkas duplikat$folderNote (hemat ~$mb MB). Katakan \"bersihkan duplikat\" untuk menghapusnya dengan aman.",
            )
        }
        val partition = SmartExclusionEngine.partitionForSafeDelete(
            ctx = ctx,
            candidates = dupes,
            excludeQuery = action.excludeQuery,
            targetStorage = action.targetStorage.ifBlank { "local" },
            alwaysProtectSensitive = true,
        )
        return AiActionOutcome(
            ok = true,
            message = buildPartitionSummary("duplikat$folderNote (~$mb MB)", partition),
            pendingDeleteItems = partition.toDelete,
            smartPartition = partition,
            bypassConfirmationRequested = settings.aiBypassDirect && action.excludeQuery.isBlank() && partition.protected.isEmpty(),
        )
    }

    private suspend fun executeDeleteMedia(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        val query = action.target.ifBlank { action.value }.trim()
        val excludeQ = action.excludeQuery.trim()
        val mediaType = action.mediaType.trim().lowercase(Locale.ROOT)
        val dateRange = action.dateRange.trim().lowercase(Locale.ROOT)
        val person = action.personName.trim()
        val targetStorage = action.targetStorage.ifBlank { "local" }.lowercase(Locale.ROOT)

        val qualityFilterKey = listOf(mediaType, query).joinToString(" ").lowercase(Locale.ROOT)
        val isQualityOrCorrupt = mediaType in setOf("blur", "dark", "corrupt", "duplicate", "blur_duplicate") ||
            "buram" in qualityFilterKey || "blur" in qualityFilterKey || "gelap" in qualityFilterKey ||
            "korup" in qualityFilterKey || "corrupt" in qualityFilterKey || "rusak" in qualityFilterKey ||
            "jelek" in qualityFilterKey

        if (!isQualityOrCorrupt && query.isEmpty() && mediaType.isEmpty() && dateRange.isEmpty() && person.isEmpty()) {
            return AiActionOutcome(false, "Target media yang ingin dihapus belum disebutkan.")
        }

        val (candidates, accessErrors) = if (isQualityOrCorrupt) {
            AiGalleryDiagnostics.findItemsByQuality(ctx, settings, qualityFilterKey)
        } else {
            resolveLocalCandidates(
                ctx = ctx,
                query = query,
                personName = person,
                objectLabel = action.objectLabel,
                mediaType = mediaType,
                dateRange = dateRange,
                limit = 160,
            ) to emptyList()
        }
        if (candidates.isEmpty()) {
            val desc = listOf(mediaType, query, person, dateRange).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "media tersebut" }
            val errNote = if (accessErrors.isNotEmpty()) " Kendala akses: ${accessErrors.first()}" else ""
            return AiActionOutcome(false, "Tidak ditemukan media lokal yang cocok dengan \"$desc\".$errNote")
        }

        val partition = SmartExclusionEngine.partitionForSafeDelete(
            ctx = ctx,
            candidates = candidates,
            excludeQuery = excludeQ,
            targetStorage = targetStorage,
            alwaysProtectSensitive = true,
        ).copy(accessErrors = accessErrors)

        val desc = listOf(
            mediaType.takeIf { it.isNotBlank() && it != "all" },
            query.takeIf { it.isNotBlank() },
            person.takeIf { it.isNotBlank() },
            dateRange.takeIf { it.isNotBlank() },
        ).filterNotNull().joinToString(" ").ifBlank { "media terpilih" }

        val forceConfirm = excludeQ.isNotBlank() || partition.protected.isNotEmpty() || accessErrors.isNotEmpty()
        return AiActionOutcome(
            ok = true,
            message = buildPartitionSummary(desc, partition),
            pendingDeleteItems = partition.toDelete,
            smartPartition = partition,
            bypassConfirmationRequested = settings.aiBypassDirect && !forceConfirm,
        )
    }

    private fun buildPartitionSummary(desc: String, p: SmartDeletePartition): String {
        val delCount = p.toDelete.size
        val protCount = p.protected.size
        val ocrNote = if (p.scannedOcrCount > 0) " (${p.scannedOcrCount} dipindai OCR)" else ""
        return when {
            delCount == 0 && protCount > 0 ->
                "Semua $protCount $desc dilindungi/dikecualikan karena terdeteksi sensitif atau cocok filter.$ocrNote"
            protCount > 0 ->
                "Siap menghapus $delCount $desc dan melindungi $protCount file sensitif/dikecualikan.$ocrNote"
            else ->
                "Siap menghapus $delCount $desc.$ocrNote"
        }
    }

    private suspend fun executeMoveOrVault(
        ctx: Context,
        settings: SettingsStore,
        action: AiCommandAction,
    ): AiActionOutcome {
        val query = action.target.ifBlank { action.value }.trim()
        if (query.isEmpty()) {
            return AiActionOutcome(false, "Target media untuk dipindah ke Brankas belum disebutkan.")
        }
        val matched = resolveLocalCandidates(
            ctx = ctx,
            query = query,
            personName = action.personName,
            objectLabel = action.objectLabel,
            mediaType = action.mediaType,
            dateRange = action.dateRange,
            limit = 40,
        )
        if (matched.isEmpty()) {
            return AiActionOutcome(false, "Tidak ditemukan media lokal untuk \"$query\".")
        }
        val created = ArrayList<SafeEntry>()
        withContext(Dispatchers.IO) {
            matched.forEach { m ->
                runCatching { created += Graph.safeRegistry.protectLocalMedia(m) }
            }
        }
        return if (created.isEmpty()) {
            AiActionOutcome(false, "Gagal mengamankan media ke Brankas Aman.")
        } else {
            AiActionOutcome(
                ok = true,
                message = "${created.size} media \"$query\" berhasil dipindahkan ke Brankas Aman.",
                undoLabel = "Urungkan Brankas",
                undoBlock = {
                    val restored = Graph.safeRegistry.deleteEntries(created, settings)
                    "$restored media dikembalikan dari Brankas Aman ke galeri."
                },
            )
        }
    }

    private fun executeStats(ctx: Context): AiActionOutcome {
        val st = Graph.indexDb.stats()
        val wl = WakeLockManager.status.value
        val storageNote = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val freeGb = stat.availableBytes / (1024f * 1024f * 1024f)
            val totalGb = stat.totalBytes / (1024f * 1024f * 1024f)
            String.format(Locale.US, "Ruang bebas: %.1f/%.1f GB", freeGb, totalGb)
        }.getOrDefault("Ruang: tidak terbaca")
        return AiActionOutcome(
            ok = true,
            message = "Indeks: ${st.totalIndexed} berkas (${st.aiIndexedCount} AI), ${st.faceClusterCount} klaster wajah, ${st.identityCount} identitas, ${st.locationCount} lokasi, ${st.tagCount} tag. $storageNote. WakeLock: ${wl.statusText}.",
        )
    }

    private fun executeUpdateSetting(settings: SettingsStore, action: AiCommandAction): AiActionOutcome {
        val key = action.target.trim().lowercase(Locale.ROOT)
        val valStr = action.value.trim().lowercase(Locale.ROOT)
        return when (key) {
            "wakelock", "wake_lock", "cpu" -> {
                val prev = settings.wakeCpuGlobal
                val on = parseBool(valStr) ?: return AiActionOutcome(false, "Nilai WakeLock tidak valid: $valStr")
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
            }
            "keep_screen_on", "layar" -> {
                val prev = settings.keepScreenOnMode
                val mode = when (valStr) {
                    "off", "mati", "false", "0" -> SettingsStore.KEEP_SCREEN_OFF
                    "media", "viewer", "pratinjau", "foto", "video" -> SettingsStore.KEEP_SCREEN_MEDIA
                    "always", "selalu", "on", "true" -> SettingsStore.KEEP_SCREEN_ALWAYS
                    else -> null
                } ?: return AiActionOutcome(false, "Mode layar tidak dikenali: $valStr")
                settings.setKeepScreenOnMode(mode)
                AiActionOutcome(
                    ok = true,
                    message = "Layar Tetap Menyala diatur ke: $mode.",
                    undoLabel = "Urungkan Layar",
                    undoBlock = {
                        settings.setKeepScreenOnMode(prev)
                        "Layar Tetap Menyala dikembalikan ke $prev."
                    },
                )
            }
            "wake_timeout" -> {
                val prev = settings.wakeTimeoutMinutes
                val mins = when (valStr) {
                    "10", "10m" -> 10
                    "30", "30m" -> 30
                    "60", "60m", "1h" -> 60
                    "-1", "charge", "charging", "cas" -> -1
                    else -> valStr.filter { it.isDigit() || it == '-' }.toIntOrNull()
                }
                if (mins in setOf(10, 30, 60, -1)) {
                    settings.setWakeTimeoutMinutes(mins!!)
                    AiActionOutcome(
                        ok = true,
                        message = if (mins == -1) "Timeout WakeLock: khusus saat diisi daya." else "Timeout WakeLock: $mins menit.",
                        undoLabel = "Urungkan Timeout",
                        undoBlock = {
                            settings.setWakeTimeoutMinutes(prev)
                            "Timeout WakeLock dikembalikan."
                        },
                    )
                } else AiActionOutcome(false, "Timeout harus 10, 30, 60 menit, atau -1.")
            }
            "engine_mode", "mode", "engine", "ai_mode" -> {
                val prev = settings.aiEngineMode
                val m = when (valStr) {
                    "local", "lokal", "mlkit" -> SettingsStore.AI_MODE_LOCAL
                    "hybrid", "hibrida" -> SettingsStore.AI_MODE_HYBRID
                    "cloud", "gemini" -> SettingsStore.AI_MODE_CLOUD
                    else -> null
                } ?: return AiActionOutcome(false, "Mesin AI tidak valid: $valStr")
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
            }
            "dark_mode", "tema", "theme" -> {
                val prev = settings.darkMode
                val d = when (valStr) {
                    "light", "terang" -> DarkMode.LIGHT
                    "dark", "gelap" -> DarkMode.DARK
                    "system", "sistem" -> DarkMode.SYSTEM
                    else -> null
                } ?: return AiActionOutcome(false, "Pilihan tema tidak valid: $valStr")
                settings.setDarkMode(d)
                AiActionOutcome(
                    ok = true,
                    message = "Tema diubah ke ${d.name}.",
                    undoLabel = "Urungkan Tema",
                    undoBlock = {
                        settings.setDarkMode(prev)
                        "Tema dikembalikan ke ${prev.name}."
                    },
                )
            }
            "app_mode" -> {
                val prev = settings.appMode
                val m = AppMode.selectableModes.firstOrNull {
                    it.id.equals(valStr, true) || it.label.equals(valStr, true)
                } ?: return AiActionOutcome(false, "Mode Aplikasi tidak valid: $valStr")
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
            }
            "perf_preset" -> {
                val prev = settings.performancePreset
                val p = PerformancePreset.entries.firstOrNull {
                    it != PerformancePreset.CUSTOM &&
                        (it.id.equals(valStr, true) || it.label.equals(valStr, true))
                } ?: return AiActionOutcome(false, "Preset performa tidak valid: $valStr")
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
            }
            "settings_grid" -> {
                val prev = settings.settingsGridMode
                val b = parseBool(valStr) ?: return AiActionOutcome(false, "Nilai tidak valid.")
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
            }
            else -> {
                val b = parseBool(valStr) ?: return AiActionOutcome(false, "Nilai on/off tidak valid untuk $key.")
                val prefKey = when (key) {
                    "face", "wajah" -> SettingsStore.KEY_AI_FACE_ENABLED
                    "face_cloud", "wajah_cloud" -> SettingsStore.KEY_AI_FACE_CLOUD_ASSIST
                    "filename", "nama_file" -> SettingsStore.KEY_AI_FILENAME_SUGGEST
                    "identity", "identitas" -> SettingsStore.KEY_AI_IDENTITY_ENABLED
                    "identity_cloud", "identitas_cloud" -> SettingsStore.KEY_AI_IDENTITY_ALLOW_CLOUD
                    "folder" -> SettingsStore.KEY_AI_FOLDER_SUGGEST
                    "wifi_only", "wifi" -> SettingsStore.KEY_AI_WIFI_ONLY
                    "auto_safe" -> SettingsStore.KEY_AI_COMMAND_AUTO_SAFE
                    "confirm_sensitive", "konfirmasi" -> SettingsStore.KEY_AI_CONFIRM_SENSITIVE
                    "bypass_direct", "bypass" -> SettingsStore.KEY_AI_BYPASS_DIRECT
                    "tts", "suara" -> SettingsStore.KEY_AI_VOICE_TTS
                    else -> return AiActionOutcome(false, "Pengaturan \"$key\" tidak dikenal.")
                }
                val prev = settings.bool(prefKey, true)
                settings.put(prefKey, b)
                AiActionOutcome(
                    ok = true,
                    message = "Pengaturan \"$key\" diatur ke ${if (b) "Aktif" else "Mati"}.",
                    undoLabel = "Urungkan Opsi",
                    undoBlock = {
                        settings.put(prefKey, prev)
                        "Pengaturan \"$key\" dikembalikan."
                    },
                )
            }
        }
    }

    /** Resolusi kandidat media lokal secara hibrida (wajah, OCR, objek, tipe media, dan tanggal). */
    private suspend fun resolveLocalCandidates(
        ctx: Context,
        query: String,
        personName: String,
        objectLabel: String,
        mediaType: String,
        dateRange: String,
        limit: Int,
    ): List<MediaItem> {
        val hidden = Graph.safeRegistry.hiddenLocalIds()
        val all = MediaRepository.load(ctx).filter { it.id !in hidden }
        val byId = all.associateBy { it.id }

        val dateBounds = parseDateRangeBounds(dateRange.ifBlank { query })
        val wantScreenshot = mediaType == "screenshot" ||
            query.contains("screenshot", ignoreCase = true) ||
            query.contains("tangkapan layar", ignoreCase = true) ||
            query.contains("ss ", ignoreCase = true)
        val wantVideo = mediaType == "video"
        val wantPhoto = mediaType == "photo" || mediaType == "image" || mediaType == "foto"

        val basePool = all.filter { item ->
            val typeOk = when {
                wantScreenshot -> item.bucket.contains("screenshot", ignoreCase = true) ||
                    item.name.contains("screenshot", ignoreCase = true) ||
                    item.name.contains("screen_", ignoreCase = true)
                wantVideo -> item.isVideo
                wantPhoto -> !item.isVideo && item.mime.startsWith("image/", ignoreCase = true)
                else -> true
            }
            val dateOk = if (dateBounds != null) item.dateMs in dateBounds.first..dateBounds.second else true
            typeOk && dateOk
        }

        // Pencarian berbasis identitas wajah bila disebutkan
        if (personName.isNotBlank()) {
            val faceKeys = Graph.indexDb.getItemKeysByFaceName(personName)
            val faceIds = faceKeys.mapNotNull { key ->
                if (key.startsWith("local:")) key.substringAfter(':').toLongOrNull() else null
            }.toSet()
            val faceMatches = basePool.filter { it.id in faceIds }
            if (faceMatches.isNotEmpty()) return faceMatches.take(limit)
        }

        // Bersihkan kata-kata umum filter waktu/tipe sebelum pencocokan indeks kata kunci
        val cleanedQuery = listOf(objectLabel, query)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .replace(queryNoiseRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

        if (cleanedQuery.isBlank()) {
            return basePool.sortedByDescending { it.dateMs }.take(limit)
        }

        val poolIds = basePool.map { it.id }.toSet()
        val idxHits = runCatching { Graph.indexDb.search(cleanedQuery, limit = limit * 2) }.getOrDefault(emptyList())
        val fromIndex = idxHits.mapNotNull { rec ->
            if (rec.itemKey.startsWith("local:", ignoreCase = true)) {
                rec.itemKey.substringAfter(':').toLongOrNull()?.takeIf { it in poolIds }?.let { byId[it] }
            } else null
        }.distinctBy { it.id }

        if (fromIndex.isNotEmpty()) return fromIndex.take(limit)

        val tokens = cleanedQuery.lowercase(Locale.ROOT).split(whitespaceRegex).filter { it.length >= 2 }
        return basePool.filter { m ->
            val hay = "${m.name} ${m.bucket}".lowercase(Locale.ROOT)
            tokens.all { it in hay }
        }.take(limit)
    }

    private fun parseDateRangeBounds(raw: String): Pair<Long, Long>? {
        val low = raw.lowercase(Locale.ROOT)
        val cal = Calendar.getInstance()
        fun startOfDay(c: Calendar): Long {
            c.set(Calendar.HOUR_OF_DAY, 0)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        fun endOfDay(c: Calendar): Long {
            c.set(Calendar.HOUR_OF_DAY, 23)
            c.set(Calendar.MINUTE, 59)
            c.set(Calendar.SECOND, 59)
            c.set(Calendar.MILLISECOND, 999)
            return c.timeInMillis
        }
        return when {
            "hari ini" in low || "today" in low -> startOfDay(cal.clone() as Calendar) to endOfDay(cal.clone() as Calendar)
            "kemarin" in low || "yesterday" in low -> {
                val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                startOfDay(c.clone() as Calendar) to endOfDay(c)
            }
            "minggu ini" in low || "this week" in low -> {
                val end = endOfDay(cal.clone() as Calendar)
                val startC = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
                startOfDay(startC) to end
            }
            "bulan ini" in low || "this month" in low -> {
                val end = endOfDay(cal.clone() as Calendar)
                val startC = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                startOfDay(startC) to end
            }
            else -> {
                val matchedMonth = monthPatterns.firstOrNull { (_, rx) -> rx.containsMatchIn(low) }?.first
                if (matchedMonth != null) {
                    val explicitYear = yearRegex.find(low)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val currentYear = cal.get(Calendar.YEAR)
                    val currentMonth = cal.get(Calendar.MONTH)
                    val targetYear = explicitYear ?: if (matchedMonth > currentMonth) currentYear - 1 else currentYear
                    val startC = Calendar.getInstance().apply {
                        clear()
                        set(targetYear, matchedMonth, 1, 0, 0, 0)
                    }
                    val endC = (startC.clone() as Calendar).apply {
                        set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                    }
                    startOfDay(startC) to endOfDay(endC)
                } else null
            }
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
