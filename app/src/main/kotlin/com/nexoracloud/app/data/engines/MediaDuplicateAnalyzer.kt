package com.nexoracloud.app.data.engines

import android.content.Context
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DupBadge {
    KEEP,
    DELETE,
}

sealed class DupItemRef {
    abstract val key: String
    abstract val name: String
    abstract val sizeBytes: Long
    abstract val dateMs: Long
    abstract val mime: String
    abstract val folder: String
    abstract val width: Int
    abstract val height: Int
    abstract val sourceLabel: String
    abstract val source: GallerySource

    data class Local(val item: MediaItem) : DupItemRef() {
        override val key: String get() = "LOCAL:${item.id}"
        override val name: String get() = item.name
        override val sizeBytes: Long get() = item.size
        override val dateMs: Long get() = item.dateMs
        override val mime: String get() = item.mime.ifBlank { mimeFromName(item.name) }
        override val folder: String get() = item.bucket.ifBlank { "Perangkat" }
        override val width: Int get() = item.width
        override val height: Int get() = item.height
        override val sourceLabel: String get() = "Lokal"
        override val source: GallerySource get() = GallerySource.LOCAL
    }

    data class Cloud(val item: CloudMediaItem) : DupItemRef() {
        override val key: String get() = "${item.source.name}:${item.id}"
        override val name: String get() = item.name
        override val sizeBytes: Long get() = item.sizeBytes
        override val dateMs: Long get() = item.dateMs
        override val mime: String get() = item.mime.ifBlank { mimeFromName(item.name) }
        override val folder: String get() = item.folder.ifBlank { item.originChatTitle.ifBlank { "/" } }
        override val width: Int get() = item.width
        override val height: Int get() = item.height
        override val sourceLabel: String get() = item.source.displayName
        override val source: GallerySource get() = item.source
    }
}

data class DupMember(
    val ref: DupItemRef,
    val badge: DupBadge,
    val reason: String,
    val qualityScore: Long,
)

data class DupGroup(
    val id: String,
    val matchMethod: String, // "SHA-256" | "ID Unik / Hash" | "Ukuran + Metadata"
    val fingerprintShort: String,
    val sizeBytes: Long,
    val members: List<DupMember>,
    val reclaimableBytes: Long,
) {
    val keepMember: DupMember? get() = members.firstOrNull { it.badge == DupBadge.KEEP }
    val suggestedDeleteKeys: Set<String>
        get() = members.filter { it.badge == DupBadge.DELETE }.mapTo(HashSet()) { it.ref.key }
}

data class DupAnalysisResult(
    val groups: List<DupGroup> = emptyList(),
    val scannedCount: Int = 0,
    val hashedCount: Int = 0,
    val totalDuplicateFiles: Int = 0,
    val totalReclaimableBytes: Long = 0L,
    val errorNote: String? = null,
)

/**
 * Mesin Analisis Duplikat lintas-sumber (Lokal & semua 7 Cloud + Unified Cloud).
 * - Lokal: pre-filter ukuran > 0 lalu hitung hash SHA-256 di Dispatchers.IO dengan cache in-memory.
 * - Cloud: gunakan `sha` / `file_unique_id` jika tersedia, atau fallback ke ukuran + MIME + metadata/nama
 *   sehingga tidak pernah mengunduh ulang file dari cloud.
 * - Rekomendasi pintar: 1 file terbaik per grup ditandai DIAMANKAN (Simpan), sisanya SARAN HAPUS.
 */
object MediaDuplicateAnalyzer {
    private val localHashCache = ConcurrentHashMap<String, String>()
    private val copySuffixRegex = Regex("""(\s*\(\d+\)|\s*[-_ ]*(copy|salinan|dup|duplicate)\d*\b)""", RegexOption.IGNORE_CASE)
    private val lowPriorityFolderRegex = Regex("""(^|/)(download|downloads|sent|whatsapp|telegram|\.trash|trash|temp|cache)(/|$)""", RegexOption.IGNORE_CASE)

    fun clearLocalHashCache() {
        localHashCache.clear()
    }

    private fun normalizeBaseName(name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot + 1).lowercase(Locale.US) else ""
        val cleanStem = stem.replace(copySuffixRegex, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase(Locale.US)
        return if (ext.isNotEmpty()) "$cleanStem.$ext" else cleanStem
    }

