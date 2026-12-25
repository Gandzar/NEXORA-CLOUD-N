package com.nexoracloud.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed interface AiResult<out T> {
    data class Success<T>(val data: T, val notice: String? = null) : AiResult<T>
    data class Error(val message: String, val canFallbackLocal: Boolean = true) : AiResult<Nothing>
}

/**
 * Router AI Hibrida:
 * - Memilih ML Kit lokal, Hibrida (lokal + Gemini), atau Cloud AI (Gemini) sesuai pengaturan
 * - Menjaga guard privasi dokumen sensitif (KTP/SIM/Paspor) & WiFi-only
 * - Mengembalikan error asli Cloud AI secara transparan (tanpa jawaban tiruan).
 */
object HybridAiCoordinator {

    private const val CONTEXT_CACHE_TTL_MS = 5_000L
    @Volatile private var cachedContextSummary: String = ""
    @Volatile private var cachedContextAtMs: Long = 0L

    fun isOnWifi(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)

    fun isLikelySensitiveFilename(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return listOf("ktp", "sim", "paspor", "passport", "npwp", "kk_", "kartu_keluarga", "atm", "rek", "rekening", "ijazah", "nik").any {
            it in lower
        }
    }

    fun canUseCloud(ctx: Context, settings: SettingsStore): Pair<Boolean, String?> {
        if (!settings.aiCloudAllowed) {
            return false to "Mode AI saat ini adalah Lokal Saja (ML Kit)."
        }
        val fb = FirebaseConfigHealth.status(ctx)
        if (!fb.isReady) {
            return false to fb.summaryMessage
        }
        if (settings.aiWifiOnly && !isOnWifi(ctx)) {
            return false to "Cloud AI ditahan karena opsi 'Hanya saat WiFi' sedang aktif."
        }
        return true to null
    }

