package com.nexoracloud.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.index.IndexedMediaRecord
import com.nexoracloud.app.data.index.NexoraIndexDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ProtectedMediaEntry(
    val item: MediaItem,
    val reason: String,
    val ocrSnippet: String = "",
)

data class SmartDeletePartition(
    val toDelete: List<MediaItem>,
    val protected: List<ProtectedMediaEntry>,
    val targetStorage: String = "local",
    val excludeQuery: String = "",
    val scannedOcrCount: Int = 0,
    val isMoveOperation: Boolean = false,
    val moveTargetFolder: String = "",
    val accessErrors: List<String> = emptyList(),
)

private suspend fun <T> Task<T>.awaitMlTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { if (cont.isActive) cont.cancel() }
}

/**
 * Mesin Smart Exclusion & Deteksi Konten Sensitif offline:
 * - Berbagi satu instance ML Kit TextRecognizer per sesi pemindaian (hemat memori & CPU)
 * - Pemindaian OCR paralel terkendali (maks 3 gambar konkuren) untuk penghapusan massal cepat
 * - Memisahkan kandidat menjadi daftar Akan Dihapus & Dilindungi tanpa mengirim data sensitif ke cloud.
 */
object SmartExclusionEngine {

    private val sensitiveKeywords = listOf(
        "password" to "Kata sandi (password)",
        "kata sandi" to "Kata sandi",
        "sandi" to "Sandi / kredensial",
        "passwd" to "Kredensial",
        "passcode" to "Passcode",
        "kode pemulihan" to "Kode pemulihan akun",
        "recovery code" to "Recovery code",
        "backup code" to "Backup code",
        "otp" to "Kode OTP",
        "one-time password" to "Kode OTP",
        "kode verifikasi" to "Kode verifikasi",
        "pin" to "Nomor PIN",
        "cvv" to "Kode kartu bank (CVV)",
        "seed phrase" to "Frasa pemulihan dompet",
        "private key" to "Kunci privat",
        "bukti transfer" to "Bukti transfer",
        "transfer berhasil" to "Bukti transfer",
        "transaksi berhasil" to "Bukti transaksi",
        "pembayaran berhasil" to "Bukti pembayaran",
        "struk" to "Struk / kwitansi",
        "kwitansi" to "Kwitansi",
        "receipt" to "Struk / receipt",
        "no. rekening" to "Nomor rekening",
        "rekening" to "Data rekening",
        "nik" to "NIK / KTP",
        "ktp" to "Dokumen KTP",
        "sim" to "Dokumen SIM",
        "paspor" to "Dokumen Paspor",
        "passport" to "Dokumen Paspor",
        "npwp" to "Dokumen NPWP",
        "kartu keluarga" to "Dokumen KK",
    )

    // Precompile regex kata pendek sekali saja agar pemindaian ratusan gambar bebas overhead kompilasi ulang
    private val compiledKeywordRules = sensitiveKeywords.map { (kw, reason) ->
        Triple(
            kw,
            if (kw.length <= 3) Regex("\\b${Regex.escape(kw)}\\b") else null,
            reason,
        )
    }
    private val shortTokenCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val splitPhraseRegex = Regex(",|\\batau\\b|\\bdan\\b|\\bor\\b|\\band\\b", RegexOption.IGNORE_CASE)
    private val collapseSpaceRegex = Regex("\\s+")
    private val otpRegex = Regex("\\b(?:otp|kode|code|pin)[:\\s#-]{0,6}\\d{4,8}\\b", RegexOption.IGNORE_CASE)
    private val cardRegex = Regex("\\b\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}\\b")
    private val sensitiveIdTypes = setOf("ktp", "sim", "paspor", "struk", "kartu")

