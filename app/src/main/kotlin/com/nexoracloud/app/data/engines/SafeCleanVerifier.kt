package com.nexoracloud.app.data.engines

import java.util.Collections
import java.util.WeakHashMap

/**
 * Port 1:1 dari `src/safeCleanVerifier.ts`.
 * Hapus lokal anti-korup:
 * - Validasi eksistensi, ukuran non-nol, kecocokan byte, SHA-256 cloud (SELALU dibaca ulang!), dan magic bytes.
 * - Hanya vonis yang diterbitkan modul ini (WeakSet) yang boleh dipakai untuk menghapus.
 * - Setiap file diverifikasi ULANG tepat sebelum dihapus.
 */
object SafeCleanVerifier {
    private data class Sig(val offset: Int, val hex: String)

    private val ZIP_SIG = listOf(Sig(0, "504b0304"), Sig(0, "504b0506"))
    private val FTYP_SIG = listOf(Sig(4, "66747970"))

    private val MAGIC: Map<String, List<Sig>> = mapOf(
        "jpg" to listOf(Sig(0, "ffd8ff")),
        "jpeg" to listOf(Sig(0, "ffd8ff")),
        "png" to listOf(Sig(0, "89504e470d0a1a0a")),
        "gif" to listOf(Sig(0, "47494638")),
        "webp" to listOf(Sig(8, "57454250")),
        "bmp" to listOf(Sig(0, "424d")),
        "pdf" to listOf(Sig(0, "25504446")),
        "zip" to ZIP_SIG,
        "apk" to ZIP_SIG,
        "docx" to ZIP_SIG,
        "xlsx" to ZIP_SIG,
        "pptx" to ZIP_SIG,
        "mp4" to FTYP_SIG,
        "m4a" to FTYP_SIG,
        "mov" to FTYP_SIG + listOf(Sig(4, "6d6f6f76"), Sig(4, "6d646174")),
        "heic" to FTYP_SIG,
        "heif" to FTYP_SIG,
        "avif" to FTYP_SIG,
        "mp3" to listOf(Sig(0, "494433"), Sig(0, "fffb"), Sig(0, "fff3"), Sig(0, "fff2")),
        "mkv" to listOf(Sig(0, "1a45dfa3")),
        "webm" to listOf(Sig(0, "1a45dfa3")),
        "flac" to listOf(Sig(0, "664c6143")),
        "ogg" to listOf(Sig(0, "4f676753")),
        "wav" to listOf(Sig(8, "57415645")),
        "rar" to listOf(Sig(0, "526172211a07")),
        "7z" to listOf(Sig(0, "377abcaf271c")),
        "gz" to listOf(Sig(0, "1f8b")),
    )