    fun analyzeLocalOnly(
        itemKey: String,
        originalName: String,
        folder: String,
        mime: String,
    ): AiMediaAnalysis {
        val rec = runCatching { Graph.indexDb.getRecord(itemKey) }.getOrNull()
        val lowerName = (originalName + " " + rec?.aiTags.orEmpty() + " " + rec?.labelsText.orEmpty()).lowercase(Locale.ROOT)
        val detectedId = when {
            "ktp" in lowerName || "id card" in lowerName || "nik" in lowerName -> "ktp"
            "sim" in lowerName || "license" in lowerName -> "sim"
            "paspor" in lowerName || "passport" in lowerName -> "paspor"
            "struk" in lowerName || "receipt" in lowerName || "kwitansi" in lowerName -> "struk"
            "tiket" in lowerName || "ticket" in lowerName || "boarding" in lowerName -> "tiket"
            "pdf" in mime.lowercase(Locale.ROOT) || "dokumen" in lowerName || "document" in lowerName -> "dokumen"
            else -> rec?.identityType?.takeIf { it.isNotBlank() } ?: "none"
        }
        val sensitive = detectedId in setOf("ktp", "sim", "paspor") || isLikelySensitiveFilename(originalName)
        val tags = rec?.aiTags.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
        val faces = rec?.faceNames.orEmpty().trim()
        val city = rec?.city.orEmpty().trim()
        val ext = originalName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 8 }
        val baseHint = when {
            detectedId != "none" -> "${detectedId.uppercase(Locale.ROOT)}_${rec?.dateLabel.orEmpty().ifBlank { "dok" }}"
            faces.isNotBlank() -> "${faces.substringBefore(',').trim().replace(' ', '_')}_${rec?.dateLabel.orEmpty().ifBlank { "foto" }}"
            tags.isNotEmpty() -> "${tags.first().replace(' ', '_')}_${rec?.dateLabel.orEmpty().ifBlank { "media" }}"
            else -> originalName.substringBeforeLast('.')
        }
        val suggestedName = if (ext != null) "$baseHint.$ext" else baseHint
        val suggestedFolder = when {
            detectedId in setOf("ktp", "sim", "paspor") -> "Identitas"
            detectedId == "struk" -> "Keuangan"
            detectedId == "tiket" -> "Perjalanan"
            detectedId == "dokumen" -> "Dokumen"
            faces.isNotBlank() -> "Orang & Wajah"
            city.isNotBlank() -> city
            else -> folder.ifBlank { "Galeri" }
        }
        val storedSummary = rec?.aiSummary.orEmpty().trim()
        val storedScenes = GeminiAiService.parseSceneTimeline(rec?.sceneTimelineJson.orEmpty())
        val summary = storedSummary.ifBlank {
            buildString {
                append("Indeks lokal untuk $originalName")
                if (detectedId != "none") append(" • Terindikasi ${detectedId.uppercase(Locale.ROOT)}")
                if (faces.isNotBlank()) append(" • Wajah: $faces")
                if (city.isNotBlank()) append(" • Lokasi: $city")
                if (tags.isNotEmpty()) append(" • Tag: ${tags.take(4).joinToString(", ")}")
                if (tags.isEmpty() && faces.isEmpty() && detectedId == "none") {
                    append(" (belum diindeks ML Kit atau belum ada label).")
                }
            }
        }
        return AiMediaAnalysis(
            sourceEngine = if (storedScenes.isNotEmpty() || storedSummary.isNotBlank()) "Cache Indeks Lokal" else "ML Kit Lokal (Offline)",
            summary = summary,
            suggestedFilename = rec?.suggestedFilename?.ifBlank { suggestedName } ?: suggestedName,
            suggestedFolder = rec?.suggestedFolder?.ifBlank { suggestedFolder } ?: suggestedFolder,
            identityType = detectedId,
            identityHighlights = rec?.identityHighlights?.ifBlank {
                if (sensitive) "Terdeteksi potensi dokumen sensitif dari nama/indeks lokal." else ""
            } ?: "",
            tags = tags,
            peopleHint = if (faces.isNotBlank()) "Wajah terdaftar: $faces" else "Belum ada wajah terindeks.",
            isSensitiveDocument = sensitive,
            audioAndTranscript = rec?.transcriptExcerpt.orEmpty(),
            sceneTimeline = storedScenes,
            mediaKind = rec?.mediaKind?.ifBlank { MultimodalMediaExtractor.detectKind(originalName, mime).name.lowercase(Locale.ROOT) }
                ?: MultimodalMediaExtractor.detectKind(originalName, mime).name.lowercase(Locale.ROOT),
            durationMs = rec?.durationMs ?: 0L,
        )
    }

    suspend fun analyzeMedia(
        ctx: Context,
        settings: SettingsStore,
        itemKey: String,
        originalName: String,
        folder: String,
        mime: String,
        uri: Uri? = null,
        localFile: File? = null,
        forceLocal: Boolean = false,
        bypassSensitivePrompt: Boolean = false,
        onStreamProgress: (String) -> Unit = {},
    ): AiResult<AiMediaAnalysis> = withContext(Dispatchers.IO) {
        val quickMagic = MagicBytesInspector.quickFilenameCheck(originalName)
        if (MagicBytesInspector.isArchiveNameOrLabel(originalName, quickMagic)) {
            val base = analyzeLocalOnly(itemKey, originalName, folder, mime)
            val sizeNote = localFile?.takeIf { it.isFile }?.let { "Ukuran: ${com.nexoracloud.app.util.humanSize(it.length())}" } ?: "Ukuran mengikuti metadata cloud"
            return@withContext AiResult.Success(
                data = base.copy(
                    sourceEngine = "Metadata Saja (Kamuflase)",
                    summary = "Berkas terdeteksi sebagai arsip kamuflase atau non-media ($originalName). $sizeNote. Pemindaian visual & OCR dilewati agar aman dan hemat sumber daya.",
                    suggestedFolder = base.suggestedFolder.ifBlank { "Arsip" },
                    identityType = "arsip",
                    isSensitiveDocument = false,
                    tags = (base.tags + listOf("arsip", "kamuflase")).distinct().take(8),
                ),
                notice = "Pemindaian visual/OCR dilewati: file terdeteksi sebagai arsip kamuflase (.zip.mp4 / non-media).",
            )
        }

        if (forceLocal || settings.aiEngineMode == SettingsStore.AI_MODE_LOCAL) {
            return@withContext AiResult.Success(analyzeLocalOnly(itemKey, originalName, folder, mime))
        }

        val isCloudOnly = (uri == null && localFile == null)
        val (cloudOk, reason) = canUseCloud(ctx, settings)
        if (!cloudOk) {
            return@withContext if (settings.aiEngineMode == SettingsStore.AI_MODE_HYBRID || isCloudOnly) {
                val note = buildString {
                    append(reason ?: "Cloud AI tidak tersedia.")
                    if (isCloudOnly) append(" Menampilkan metadata & cache indeks lokal tanpa mengunduh file penuh.")
                }
                AiResult.Success(analyzeLocalOnly(itemKey, originalName, folder, mime), notice = note)
            } else {
                AiResult.Error(reason ?: "Cloud AI tidak tersedia.", canFallbackLocal = true)
            }
        }

        val sensitiveByName = isLikelySensitiveFilename(originalName)
        if (sensitiveByName && !settings.aiIdentityAllowCloud && !bypassSensitivePrompt) {
            return@withContext AiResult.Error(
                "Berkas ini terlihat seperti dokumen identitas sensitif. Aktifkan 'Izinkan Dokumen Sensitif ke Cloud' di Pusat AI atau gunakan AI Lokal.",
                canFallbackLocal = true,
            )
        }

        val rec = runCatching { Graph.indexDb.getRecord(itemKey) }.getOrNull()
        val localTags = rec?.aiTags.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(8)
        val faceNames = rec?.faceNames.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val city = rec?.city.orEmpty()

        val extracted = MultimodalMediaExtractor.extractForAnalysis(
            ctx = ctx,
            originalName = originalName,
            mime = mime,
            uri = uri,
            localFile = localFile,
        )

        try {
            val result = GeminiAiService.analyzeMultimodal(
                extracted = extracted,
                folder = folder,
                localTags = localTags,
                faceNames = faceNames,
                city = city,
                onStreamProgress = onStreamProgress,
            )
            val cloudNotice = if (isCloudOnly) {
                "Analisis berbasis metadata & cache thumbnail cloud (tanpa mengunduh berkas penuh)."
            } else null
            AiResult.Success(result, notice = cloudNotice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage ?: "Gagal terhubung ke Gemini via Firebase AI Logic."
            val fullMsg = if (isCloudOnly) {
                "$rawMsg (Berkas cloud belum ada di cache lokal; periksa koneksi/API atau gunakan cache metadata lokal.)"
            } else rawMsg
            AiResult.Error(
                message = fullMsg,
                canFallbackLocal = true,
            )
        } finally {
            extracted.cleanupBitmaps()
        }
    }

    fun saveAnalysisToIndex(itemKey: String, analysis: AiMediaAnalysis) {
        Graph.indexDb.updateCloudAiAnalysis(
            itemKey = itemKey,
            summary = analysis.summary,
            identityType = analysis.identityType,
            identityHighlights = analysis.identityHighlights,
            suggestedFilename = analysis.suggestedFilename,
            suggestedFolder = analysis.suggestedFolder,
            tags = analysis.tags,
            transcriptExcerpt = analysis.audioAndTranscript,
            sceneTimelineJson = GeminiAiService.serializeSceneTimeline(analysis.sceneTimeline),
            mediaKind = analysis.mediaKind,
            durationMs = analysis.durationMs,
        )
    }

    suspend fun inspectAttachmentSummary(ctx: Context, uri: Uri): ExtractedAttachmentSummary =
        withContext(Dispatchers.IO) { MultimodalMediaExtractor.inspectAttachmentSummary(ctx, uri) }

    suspend fun prepareAttachmentForAi(
        ctx: Context,
        uri: Uri,
        mime: String,
        name: String,
    ): ExtractedMultimodalInput = withContext(Dispatchers.IO) {
        MultimodalMediaExtractor.extractForAnalysis(ctx = ctx, originalName = name, mime = mime, uri = uri)
    }

    fun buildContextSummary(ctx: Context, settings: SettingsStore): String {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedContextSummary
        if (cached.isNotEmpty() && now - cachedContextAtMs < CONTEXT_CACHE_TTL_MS) {
            return cached
        }
        val stats = runCatching { Graph.indexDb.stats() }.getOrDefault(com.nexoracloud.app.data.index.IndexStats())
        val faces = runCatching { Graph.indexDb.getFaceClusters() }.getOrDefault(emptyList())
        val wake = com.nexoracloud.app.util.WakeLockManager.status.value
        val activeClouds = SettingsStore.allCloudProviders
            .plus(SettingsStore.PROVIDER_TELEGRAM)
            .filter { settings.isProviderConnected(it) }
        val built = buildString {
            appendLine("Mode Aplikasi: ${settings.appMode.label}, Mode Performa: ${settings.performancePreset.label}")
            appendLine("Mode Mesin AI: ${settings.aiEngineMode}, WiFi-only: ${settings.aiWifiOnly}, Auto-safe command: ${settings.aiCommandAutoSafe}")
            appendLine("Fitur AI aktif: wajah=${settings.aiFaceEnabled}, nama_file=${settings.aiFilenameSuggest}, identitas=${settings.aiIdentityEnabled}, izin_identitas_cloud=${settings.aiIdentityAllowCloud}, folder=${settings.aiFolderSuggest}")
            appendLine("Wake Lock: cpu_global=${settings.wakeCpuGlobal}, keep_screen_on=${settings.keepScreenOnMode}, timeout=${settings.wakeTimeoutMinutes}m, status=${wake.statusText}")
            appendLine("Indeks Lokal: ${stats.totalIndexed} berkas (${stats.aiIndexedCount} terindeks AI), ${stats.faceClusterCount} klaster wajah, ${stats.locationCount} lokasi, ${stats.identityCount} identitas, ${stats.tagCount} tag")
            if (faces.isNotEmpty()) {
                appendLine("Contoh klaster wajah: ${faces.take(8).joinToString(", ") { "${it.displayName} (${it.sampleCount})" }}")
            }
            appendLine("Otoritas Superuser: konfirmasi_hapus=${settings.aiConfirmSensitive}, bypass_langsung=${settings.aiBypassDirect}, otoritas_setelan=${settings.aiAuthAppSettings}, kendali_media=${settings.aiAuthMediaFs}")
            appendLine("Cloud terhubung: ${if (activeClouds.isEmpty()) "belum ada" else activeClouds.joinToString(", ")}")
            appendLine("Dark mode: ${settings.darkMode.name}, Setelan Grid: ${settings.settingsGridMode}, WiFi aktif: ${isOnWifi(ctx)}")
        }
        cachedContextSummary = built
        cachedContextAtMs = now
        return built
    }

    suspend fun decodeImageForVision(ctx: Context, uri: Uri, maxPx: Int = 1024): Bitmap? = withContext(Dispatchers.IO) {
        decodeScaledForGemini(ctx, uri, null, maxPx)
    }

    private fun decodeScaledForGemini(ctx: Context, uri: Uri?, file: File?, maxPx: Int): Bitmap? = runCatching {
        val raw = when {
            file != null && file.isFile -> {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var s = 1
                while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
                val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
                val orientation = runCatching {
                    ExifInterface(file.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                decoded?.let { applyExifOrientation(it, orientation) }
            }
            uri != null -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching { ctx.contentResolver.loadThumbnail(uri, Size(maxPx, maxPx), null) }.getOrNull()
                } else {
                    null
                } ?: run {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    var s = 1
                    while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
                    val decoded = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = s })
                    }
                    val orientation = runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            ExifInterface(input).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                    decoded?.let { applyExifOrientation(it, orientation) }
                }
            }
            else -> null
        }
        raw
    }.getOrNull()

    private fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return src
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            if (rotated !== src && !src.isRecycled) src.recycle()
            rotated
        }.getOrDefault(src)
    }

    fun localKey(id: Long): String = NexoraIndexDb.localItemKey(id)
}