    /** Buat satu instance TextRecognizer bersama untuk digunakan ulang selama 1 sesi batch. */
    fun createSharedRecognizer(): TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Kembalikan alasan sensitif bila terdeteksi dari nama, OCR, tag, atau jenis identitas. */
    fun detectSensitiveReason(
        name: String,
        ocrText: String,
        tags: String = "",
        identityType: String = "",
    ): String? {
        val idLow = identityType.trim().lowercase(Locale.ROOT)
        if (idLow in sensitiveIdTypes) {
            return "Dokumen sensitif (${idLow.uppercase(Locale.ROOT)})"
        }
        val ocrLow = ocrText.lowercase(Locale.ROOT)
        val combined = "$name $ocrLow $tags".lowercase(Locale.ROOT)
        for ((kw, wordRegex, reason) in compiledKeywordRules) {
            val match = if (wordRegex != null) wordRegex.containsMatchIn(combined) else kw in combined
            if (match) {
                return if (kw in ocrLow) "OCR: $reason" else reason
            }
        }
        if (otpRegex.containsMatchIn(ocrText)) return "OCR: Pola kode OTP / PIN"
        if (cardRegex.containsMatchIn(ocrText)) return "OCR: Nomor kartu / rekening"
        return null
    }

    /** Deteksi kecocokan exclude_query semantik (bisa multi-frasa dipisah koma atau 'dan'/'atau'). */
    fun matchesExcludeQuery(
        item: MediaItem,
        rec: IndexedMediaRecord?,
        ocrText: String,
        excludeQuery: String,
    ): String? {
        val raw = excludeQuery.trim()
        if (raw.isEmpty()) return null
        val phrases = raw.split(splitPhraseRegex)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.length >= 2 }
        if (phrases.isEmpty()) return null

        val hayMap = linkedMapOf(
            "Identitas" to rec?.faceNames.orEmpty().lowercase(Locale.ROOT),
            "OCR" to ocrText.lowercase(Locale.ROOT),
            "Label" to "${rec?.aiTags.orEmpty()} ${rec?.labelsText.orEmpty()}".lowercase(Locale.ROOT),
            "Dokumen" to "${rec?.identityType.orEmpty()} ${rec?.identityHighlights.orEmpty()}".lowercase(Locale.ROOT),
            "Ringkasan" to rec?.aiSummary.orEmpty().lowercase(Locale.ROOT),
            "Nama" to "${item.name} ${item.bucket}".lowercase(Locale.ROOT),
            "Warna" to rec?.dominantColor.orEmpty().lowercase(Locale.ROOT),
        )