    private fun isMagicValid(ref: DupItemRef): Int = when (ref) {
        is DupItemRef.Cloud -> when (ref.item.magic.status) {
            MagicStatus.VERIFIED_MEDIA,
            MagicStatus.VERIFIED_DOCUMENT -> 3
            MagicStatus.PENDING,
            MagicStatus.UNVERIFIED -> 2
            MagicStatus.DISGUISED_FILE -> 0
        }
        is DupItemRef.Local -> if (ref.sizeBytes > 0L) 2 else 0
    }

    private fun metadataRichness(ref: DupItemRef): Int = when (ref) {
        is DupItemRef.Cloud -> {
            var s = 0
            if (ref.item.caption.isNotBlank()) s += 2
            if (ref.item.labels.isNotEmpty()) s += 2
            if (ref.item.lat != null && ref.item.lng != null) s += 1
            if (ref.item.durationMs > 0L) s += 1
            if (ref.item.width > 0 && ref.item.height > 0) s += 1
            if (ref.item.sha.isNotBlank()) s += 1
            s
        }
        is DupItemRef.Local -> {
            var s = 0
            if (ref.item.durationMs > 0L) s += 1
            if (ref.item.width > 0 && ref.item.height > 0) s += 1
            if (ref.item.bucket.isNotBlank()) s += 1
            s
        }
    }

    /**
     * Skor kualitas (lebih besar = lebih layak DIAMANKAN):
     * 1. Magic bytes valid / tidak korup
     * 2. Resolusi (width * height) lebih tinggi
     * 3. Ukuran file lebih utuh
     * 4. Nama asli (tanpa suffix copy/(1)) & folder utama
     * 5. Kelengkapan metadata
     * 6. Tanggal asli lebih awal (untuk tie-breaker)
     */
    private fun qualityScore(ref: DupItemRef): Long {
        val magicTier = isMagicValid(ref).toLong() // 0..3
        val pixels = ref.width.toLong().coerceAtLeast(0L) * ref.height.toLong().coerceAtLeast(0L)
        val resTier = when {
            pixels >= 8_000_000L -> 4L
            pixels >= 2_000_000L -> 3L
            pixels >= 900_000L -> 2L
            pixels > 0L -> 1L
            else -> 0L
        }
        val cleanName = if (copySuffixRegex.containsMatchIn(ref.name)) 0L else 1L
        val cleanFolder = if (lowPriorityFolderRegex.containsMatchIn(ref.folder)) 0L else 1L
        val meta = metadataRichness(ref).toLong().coerceAtMost(9L)
        val sizeMbBonus = (ref.sizeBytes / (128L * 1024L)).coerceAtMost(999L)
        return magicTier * 1_000_000_000L +
            resTier * 100_000_000L +
            cleanName * 10_000_000L +
            cleanFolder * 1_000_000L +
            meta * 100_000L +
            sizeMbBonus * 100L
    }

    private fun buildKeepReason(best: DupItemRef, others: List<DupItemRef>): String {
        val parts = mutableListOf<String>()
        val bestPx = best.width.toLong() * best.height.toLong()
        val maxOtherPx = others.maxOfOrNull { it.width.toLong() * it.height.toLong() } ?: 0L
        if (bestPx > maxOtherPx && bestPx > 0L) parts += "Resolusi tertinggi (${best.width}×${best.height})"
        if (isMagicValid(best) == 3 && others.any { isMagicValid(it) < 3 }) parts += "Magic bytes valid"
        val bestSize = best.sizeBytes
        if (bestSize > (others.maxOfOrNull { it.sizeBytes } ?: 0L)) parts += "Ukuran lebih utuh"
        if (!copySuffixRegex.containsMatchIn(best.name) && others.any { copySuffixRegex.containsMatchIn(it.name) }) {
            parts += "Nama file asli"
        }
        if (metadataRichness(best) > (others.maxOfOrNull { metadataRichness(it) } ?: 0)) {
            parts += "Metadata lengkap"
        }
        if (parts.isEmpty()) parts += "Salinan utama terbaik"
        return parts.take(2).joinToString(" • ")
    }

