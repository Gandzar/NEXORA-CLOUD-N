package com.nexoracloud.app.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class AiVideoScene(
    val timestampLabel: String,
    val timestampMs: Long,
    val sceneTitle: String,
    val visualAction: String,
    val audioCue: String = "",
    val objectsAndText: String = "",
)

data class AiMediaAnalysis(
    val sourceEngine: String,
    val summary: String,
    val suggestedFilename: String,
    val suggestedFolder: String,
    val identityType: String,
    val identityHighlights: String,
    val tags: List<String>,
    val peopleHint: String,
    val isSensitiveDocument: Boolean,
    val themeAndMood: String = "",
    val intentAndContext: String = "",
    val technicalSpecs: String = "",
    val audioAndTranscript: String = "",
    val visibleTextAndMetadata: String = "",
    val sceneTimeline: List<AiVideoScene> = emptyList(),
    val mediaKind: String = "",
    val durationMs: Long = 0L,
)

data class AiCommandAction(
    val type: String,
    val target: String,
    val value: String,
    val label: String,
    val requiresConfirmation: Boolean,
)

data class AiCommandPlan(
    val reply: String,
    val modelUsed: String,
    val actions: List<AiCommandAction>,
)

/**
 * Layanan Gemini via Firebase AI Logic (tanpa API key) dengan:
 * - Model utama `gemini-4-hydrogen` (`ThinkingLevel.LOW`)
 * - Failover otomatis `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`)
 * - Streaming `generateContentStream()` + structured JSON `Schema.obj(...)`.
 */
