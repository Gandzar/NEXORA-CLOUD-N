package com.nexoracloud.app.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.engine.EngineDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class MediaQualityAudit(
    val totalLocal: Int,
    val blurry: List<MediaItem>,
    val dark: List<MediaItem>,
    val duplicates: List<MediaItem>,
    val corrupt: List<MediaItem>,
    val corruptReasons: Map<Long, String>,
    val accessErrors: List<String>,
    val connectedClouds: List<String>,
    val unindexedCount: Int,
    val faceClusters: Int,
    val identities: Int,
)

data class FolderMoveResult(
    val movedCount: Int,
    val failedCount: Int,
    val targetFolder: String,
    val errors: List<String>,
)

/**
 * Helper diagnostik & eksekusi galeri nyata untuk Nexora AI Live:
 * - Deteksi foto buram (Laplacian variance sederhana), foto gelap (rata-rata luminansi)
 * - Deteksi file video/media korup (size 0, stream gagal dibuka, atau magic bytes tidak valid)
 * - Pengecekan media belum dicadangkan ke cloud via EngineStore.manifest
 * - Laporan 20 video/file terbesar & pengelompokan otomatis (wajah, objek/QR, tanggal)
 * - Pemindahan nyata antar folder MediaStore (API 29+ RELATIVE_PATH) dengan laporan error per file.
 */
object AiGalleryDiagnostics {

    private const val BLUR_VARIANCE_THRESHOLD = 42.0
    private const val DARK_LUMA_THRESHOLD = 36.0
    private const val MAX_PIXEL_SCAN_COUNT = 80
    private const val MAX_CORRUPT_SCAN_COUNT = 120

    private val monthFmt = SimpleDateFormat("yyyy-MM", Locale.US)

