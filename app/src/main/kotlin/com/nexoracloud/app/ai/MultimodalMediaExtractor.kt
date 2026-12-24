package com.nexoracloud.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.nexoracloud.app.data.MagicBytesInspector
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.ZipInputStream

enum class MultimodalKind(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    DOCUMENT("Dokumen"),
    IMAGE("Foto"),
    OTHER("Berkas"),
}

data class ExtractedAttachmentSummary(
    val kind: MultimodalKind,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val pageCount: Int = 0,
    val badgeLabel: String = "",
)

data class ExtractedMultimodalInput(
    val kind: MultimodalKind,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val technicalSummary: String = "",
    val inlineBytes: ByteArray? = null,
    val inlineMime: String? = null,
    val auxAudioBytes: ByteArray? = null,
    val auxAudioMime: String? = null,
    val timestampedFrames: List<Pair<String, Bitmap>> = emptyList(),
    val extractedText: String = "",
) {
    fun cleanupBitmaps() {
        timestampedFrames.forEach { (_, bmp) ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}

object MultimodalMediaExtractor {
    const val MAX_INLINE_BYTES: Long = 18L * 1024L * 1024L
    private const val MAX_AUDIO_CLIP_BYTES: Long = 6L * 1024L * 1024L
    private const val MAX_TEXT_PREVIEW_BYTES = 48 * 1024

    fun detectKind(name: String, mime: String): MultimodalKind {
        val m = mime.lowercase(Locale.ROOT)
        val n = name.lowercase(Locale.ROOT)
        val ext = n.substringAfterLast('.', "")
        return when {
            m.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v", "ts") -> MultimodalKind.VIDEO
            m.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr") -> MultimodalKind.AUDIO
            m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> MultimodalKind.IMAGE
            m.contains("pdf") || m.startsWith("text/") || ext in setOf(
                "pdf", "txt", "md", "json", "csv", "xml", "log", "kt", "java", "py", "js", "ts",
                "html", "yaml", "yml", "docx", "xlsx", "pptx", "zip", "rar", "7z", "apk",
            ) -> MultimodalKind.DOCUMENT
            else -> MultimodalKind.OTHER
        }
    }

    fun formatTimestampMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun inspectAttachmentSummary(ctx: Context, uri: Uri): ExtractedAttachmentSummary {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "lampiran"
        var size = 0L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx)
                    if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
                }
            }
        }
        val mime = ctx.contentResolver.getType(uri).orEmpty().ifBlank { guessMimeFromName(name) }
        val kind = detectKind(name, mime)
        var dur = 0L
        var pages = 0
        if (kind == MultimodalKind.VIDEO || kind == MultimodalKind.AUDIO) {
            val mmr = MediaMetadataRetriever()
            runCatching {
                mmr.setDataSource(ctx, uri)
                dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }
            runCatching { mmr.release() }
        } else if (mime.contains("pdf", true) || name.endsWith(".pdf", true)) {
            runCatching {
                ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    PdfRenderer(pfd).use { pages = it.pageCount }
                }
            }
        }
        val badge = when (kind) {
            MultimodalKind.VIDEO -> if (dur > 0L) "Video ${formatTimestampMs(dur)}" else "Video"
            MultimodalKind.AUDIO -> if (dur > 0L) "Audio ${formatTimestampMs(dur)}" else "Audio"
            MultimodalKind.DOCUMENT -> if (pages > 0) "PDF $pages hal" else "Dokumen"
            MultimodalKind.IMAGE -> "Foto"
            MultimodalKind.OTHER -> "Berkas"
        }
        return ExtractedAttachmentSummary(kind, name, mime, size, dur, pages, badge)
    }

    fun extractForAnalysis(
        ctx: Context,
        originalName: String,
        mime: String,
        uri: Uri? = null,
        localFile: File? = null,
    ): ExtractedMultimodalInput {
        val resolvedMime = mime.ifBlank {
            uri?.let { ctx.contentResolver.getType(it) }.orEmpty().ifBlank { guessMimeFromName(originalName) }
        }
        val sizeBytes = resolveSizeBytes(ctx, uri, localFile)
        val kind = detectKind(originalName, resolvedMime)
        return when (kind) {
            MultimodalKind.VIDEO -> extractVideo(ctx, originalName, resolvedMime, sizeBytes, uri, localFile)
            MultimodalKind.AUDIO -> extractAudio(ctx, originalName, resolvedMime, sizeBytes, uri, localFile)
            MultimodalKind.IMAGE -> extractImage(ctx, originalName, resolvedMime, sizeBytes, uri, localFile)
            MultimodalKind.DOCUMENT, MultimodalKind.OTHER ->
                extractDocumentOrOther(ctx, kind, originalName, resolvedMime, sizeBytes, uri, localFile)
        }
    }

    private fun extractVideo(
        ctx: Context,
        name: String,
        mime: String,
        sizeBytes: Long,
        uri: Uri?,
        file: File?,
    ): ExtractedMultimodalInput {
        val mmr = MediaMetadataRetriever()
        var durMs = 0L
        var width = 0
        var height = 0
        var bitrate = 0L
        var fps = ""
        var rotation = 0
        var hasAudio = false
        var loc = ""
        try {
            if (file != null && file.isFile) mmr.setDataSource(file.absolutePath)
            else if (uri != null) mmr.setDataSource(ctx, uri)
            durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            fps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE).orEmpty()
            } else ""
            rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)?.equals("yes", true) == true
            loc = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION).orEmpty()

            val tech = buildString {
                appendLine("Tipe: Video ($mime)")
                appendLine("Ukuran: ${humanBytes(sizeBytes)}, Durasi: ${formatTimestampMs(durMs)} (${durMs} ms)")
                if (width > 0 && height > 0) appendLine("Resolusi: ${width}x$height, Rotasi: ${rotation}°")
                if (bitrate > 0L) appendLine("Bitrate: ${bitrate / 1000} kbps")
                if (fps.isNotBlank()) appendLine("FPS: $fps")
                appendLine("Track Audio: ${if (hasAudio) "Ada" else "Tidak ada"}")
                if (loc.isNotBlank()) appendLine("Koordinat video: $loc")
            }.trim()

            // Strategi Hibrida: <= 18MB kirim byte video langsung; > 18MB ekstrak 8-12 keyframe + klip audio M4A
            if (sizeBytes in 1L..MAX_INLINE_BYTES) {
                val raw = readBytesUpTo(ctx, uri, file, MAX_INLINE_BYTES)
                if (raw != null && raw.isNotEmpty()) {
                    val videoMime = if (mime.startsWith("video/", true)) mime else "video/mp4"
                    return ExtractedMultimodalInput(
                        kind = MultimodalKind.VIDEO,
                        displayName = name,
                        mimeType = resolvedVideoMime(videoMime),
                        sizeBytes = sizeBytes,
                        durationMs = durMs,
                        technicalSummary = "$tech\nMode Payload: Native Video Inline (${raw.size / 1024} KB)",
                        inlineBytes = raw,
                        inlineMime = resolvedVideoMime(videoMime),
                    )
                }
            }

            val frameCount = when {
                durMs >= 90_000L -> 12
                durMs >= 25_000L -> 10
                durMs > 3_000L -> 8
                else -> 4
            }
            val frames = ArrayList<Pair<String, Bitmap>>(frameCount)
            for (i in 0 until frameCount) {
                val tMs = if (durMs > 0L) {
                    val frac = (i + 0.5) / frameCount.toDouble()
                    (durMs * frac).toLong().coerceIn(0L, durMs)
                } else 0L
                val bmp = runCatching {
                    mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue
                val scaled = scaleBitmapMax(bmp, 720)
                if (scaled !== bmp && !bmp.isRecycled) bmp.recycle()
                frames += formatTimestampMs(tMs) to scaled
            }
            val auxAudio = if (hasAudio) extractAudioSegmentBytes(ctx, uri, file, MAX_AUDIO_CLIP_BYTES) else null
            return ExtractedMultimodalInput(
                kind = MultimodalKind.VIDEO,
                displayName = name,
                mimeType = mime,
                sizeBytes = sizeBytes,
                durationMs = durMs,
                technicalSummary = "$tech\nMode Payload: Hibrida (${frames.size} keyframe berstempel waktu${if (auxAudio != null) " + audio ${auxAudio.size / 1024} KB" else ""})",
                auxAudioBytes = auxAudio,
                auxAudioMime = auxAudio?.let { "audio/mp4" },
                timestampedFrames = frames,
            )
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun extractAudio(
        ctx: Context,
        name: String,
        mime: String,
        sizeBytes: Long,
        uri: Uri?,
        file: File?,
    ): ExtractedMultimodalInput {
        val mmr = MediaMetadataRetriever()
        try {
            if (file != null && file.isFile) mmr.setDataSource(file.absolutePath)
            else if (uri != null) mmr.setDataSource(ctx, uri)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            val tech = buildString {
                appendLine("Tipe: Audio ($mime)")
                appendLine("Ukuran: ${humanBytes(sizeBytes)}, Durasi: ${formatTimestampMs(durMs)}")
                if (bitrate > 0L) appendLine("Bitrate: ${bitrate / 1000} kbps")
                if (title.isNotBlank()) appendLine("Judul ID3: $title")
                if (artist.isNotBlank()) appendLine("Artis: $artist")
                if (album.isNotBlank()) appendLine("Album: $album")
            }.trim()

            val inlineBytes = if (sizeBytes in 1L..MAX_INLINE_BYTES) readBytesUpTo(ctx, uri, file, MAX_INLINE_BYTES) else null
            val clipBytes = if (inlineBytes == null) extractAudioSegmentBytes(ctx, uri, file, MAX_AUDIO_CLIP_BYTES) else null
            val sendMime = if (mime.startsWith("audio/", true)) mime else "audio/mpeg"
            return ExtractedMultimodalInput(
                kind = MultimodalKind.AUDIO,
                displayName = name,
                mimeType = sendMime,
                sizeBytes = sizeBytes,
                durationMs = durMs,
                technicalSummary = tech,
                inlineBytes = inlineBytes ?: clipBytes,
                inlineMime = when {
                    inlineBytes != null -> sendMime
                    clipBytes != null -> "audio/mp4"
                    else -> null
                },
            )
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun extractImage(
        ctx: Context,
        name: String,
        mime: String,
        sizeBytes: Long,
        uri: Uri?,
        file: File?,
    ): ExtractedMultimodalInput {
        val bmp = decodeScaledBitmap(ctx, uri, file, 1024)
        val exifText = readExifSummary(ctx, uri, file)
        val dims = if (bmp != null) "${bmp.width}x${bmp.height}" else "tidak terbaca"
        val tech = "Tipe: Foto ($mime)\nUkuran: ${humanBytes(sizeBytes)}, Dimensi preview: $dims" +
            if (exifText.isNotBlank()) "\n$exifText" else ""
        return ExtractedMultimodalInput(
            kind = MultimodalKind.IMAGE,
            displayName = name,
            mimeType = mime,
            sizeBytes = sizeBytes,
            technicalSummary = tech,
            timestampedFrames = if (bmp != null) listOf("Foto" to bmp) else emptyList(),
        )
    }

    private fun extractDocumentOrOther(
        ctx: Context,
        kind: MultimodalKind,
        name: String,
        mime: String,
        sizeBytes: Long,
        uri: Uri?,
        file: File?,
    ): ExtractedMultimodalInput {
        val lower = name.lowercase(Locale.ROOT)
        if (mime.contains("pdf", true) || lower.endsWith(".pdf")) {
            val rendered = renderPdfPages(ctx, uri, file, maxPages = 4)
            val inlinePdf = if (sizeBytes in 1L..MAX_INLINE_BYTES) readBytesUpTo(ctx, uri, file, MAX_INLINE_BYTES) else null
            val tech = "Tipe: Dokumen PDF\nUkuran: ${humanBytes(sizeBytes)}, Jumlah halaman: ${rendered.first}"
            return ExtractedMultimodalInput(
                kind = MultimodalKind.DOCUMENT,
                displayName = name,
                mimeType = "application/pdf",
                sizeBytes = sizeBytes,
                technicalSummary = tech,
                inlineBytes = inlinePdf,
                inlineMime = if (inlinePdf != null) "application/pdf" else null,
                timestampedFrames = if (inlinePdf == null) rendered.second else rendered.second.take(1),
            )
        }

        val ext = lower.substringAfterLast('.', "")
        if (mime.startsWith("text/", true) || ext in setOf("txt", "md", "json", "csv", "xml", "log", "kt", "java", "py", "js", "ts", "html", "yaml", "yml")) {
            val text = readBoundedUtf8Text(ctx, uri, file)
            return ExtractedMultimodalInput(
                kind = MultimodalKind.DOCUMENT,
                displayName = name,
                mimeType = mime,
                sizeBytes = sizeBytes,
                technicalSummary = "Tipe: Dokumen Teks/Kode ($mime)\nUkuran: ${humanBytes(sizeBytes)}, Panjang cuplikan: ${text.length} karakter",
                extractedText = text,
            )
        }

        val magic = inspectMagicHeader(ctx, uri, file, name, mime)
        if (ext in setOf("zip", "docx", "xlsx", "pptx", "apk", "jar") || magic.contains("ZIP", true)) {
            val zipText = inspectZipSummary(ctx, uri, file, ext)
            return ExtractedMultimodalInput(
                kind = MultimodalKind.DOCUMENT,
                displayName = name,
                mimeType = mime,
                sizeBytes = sizeBytes,
                technicalSummary = "Tipe: Arsip/Office ($mime, deteksi: $magic)\nUkuran: ${humanBytes(sizeBytes)}",
                extractedText = zipText,
            )
        }

        val hexPreview = readHeadHexPreview(ctx, uri, file)
        return ExtractedMultimodalInput(
            kind = kind,
            displayName = name,
            mimeType = mime,
            sizeBytes = sizeBytes,
            technicalSummary = "Tipe: Berkas Umum ($mime, header: $magic)\nUkuran: ${humanBytes(sizeBytes)}",
            extractedText = hexPreview,
        )
    }

    private fun extractAudioSegmentBytes(
        ctx: Context,
        uri: Uri?,
        file: File?,
        maxBytes: Long,
    ): ByteArray? {
        val tempFile = File.createTempFile("nexora_audio_clip_", ".m4a", ctx.cacheDir)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            if (file != null && file.isFile) extractor.setDataSource(file.absolutePath)
            else if (uri != null) extractor.setDataSource(ctx, uri, null)
            else return null

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (trackMime.startsWith("audio/", true)) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return null

            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            var written = 0L
            while (written < maxBytes) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = extractor.sampleTime
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(dstTrack, buffer, info)
                written += sampleSize
                if (!extractor.advance()) break
            }
            muxer.stop()
            muxerStarted = false
            return tempFile.takeIf { it.isFile && it.length() in 1L..maxBytes }?.readBytes()
        } catch (_: Throwable) {
            return null
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            tempFile.delete()
        }
    }

    private fun renderPdfPages(ctx: Context, uri: Uri?, file: File?, maxPages: Int): Pair<Int, List<Pair<String, Bitmap>>> {
        return runCatching<Pair<Int, List<Pair<String, Bitmap>>>> {
            val pfd = when {
                file != null && file.isFile -> ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                uri != null -> ctx.contentResolver.openFileDescriptor(uri, "r")
                else -> null
            } ?: return@runCatching 0 to emptyList()
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val total = renderer.pageCount
                    val count = total.coerceAtMost(maxPages)
                    val list: MutableList<Pair<String, Bitmap>> = ArrayList(count)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = (900f / maxOf(page.width, page.height).coerceAtLeast(1)).coerceAtMost(2f)
                            val w = (page.width * scale).toInt().coerceAtLeast(150)
                            val h = (page.height * scale).toInt().coerceAtLeast(150)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            list += "Halaman ${i + 1}" to bmp
                        }
                    }
                    total to list.toList()
                }
            }
        }.getOrDefault(0 to emptyList())
    }

    private fun inspectZipSummary(ctx: Context, uri: Uri?, file: File?, ext: String): String {
        val sb = StringBuilder()
        runCatching {
            openStream(ctx, uri, file)?.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var count = 0
                    val entries = ArrayList<String>()
                    var xmlSnippet = ""
                    var entry = zis.nextEntry
                    while (entry != null && count < 80) {
                        if (!entry.isDirectory) {
                            entries += "${entry.name} (${humanBytes(entry.size.coerceAtLeast(0L))})"
                            if (xmlSnippet.isEmpty() && ext in setOf("docx", "pptx", "xlsx") &&
                                (entry.name == "word/document.xml" || entry.name == "ppt/slides/slide1.xml" || entry.name == "xl/sharedStrings.xml")
                            ) {
                                val buf = ByteArray(32 * 1024)
                                val read = zis.read(buf)
                                if (read > 0) {
                                    xmlSnippet = String(buf, 0, read, Charsets.UTF_8)
                                        .replace(Regex("<[^>]+>"), " ")
                                        .replace(Regex("\\s+"), " ")
                                        .trim()
                                        .take(4000)
                                }
                            }
                            count++
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                    sb.appendLine("Daftar isi arsip (${entries.size} entri pertama):")
                    entries.forEach { sb.appendLine("- $it") }
                    if (xmlSnippet.isNotBlank()) {
                        sb.appendLine("\nCuplikan teks Office:")
                        sb.appendLine(xmlSnippet)
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun inspectMagicHeader(ctx: Context, uri: Uri?, file: File?, name: String, mime: String): String = runCatching {
        val head = ByteArray(64)
        val n = openStream(ctx, uri, file)?.use { it.read(head) } ?: 0
        if (n <= 0) return@runCatching "kosong"
        MagicBytesInspector.inspectBytes(head.copyOf(n), name, mime).detectedLabel.ifBlank { "biner" }
    }.getOrDefault("tidak diketahui")

    private fun readHeadHexPreview(ctx: Context, uri: Uri?, file: File?): String = runCatching {
        val buf = ByteArray(256)
        val n = openStream(ctx, uri, file)?.use { it.read(buf) } ?: 0
        if (n <= 0) return@runCatching ""
        val hex = buf.take(48).joinToString(" ") { "%02X".format(it) }
        val ascii = buf.take(n).map { b -> val c = b.toInt() and 0xFF; if (c in 32..126) c.toChar() else '.' }.joinToString("")
        "Header Hex: $hex\nASCII Preview: $ascii"
    }.getOrDefault("")

    private fun readBoundedUtf8Text(ctx: Context, uri: Uri?, file: File?): String = runCatching {
        openStream(ctx, uri, file)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var remaining = MAX_TEXT_PREVIEW_BYTES
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            out.toString(Charsets.UTF_8.name())
        }.orEmpty()
    }.getOrDefault("")

    private fun readExifSummary(ctx: Context, uri: Uri?, file: File?): String = runCatching {
        val exif = when {
            file != null && file.isFile -> ExifInterface(file.absolutePath)
            uri != null -> ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
            else -> null
        } ?: return@runCatching ""
        buildString {
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { append("Waktu EXIF: $it. ") }
            val model = listOfNotNull(
                exif.getAttribute(ExifInterface.TAG_MAKE),
                exif.getAttribute(ExifInterface.TAG_MODEL),
            ).joinToString(" ").trim()
            if (model.isNotBlank()) append("Kamera: $model. ")
            exif.latLong?.let { append("GPS: %.5f, %.5f".format(Locale.US, it[0], it[1])) }
        }.trim()
    }.getOrDefault("")

    private fun decodeScaledBitmap(ctx: Context, uri: Uri?, file: File?, maxPx: Int): Bitmap? = runCatching {
        when {
            file != null && file.isFile -> {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var s = 1
                while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
            }
            uri != null -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching { ctx.contentResolver.loadThumbnail(uri, Size(maxPx, maxPx), null) }.getOrNull()
                } else null ?: run {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    var s = 1
                    while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
                    ctx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
                    }
                }
            }
            else -> null
        }
    }.getOrNull()

    private fun scaleBitmapMax(src: Bitmap, maxPx: Int): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= maxPx || m <= 0) return src
        val ratio = maxPx.toFloat() / m.toFloat()
        return Bitmap.createScaledBitmap(src, (src.width * ratio).toInt().coerceAtLeast(1), (src.height * ratio).toInt().coerceAtLeast(1), true)
    }

    private fun resolveSizeBytes(ctx: Context, uri: Uri?, file: File?): Long {
        if (file != null && file.isFile) return file.length()
        if (uri != null) {
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
                }
            }
            runCatching {
                ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) return afd.length
                }
            }
        }
        return 0L
    }

    private fun readBytesUpTo(ctx: Context, uri: Uri?, file: File?, limit: Long): ByteArray? = runCatching {
        openStream(ctx, uri, file)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > limit) return@use null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun openStream(ctx: Context, uri: Uri?, file: File?): InputStream? = when {
        file != null && file.isFile -> FileInputStream(file)
        uri != null -> ctx.contentResolver.openInputStream(uri)
        else -> null
    }

    private fun resolvedVideoMime(raw: String): String = when (raw.lowercase(Locale.ROOT)) {
        "video/mp4", "video/webm", "video/3gpp", "video/quicktime", "video/x-matroska" -> raw
        else -> "video/mp4"
    }

    private fun guessMimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "pdf" -> "application/pdf"
            "txt", "md", "log", "csv", "kt" -> "text/plain"
            "json" -> "application/json"
            "zip" -> "application/zip"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
    }

    private fun humanBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