    private fun buildDeleteReason(item: DupItemRef, best: DupItemRef, matchMethod: String): String {
        if (isMagicValid(item) == 0 && isMagicValid(best) > 0) return "File bermasalah / samaran"
        val itemPx = item.width.toLong() * item.height.toLong()
        val bestPx = best.width.toLong() * best.height.toLong()
        if (bestPx > itemPx && itemPx > 0L) return "Resolusi lebih rendah (${item.width}×${item.height})"
        if (item.sizeBytes < best.sizeBytes) return "Ukuran lebih kecil / terkompresi"
        if (copySuffixRegex.containsMatchIn(item.name)) return "Nama salinan duplikat"
        return if (matchMethod == "SHA-256") "Identik (SHA-256 cocok)" else "Duplikat ($matchMethod)"
    }

    private fun toGroup(
        id: String,
        matchMethod: String,
        fingerprintShort: String,
        refs: List<DupItemRef>,
    ): DupGroup {
        val sorted = refs.sortedWith(
            compareByDescending<DupItemRef> { qualityScore(it) }
                .thenBy { if (it.dateMs > 0L) it.dateMs else Long.MAX_VALUE }
                .thenBy { it.name.length }
                .thenBy { it.key },
        )
        val best = sorted.first()
        val others = sorted.drop(1)
        val members = sorted.mapIndexed { idx, ref ->
            val sc = qualityScore(ref)
            if (idx == 0) {
                DupMember(
                    ref = ref,
                    badge = DupBadge.KEEP,
                    reason = buildKeepReason(best, others),
                    qualityScore = sc,
                )
            } else {
                DupMember(
                    ref = ref,
                    badge = DupBadge.DELETE,
                    reason = buildDeleteReason(ref, best, matchMethod),
                    qualityScore = sc,
                )
            }
        }
        val reclaim = others.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        return DupGroup(
            id = id,
            matchMethod = matchMethod,
            fingerprintShort = fingerprintShort,
            sizeBytes = best.sizeBytes,
            members = members,
            reclaimableBytes = reclaim,
        )
    }

