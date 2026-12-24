package com.nexoracloud.app.data.index

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.location.Geocoder
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognizer
import com.nexoracloud.app.Graph
import com.nexoracloud.app.ai.SmartExclusionEngine
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.util.WakeLockManager
import com.nexoracloud.app.util.WakeReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.sqrt

data class SmartIndexProgress(
    val running: Boolean = false,
    val paused: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentLabel: String = "",
)

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { res -> if (cont.isActive) cont.resume(res) }
    addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
    addOnCanceledListener { if (cont.isActive) cont.cancel() }
}

object SmartGalleryIndexer {
    private const val WORK_NAME = "nexora_smart_gallery_ai_indexer"
    private const val MIN_FACE_PX = 32
    private const val MAX_FACE_YAW_DEG = 42f
    private const val MAX_GEOCODE_CACHE = 400
    private val iso6709Regex = Regex("([+-]\\d+\\.\\d+)([+-]\\d+\\.\\d+)")
    private val geocodeCache = ConcurrentHashMap<String, Pair<String, String>>()
    private val _progress = MutableStateFlow(SmartIndexProgress())
    val progress: StateFlow<SmartIndexProgress> = _progress.asStateFlow()

    fun schedule(ctx: Context, settings: SettingsStore, immediate: Boolean = false) {
        if (!settings.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING)) {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK_NAME)
            _progress.value = _progress.value.copy(running = false, paused = true, currentLabel = "Dijeda")
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(!immediate)
            .build()
        val req = OneTimeWorkRequestBuilder<SmartGalleryWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            WORK_NAME,
            if (immediate) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            req,
        )
    }

    suspend fun runPass(ctx: Context, maxItemsPerRun: Int = 90) = withContext(Dispatchers.IO) {
        val db = Graph.indexDb
        if (!FeatureSwitches.smartGalleryAiIndexing) {
            _progress.value = _progress.value.copy(running = false, paused = true)
            return@withContext
        }

        // 1. Reverse-geocode file Telegram dengan koordinat -latlng[...]- yang belum punya kota
        val pendingGeo = runCatching { db.getItemsWithCoordinatesPendingGeocode(limit = 40) }.getOrDefault(emptyList())
        pendingGeo.forEach { rec ->
            if (!FeatureSwitches.smartGalleryAiIndexing) return@withContext
            val lat = rec.lat
            val lng = rec.lng
            if (lat != null && lng != null) {
                val (city, district) = reverseGeocode(ctx, lat, lng)
                if (city.isNotBlank() || district.isNotBlank()) {
                    db.updateAiEnrichment(rec.itemKey, emptyList(), city, district, lat, lng)
                }
            }
        }

        // 2. Kumpulkan foto, video, audio & dokumen lokal serta cloud cache yang belum di-indeks AI
        val localItems = if (hasMediaAccess(ctx)) runCatching { MediaRepository.load(ctx) }.getOrDefault(emptyList()) else emptyList()
        if (localItems.isNotEmpty()) {
            runCatching { db.upsertLocalItems(localItems) }
        }
        val indexedKeys = runCatching { db.getAiIndexedKeys() }.getOrDefault(emptySet())
        val unindexedLocal = localItems
            .filter { NexoraIndexDb.localItemKey(it.id) !in indexedKeys }
            .sortedByDescending { it.dateMs }
            .take(maxItemsPerRun)

        val cachedCloudCandidates = buildList {
            GallerySource.entries.filter { it != GallerySource.LOCAL }.forEach { src ->
                CloudGalleryStore.stateOf(src).items.forEach { ci ->
                    val file = CloudGalleryStore.offlineCacheFile(ctx, ci).takeIf { it.isFile && it.length() > 0L }
                        ?: ci.localPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
                    if (file != null && NexoraIndexDb.cloudItemKey(src, ci.id) !in indexedKeys) {
                        add(ci to file)
                    }
                }
            }
        }.take(maxItemsPerRun / 2)

        val totalTodo = unindexedLocal.size + cachedCloudCandidates.size
        if (totalTodo == 0) {
            _progress.value = SmartIndexProgress(running = false, paused = false, processed = 0, total = 0, currentLabel = "Semua media sudah terindeks")
            return@withContext
        }

        val labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.65f).build(),
        )
        val faceDetector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build(),
        )
        val textRecognizer = SmartExclusionEngine.createSharedRecognizer()
        val faceDir = File(ctx.filesDir, "smart_faces").apply { mkdirs() }
        val clusters = db.getFaceClusters().toMutableList()
        val settings = SettingsStore.getCached(ctx)
        val facesEnabled = settings.aiFaceEnabled
        var done = 0
        WakeLockManager.acquire(ctx, WakeReason.AI_INDEX, settings)

        try {
            for (m in unindexedLocal) {
                if (!FeatureSwitches.smartGalleryAiIndexing) {
                    _progress.value = SmartIndexProgress(running = false, paused = true, processed = done, total = totalTodo, currentLabel = "Dijeda")
                    return@withContext
                }
                val itemKey = NexoraIndexDb.localItemKey(m.id)
                _progress.value = SmartIndexProgress(running = true, paused = false, processed = done, total = totalTodo, currentLabel = m.name)
                runCatching {
                    when {
                        m.isVideo -> indexLocalVideo(ctx, m, itemKey, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                        m.mime.startsWith("audio/", true) -> indexLocalAudio(ctx, m, itemKey)
                        else -> {
                            val gps = readLocalExifLatLng(ctx, m.uri)
                            val (city, district) = if (gps != null) reverseGeocode(ctx, gps.first, gps.second) else ("" to "")
                            val bmp = decodeScaledLocalBitmap(ctx, m, 640)
                            if (bmp != null) {
                                try {
                                    analyzeBitmap(bmp, itemKey, m.name, gps, city, district, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                                } finally {
                                    if (!bmp.isRecycled) bmp.recycle()
                                }
                            } else {
                                if (city.isNotBlank()) db.updateAiEnrichment(itemKey, emptyList(), city, district, gps?.first, gps?.second)
                                else db.markAiIndexed(itemKey)
                            }
                        }
                    }
                }.onFailure {
                    db.markAiIndexed(itemKey)
                }
                done++
            }

            for ((ci, file) in cachedCloudCandidates) {
                if (!FeatureSwitches.smartGalleryAiIndexing) {
                    _progress.value = SmartIndexProgress(running = false, paused = true, processed = done, total = totalTodo, currentLabel = "Dijeda")
                    return@withContext
                }
                val itemKey = NexoraIndexDb.cloudItemKey(ci.source, ci.id)
                _progress.value = SmartIndexProgress(running = true, paused = false, processed = done, total = totalTodo, currentLabel = ci.name)
                runCatching {
                    val lat = ci.lat
                    val lng = ci.lng
                    val gps = lat?.let { l1 -> lng?.let { l2 -> l1 to l2 } }
                    val (city, district) = if (gps != null) reverseGeocode(ctx, gps.first, gps.second) else ("" to "")
                    when {
                        ci.isVideo -> indexFileVideo(ctx, file, ci.name, itemKey, gps, city, district, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                        ci.isAudio -> indexFileAudio(file, ci.name, itemKey)
                        ci.isDocument || ci.mime.contains("pdf", true) || ci.mime.startsWith("text/", true) ->
                            indexFileDocument(file, ci.name, ci.mime, itemKey, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                        else -> {
                            val bmp = decodeScaledFileBitmap(file, 640)
                            if (bmp != null) {
                                try {
                                    analyzeBitmap(bmp, itemKey, ci.name, gps, city, district, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                                } finally {
                                    if (!bmp.isRecycled) bmp.recycle()
                                }
                            } else {
                                db.markAiIndexed(itemKey)
                            }
                        }
                    }
                }.onFailure {
                    db.markAiIndexed(itemKey)
                }
                done++
            }
        } finally {
            runCatching { labeler.close() }
            runCatching { faceDetector.close() }
            runCatching { textRecognizer.close() }
            WakeLockManager.release(ctx, WakeReason.AI_INDEX, settings)
        }

        _progress.value = SmartIndexProgress(running = false, paused = false, processed = done, total = totalTodo, currentLabel = "Selesai ($done media)")
    }

    private suspend fun analyzeBitmap(
        bmp: Bitmap,
        itemKey: String,
        itemName: String,
        gps: Pair<Double, Double>?,
        city: String,
        district: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        textRecognizer: TextRecognizer,
        facesEnabled: Boolean,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val db = Graph.indexDb
        val input = InputImage.fromBitmap(bmp, 0)

        // Jalankan ImageLabeler, OCR, FaceDetector, dan warna dominan secara paralel di atas satu InputImage
        val (labels, ocrText, colorName, faces) = coroutineScope {
            val labelsDef = async {
                runCatching { labeler.process(input).awaitTask() }.getOrDefault(emptyList())
            }
            val ocrDef = async {
                runCatching { SmartExclusionEngine.extractOcrFromBitmap(bmp, textRecognizer) }.getOrDefault("")
            }
            val colorDef = async { extractDominantColorName(bmp) }
            val facesDef = async {
                if (facesEnabled) {
                    runCatching { faceDetector.process(input).awaitTask() }.getOrDefault(emptyList())
                } else emptyList()
            }
            Quad(labelsDef.await(), ocrDef.await(), colorDef.await(), facesDef.await())
        }

        val translatedTags = labels
            .filter { it.confidence >= 0.65f }
            .take(8)
            .map { lbl ->
                val (enKey, terms, _) = BilingualLabelDictionary.translate(lbl.text)
                Triple(enKey, terms, lbl.confidence)
            }
        db.updateAiEnrichment(itemKey, translatedTags, city, district, gps?.first, gps?.second)

        val tagsText = translatedTags.joinToString(", ") { it.second }
        val isSensitive = SmartExclusionEngine.detectSensitiveReason(
            name = itemName,
            ocrText = ocrText,
            tags = tagsText,
            identityType = "",
        ) != null
        runCatching { db.updateOcrAndColor(itemKey, ocrText, colorName, isSensitive) }

        if (!facesEnabled || faces.isEmpty()) return
        faces.take(6).forEach { face ->
            if (face.boundingBox.width() < MIN_FACE_PX ||
                face.boundingBox.height() < MIN_FACE_PX ||
                abs(face.headEulerAngleY) > MAX_FACE_YAW_DEG
            ) return@forEach
            val vec = extractFaceSignature(bmp, face)
            val matchedIndex = findBestClusterIndex(clusters, vec)
            val matched = if (matchedIndex >= 0) clusters[matchedIndex] else null
            val clusterId = matched?.clusterId ?: "face_${UUID.randomUUID().toString().take(8)}"
            val defaultName = matched?.displayName ?: "Orang #${clusters.size + 1}"
            val avatarFile = File(faceDir, "$clusterId.jpg")
            if (!avatarFile.isFile) {
                saveCroppedFaceAvatar(bmp, face.boundingBox, avatarFile)
            }
            val bounds = "${face.boundingBox.left},${face.boundingBox.top},${face.boundingBox.right},${face.boundingBox.bottom}"
            db.upsertFaceDetection(
                itemKey = itemKey,
                clusterId = clusterId,
                defaultName = defaultName,
                avatarPath = avatarFile.absolutePath,
                featureVec = vec,
                boundsJson = bounds,
            )
            if (matched == null) {
                clusters += FaceClusterRecord(
                    clusterId = clusterId,
                    displayName = defaultName,
                    avatarPath = avatarFile.absolutePath,
                    featureVec = vec,
                    sampleCount = 1,
                    itemKeys = listOf(itemKey),
                )
            } else {
                val updatedVec = blendNormalizedCentroid(matched.featureVec, vec, matched.sampleCount)
                val updatedKeys = if (itemKey in matched.itemKeys) matched.itemKeys else matched.itemKeys + itemKey
                clusters[matchedIndex] = matched.copy(
                    featureVec = updatedVec,
                    sampleCount = matched.sampleCount + 1,
                    itemKeys = updatedKeys,
                )
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun findBestClusterIndex(clusters: List<FaceClusterRecord>, vec: FloatArray): Int {
        var bestIdx = -1
        var bestSim = 0.84f
        for (i in clusters.indices) {
            val c = clusters[i]
            if (c.featureVec.size != vec.size) continue
            val sim = cosineSimilarity(c.featureVec, vec)
            if (sim >= bestSim) {
                bestSim = sim
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun blendNormalizedCentroid(existing: FloatArray, incoming: FloatArray, prevCount: Int): FloatArray {
        val wOld = prevCount.coerceIn(1, 12).toFloat()
        val out = FloatArray(existing.size)
        var normSq = 0f
        for (i in existing.indices) {
            val v = (existing[i] * wOld + incoming[i]) / (wOld + 1f)
            out[i] = v
            normSq += v * v
        }
        val norm = sqrt(normSq).coerceAtLeast(1e-6f)
        for (i in out.indices) out[i] /= norm
        return out
    }



    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom > 1e-6f) dot / denom else 0f
    }

    /**
     * Vektor fitur wajah ringan 26 dimensi (landmark simetris ternormalisasi + grid luminans 3x3 + grid chroma/warmth 3x3).
     * Lebih tahan terhadap perubahan pencahayaan & sudut dibanding 14 dimensi awal.
     */
    private fun extractFaceSignature(bmp: Bitmap, face: Face): FloatArray {
        val box = face.boundingBox
        val bw = box.width().toFloat().coerceAtLeast(1f)
        val bh = box.height().toFloat().coerceAtLeast(1f)
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position

        val vec = FloatArray(26)
        vec[0] = (bw / bh).coerceIn(0.4f, 1.8f)
        vec[1] = if (leftEye != null && rightEye != null) kotlin.math.abs(rightEye.x - leftEye.x) / bw else 0.35f
        vec[2] = if (leftEye != null && nose != null) kotlin.math.abs(nose.y - leftEye.y) / bh else 0.25f
        vec[3] = if (mouthLeft != null && mouthRight != null) kotlin.math.abs(mouthRight.x - mouthLeft.x) / bw else 0.36f
        vec[4] = if (nose != null && mouthLeft != null) kotlin.math.abs(mouthLeft.y - nose.y) / bh else 0.20f
        vec[5] = if (leftCheek != null && rightCheek != null) kotlin.math.abs(rightCheek.x - leftCheek.x) / bw else 0.68f
        vec[6] = ((face.headEulerAngleY.coerceIn(-45f, 45f)) / 90f) + 0.5f
        vec[7] = if (leftEye != null && rightEye != null && mouthLeft != null && mouthRight != null) {
            val eyeMidY = (leftEye.y + rightEye.y) * 0.5f
            val mouthMidY = (mouthLeft.y + mouthRight.y) * 0.5f
            kotlin.math.abs(mouthMidY - eyeMidY) / bh
        } else 0.42f

        val grid = ThumbnailUtils.extractThumbnail(
            cropSafe(bmp, box),
            3,
            3,
            ThumbnailUtils.OPTIONS_RECYCLE_INPUT,
        )
        if (grid != null) {
            var idxLum = 8
            var idxChroma = 17
            for (y in 0 until 3) {
                for (x in 0 until 3) {
                    val p = grid.getPixel(x, y)
                    val r = ((p shr 16) and 0xFF) / 255f
                    val g = ((p shr 8) and 0xFF) / 255f
                    val b = (p and 0xFF) / 255f
                    val lum = r * 0.299f + g * 0.587f + b * 0.114f
                    val warmth = (r - b) * 0.5f + 0.5f
                    vec[idxLum++] = lum
                    vec[idxChroma++] = warmth
                }
            }
            if (!grid.isRecycled) grid.recycle()
        }
        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    /** Ekstrak nama warna dominan dalam bahasa Indonesia untuk pencarian warna. */
    private fun extractDominantColorName(bmp: Bitmap): String = runCatching {
        val sample = Bitmap.createScaledBitmap(bmp, 16, 16, false)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        val total = sample.width * sample.height
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val p = sample.getPixel(x, y)
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
        }
        if (sample !== bmp && !sample.isRecycled) sample.recycle()
        val r = (rSum / total).toInt()
        val g = (gSum / total).toInt()
        val b = (bSum / total).toInt()
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV(r, g, b, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val v = hsv[2]
        when {
            v < 0.20f -> "hitam"
            sat < 0.14f && v > 0.80f -> "putih"
            sat < 0.18f -> "abu"
            hue < 18f || hue >= 342f -> "merah"
            hue < 42f -> if (v < 0.55f) "coklat" else "oranye"
            hue < 68f -> "kuning"
            hue < 165f -> "hijau"
            hue < 250f -> "biru"
            hue < 305f -> "ungu"
            else -> "pink"
        }
    }.getOrDefault("")

    /**
     * Daftarkan atau perbarui identitas wajah langsung dari lampiran foto / URI media lokal
     * (dipanggil oleh tool Function Calling `register_face_identity`).
     */
    suspend fun registerFaceIdentity(
        ctx: Context,
        uri: Uri,
        itemKey: String,
        personName: String,
        mergeSimilar: Boolean = true,
    ): Result<Pair<String, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = personName.trim()
            require(cleanName.isNotEmpty()) { "Nama identitas tidak boleh kosong." }
            val bmp = run {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var s = 1
                while (opts.outWidth / (s * 2) >= 720 || opts.outHeight / (s * 2) >= 720) s *= 2
                val decoded = ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
                }
                val orientation = readExifOrientation(ctx, uri)
                decoded?.let { applyExifOrientation(it, orientation) }
            } ?: error("Gagal membaca gambar untuk deteksi wajah.")

            val detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .build(),
            )
            try {
                val faces = detector.process(InputImage.fromBitmap(bmp, 0)).awaitTask()
                val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    ?: error("Tidak ada wajah yang terdeteksi jelas di foto ini.")

                val vec = extractFaceSignature(bmp, primaryFace)
                val db = Graph.indexDb
                val clusters = db.getFaceClusters()
                val existingNamed = clusters.firstOrNull { it.displayName.equals(cleanName, ignoreCase = true) }
                val similarClusters = clusters.filter {
                    it.featureVec.size == vec.size && cosineSimilarity(it.featureVec, vec) >= 0.80f
                }

                val targetClusterId = existingNamed?.clusterId
                    ?: similarClusters.firstOrNull()?.clusterId
                    ?: "face_${UUID.randomUUID().toString().take(8)}"

                val faceDir = File(ctx.filesDir, "smart_faces").apply { mkdirs() }
                val avatarFile = File(faceDir, "$targetClusterId.jpg")
                saveCroppedFaceAvatar(bmp, primaryFace.boundingBox, avatarFile)

                val bounds = "${primaryFace.boundingBox.left},${primaryFace.boundingBox.top},${primaryFace.boundingBox.right},${primaryFace.boundingBox.bottom}"
                db.upsertFaceDetection(
                    itemKey = itemKey,
                    clusterId = targetClusterId,
                    defaultName = cleanName,
                    avatarPath = avatarFile.absolutePath,
                    featureVec = vec,
                    boundsJson = bounds,
                )
                db.renameFaceCluster(targetClusterId, cleanName)

                if (mergeSimilar) {
                    val mergeIds = similarClusters.map { it.clusterId }.filter { it != targetClusterId }
                    if (mergeIds.isNotEmpty()) {
                        db.mergeFaceClustersInto(targetClusterId, mergeIds)
                    }
                }
                val finalCount = db.getFaceClusters()
                    .firstOrNull { it.clusterId == targetClusterId }
                    ?.sampleCount ?: 1
                cleanName to finalCount
            } finally {
                runCatching { detector.close() }
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    private fun cropSafe(bmp: Bitmap, box: Rect): Bitmap {
        val l = box.left.coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
        val t = box.top.coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
        val r = box.right.coerceIn(l + 1, bmp.width)
        val b = box.bottom.coerceIn(t + 1, bmp.height)
        return Bitmap.createBitmap(bmp, l, t, (r - l).coerceAtLeast(1), (b - t).coerceAtLeast(1))
    }

    private fun saveCroppedFaceAvatar(bmp: Bitmap, box: Rect, dest: File) {
        runCatching {
            val padX = (box.width() * 0.2f).toInt()
            val padY = (box.height() * 0.2f).toInt()
            val expanded = Rect(box.left - padX, box.top - padY, box.right + padX, box.bottom + padY)
            val cropped = cropSafe(bmp, expanded)
            val scaled = Bitmap.createScaledBitmap(cropped, 160, 160, true)
            if (scaled !== cropped && !cropped.isRecycled) cropped.recycle()
            FileOutputStream(dest).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 86, out) }
            if (!scaled.isRecycled) scaled.recycle()
        }
    }

    private suspend fun indexLocalVideo(
        ctx: Context,
        m: MediaItem,
        itemKey: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        textRecognizer: TextRecognizer,
        facesEnabled: Boolean,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, m.uri)
            indexVideoViaRetriever(ctx, mmr, m.name, itemKey, null, "", "", labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private suspend fun indexFileVideo(
        ctx: Context,
        file: File,
        name: String,
        itemKey: String,
        gps: Pair<Double, Double>?,
        city: String,
        district: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        textRecognizer: TextRecognizer,
        facesEnabled: Boolean,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            indexVideoViaRetriever(ctx, mmr, name, itemKey, gps, city, district, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private suspend fun indexVideoViaRetriever(
        ctx: Context,
        mmr: MediaMetadataRetriever,
        name: String,
        itemKey: String,
        presetGps: Pair<Double, Double>?,
        presetCity: String,
        presetDistrict: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        textRecognizer: TextRecognizer,
        facesEnabled: Boolean,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val db = Graph.indexDb
        val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val locStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
        val parsedGps = presetGps ?: parseIso6709Location(locStr)
        val (city, district) = if (presetCity.isNotBlank()) (presetCity to presetDistrict)
        else if (parsedGps != null) reverseGeocode(ctx, parsedGps.first, parsedGps.second) else ("" to "")

        val frameTimesUs = if (durMs > 2000L) listOf(durMs * 250L, durMs * 650L) else listOf(0L)
        var indexedAnyFrame = false
        for ((idx, tUs) in frameTimesUs.withIndex()) {
            val rawFrame = runCatching {
                mmr.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull() ?: continue
            val scaled = scaleDownBitmap(rawFrame, 640)
            try {
                if (idx == 0) {
                    analyzeBitmap(scaled, itemKey, name, parsedGps, city, district, labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                } else {
                    val extraLabels = runCatching {
                        labeler.process(InputImage.fromBitmap(scaled, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                        .filter { it.confidence >= 0.65f }
                        .take(4)
                        .map { lbl ->
                            val (enKey, terms, _) = BilingualLabelDictionary.translate(lbl.text)
                            Triple(enKey, terms, lbl.confidence)
                        }
                    if (extraLabels.isNotEmpty()) {
                        db.updateAiEnrichment(itemKey, extraLabels, city, district, parsedGps?.first, parsedGps?.second)
                    }
                }
                indexedAnyFrame = true
            } finally {
                if (!scaled.isRecycled) scaled.recycle()
                if (rawFrame !== scaled && !rawFrame.isRecycled) rawFrame.recycle()
            }
        }
        if (!indexedAnyFrame) {
            db.updateCloudAiAnalysis(
                itemKey = itemKey,
                summary = "Video (${durMs / 1000}s): $name",
                identityType = "none",
                identityHighlights = "",
                suggestedFilename = name,
                suggestedFolder = "Video",
                tags = listOf("video"),
                mediaKind = "video",
                durationMs = durMs,
            )
        }
    }

    private fun indexLocalAudio(ctx: Context, m: MediaItem, itemKey: String) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, m.uri)
            saveAudioMetadataIndex(mmr, m.name, itemKey, m.durationMs)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun indexFileAudio(file: File, name: String, itemKey: String) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            saveAudioMetadataIndex(mmr, name, itemKey, 0L)
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun saveAudioMetadataIndex(mmr: MediaMetadataRetriever, name: String, itemKey: String, fallbackDur: Long) {
        val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
        val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
        val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
        val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: fallbackDur
        val summary = buildString {
            append("Audio ")
            if (title.isNotBlank()) append("\"$title\" ")
            if (artist.isNotBlank()) append("oleh $artist ")
            if (album.isNotBlank()) append("($album) ")
            if (dur > 0L) append("• ${dur / 1000} detik")
        }.trim()
        val tags = listOfNotNull("audio", "suara", title.takeIf { it.isNotBlank() }, artist.takeIf { it.isNotBlank() }, album.takeIf { it.isNotBlank() })
        Graph.indexDb.updateCloudAiAnalysis(
            itemKey = itemKey,
            summary = summary,
            identityType = "none",
            identityHighlights = "",
            suggestedFilename = name,
            suggestedFolder = "Audio",
            tags = tags,
            transcriptExcerpt = listOf(title, artist, album).filter { it.isNotBlank() }.joinToString(" • "),
            mediaKind = "audio",
            durationMs = dur,
        )
    }

    private suspend fun indexFileDocument(
        file: File,
        name: String,
        mime: String,
        itemKey: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        textRecognizer: TextRecognizer,
        facesEnabled: Boolean,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val db = Graph.indexDb
        val lower = name.lowercase(Locale.ROOT)
        if (lower.endsWith(".pdf") || mime.contains("pdf", true)) {
            val rendered = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val pages = renderer.pageCount
                        if (pages > 0) {
                            renderer.openPage(0).use { page ->
                                val scale = (640f / maxOf(page.width, page.height).coerceAtLeast(1)).coerceAtMost(2f)
                                val w = (page.width * scale).toInt().coerceAtLeast(120)
                                val h = (page.height * scale).toInt().coerceAtLeast(120)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                pages to bmp
                            }
                        } else 0 to null
                    }
                }
            }.getOrNull()
            val pages = rendered?.first ?: 0
            val bmp = rendered?.second
            if (bmp != null) {
                try {
                    analyzeBitmap(bmp, itemKey, name, null, "", "", labeler, faceDetector, textRecognizer, facesEnabled, faceDir, clusters)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            db.updateCloudAiAnalysis(
                itemKey = itemKey,
                summary = "Dokumen PDF ($pages halaman): $name",
                identityType = "dokumen",
                identityHighlights = "",
                suggestedFilename = name,
                suggestedFolder = "Dokumen PDF",
                tags = listOf("pdf", "dokumen", "document"),
                mediaKind = "document",
            )
            return
        }

        val isText = mime.startsWith("text/", true) ||
            lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".json") ||
            lower.endsWith(".csv") || lower.endsWith(".xml") || lower.endsWith(".log")
        val snippet = if (isText) {
            runCatching { file.bufferedReader().use { r -> CharArray(600).let { buf -> val n = r.read(buf); if (n > 0) String(buf, 0, n).trim() else "" } } }.getOrDefault("")
        } else ""
        db.updateCloudAiAnalysis(
            itemKey = itemKey,
            summary = if (snippet.isNotBlank()) "Berkas teks $name: ${snippet.take(140)}" else "Dokumen/Berkas $name",
            identityType = "dokumen",
            identityHighlights = snippet.take(160),
            suggestedFilename = name,
            suggestedFolder = "Dokumen",
            tags = listOf("dokumen", "file"),
            transcriptExcerpt = snippet.take(400),
            mediaKind = "document",
        )
    }

    private fun scaleDownBitmap(src: Bitmap, maxPx: Int): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= maxPx || m <= 0) return src
        val ratio = maxPx.toFloat() / m.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null
        val m = iso6709Regex.find(raw) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return lat to lng
    }

    private fun decodeScaledLocalBitmap(ctx: Context, item: MediaItem, maxPx: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { ctx.contentResolver.loadThumbnail(item.uri, Size(maxPx, maxPx), null) }.getOrNull()
        } else null
            ?: run {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var s = 1
                while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
                val decoded = ctx.contentResolver.openInputStream(item.uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = s })
                }
                val orientation = readExifOrientation(ctx, item.uri)
                decoded?.let { applyExifOrientation(it, orientation) }
            }
    }.getOrNull()

    private fun decodeScaledFileBitmap(file: File, maxPx: Int): Bitmap? = runCatching {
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
    }.getOrNull()

    private fun readExifOrientation(ctx: Context, uri: Uri): Int = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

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

    private fun readLocalExifLatLng(ctx: Context, uri: Uri): Pair<Double, Double>? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            exif.latLong?.let { it[0] to it[1] }
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun reverseGeocode(ctx: Context, lat: Double, lng: Double): Pair<String, String> {
        val cacheKey = String.format(Locale.US, "%.3f,%.3f", lat, lng)
        geocodeCache[cacheKey]?.let { return it }
        val result = runCatching {
            if (!Geocoder.isPresent()) return@runCatching "" to ""
            val geo = Geocoder(ctx, Locale("id", "ID"))
            val list = geo.getFromLocation(lat, lng, 1)
            val addr = list?.firstOrNull() ?: return@runCatching "" to ""
            val city = (addr.locality ?: addr.subAdminArea ?: addr.adminArea).orEmpty()
            val dist = (addr.subLocality ?: "").orEmpty()
            city to dist
        }.getOrDefault("" to "")
        if (result.first.isNotBlank() || result.second.isNotBlank()) {
            if (geocodeCache.size >= MAX_GEOCODE_CACHE) geocodeCache.clear()
            geocodeCache[cacheKey] = result
        }
        return result
    }
}