        for (phrase in phrases) {
            val synonyms = expandExclusionSynonyms(phrase)
            for ((source, text) in hayMap) {
                if (text.isBlank()) continue
                for (syn in synonyms) {
                    val found = if (syn.length <= 3) {
                        val rx = shortTokenCache.getOrPut(syn) { Regex("\\b${Regex.escape(syn)}\\b") }
                        rx.containsMatchIn(text)
                    } else {
                        syn in text
                    }
                    if (found) return "$source: $phrase"
                }
            }
        }
        return null
    }

    private fun expandExclusionSynonyms(phrase: String): List<String> = when {
        "sandi" in phrase || "password" in phrase ->
            listOf(phrase, "password", "kata sandi", "sandi", "passcode", "passwd", "kode pemulihan", "recovery code", "pin", "otp")
        "otp" in phrase || "verifikasi" in phrase ->
            listOf(phrase, "otp", "kode verifikasi", "one-time", "pin")
        "transfer" in phrase || "bayar" in phrase || "struk" in phrase || "kwitansi" in phrase ->
            listOf(phrase, "bukti transfer", "transfer berhasil", "transaksi berhasil", "pembayaran berhasil", "struk", "kwitansi", "receipt", "transfer")
        "identitas" in phrase || "ktp" in phrase || "dokumen penting" in phrase ->
            listOf(phrase, "ktp", "sim", "paspor", "passport", "nik", "npwp", "kartu keluarga")
        "sensitif" in phrase || "rahasia" in phrase ->
            listOf(phrase, "password", "kata sandi", "otp", "pin", "kode pemulihan", "bukti transfer", "ktp", "sim", "paspor", "rekening", "cvv")
        else -> listOf(phrase)
    }.distinct()

    /** Ekstrak teks OCR ringan dari Uri lokal (bisa memakai recognizer bersama). */
    suspend fun extractOcrFromUri(
        ctx: Context,
        uri: Uri,
        maxDim: Int = 960,
        sharedRecognizer: TextRecognizer? = null,
    ): String = withContext(Dispatchers.IO) {
        val bmp = decodeScaledUri(ctx, uri, maxDim) ?: return@withContext ""
        try {
            extractOcrFromBitmap(bmp, sharedRecognizer)
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    suspend fun extractOcrFromBitmap(
        bmp: Bitmap,
        sharedRecognizer: TextRecognizer? = null,
    ): String = withContext(Dispatchers.IO) {
        val ownsRecognizer = sharedRecognizer == null
        val recognizer = sharedRecognizer ?: createSharedRecognizer()
        try {
            val res = recognizer.process(InputImage.fromBitmap(bmp, 0)).awaitMlTask()
            res.text.orEmpty().replace(collapseSpaceRegex, " ").trim().take(1800)
        } catch (_: Exception) {
            ""
        } finally {
            if (ownsRecognizer) runCatching { recognizer.close() }
        }
    }

    /**
     * Memisahkan kandidat penghapusan secara paralel terkendali (maks 3 gambar konkuren)
     * menggunakan satu TextRecognizer bersama agar cepat, hemat baterai, dan rendah alokasi memori.
     */
    suspend fun partitionForSafeDelete(
        ctx: Context,
        candidates: List<MediaItem>,
        excludeQuery: String = "",
        targetStorage: String = "local",
        maxLiveOcrScan: Int = 45,
        alwaysProtectSensitive: Boolean = true,
    ): SmartDeletePartition = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) {
            return@withContext SmartDeletePartition(emptyList(), emptyList(), targetStorage, excludeQuery, 0)
        }
        val needOcr = excludeQuery.isNotBlank() || alwaysProtectSensitive
        val liveScanned = AtomicInteger(0)
        val recognizer = if (needOcr) createSharedRecognizer() else null
        val gate = Semaphore(3)

        try {
            val evaluations = coroutineScope {
                candidates.map { item ->
                    async {
                        val key = NexoraIndexDb.localItemKey(item.id)
                        val rec = runCatching { Graph.indexDb.getRecord(key) }.getOrNull()
                        var ocrText = rec?.ocrText.orEmpty()

                        val isImage = !item.isVideo && item.mime.startsWith("image/", ignoreCase = true)
                        if (isImage && ocrText.isBlank() && needOcr && recognizer != null) {
                            val slot = liveScanned.getAndIncrement()
                            if (slot < maxLiveOcrScan) {
                                ocrText = gate.withPermit {
                                    extractOcrFromUri(ctx, item.uri, maxDim = 960, sharedRecognizer = recognizer)
                                }
                                if (ocrText.isNotBlank()) {
                                    val sens = detectSensitiveReason(item.name, ocrText, rec?.aiTags.orEmpty(), rec?.identityType.orEmpty()) != null
                                    runCatching {
                                        Graph.indexDb.updateOcrAndColor(key, ocrText, rec?.dominantColor.orEmpty(), sens)
                                    }
                                }
                            } else {
                                liveScanned.decrementAndGet()
                            }
                        }

                        val exclReason = matchesExcludeQuery(item, rec, ocrText, excludeQuery)
                        val sensReason = if (alwaysProtectSensitive) {
                            detectSensitiveReason(item.name, ocrText, rec?.aiTags.orEmpty(), rec?.identityType.orEmpty())
                        } else null

                        val finalReason = exclReason ?: sensReason
                        if (finalReason != null) {
                            null to ProtectedMediaEntry(
                                item = item,
                                reason = finalReason,
                                ocrSnippet = ocrText.take(80),
                            )
                        } else {
                            item to null
                        }
                    }
                }.awaitAll()
            }

            val toDelete = ArrayList<MediaItem>(evaluations.size)
            val protected = ArrayList<ProtectedMediaEntry>()
            for ((delItem, protEntry) in evaluations) {
                if (delItem != null) toDelete += delItem
                if (protEntry != null) protected += protEntry
            }

            SmartDeletePartition(
                toDelete = toDelete,
                protected = protected,
                targetStorage = targetStorage,
                excludeQuery = excludeQuery,
                scannedOcrCount = liveScanned.get().coerceAtLeast(0),
            )
        } finally {
            recognizer?.let { runCatching { it.close() } }
        }
    }

    private fun decodeScaledUri(ctx: Context, uri: Uri, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
}