    private fun computeSha256(ctx: Context, item: MediaItem): String? = runCatching {
        val cacheKey = "${item.id}:${item.size}:${item.dateMs}"
        localHashCache[cacheKey]?.let { return@runCatching it }
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var readTotal = 0L
        ctx.contentResolver.openInputStream(item.uri)?.use { stream ->
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
                readTotal += n
            }
        } ?: return@runCatching null
        if (readTotal <= 0L) return@runCatching null
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        localHashCache[cacheKey] = hex
        hex
    }.getOrNull()

    suspend fun analyzeLocal(
        ctx: Context,
        items: List<MediaItem>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): DupAnalysisResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext DupAnalysisResult()
        val bySize = HashMap<Long, MutableList<MediaItem>>()
        for (it in items) {
            if (it.size > 0L) bySize.getOrPut(it.size) { ArrayList() }.add(it)
        }
        val candidates = bySize.values.filter { it.size >= 2 }.flatten()
        if (candidates.isEmpty()) {
            return@withContext DupAnalysisResult(scannedCount = items.size)
        }

        val byHash = HashMap<String, MutableList<DupItemRef>>()
        var hashed = 0
        var unreadable = 0
        val total = candidates.size
        candidates.forEachIndexed { idx, item ->
            val sha = computeSha256(ctx, item)
            if (sha != null) {
                hashed++
                byHash.getOrPut("${item.size}:$sha") { ArrayList() }.add(DupItemRef.Local(item))
            } else {
                unreadable++
                val fallback = "${item.size}:${normalizeBaseName(item.name)}"
                byHash.getOrPut("fallback:$fallback") { ArrayList() }.add(DupItemRef.Local(item))
            }
            if (idx % 3 == 0 || idx == total - 1) {
                onProgress?.invoke(idx + 1, total)
            }
        }

        val groups = byHash.entries
            .filter { it.value.size >= 2 }
            .map { (key, list) ->
                val isFallback = key.startsWith("fallback:")
                val method = if (isFallback) "Ukuran + Metadata" else "SHA-256"
                val fp = if (isFallback) "nama mirip" else key.substringAfter(':').take(10)
                toGroup(
                    id = "local_$key",
                    matchMethod = method,
                    fingerprintShort = fp,
                    refs = list,
                )
            }
            .sortedByDescending { it.reclaimableBytes }

        val note = if (unreadable > 0) "$unreadable file tidak dapat dibaca hash-nya (fallback ukuran + nama)." else null
        DupAnalysisResult(
            groups = groups,
            scannedCount = items.size,
            hashedCount = hashed,
            totalDuplicateFiles = groups.sumOf { (it.members.size - 1).coerceAtLeast(0) },
            totalReclaimableBytes = groups.sumOf { it.reclaimableBytes },
            errorNote = note,
        )
    }

    suspend fun analyzeCloud(items: List<CloudMediaItem>): DupAnalysisResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext DupAnalysisResult()

        val hashGroups = HashMap<String, MutableList<DupItemRef>>()
        val unassigned = ArrayList<CloudMediaItem>()

        // 1. Prioritas utama: gunakan SHA / file_unique_id / MD5 bila tersedia (tanpa download ulang)
        for (it in items) {
            val cleanSha = it.sha.trim().lowercase(Locale.US)
            if (cleanSha.isNotEmpty() && it.sizeBytes > 0L) {
                hashGroups.getOrPut("sha:${it.sizeBytes}:$cleanSha") { ArrayList() }.add(DupItemRef.Cloud(it))
            } else {
                unassigned += it
            }
        }

        val matchedKeys = HashSet<String>()
        val resultGroups = ArrayList<DupGroup>()
        hashGroups.entries.filter { it.value.size >= 2 }.forEach { (key, list) ->
            list.forEach { matchedKeys.add(it.key) }
            val fp = key.substringAfterLast(':').take(10)
            resultGroups += toGroup(
                id = "cloud_$key",
                matchMethod = "ID Unik / Hash",
                fingerprintShort = fp,
                refs = list,
            )
        }

        // 2. Fallback untuk item tanpa hash/ID unik: ukuran sama + MIME + (nama ternormalisasi atau timestamp menit sama)
        val remaining = items.filter { "${it.source.name}:${it.id}" !in matchedKeys && it.sizeBytes > 0L }
        val metaBuckets = HashMap<String, MutableList<DupItemRef>>()
        for (it in remaining) {
            val mimeBase = it.mime.ifBlank { mimeFromName(it.name) }.substringBefore(';').trim().lowercase(Locale.US)
            val normName = normalizeBaseName(it.name)
            val bucketKey = "meta:${it.sizeBytes}:$mimeBase:$normName"
            metaBuckets.getOrPut(bucketKey) { ArrayList() }.add(DupItemRef.Cloud(it))
        }
        val metaMatched = HashSet<String>()
        metaBuckets.entries.filter { it.value.size >= 2 }.forEach { (key, list) ->
            list.forEach { metaMatched.add(it.key) }
            resultGroups += toGroup(
                id = "cloud_$key",
                matchMethod = "Ukuran + Metadata",
                fingerprintShort = list.first().name.take(16),
                refs = list,
            )
        }

        // 3. Fallback tambahan: ukuran sama persis + MIME sama + timestamp dalam menit yang sama (nama berbeda)
        val tsCandidates = remaining.filter { "${it.source.name}:${it.id}" !in metaMatched && it.dateMs > 0L }
        val tsBuckets = HashMap<String, MutableList<DupItemRef>>()
        for (it in tsCandidates) {
            val mimeBase = it.mime.ifBlank { mimeFromName(it.name) }.substringBefore(';').trim().lowercase(Locale.US)
            val minBucket = it.dateMs / 60_000L
            tsBuckets.getOrPut("ts:${it.sizeBytes}:$mimeBase:$minBucket") { ArrayList() }.add(DupItemRef.Cloud(it))
        }
        tsBuckets.entries.filter { it.value.size >= 2 }.forEach { (key, list) ->
            resultGroups += toGroup(
                id = "cloud_$key",
                matchMethod = "Ukuran + Metadata",
                fingerprintShort = "waktu sama",
                refs = list,
            )
        }

        resultGroups.sortByDescending { it.reclaimableBytes }
        DupAnalysisResult(
            groups = resultGroups,
            scannedCount = items.size,
            hashedCount = hashGroups.values.sumOf { it.size },
            totalDuplicateFiles = resultGroups.sumOf { (it.members.size - 1).coerceAtLeast(0) },
            totalReclaimableBytes = resultGroups.sumOf { it.reclaimableBytes },
        )
    }
}