object GeminiAiService {
    private const val TAG = "GeminiAiService"
    private const val PRIMARY_MODEL = "gemini-4-hydrogen"
    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded",
    )

    private val videoSceneSchema = Schema.obj(
        properties = mapOf(
            "timestampLabel" to Schema.string(description = "Waktu adegan format mm:ss misal 00:12"),
            "timestampMs" to Schema.integer(description = "Waktu mulai adegan dalam milidetik"),
            "sceneTitle" to Schema.string(description = "Judul singkat segmen/perubahan adegan"),
            "visualAction" to Schema.string(description = "Aksi, pergerakan kamera, objek & alur cerita visual"),
            "audioCue" to Schema.string(description = "Suara, dialog, musik atau efek audio pada segmen ini"),
            "objectsAndText" to Schema.string(description = "Teks di layar atau objek kunci pada segmen ini"),
        ),
        optionalProperties = listOf("audioCue", "objectsAndText"),
    )

    private val mediaAnalysisSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Ringkasan naratif & alur cerita lengkap dalam bahasa Indonesia"),
            "themeAndMood" to Schema.string(description = "Pemahaman abstrak: tema utama, nuansa emosi, dan gaya media"),
            "intentAndContext" to Schema.string(description = "Konteks, tujuan pembuatan, dan kaitan peristiwa media"),
            "technicalSpecs" to Schema.string(description = "Detail teknis: resolusi, durasi, bitrate, format, atau struktur berkas"),
            "audioAndTranscript" to Schema.string(description = "Ringkasan ucapan/transkrip, musik latar, nada suara atau ID3 audio"),
            "visibleTextAndMetadata" to Schema.string(description = "Teks/OCR di layar, dokumen, isi arsip, atau metadata penting"),
            "sceneTimeline" to Schema.array(
                items = videoSceneSchema,
                description = "Linimasa perubahan adegan kronologis (khusus video; kosongkan jika bukan video)",
            ),
            "suggestedFilename" to Schema.string(description = "Saran nama file rapi tanpa spasi berlebih, sertakan ekstensi asli"),
            "suggestedFolder" to Schema.string(description = "Saran nama folder/album singkat dalam bahasa Indonesia"),
            "identityType" to Schema.enumeration(
                values = listOf("none", "ktp", "sim", "paspor", "dokumen", "struk", "tiket", "kartu", "lainnya"),
                description = "Jenis dokumen atau identitas bila terdeteksi",
            ),
            "identityHighlights" to Schema.string(description = "Poin penting identitas/teks dokumen yang terlihat (kosong jika tidak ada)"),
            "tags" to Schema.array(items = Schema.string(), description = "6-10 kata kunci pencarian bahasa Indonesia & Inggris"),
            "peopleHint" to Schema.string(description = "Deskripsi singkat orang/pembicara/subjek dalam media"),
            "isSensitiveDocument" to Schema.boolean(description = "true bila berisi KTP, SIM, Paspor, kartu bank, atau data pribadi sensitif"),
        ),
        optionalProperties = listOf("audioAndTranscript", "visibleTextAndMetadata", "sceneTimeline"),
    )

    private val commandActionSchema = Schema.obj(
        properties = mapOf(
            "type" to Schema.enumeration(
                values = listOf(
                    "SEARCH_MEDIA",
                    "OPEN_ALBUM",
                    "DELETE_DUPLICATES",
                    "DELETE_MEDIA",
                    "MOVE_TO_VAULT",
                    "RUN_LOCAL_INDEX",
                    "RUN_AUTO_BACKUP",
                    "ORGANIZE_DOWNLOADS",
                    "OPEN_SCREEN",
                    "SET_WAKE_LOCK",
                    "SET_KEEP_SCREEN_ON",
                    "SET_WAKE_TIMEOUT",
                    "SET_AI_OPTION",
                    "SET_APP_MODE",
                    "SET_PERF_PRESET",
                    "SET_DARK_MODE",
                    "SET_SETTINGS_GRID",
                    "RENAME_MEDIA",
                    "RENAME_FACE_CLUSTER",
                    "GALLERY_BRIEFING",
                    "REPORT_STATS",
                    "ANSWER_ONLY",
                ),
            ),
            "target" to Schema.string(description = "Parameter target: rute layar, nama folder/album, nama file/klaster wajah lama, atau nama sakelar AI"),
            "value" to Schema.string(description = "Nilai aksi: kueri cari, on/off, nama baru, mode, atau angka timeout"),
            "label" to Schema.string(description = "Label singkat tombol aksi dalam bahasa Indonesia"),
            "requiresConfirmation" to Schema.boolean(description = "true untuk aksi hapus, pindah, ubah nama/file, backup, atau rapikan"),
        ),
    )

    private val commandPlanSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(description = "Jawaban jelas & ringkas dalam bahasa Indonesia"),
            "actions" to Schema.array(
                items = commandActionSchema,
                description = "Daftar perintah terstruktur untuk dieksekusi di aplikasi Nexora Cloud ID",
            ),
        ),
    )

    private fun analysisConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = mediaAnalysisSchema
        maxOutputTokens = 6144
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun commandConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = commandPlanSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 3072
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryAnalysisModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = analysisConfig(ThinkingLevel.LOW))
    }
    private val fallbackAnalysisModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL, generationConfig = analysisConfig(ThinkingLevel.MINIMAL))
    }

    private val primaryCommandModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = commandConfig(ThinkingLevel.LOW))
    }
    private val fallbackCommandModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL, generationConfig = commandConfig(ThinkingLevel.MINIMAL))
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = textConfig(ThinkingLevel.LOW))
    }
    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL, generationConfig = textConfig(ThinkingLevel.MINIMAL))
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T,
    ): T {
        FirebaseConfigHealth.requireValidConfig()
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, PRIMARY_MODEL) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rawMsg = e.message.orEmpty()
            if (rawMsg.contains("API key not valid", ignoreCase = true) ||
                rawMsg.contains("API_KEY_INVALID", ignoreCase = true)
            ) {
                throw IllegalStateException(
                    "Kunci API Firebase tidak valid untuk APK ini. Pastikan google-services.json asli " +
                        "terpasang atau tambahkan secret GOOGLE_SERVICES_JSON di GitHub Actions lalu build ulang.",
                    e,
                )
            }
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, FALLBACK_MODEL) }
    }

    suspend fun testConnection(): String {
        val (reply, model) = runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
            val buf = StringBuilder()
            m.generateContentStream("Balas tepat dengan satu kalimat singkat bahasa Indonesia bahwa koneksi Gemini di Nexora Cloud aktif.").collect { chunk ->
                val d = chunk.text
                if (!d.isNullOrEmpty()) buf.append(d)
            }
            buf.toString() to name
        }
        require(reply.isNotBlank()) { "Model mengembalikan respons kosong." }
        return "$reply ($model)"
    }

    suspend fun analyzeMedia(
        bitmap: Bitmap?,
        originalName: String,
        folder: String,
        localTags: List<String>,
        faceNames: List<String>,
        city: String,
        onStreamProgress: (String) -> Unit = {},
    ): AiMediaAnalysis {
        val ext = originalName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 8 }
        val promptText = buildString {
            appendLine("Analisis media ini untuk pengindeksan & penamaan file cerdas di Nexora Cloud ID.")
            appendLine("Nama file saat ini: $originalName")
            appendLine("Folder/album saat ini: ${folder.ifBlank { "-" }}")
            if (ext != null) appendLine("Pertahankan ekstensi asli: .$ext")
            if (localTags.isNotEmpty()) appendLine("Tag ML Kit lokal: ${localTags.joinToString(", ")}")
            if (faceNames.isNotEmpty()) appendLine("Wajah terdeteksi lokal: ${faceNames.joinToString(", ")}")
            if (city.isNotBlank()) appendLine("Lokasi EXIF: $city")
            appendLine("Berikan ringkasan naratif, pemahaman abstrak (tema, nuansa, maksud), detail teknis, saran nama file, folder, dan tag dwibahasa.")
        }
        val input = content {
            if (bitmap != null) image(bitmap)
            text(promptText)
        }
        return executeStructuredAnalysis(input, originalName, "image", 0L, onStreamProgress)
    }

    suspend fun analyzeMultimodal(
        extracted: ExtractedMultimodalInput,
        folder: String,
        localTags: List<String>,
        faceNames: List<String>,
        city: String,
        onStreamProgress: (String) -> Unit = {},
    ): AiMediaAnalysis {
        val ext = extracted.displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 8 }
        val promptText = buildString {
            appendLine("Lakukan analisis multimodal mendalam dalam bahasa Indonesia untuk Nexora Cloud ID.")
            appendLine("Jenis berkas: ${extracted.kind.label} (${extracted.mimeType})")
            appendLine("Nama file saat ini: ${extracted.displayName}")
            appendLine("Folder/album saat ini: ${folder.ifBlank { "-" }}")
            if (ext != null) appendLine("Pertahankan ekstensi asli: .$ext")
            if (extracted.technicalSummary.isNotBlank()) {
                appendLine("Metadata & Spesifikasi Teknis Lokal:")
                appendLine(extracted.technicalSummary)
            }
            if (localTags.isNotEmpty()) appendLine("Tag ML Kit lokal: ${localTags.joinToString(", ")}")
            if (faceNames.isNotEmpty()) appendLine("Wajah terdeteksi lokal: ${faceNames.joinToString(", ")}")
            if (city.isNotBlank()) appendLine("Lokasi GPS/EXIF: $city")
            appendLine()
            when (extracted.kind) {
                MultimodalKind.VIDEO -> {
                    appendLine("PRIORITAS TINGGI - ANALISIS VIDEO MENDALAM:")
                    appendLine("1. Hubungkan alur waktu dari awal hingga akhir, perubahan adegan, aksi, gerakan, objek, teks di layar, suara/dialog/musik, dan alur cerita.")
                    appendLine("2. Isi array sceneTimeline secara kronologis dengan timestampLabel ('mm:ss'), timestampMs akurat dalam milidetik, sceneTitle, visualAction, audioCue, dan objectsAndText.")
                    appendLine("3. Jelaskan pemahaman abstrak (themeAndMood, intentAndContext) sekaligus detail teknis (technicalSpecs) & audioAndTranscript.")
                }
                MultimodalKind.AUDIO -> {
                    appendLine("ANALISIS AUDIO MENDALAM: rangkum ucapan/transkrip, pembicara, intonasi/suasana, musik latar, serta detail teknis/ID3.")
                }
                MultimodalKind.DOCUMENT -> {
                    appendLine("ANALISIS DOKUMEN/ARSIP MENDALAM: rangkum maksud dokumen, struktur bab/isi arsip, ekstrak teks penting/angka/identitas, dan deteksi data sensitif.")
                }
                MultimodalKind.IMAGE -> {
                    appendLine("ANALISIS FOTO MENDALAM: jelaskan subjek, aksi, komposisi/nuansa (abstrak), objek, OCR teks terlihat, identitas, dan detail teknis.")
                }
                MultimodalKind.OTHER -> {
                    appendLine("ANALISIS BERKAS: jelaskan fungsi berkas dari header/format/struktur, konteks kegunaan, dan metadata teknisnya.")
                }
            }
        }

        val input = content {
            extracted.inlineBytes?.let { bytes ->
                extracted.inlineMime?.let { m -> inlineData(bytes, m) }
            }
            extracted.auxAudioBytes?.let { bytes ->
                extracted.auxAudioMime?.let { m -> inlineData(bytes, m) }
            }
            extracted.timestampedFrames.forEach { (label, bmp) ->
                text("[Segmen $label]")
                image(bmp)
            }
            if (extracted.extractedText.isNotBlank()) {
                text("Isi teks / struktur berkas:\n${extracted.extractedText}")
            }
            text(promptText)
        }
        return executeStructuredAnalysis(
            input = input,
            originalName = extracted.displayName,
            mediaKind = extracted.kind.name.lowercase(),
            durationMs = extracted.durationMs,
            onStreamProgress = onStreamProgress,
        )
    }

    private suspend fun executeStructuredAnalysis(
        input: com.google.firebase.ai.type.Content,
        originalName: String,
        mediaKind: String,
        durationMs: Long,
        onStreamProgress: (String) -> Unit,
    ): AiMediaAnalysis {
        val (jsonRaw, usedModel) = runWithFallback(primaryAnalysisModel, fallbackAnalysisModel) { model, modelName ->
            val buf = StringBuilder()
            model.generateContentStream(input).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buf.append(delta)
                    onStreamProgress(buf.toString())
                }
            }
            buf.toString() to modelName
        }

        if (jsonRaw.isBlank()) throw IllegalStateException("Gemini mengembalikan respons kosong.")
        val json = JSONObject(jsonRaw)
        val tagsArr = json.optJSONArray("tags")
        val tags = buildList {
            if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                    val v = tagsArr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }
        val timelineArr = json.optJSONArray("sceneTimeline")
        val scenes = buildList {
            if (timelineArr != null) {
                for (i in 0 until timelineArr.length()) {
                    val obj = timelineArr.optJSONObject(i) ?: continue
                    val tsMs = obj.optLong("timestampMs", 0L).coerceAtLeast(0L)
                    val tsLabel = obj.optString("timestampLabel").ifBlank {
                        MultimodalMediaExtractor.formatTimestampMs(tsMs)
                    }
                    val title = obj.optString("sceneTitle").trim()
                    val action = obj.optString("visualAction").trim()
                    if (title.isNotEmpty() || action.isNotEmpty()) {
                        add(
                            AiVideoScene(
                                timestampLabel = tsLabel,
                                timestampMs = tsMs,
                                sceneTitle = title.ifBlank { "Segmen $tsLabel" },
                                visualAction = action,
                                audioCue = obj.optString("audioCue").trim(),
                                objectsAndText = obj.optString("objectsAndText").trim(),
                            ),
                        )
                    }
                }
            }
        }.sortedBy { it.timestampMs }

        return AiMediaAnalysis(
            sourceEngine = "Gemini ($usedModel)",
            summary = json.optString("summary"),
            suggestedFilename = json.optString("suggestedFilename").ifBlank { originalName },
            suggestedFolder = json.optString("suggestedFolder"),
            identityType = json.optString("identityType", "none"),
            identityHighlights = json.optString("identityHighlights"),
            tags = tags,
            peopleHint = json.optString("peopleHint"),
            isSensitiveDocument = json.optBoolean("isSensitiveDocument", false),
            themeAndMood = json.optString("themeAndMood"),
            intentAndContext = json.optString("intentAndContext"),
            technicalSpecs = json.optString("technicalSpecs"),
            audioAndTranscript = json.optString("audioAndTranscript"),
            visibleTextAndMetadata = json.optString("visibleTextAndMetadata"),
            sceneTimeline = scenes,
            mediaKind = mediaKind,
            durationMs = durationMs,
        )
    }

    fun serializeSceneTimeline(scenes: List<AiVideoScene>): String {
        if (scenes.isEmpty()) return ""
        val arr = JSONArray()
        scenes.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("timestampLabel", s.timestampLabel)
                    put("timestampMs", s.timestampMs)
                    put("sceneTitle", s.sceneTitle)
                    put("visualAction", s.visualAction)
                    put("audioCue", s.audioCue)
                    put("objectsAndText", s.objectsAndText)
                },
            )
        }
        return arr.toString()
    }

    fun parseSceneTimeline(raw: String): List<AiVideoScene> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AiVideoScene(
                            timestampLabel = o.optString("timestampLabel"),
                            timestampMs = o.optLong("timestampMs", 0L),
                            sceneTitle = o.optString("sceneTitle"),
                            visualAction = o.optString("visualAction"),
                            audioCue = o.optString("audioCue"),
                            objectsAndText = o.optString("objectsAndText"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun planCommand(
        userCommand: String,
        appContextSummary: String,
        conversationContext: String = "",
        onStreamText: (String) -> Unit = {},
    ): AiCommandPlan {
        val systemPrompt = buildString {
            appendLine("Kamu adalah Nexora AI Live, asisten suara & superuser bawaan Nexora Cloud ID (Android multi-cloud & galeri pintar).")
            appendLine("Balas ramah, ringkas, kontekstual dalam bahasa Indonesia (1-3 kalimat) DAN hasilkan daftar aksi nyata terstruktur.")
            appendLine("Rute layar valid untuk OPEN_SCREEN (taruh di field target):")
            appendLine("settings, ai_hub, performance, appearance, app_identity, cloud, transfers, sources, api_scopes, duplicates, trash, activity, storage, sync_scan, backup, general, behavior, privacy, memory, about, debug, orbit_settings")
            appendLine("Aturan aksi:")
            appendLine("- SEARCH_MEDIA: value = kueri pencarian (wajah/nama/identitas/folder/kota/tag/tanggal)")
            appendLine("- OPEN_ALBUM: target = nama folder/album untuk dibuka atau difilter di galeri")
            appendLine("- DELETE_DUPLICATES: target = nama folder opsional misal 'Kuta' (kosong jika seluruh galeri). WAJIB requiresConfirmation=true")
            appendLine("- DELETE_MEDIA: target = kueri nama file/folder/tanggal media yang diminta dihapus. WAJIB requiresConfirmation=true")
            appendLine("- MOVE_TO_VAULT: target = kueri media/folder yang dipindah ke Brankas Aman. WAJIB requiresConfirmation=true")
            appendLine("- RUN_LOCAL_INDEX: jalankan indeks wajah & objek ML Kit lokal sekarang")
            appendLine("- RUN_AUTO_BACKUP: jalankan cadangan otomatis (requiresConfirmation=true)")
            appendLine("- ORGANIZE_DOWNLOADS: rapikan folder Downloads (requiresConfirmation=true)")
            appendLine("- SET_WAKE_LOCK: value = 'on' atau 'off' (WakeLock CPU global)")
            appendLine("- SET_KEEP_SCREEN_ON: value = 'off', 'media', atau 'always'")
            appendLine("- SET_WAKE_TIMEOUT: value = '10', '30', '60', atau '-1' (khusus saat cas)")
            appendLine("- SET_AI_OPTION: target = 'engine_mode'|'face'|'face_cloud'|'filename'|'identity'|'identity_cloud'|'folder'|'wifi_only'|'auto_safe', value = 'local'|'hybrid'|'cloud' atau 'on'|'off'")
            appendLine("- SET_APP_MODE: value = 'ori'|'santai'|'lengkap'|'privasi'")
            appendLine("- SET_PERF_PRESET: value = 'lite'|'standard'|'extra'|'premium'")
            appendLine("- SET_DARK_MODE: value = 'system'|'light'|'dark'")
            appendLine("- SET_SETTINGS_GRID: value = 'on' atau 'off'")
            appendLine("- RENAME_MEDIA: target = nama file lama atau substring, value = nama file baru (WAJIB requiresConfirmation=true)")
            appendLine("- RENAME_FACE_CLUSTER: target = nama klaster lama misal 'Orang #1', value = nama baru (WAJIB requiresConfirmation=true)")
            appendLine("- GALLERY_BRIEFING: audit & ringkas kondisi galeri, indeks AI, potensi duplikat, & cloud terhubung")
            appendLine("- REPORT_STATS: laporkan statistik nyata indeks, wajah, identitas & WakeLock")
            appendLine("- ANSWER_ONLY: jika murni pertanyaan informasi tanpa perintah aksi")
            appendLine()
            appendLine("Konteks aplikasi saat ini:")
            appendLine(appContextSummary)
            if (conversationContext.isNotBlank()) {
                appendLine()
                appendLine("Percakapan sebelumnya:")
                appendLine(conversationContext)
            }
            appendLine()
            appendLine("Perintah pengguna: $userCommand")
        }

        val (jsonRaw, usedModel) = runWithFallback(primaryCommandModel, fallbackCommandModel) { model, modelName ->
            val buf = StringBuilder()
            model.generateContentStream(systemPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buf.append(delta)
                    onStreamText(buf.toString())
                }
            }
            buf.toString() to modelName
        }

        if (jsonRaw.isBlank()) throw IllegalStateException("Gemini mengembalikan respons kosong.")
        val json = JSONObject(jsonRaw)
        val arr = json.optJSONArray("actions")
        val actions = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        AiCommandAction(
                            type = obj.optString("type", "ANSWER_ONLY"),
                            target = obj.optString("target"),
                            value = obj.optString("value"),
                            label = obj.optString("label").ifBlank { obj.optString("type") },
                            requiresConfirmation = obj.optBoolean("requiresConfirmation", false),
                        ),
                    )
                }
            }
        }
        return AiCommandPlan(
            reply = json.optString("reply"),
            modelUsed = usedModel,
            actions = actions,
        )
    }

    suspend fun askAboutSearchResults(
        query: String,
        matchesSummary: String,
    ): String {
        val prompt = """
            Bantu pengguna Nexora Cloud ID memahami dan merangkum hasil pencarian galeri berikut dalam bahasa Indonesia singkat (maksimal 4 kalimat).
            Kata kunci: "$query"
            Data nyata dari indeks lokal:
            $matchesSummary
        """.trimIndent()
        val (reply, model) = runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
            val buf = StringBuilder()
            m.generateContentStream(prompt).collect { chunk ->
                val d = chunk.text
                if (!d.isNullOrEmpty()) buf.append(d)
            }
            buf.toString() to name
        }
        require(reply.isNotBlank()) { "Gemini mengembalikan respons kosong." }
        return "$reply\n\n— $model"
    }

    suspend fun askAboutPhoto(
        bitmap: Bitmap,
        question: String,
        onStreamText: (String) -> Unit = {},
    ): Pair<String, String> {
        val promptText = question.trim().ifBlank {
            "Jelaskan isi foto ini secara ringkas dalam bahasa Indonesia, sebutkan teks penting/identitas jika terlihat, dan sarankan nama file rapi."
        }
        val input = content {
            image(bitmap)
            text(promptText)
        }
        val (reply, model) = runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
            val buf = StringBuilder()
            m.generateContentStream(input).collect { chunk ->
                val d = chunk.text
                if (!d.isNullOrEmpty()) {
                    buf.append(d)
                    onStreamText(buf.toString())
                }
            }
            buf.toString() to name
        }
        require(reply.isNotBlank()) { "Gemini mengembalikan respons kosong." }
        return reply.trim() to model
    }

    suspend fun askAboutMultimodal(
        extracted: ExtractedMultimodalInput,
        question: String,
        onStreamText: (String) -> Unit = {},
    ): Pair<String, String> {
        val instruction = question.trim().ifBlank {
            when (extracted.kind) {
                MultimodalKind.VIDEO ->
                    "Analisis video ini secara komprehensif dalam bahasa Indonesia: alur cerita, linimasa perubahan adegan beserta stempel waktunya (mm:ss), aksi/objek/teks di layar, audio/dialog, tema & nuansa (abstrak), serta spesifikasi teknis."
                MultimodalKind.AUDIO ->
                    "Analisis audio ini secara mendalam dalam bahasa Indonesia: transkrip atau ringkasan ucapan/musik, suasana/emosi suara, dan detail teknis/ID3."
                MultimodalKind.DOCUMENT ->
                    "Analisis dokumen/berkas ini secara lengkap dalam bahasa Indonesia: tujuan/konteks, poin kunci, data/teks penting, serta struktur teknisnya."
                MultimodalKind.IMAGE ->
                    "Analisis foto ini secara menyeluruh dalam bahasa Indonesia: konteks & nuansa (abstrak), objek, orang, teks OCR, serta detail teknis."
                MultimodalKind.OTHER ->
                    "Jelaskan isi, format, fungsi, dan metadata teknis berkas ini dalam bahasa Indonesia."
            }
        }
        val input = content {
            extracted.inlineBytes?.let { bytes ->
                extracted.inlineMime?.let { m -> inlineData(bytes, m) }
            }
            extracted.auxAudioBytes?.let { bytes ->
                extracted.auxAudioMime?.let { m -> inlineData(bytes, m) }
            }
            extracted.timestampedFrames.forEach { (label, bmp) ->
                text("[Frame $label]")
                image(bmp)
            }
            if (extracted.technicalSummary.isNotBlank()) {
                text("Metadata Teknis:\n${extracted.technicalSummary}")
            }
            if (extracted.extractedText.isNotBlank()) {
                text("Konten teks / struktur:\n${extracted.extractedText}")
            }
            text("Nama berkas: ${extracted.displayName}\nPermintaan pengguna: $instruction")
        }
        val (reply, model) = runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
            val buf = StringBuilder()
            m.generateContentStream(input).collect { chunk ->
                val d = chunk.text
                if (!d.isNullOrEmpty()) {
                    buf.append(d)
                    onStreamText(buf.toString())
                }
            }
            buf.toString() to name
        }
        require(reply.isNotBlank()) { "Gemini mengembalikan respons kosong." }
        return reply.trim() to model
    }
}