    fun headerValid(path: String, head: ByteArray): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        val sig = MAGIC[ext] ?: return head.isNotEmpty()
        val hex = head.toHexLower()
        return sig.any { s ->
            val start = s.offset * 2
            hex.length >= start + s.hex.length && hex.startsWith(s.hex, startIndex = start)
        }
    }

    data class CleanCandidate(
        val local: FileEntry,
        val cloud: RecordSource,
    )

    /** Hanya vonis yang diterbitkan modul ini yang boleh dipakai untuk menghapus. */
    private val issued: MutableSet<VerificationResult> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    fun isIssued(result: VerificationResult): Boolean = issued.contains(result)

    suspend fun verifyOne(
        adapters: AdapterMap,
        candidate: CleanCandidate,
        ctl: TaskControl = TaskControl(),
    ): VerificationResult {
        fun fail(code: VerificationFailure, detail: String): VerificationResult = VerificationResult(
            local = candidate.local,
            cloud = candidate.cloud,
            status = VerificationStatus.CLOUD_PROBLEM,
            locked = true,
            label = VerificationResult.LABEL_PROBLEM,
            failure = code,
            detail = detail,
            checkedAt = System.currentTimeMillis(),
        )
        return try {
            ctl.checkpoint()
            val localAdapter = adapters[candidate.local.provider]
            val cloudAdapter = adapters[candidate.cloud.provider]
            if (localAdapter == null || cloudAdapter == null) {
                return fail(VerificationFailure.READ_ERROR, "Adapter penyimpanan belum aktif")
            }
            if (!candidate.local.provider.isLocal || candidate.cloud.provider.isLocal) {
                return fail(VerificationFailure.SAME_LOCATION, "Butuh satu file lokal dan satu salinan di cloud")
            }
            if (localAdapter.stat(candidate.local.path, ctl) == null) {
                return fail(VerificationFailure.LOCAL_MISSING, "File lokal tidak ditemukan")
            }
            val remote = cloudAdapter.stat(candidate.cloud.path, ctl)
                ?: return fail(VerificationFailure.CLOUD_MISSING, "File tidak ditemukan di cloud")

            val localDigest = digestFile(localAdapter, candidate.local.path, ctl)
            if (localDigest.size == 0L || remote.size == 0L) {
                return fail(VerificationFailure.ZERO_BYTE, "File berukuran 0 byte")
            }
            if (remote.size != localDigest.size) {
                return fail(
                    VerificationFailure.SIZE_MISMATCH,
                    "Lokal ${localDigest.size} B, cloud ${remote.size} B",
                )
            }
            // Isi cloud selalu dibaca ulang: checksum metadata saja tidak membuktikan file bisa diunduh.
            val cloudDigest = digestFile(cloudAdapter, candidate.cloud.path, ctl)
            if (cloudDigest.size != localDigest.size) {
                return fail(VerificationFailure.SIZE_MISMATCH, "Unduhan cloud hanya ${cloudDigest.size} B")
            }
            if (cloudDigest.sha256 != localDigest.sha256 ||
                (remote.sha256 != null && remote.sha256.lowercase() != localDigest.sha256)
            ) {
                return fail(VerificationFailure.HASH_MISMATCH, "SHA-256 tidak cocok antara lokal dan cloud")
            }
            if (!headerValid(candidate.local.path, localDigest.head) ||
                !headerValid(candidate.cloud.path, cloudDigest.head)
            ) {
                return fail(VerificationFailure.BAD_HEADER, "Header magic bytes tidak sesuai ekstensinya")
            }
            val ok = VerificationResult(
                local = candidate.local,
                cloud = candidate.cloud,
                status = VerificationStatus.VERIFIED,
                locked = false,
                label = VerificationResult.LABEL_VERIFIED,
                sha256 = localDigest.sha256,
                checkedAt = System.currentTimeMillis(),
            )
            issued.add(ok)
            ok
        } catch (t: Throwable) {
            if (t.isEngineAbort() || ctl.aborted) throw t
            fail(VerificationFailure.READ_ERROR, t.shortMsg())
        }
    }

    suspend fun verifyBatch(
        adapters: AdapterMap,
        items: List<CleanCandidate>,
        ctl: TaskControl,
        concurrency: Int = 2,
        onResult: ((VerificationResult) -> Unit)? = null,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): List<VerificationResult> {
        val out = arrayOfNulls<VerificationResult>(items.size)
        val indexed = items.mapIndexed { idx, c -> idx to c }
        runQueue(
            items = indexed,
            ctl = ctl,
            concurrency = concurrency,
            onProgress = onProgress,
        ) { (idx, candidate) ->
            val res = verifyOne(adapters, candidate, ctl)
            out[idx] = res
            onResult?.invoke(res)
        }
        return out.filterNotNull()
    }

    data class DeleteVerifiedResult(
        val deleted: List<String>,
        val refused: List<VerificationResult>,
        val failures: List<EngineFailure>,
    )

    /**
     * Hapus file lokal. Panggil hanya setelah pengguna mengonfirmasi di modal preview.
     * Setiap file diverifikasi ULANG tepat sebelum dihapus.
     */
    suspend fun deleteVerified(
        adapters: AdapterMap,
        results: List<VerificationResult>,
        ctl: TaskControl,
    ): DeleteVerifiedResult {
        val deleted = ArrayList<String>()
        val refused = ArrayList<VerificationResult>()
        val failures = ArrayList<EngineFailure>()
        runQueue(
            items = results,
            ctl = ctl,
            concurrency = 1,
            onError = { r, err ->
                failures += EngineFailure(r.local.provider, r.local.path, err.shortMsg())
            },
        ) { r ->
            if (!issued.contains(r) || r.locked || r.status != VerificationStatus.VERIFIED) {
                refused += r
                return@runQueue
            }
            val fresh = verifyOne(adapters, CleanCandidate(r.local, r.cloud), ctl)
            if (fresh.status != VerificationStatus.VERIFIED || fresh.sha256 != r.sha256) {
                refused += fresh
                return@runQueue
            }
            ctl.checkpoint()
            val localAdapter = adapters[r.local.provider]
                ?: throw IllegalStateException("Adapter lokal ${r.local.provider.key} belum aktif")
            localAdapter.delete(r.local.path, ctl)
            issued.remove(r)
            issued.remove(fresh)
            deleted += r.local.path
        }
        return DeleteVerifiedResult(deleted, refused, failures)
    }
}
