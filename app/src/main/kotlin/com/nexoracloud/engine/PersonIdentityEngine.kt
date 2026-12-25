package com.nexoracloud.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed class PersonLookup {
    data class Known(val personId: String, val name: String, val refCount: Int) : PersonLookup()
    data class NeedReference(val name: String, val message: String) : PersonLookup()
}

data class PersonMatch(
    val file: MediaFile,
    val score: Float,
    val reason: String,
)

/**
 * Identitas wajah gallery-wide.
 *
 * - enroll(name, uri): simpan referensi orang
 * - findPerson(name, candidates): cocokkan ke seluruh galeri (Gemini Vision)
 * - scanUnknownFaces(all): klaster wajah yang belum punya nama
 * - labelCluster(clusterId, name): beri nama klaster → jadi orang dikenal
 *
 * Referensi & indeks hanya di perangkat (filesDir).
 */
class PersonIdentityEngine(
    context: Context,
    private val gemini: GeminiClient,
    private val config: () -> AiProviderConfig,
) {
    private val ctx = context.applicationContext
    private val peopleStore = File(ctx.filesDir, "nexora_persons.json")
    private val faceIndexStore = File(ctx.filesDir, "nexora_face_index.json")
    private val refDir = File(ctx.filesDir, "nexora_person_refs").also { it.mkdirs() }
    private val cropDir = File(ctx.filesDir, "nexora_face_crops").also { it.mkdirs() }

    private val people: JSONObject by lazy {
        runCatching { JSONObject(peopleStore.readText()) }.getOrDefault(JSONObject())
    }
    private val faceIndex: JSONObject by lazy {
        runCatching { JSONObject(faceIndexStore.readText()) }.getOrDefault(JSONObject())
    }

    @Synchronized private fun savePeople() {
        val tmp = File(peopleStore.path + ".tmp")
        tmp.writeText(people.toString())
        if (!tmp.renameTo(peopleStore)) {
            peopleStore.writeText(people.toString())
            tmp.delete()
        }
    }

    @Synchronized private fun saveIndex() {
        val tmp = File(faceIndexStore.path + ".tmp")
        tmp.writeText(faceIndex.toString())
        if (!tmp.renameTo(faceIndexStore)) {
            faceIndexStore.writeText(faceIndex.toString())
            tmp.delete()
        }
    }

    fun knownNames(): Set<String> = synchronized(this) {
        buildSet {
            val k = people.keys()
            while (k.hasNext()) {
                val id = k.next()
                val display = people.optJSONObject(id)?.optString("display", id).orEmpty()
                add(display.ifBlank { id })
            }
        }
    }

    fun knownPeopleDetailed(): List<Pair<String, Int>> = synchronized(this) {
        val out = mutableListOf<Pair<String, Int>>()
        val keys = people.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val o = people.getJSONObject(id)
            out += o.optString("display", id) to (o.optJSONArray("refs")?.length() ?: 0)
        }
        out.sortedBy { it.first.lowercase() }
    }

    fun lookup(name: String): PersonLookup {
        val key = normalize(name)
        if (key.isBlank()) return PersonLookup.NeedReference(name, "Sebutkan nama orangnya.")
        synchronized(this) {
            if (people.has(key)) {
                val o = people.getJSONObject(key)
                return PersonLookup.Known(key, o.optString("display", name), o.optJSONArray("refs")?.length() ?: 0)
            }
            val keys = people.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val o = people.getJSONObject(id)
                if (o.optString("display").equals(name, true)) {
                    return PersonLookup.Known(id, o.optString("display"), o.optJSONArray("refs")?.length() ?: 0)
                }
            }
        }
        return PersonLookup.NeedReference(
            name,
            "Aku belum kenal wajah \"$name\". Kirim 1–3 foto jelas wajahnya (atau label klaster wajah yang sudah discan), lalu ulangi perintahmu.",
        )
    }

    suspend fun enroll(name: String, photoUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val key = normalize(name)
            if (key.isBlank()) throw ActionError.InvalidRequest("Nama kosong")
            val faces = detectFaces(photoUri)
            if (faces.isEmpty()) throw ActionError.InvalidRequest("Tidak ada wajah di foto. Kirim foto wajah yang jelas.")
            val jpeg = compress(photoUri, 640) ?: throw ActionError.Io("Gagal baca foto")
            val refFile = File(refDir, "${key}_${System.currentTimeMillis()}.jpg")
            refFile.writeBytes(jpeg)
            synchronized(this@PersonIdentityEngine) {
                val obj = people.optJSONObject(key) ?: JSONObject().put("display", name.trim())
                val refs = obj.optJSONArray("refs") ?: JSONArray()
                refs.put(refFile.name)
                obj.put("refs", refs).put("display", name.trim())
                people.put(key, obj)
                savePeople()
                Result.success(refs.length())
            }
        } catch (e: ActionError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ActionError.Io(e.message ?: "enroll gagal"))
        }
    }

    /** Beri nama pada klaster hasil scanUnknownFaces. */
    suspend fun labelCluster(clusterId: String, name: String): Result<Int> = withContext(Dispatchers.IO) {
        val cluster = synchronized(this@PersonIdentityEngine) {
            faceIndex.optJSONObject("clusters")?.optJSONObject(clusterId)
        } ?: return@withContext Result.failure(ActionError.FileNotFound("Klaster $clusterId tidak ada"))
        val samples = cluster.optJSONArray("crops") ?: JSONArray()
        var count = 0
        for (i in 0 until samples.length()) {
            val cropName = samples.getString(i)
            val f = File(cropDir, cropName)
            if (f.exists()) {
                enroll(name, Uri.fromFile(f)).getOrNull()?.let { count = it }
            }
        }
        synchronized(this@PersonIdentityEngine) {
            cluster.put("label", name.trim())
            faceIndex.optJSONObject("clusters")?.put(clusterId, cluster)
            saveIndex()
        }
        Result.success(count)
    }

    suspend fun removePerson(name: String): Boolean = withContext(Dispatchers.IO) {
        val key = normalize(name)
        synchronized(this@PersonIdentityEngine) {
            val obj = people.optJSONObject(key) ?: run {
                val keys = people.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    if (people.getJSONObject(id).optString("display").equals(name, true)) {
                        val o = people.optJSONObject(id)
                        val refs = o?.optJSONArray("refs")
                        if (refs != null) for (i in 0 until refs.length()) File(refDir, refs.getString(i)).delete()
                        people.remove(id)
                        savePeople()
                        return@withContext true
                    }
                }
                return@withContext false
            }
            val refs = obj.optJSONArray("refs")
            if (refs != null) for (i in 0 until refs.length()) File(refDir, refs.getString(i)).delete()
            people.remove(key)
            savePeople()
            true
        }
    }

    suspend fun findPerson(
        name: String,
        candidates: List<MediaFile>,
        onProgress: (EngineProgress) -> Unit = {},
    ): Result<List<PersonMatch>> = withContext(Dispatchers.IO) {
        try {
            when (val look = lookup(name)) {
                is PersonLookup.NeedReference ->
                    return@withContext Result.failure(ActionError.PersonUnknown(look.name, look.message))
                is PersonLookup.Known -> Unit
            }
            val refs = loadRefBase64(normalize(name).let { k ->
                synchronized(this@PersonIdentityEngine) {
                    if (people.has(k)) k
                    else {
                        val keys = people.keys()
                        while (keys.hasNext()) {
                            val id = keys.next()
                            if (people.getJSONObject(id).optString("display").equals(name, true)) return@synchronized id
                        }
                        k
                    }
                }
            })
            if (refs.isEmpty()) return@withContext Result.failure(ActionError.PersonUnknown(name, "Referensi hilang"))

            val images = candidates.filter { it.isImage }
            val matches = mutableListOf<PersonMatch>()
            val cfg = config()

            if (!cfg.cloudReady) {
                images.forEachIndexed { idx, f ->
                    ensureActive()
                    onProgress(EngineProgress("Scan wajah lokal", idx + 1, images.size, f.name))
                    val n = detectFaces(f.uri).size
                    if (n > 0) matches += PersonMatch(f, 0.45f, "Ada wajah (mode lokal)")
                }
                return@withContext Result.success(matches)
            }

            val batchSize = cfg.maxVisionBatch.coerceIn(1, 8)
            for ((b, batch) in images.chunked(batchSize).withIndex()) {
                ensureActive()
                onProgress(EngineProgress("Kenali $name", b * batchSize, images.size))
                matches += matchBatch(name, refs, batch)
            }
            Result.success(matches.sortedByDescending { it.score })
        } catch (e: ActionError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ActionError.Io(e.message ?: "findPerson gagal"))
        }
    }

    /**
     * Scan seluruh galeri: deteksi wajah, simpan crop, klaster kasar (belum dilabel).
     * Hasil: daftar FaceCluster untuk UI "siapa ini?"
     */
    suspend fun scanUnknownFaces(
        files: List<MediaFile>,
        maxImages: Int = 300,
        onProgress: (EngineProgress) -> Unit = {},
    ): Result<List<FaceCluster>> = withContext(Dispatchers.IO) {
        try {
            val images = files.filter { it.isImage }.take(maxImages)
            val crops = mutableListOf<Pair<Long, String>>()
            images.forEachIndexed { idx, f ->
                ensureActive()
                onProgress(EngineProgress("Deteksi wajah", idx + 1, images.size, f.name))
                val rects = detectFaces(f.uri)
                if (rects.isEmpty()) return@forEachIndexed
                rects.take(2).forEach { rect ->
                    cropFace(f.uri, rect)?.let { bytes ->
                        val name = "c_${f.id}_${UUID.randomUUID().toString().take(8)}.jpg"
                        File(cropDir, name).writeBytes(bytes)
                        crops += f.id to name
                        synchronized(this@PersonIdentityEngine) {
                            val entry = JSONObject()
                                .put("mediaId", f.id)
                                .put("crop", name)
                                .put("labeled", false)
                            faceIndex.put("face_${f.id}_${name}", entry)
                        }
                    }
                }
            }
            saveIndex()

            val clusters = mutableListOf<FaceCluster>()
            if (config().cloudReady && crops.size >= 2) {
                clusters += clusterWithGemini(crops, onProgress)
            } else {
                crops.groupBy { it.first }.entries.take(40).forEach { (mediaId, list) ->
                    val id = "local_$mediaId"
                    clusters += FaceCluster(
                        id = id,
                        sampleUris = list.map { Uri.fromFile(File(cropDir, it.second)) },
                        mediaIds = listOf(mediaId),
                        faceCount = list.size,
                    )
                }
            }

            synchronized(this@PersonIdentityEngine) {
                val cObj = faceIndex.optJSONObject("clusters") ?: JSONObject()
                clusters.forEach { cl ->
                    cObj.put(cl.id, JSONObject()
                        .put("crops", JSONArray(cl.sampleUris.mapNotNull { it.path?.let { p -> File(p).name } }))
                        .put("mediaIds", JSONArray(cl.mediaIds))
                        .put("label", cl.label ?: JSONObject.NULL))
                }
                faceIndex.put("clusters", cObj)
                saveIndex()
            }
            Result.success(clusters.filter { it.label == null })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(ActionError.Io(e.message ?: "scan wajah gagal"))
        }
    }

    private suspend fun clusterWithGemini(
        crops: List<Pair<Long, String>>,
        onProgress: (EngineProgress) -> Unit,
    ): List<FaceCluster> {
        val sample = crops.take(24)
        val parts = JSONArray().put(JSONObject().put("text",
            "Kelompokkan gambar wajah yang ORANG SAMA. Balas JSON: " +
            "[{\"group\":0,\"indices\":[0,3],\"note\":\"singkat\"}, ...]. Indeks 0..n-1."))
        sample.forEachIndexed { i, (_, cropName) ->
            val bytes = File(cropDir, cropName).readBytes()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts.put(JSONObject().put("text", "Wajah $i:"))
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", b64)))
        }
        onProgress(EngineProgress("Klaster wajah (Gemini)", 0, 1))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val reply = runCatching { gemini.generate(body) }.getOrNull() ?: return fallbackClusters(sample)
        val text = (0 until reply.length()).joinToString("") { reply.getJSONObject(it).optString("text") }
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val arr = runCatching { JSONArray(cleaned) }.getOrNull() ?: return fallbackClusters(sample)

        val clusters = mutableListOf<FaceCluster>()
        for (n in 0 until arr.length()) {
            val o = arr.getJSONObject(n)
            val indices = o.optJSONArray("indices") ?: continue
            val mediaIds = mutableListOf<Long>()
            val uris = mutableListOf<Uri>()
            for (j in 0 until indices.length()) {
                val idx = indices.getInt(j)
                if (idx in sample.indices) {
                    mediaIds += sample[idx].first
                    uris += Uri.fromFile(File(cropDir, sample[idx].second))
                }
            }
            if (mediaIds.isEmpty()) continue
            clusters += FaceCluster(
                id = "g_${n}_${UUID.randomUUID().toString().take(6)}",
                sampleUris = uris.distinct(),
                mediaIds = mediaIds.distinct(),
                faceCount = mediaIds.size,
            )
        }
        return clusters.ifEmpty { fallbackClusters(sample) }
    }

    private fun fallbackClusters(sample: List<Pair<Long, String>>) =
        sample.groupBy { it.first }.map { (mid, list) ->
            FaceCluster(
                "local_$mid",
                list.map { Uri.fromFile(File(cropDir, it.second)) },
                listOf(mid),
                list.size,
            )
        }

    private suspend fun matchBatch(name: String, refs: List<String>, batch: List<MediaFile>): List<PersonMatch> {
        val parts = JSONArray().put(JSONObject().put("text",
            "Referensi = orang \"$name\". Untuk tiap kandidat, apakah ORANG YANG SAMA muncul? " +
            "JSON: [{\"i\":0,\"score\":0.9,\"same\":true,\"reason\":\"...\"}] score>=0.65 dan same=true = cocok."))
        refs.take(2).forEachIndexed { i, b64 ->
            parts.put(JSONObject().put("text", "Ref $i:"))
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", b64)))
        }
        val sent = mutableListOf<MediaFile>()
        for (f in batch) {
            val thumb = compress(f.uri, 512)?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: continue
            parts.put(JSONObject().put("text", "Kandidat ${sent.size}:"))
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", thumb)))
            sent += f
        }
        if (sent.isEmpty()) return emptyList()
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val reply = gemini.generate(body)
        val text = (0 until reply.length()).joinToString("") { reply.getJSONObject(it).optString("text") }
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val arr = runCatching { JSONArray(cleaned) }.getOrElse { return emptyList() }
        return (0 until arr.length()).mapNotNull { n ->
            val o = arr.getJSONObject(n)
            if (!o.optBoolean("same", false)) return@mapNotNull null
            val score = o.optDouble("score", 0.0).toFloat()
            if (score < 0.65f) return@mapNotNull null
            val file = sent.getOrNull(o.optInt("i", -1)) ?: return@mapNotNull null
            PersonMatch(file, score, o.optString("reason", "Mirip $name"))
        }
    }

    private fun loadRefBase64(key: String): List<String> {
        val obj = synchronized(this) { people.optJSONObject(key) } ?: return emptyList()
        val refs = obj.optJSONArray("refs") ?: return emptyList()
        return (0 until refs.length()).mapNotNull { i ->
            val f = File(refDir, refs.getString(i))
            if (f.exists()) Base64.encodeToString(f.readBytes(), Base64.NO_WRAP) else null
        }
    }

    private fun detectFaces(uri: Uri): List<Rect> {
        val image = try { InputImage.fromFilePath(ctx, uri) } catch (_: Exception) { return emptyList() }
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.1f)
            .build()
        val det = FaceDetection.getClient(opts)
        return try {
            Tasks.await(det.process(image)).map { it.boundingBox }
        } catch (_: Exception) {
            emptyList()
        } finally {
            det.close()
        }
    }

    private fun cropFace(uri: Uri, rect: Rect): ByteArray? {
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val l = rect.left.coerceIn(0, bmp.width - 1)
        val t = rect.top.coerceIn(0, bmp.height - 1)
        val w = rect.width().coerceAtMost(bmp.width - l).coerceAtLeast(1)
        val h = rect.height().coerceAtMost(bmp.height - t).coerceAtLeast(1)
        val pad = (maxOf(w, h) * 0.15).toInt()
        val l2 = (l - pad).coerceAtLeast(0)
        val t2 = (t - pad).coerceAtLeast(0)
        val w2 = (w + pad * 2).coerceAtMost(bmp.width - l2)
        val h2 = (h + pad * 2).coerceAtMost(bmp.height - t2)
        val face = Bitmap.createBitmap(bmp, l2, t2, w2, h2)
        if (face != bmp) bmp.recycle()
        val scaled = Bitmap.createScaledBitmap(face, 256, 256, true)
        if (scaled != face) face.recycle()
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        scaled.recycle()
        return out.toByteArray()
    }

    private fun compress(uri: Uri, maxSide: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val raw = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val scale = minOf(1f, maxSide.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1))
        val small = Bitmap.createScaledBitmap(
            raw,
            (raw.width * scale).toInt().coerceAtLeast(1),
            (raw.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (small != raw) raw.recycle()
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
        small.recycle()
        return out.toByteArray()
    }

    private fun normalize(name: String) = name.trim().lowercase().replace(Regex("[^a-z0-9\\u00c0-\\u024f]+"), "_")
}