    fun formatBytesMb(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    suspend fun runFullAudit(ctx: Context, settings: SettingsStore): MediaQualityAudit =
        withContext(Dispatchers.IO) {
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val all = MediaRepository.load(ctx).filter { it.id !in hidden }
            val accessErrors = ArrayList<String>()

            // 1. Duplikat SHA-256 nyata
            val duplicates = runCatching { AiLocalCommandPlanner.findLocalDuplicates(ctx, "") }
                .onFailure { accessErrors += "Gagal pindai duplikat: ${EngineDiagnostics.from(it).formatted()}" }
                .getOrDefault(emptyList())

            // 2. Foto buram & gelap (sampel cepat maks 80 foto terbaru)
            val blurry = ArrayList<MediaItem>()
            val dark = ArrayList<MediaItem>()
            val imageCandidates = all.filter { !it.isVideo && it.mime.startsWith("image/", ignoreCase = true) }
                .sortedByDescending { it.dateMs }
                .take(MAX_PIXEL_SCAN_COUNT)

            for (item in imageCandidates) {
                try {
                    val bmp = decodeTinyBitmap(ctx, item) ?: continue
                    try {
                        val (meanLuma, lapVar) = computeLumaAndBlur(bmp)
                        if (meanLuma < DARK_LUMA_THRESHOLD) dark += item
                        else if (lapVar < BLUR_VARIANCE_THRESHOLD) blurry += item
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                } catch (e: Exception) {
                    if (accessErrors.size < 8) {
                        accessErrors += "${item.name}: ${EngineDiagnostics.from(e).formatted()}"
                    }
                }
            }

            // 3. Video / berkas korup (size 0, gagal baca stream, atau magic bytes tidak valid/samaran)
            val corrupt = ArrayList<MediaItem>()
            val corruptReasons = LinkedHashMap<Long, String>()
            val corruptCandidates = all.sortedByDescending { it.size }.take(MAX_CORRUPT_SCAN_COUNT)
            for (item in corruptCandidates) {
                if (item.size <= 0L) {
                    corrupt += item
                    corruptReasons[item.id] = "Ukuran 0 byte (kosong/korup)"
                    continue
                }
                val streamOk = runCatching {
                    ctx.contentResolver.openInputStream(item.uri)?.use { it.read() != -1 } ?: false
                }.getOrElse { e ->
                    if (accessErrors.size < 8) {
                        accessErrors += "${item.name}: ${EngineDiagnostics.from(e).formatted()}"
                    }
                    true
                }
                if (!streamOk) {
                    corrupt += item
                    corruptReasons[item.id] = "Stream tidak terbaca / file rusak"
                    continue
                }
                val magic = runCatching {
                    MagicBytesInspector.inspectLocalCached(ctx, item.id, item.size, item.uri, item.name, item.mime)
                }.getOrNull()
                if (magic != null && magic.status == MagicStatus.DISGUISED_FILE) {
                    corrupt += item
                    corruptReasons[item.id] = "Magic bytes tidak valid (${magic.detectedLabel})"
                } else if (item.isVideo && item.durationMs <= 0L && item.width <= 0 && item.size < 8192L) {
                    corrupt += item
                    corruptReasons[item.id] = "Header video tidak lengkap / terpotong"
                }
            }

            // 4. Status cloud & indeks
            val st = Graph.indexDb.stats()
            val connectedClouds = buildList {
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)) add("Google Drive")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_TELEGRAM)) add("Telegram")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB)) add("GitHub")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) add("WebDAV")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) add("FTP")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) add("Dropbox")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) add("S3")
            }
            val unindexed = (all.count { !it.isVideo } - st.aiIndexedCount).coerceAtLeast(0)

            MediaQualityAudit(
                totalLocal = all.size,
                blurry = blurry,
                dark = dark,
                duplicates = duplicates,
                corrupt = corrupt,
                corruptReasons = corruptReasons,
                accessErrors = accessErrors,
                connectedClouds = connectedClouds,
                unindexedCount = unindexed,
                faceClusters = st.faceClusterCount,
                identities = st.identityCount,
            )
        }

    suspend fun findItemsByQuality(ctx: Context, settings: SettingsStore, kind: String): Pair<List<MediaItem>, List<String>> {
        val audit = runFullAudit(ctx, settings)
        val low = kind.lowercase(Locale.ROOT)
        val items = when {
            "korup" in low || "corrupt" in low || "rusak" in low -> audit.corrupt
            ("buram" in low || "blur" in low || "jelek" in low) && "duplikat" in low ->
                (audit.blurry + audit.dark + audit.duplicates).distinctBy { it.id }
            "buram" in low || "blur" in low -> audit.blurry
            "gelap" in low || "dark" in low -> audit.dark
            "duplikat" in low || "duplicate" in low -> audit.duplicates
            "jelek" in low -> (audit.blurry + audit.dark).distinctBy { it.id }
            else -> (audit.blurry + audit.dark + audit.duplicates + audit.corrupt).distinctBy { it.id }
        }
        return items to audit.accessErrors
    }

    suspend fun buildBackupCheckReport(ctx: Context, settings: SettingsStore): String =
        withContext(Dispatchers.IO) {
            EngineStore.ensureInit(ctx)
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val local = MediaRepository.load(ctx).filter { it.id !in hidden }
            val manifest = EngineStore.manifest.value
            val backedUpByNameSize = manifest.map { rec ->
                rec.relativePath.substringAfterLast('/').lowercase(Locale.ROOT) to rec.size
            }.toSet()
            val backedUpShas = manifest.map { it.sha256.lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()

            val notBackedUp = local.filter { item ->
                val byName = (item.name.lowercase(Locale.ROOT) to item.size) in backedUpByNameSize
                val sha = runCatching { Graph.indexDb.getCachedSha256(item.id, item.size, item.dateMs) }.getOrNull()
                val bySha = !sha.isNullOrBlank() && sha.lowercase(Locale.ROOT) in backedUpShas
                !byName && !bySha
            }
            val totalMissingBytes = notBackedUp.sumOf { it.size.coerceAtLeast(0L) }
            val connected = buildList {
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)) add("Google Drive")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_TELEGRAM)) add("Telegram")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB)) add("GitHub")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) add("WebDAV")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) add("FTP")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) add("Dropbox")
                if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) add("S3")
            }
            buildString {
                appendLine("Cek Backup Cloud (Manifest):")
                appendLine("• Cloud terhubung: ${if (connected.isEmpty()) "Belum ada" else connected.joinToString(", ")}")
                appendLine("• Tercatat di manifest: ${manifest.size} berkas")
                appendLine("• Media lokal belum ter-backup: ${notBackedUp.size}/${local.size} (${formatBytesMb(totalMissingBytes)})")
                if (notBackedUp.isNotEmpty()) {
                    appendLine("• Contoh belum backup:")
                    notBackedUp.sortedByDescending { it.dateMs }.take(6).forEach {
                        appendLine("  - ${it.name} (${formatBytesMb(it.size)})")
                    }
                } else if (local.isNotEmpty()) {
                    append("Semua media lokal sudah tercatat aman di manifest cloud.")
                }
            }.trim()
        }

    suspend fun buildStorageTopReport(ctx: Context, limit: Int = 20, videosOnly: Boolean = true): String =
        withContext(Dispatchers.IO) {
            val safeLimit = limit.coerceIn(1, 50)
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val all = MediaRepository.load(ctx).filter { it.id !in hidden }
            val pool = if (videosOnly) {
                val vids = all.filter { it.isVideo }
                if (vids.isNotEmpty()) vids else all
            } else all
            val top = pool.sortedByDescending { it.size }.take(safeLimit)
            if (top.isEmpty()) {
                return@withContext "Tidak ditemukan berkas media lokal untuk dianalisis ukurannya."
            }
            val totalTopBytes = top.sumOf { it.size.coerceAtLeast(0L) }
            val kindLabel = if (videosOnly && all.any { it.isVideo }) "Video" else "Berkas Media"
            buildString {
                appendLine("Top ${top.size} $kindLabel Terbesar (total ${formatBytesMb(totalTopBytes)}):")
                top.forEachIndexed { idx, item ->
                    val folder = item.bucket.ifBlank { "-" }
                    appendLine("${idx + 1}. ${item.name} — ${formatBytesMb(item.size)} ($folder)")
                }
            }.trim()
        }

    suspend fun buildSmartGroupReport(ctx: Context, groupBy: String): String =
        withContext(Dispatchers.IO) {
            val hidden = Graph.safeRegistry.hiddenLocalIds()
            val all = MediaRepository.load(ctx).filter { it.id !in hidden }
            val faces = Graph.indexDb.getFaceClusters()
            val tags = Graph.indexDb.getTagsSummary(limit = 12)
            val qrHits = runCatching { Graph.indexDb.search("qr barcode qris", limit = 50) }.getOrDefault(emptyList())
            val byMonth = all.groupBy {
                if (it.dateMs > 0L) monthFmt.format(Date(it.dateMs)) else "Tanpa Tanggal"
            }.entries.sortedByDescending { it.key }.take(6)

            val focus = groupBy.lowercase(Locale.ROOT)
            buildString {
                appendLine("Hasil Pengelompokan Pintar (${all.size} media lokal):")
                if ("wajah" in focus || "face" in focus || focus.isBlank() || "objek" in focus || "qr" in focus) {
                    if (faces.isNotEmpty()) {
                        appendLine("• Klaster Wajah (${faces.size}): " + faces.take(6).joinToString(", ") { "${it.displayName} (${it.sampleCount})" })
                    } else {
                        appendLine("• Klaster Wajah: belum ada (jalankan indeks wajah).")
                    }
                }
                if ("objek" in focus || "qr" in focus || focus.isBlank()) {
                    if (tags.isNotEmpty()) {
                        appendLine("• Objek / Label: " + tags.take(8).joinToString(", ") { "${it.tag} (${it.itemCount})" })
                    }
                    appendLine("• Kode QR / Barcode terindeks: ${qrHits.size} berkas")
                }
                if ("tanggal" in focus || "date" in focus || focus.isBlank()) {
                    if (byMonth.isNotEmpty()) {
                        appendLine("• Periode (YYYY-MM): " + byMonth.joinToString(", ") { "${it.key} (${it.value.size})" })
                    }
                }
            }.trim()
        }

    suspend fun moveItemsToFolder(
        ctx: Context,
        items: List<MediaItem>,
        targetFolderName: String,
    ): FolderMoveResult = withContext(Dispatchers.IO) {
        val cleanFolder = targetFolderName.trim()
            .replace(Regex("[/\\\\:*?\"<>|]"), "_")
            .trim('.', ' ')
            .ifBlank { "NexoraMoved" }
        var moved = 0
        var failed = 0
        val errors = ArrayList<String>()
        val resolver = ctx.contentResolver

        for (item in items) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val baseDir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                    val relPath = if (cleanFolder.equals("Screenshots2", ignoreCase = true) ||
                        cleanFolder.contains("screenshot", ignoreCase = true)
                    ) {
                        "${Environment.DIRECTORY_PICTURES}/$cleanFolder/"
                    } else {
                        "$baseDir/$cleanFolder/"
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    }
                    val updated = resolver.update(item.uri, values, null, null)
                    if (updated > 0) {
                        moved++
                    } else {
                        failed++
                        errors += "${item.name}: MediaStore menolak pemindahan (akses/izin terbatas)"
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val base = Environment.getExternalStoragePublicDirectory(
                        if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
                    )
                    val destDir = File(base, cleanFolder).apply { mkdirs() }
                    val destFile = File(destDir, item.name)
                    resolver.openInputStream(item.uri)?.use { input ->
                        destFile.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                    } ?: error("Input stream tidak dapat dibuka")
                    val del = resolver.delete(item.uri, null, null)
                    if (del > 0) moved++ else {
                        failed++
                        errors += "${item.name}: Tersalin ke $cleanFolder tetapi sumber gagal dihapus"
                    }
                }
            } catch (e: Exception) {
                failed++
                errors += "${item.name}: ${EngineDiagnostics.from(e).formatted()}"
            }
        }
        FolderMoveResult(moved, failed, cleanFolder, errors)
    }

    private fun decodeTinyBitmap(ctx: Context, item: MediaItem): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun computeLumaAndBlur(bmp: Bitmap): Pair<Double, Double> {
        val w = bmp.width
        val h = bmp.height
        if (w < 3 || h < 3) return 128.0 to 100.0
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = DoubleArray(w * h)
        var sumLuma = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val l = 0.299 * r + 0.587 * g + 0.114 * b
            gray[i] = l
            sumLuma += l
        }
        val meanLuma = sumLuma / pixels.size
        var sumLap = 0.0
        var sumLapSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val lap = abs(4.0 * gray[idx] - gray[idx - 1] - gray[idx + 1] - gray[idx - w] - gray[idx + w])
                sumLap += lap
                sumLapSq += lap * lap
                count++
            }
        }
        val meanLap = if (count > 0) sumLap / count else 0.0
        val variance = if (count > 0) (sumLapSq / count) - (meanLap * meanLap) else 0.0
        return meanLuma to variance.coerceAtLeast(0.0)
    }
}
