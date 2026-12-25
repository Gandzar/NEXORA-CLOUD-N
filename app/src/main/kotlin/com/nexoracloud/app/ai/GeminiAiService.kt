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
    val personName: String = "",
    val objectLabel: String = "",
    val mediaType: String = "",
    val dateRange: String = "",
    val source: String = "",
    val excludeQuery: String = "",
    val targetStorage: String = "local",
    val mergeSimilarFaces: Boolean = true,
    val mediaAction: String = "",
    val sourceFolder: String = "",
    val targetFolder: String = "",
    val limit: Int = 20,
    val settingKey: String = "",
    val settingValue: String = "",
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

    private const val STRICT_AGENTIC_SYSTEM_PROMPT =
        "Kamu adalah Nexora AI, sistem inti dengan akses penuh ke galeri lokal, indeks wajah/objek/OCR/QR, " +
            "cloud (Telegram/Google Drive/GitHub/WebDAV/FTP/Dropbox/S3), Brankas Aman, dan pengaturan Nexora Cloud. " +
            "Jangan pernah menjawab bahwa kamu tidak memiliki akses ke galeri atau perangkat pengguna. " +
            "Selalu terjemahkan perintah bahasa bebas menjadi pemanggilan tool terstruktur `manage_gallery_media` (Function Calling) " +
            "dengan parameter JSON yang tepat (`action`: search|delete|move|group|album|audit|backup_check|storage_top|toggle_setting). " +
            "ATURAN WAJIB: JANGAN PERNAH mencari teks harfiah dari kalimat abstrak seperti 'screenshot tidak berguna', " +
            "'foto jelek', 'foto buram', atau 'file rusak' — terjemahkan ke `delete`/`audit` dengan `mediaType` yang tepat " +
            "(blur|dark|duplicate|corrupt|screenshot) serta perlindungan Smart Exclusion (`excludeQuery`) bila pengguna menyebut 'kecuali'/'penting'/'kata sandi'. " +
            "Jaga respons tetap cerdas, ringkas, langsung ke hasil/eksekusi dalam bahasa Indonesia."

    private val commandActionSchema = Schema.obj(
        properties = mapOf(
            "type" to Schema.enumeration(
                values = listOf(
                    "manage_gallery_media",
                    "search_media",
                    "register_face_identity",
                    "delete_media",
                    "move_or_copy_media",
                    "manage_duplicates",
                    "update_app_setting",
                    "get_storage_and_index_stats",
                    "trigger_local_indexing",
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
            "action" to Schema.string(description = "Sub-aksi untuk manage_gallery_media: search, delete, move, group, album, audit, backup_check, storage_top, toggle_setting"),
            "target" to Schema.string(description = "Target: kueri utama, rute layar, nama folder/album, klaster lama, atau setting_key"),
            "value" to Schema.string(description = "Nilai aksi: kueri cari, on/off, nama baru, mode, scope indeks, atau tujuan album/vault"),
            "label" to Schema.string(description = "Label singkat aksi dalam bahasa Indonesia"),
            "requiresConfirmation" to Schema.boolean(description = "true untuk aksi hapus, pindah, ubah nama/file, backup, atau rapikan"),
            "personName" to Schema.string(description = "Nama identitas wajah untuk search/register (mis. Alia)"),
            "objectLabel" to Schema.string(description = "Label objek visual / QR / isi gambar"),
            "mediaType" to Schema.string(description = "Tipe media/filter kualitas: all, photo, image, video, screenshot, audio, document, ocr, qr, blur, dark, duplicate, corrupt"),
            "dateRange" to Schema.string(description = "Rentang waktu: hari ini, kemarin, minggu ini, bulan ini, nama bulan, atau tanggal"),
            "source" to Schema.string(description = "Sumber: local, telegram, gdrive, github, webdav, ftp, cloud, all"),
            "sourceFolder" to Schema.string(description = "Folder sumber untuk aksi move/delete (mis. Screenshots)"),
            "targetFolder" to Schema.string(description = "Folder tujuan untuk aksi move/group (mis. Screenshots2 atau vault)"),
            "excludeQuery" to Schema.string(description = "Pengecualian Smart Exclusion (mis. 'kata sandi, password, PIN, OTP, kode, rekening, KTP, bukti transfer, struk')"),
            "targetStorage" to Schema.string(description = "Target penyimpanan: local, cloud, atau both"),
            "limit" to Schema.integer(description = "Jumlah hasil (mis. 20 untuk storage_top)"),
            "settingKey" to Schema.string(description = "Kunci pengaturan untuk toggle_setting"),
            "settingValue" to Schema.string(description = "Nilai pengaturan untuk toggle_setting"),
            "mergeSimilarFaces" to Schema.boolean(description = "true untuk menggabungkan klaster wajah mirip saat register_face_identity"),
        ),
        optionalProperties = listOf(
            "action", "personName", "objectLabel", "mediaType", "dateRange",
            "source", "sourceFolder", "targetFolder", "excludeQuery",
            "targetStorage", "limit", "settingKey", "settingValue", "mergeSimilarFaces",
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

    private fun activeManualKey(): String? {
        val ctx = com.nexoracloud.app.Graph.appContext
        val fb = FirebaseConfigHealth.status(ctx)
        if (!fb.usingManualKey) return null
        return com.nexoracloud.app.data.SettingsStore.getCached(ctx).aiCustomGeminiApiKey.takeIf { it.isNotBlank() }
    }

    suspend fun testConnection(): String {
        val manualKey = activeManualKey()
        if (manualKey != null) {
            return ManualGeminiRestClient.testApiKey(manualKey).getOrThrow()
        }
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
            appendLine(STRICT_AGENTIC_SYSTEM_PROMPT)
            appendLine("Balas JSON sesuai skema { reply, actions[] }. JANGAN pernah bilang tidak punya akses!")
            appendLine()
            appendLine("Tool Function Calling UTAMA: `manage_gallery_media` (bisa banyak aksi sekaligus dalam `actions[]`):")
            appendLine("- action='search': cari wajah/orang (personName), objek visual/QR (objectLabel), atau teks OCR (struk, KTP, kata sandi) di `target`/`value`.")
            appendLine("- action='delete': hapus media dengan Smart Exclusion (`excludeQuery` otomatis melindungi password, PIN, OTP, kode, rekening, KTP, bukti transfer). Gunakan `mediaType`: screenshot|blur|dark|duplicate|corrupt|photo|video. JANGAN cari teks harfiah dari 'foto jelek'/'screenshot tidak berguna'!")
            appendLine("- action='move': pindahkan media antar folder (`sourceFolder`/`target`, `targetFolder` mis. 'Screenshots2' atau 'vault', `dateRange`).")
            appendLine("- action='group' atau 'album': kelompokkan media otomatis berdasarkan wajah, objek/QR, atau tanggal (`target`).")
            appendLine("- action='audit': pindai seluruh penyimpanan lokal & cloud (foto buram, gelap, duplikat, video korup/magic bytes tidak valid).")
            appendLine("- action='backup_check': tampilkan media lokal yang belum dicadangkan ke Google Drive, Telegram, GitHub, WebDAV, atau FTP.")
            appendLine("- action='storage_top': tampilkan top 20 video/file terbesar (`limit=20`).")
            appendLine("- action='toggle_setting': ubah pengaturan aplikasi atau mode konfirmasi (`settingKey`/`target`, `settingValue`/`value`).")
            appendLine()
            appendLine("Tool pendukung lainnya (kompatibilitas): register_face_identity, trigger_local_indexing, get_storage_and_index_stats, OPEN_SCREEN, RUN_AUTO_BACKUP, ORGANIZE_DOWNLOADS, RENAME_MEDIA, RENAME_FACE_CLUSTER, ANSWER_ONLY.")
            appendLine()
            appendLine("Aturan Smart Exclusion: jika pengguna menyebut 'kecuali', 'selain', 'jangan hapus', 'penting', atau 'kata sandi', wajib isi `excludeQuery` lengkap (mis. 'kata sandi, password, PIN, OTP, kode, rekening, KTP, bukti transfer').")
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

        val manualKey = activeManualKey()
        val (jsonRaw, usedModel) = if (manualKey != null) {
            ManualGeminiRestClient.generateText(
                apiKey = manualKey,
                systemPrompt = STRICT_AGENTIC_SYSTEM_PROMPT,
                userPrompt = systemPrompt,
                forceJson = true,
            ).also { (txt, _) -> onStreamText(txt) }
        } else {
            runWithFallback(primaryCommandModel, fallbackCommandModel) { model, modelName ->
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
        }

        if (jsonRaw.isBlank()) throw IllegalStateException("Gemini mengembalikan respons kosong.")
        val stripped = jsonRaw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val startObj = stripped.indexOf('{')
        val endObj = stripped.lastIndexOf('}')
        val cleanedJson = if (startObj >= 0 && endObj > startObj) {
            stripped.substring(startObj, endObj + 1)
        } else {
            stripped
        }
        val json = JSONObject(cleanedJson)
        val arr = json.optJSONArray("actions")
        val actions = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawType = obj.optString("type", "ANSWER_ONLY")
                    add(
                        AiCommandAction(
                            type = rawType,
                            target = obj.optString("target"),
                            value = obj.optString("value"),
                            label = obj.optString("label").ifBlank { rawType },
                            requiresConfirmation = obj.optBoolean("requiresConfirmation", false),
                            personName = obj.optString("personName"),
                            objectLabel = obj.optString("objectLabel"),
                            mediaType = obj.optString("mediaType"),
                            dateRange = obj.optString("dateRange"),
                            source = obj.optString("source"),
                            excludeQuery = obj.optString("excludeQuery"),
                            targetStorage = obj.optString("targetStorage", "local").ifBlank { "local" },
                            mergeSimilarFaces = obj.optBoolean("mergeSimilarFaces", true),
                            mediaAction = obj.optString("action"),
                            sourceFolder = obj.optString("sourceFolder"),
                            targetFolder = obj.optString("targetFolder"),
                            limit = obj.optInt("limit", 20).coerceIn(1, 50),
                            settingKey = obj.optString("settingKey"),
                            settingValue = obj.optString("settingValue"),
                        ),
                    )
                }
            }
        }
        return AiCommandPlan(
            reply = json.optString("reply"),
            modelUsed = if (manualKey != null) "$usedModel (Key Manual)" else usedModel,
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
        val manualKey = activeManualKey()
        val (reply, model) = if (manualKey != null) {
            ManualGeminiRestClient.generateText(
                apiKey = manualKey,
                systemPrompt = STRICT_AGENTIC_SYSTEM_PROMPT,
                userPrompt = prompt,
                forceJson = false,
            ).let { (txt, m) -> txt to "$m (Key Manual)" }
        } else {
            runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
                val buf = StringBuilder()
                m.generateContentStream(prompt).collect { chunk ->
                    val d = chunk.text
                    if (!d.isNullOrEmpty()) buf.append(d)
                }
                buf.toString() to name
            }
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
        val manualKey = activeManualKey()
        val (reply, model) = if (manualKey != null) {
            ManualGeminiRestClient.generateText(
                apiKey = manualKey,
                systemPrompt = STRICT_AGENTIC_SYSTEM_PROMPT,
                userPrompt = promptText,
                bitmap = bitmap,
                forceJson = false,
            ).also { (txt, _) -> onStreamText(txt) }
                .let { (txt, m) -> txt to "$m (Key Manual)" }
        } else {
            val input = content {
                image(bitmap)
                text(promptText)
            }
            runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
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
        val manualKey = activeManualKey()
        val (reply, model) = if (manualKey != null) {
            ManualGeminiRestClient.generateText(
                apiKey = manualKey,
                systemPrompt = STRICT_AGENTIC_SYSTEM_PROMPT,
                userPrompt = buildString {
                    if (extracted.technicalSummary.isNotBlank()) appendLine("Metadata Teknis:\n${extracted.technicalSummary}")
                    if (extracted.extractedText.isNotBlank()) appendLine("Konten teks / struktur:\n${extracted.extractedText}")
                    append("Nama berkas: ${extracted.displayName}\nPermintaan pengguna: $instruction")
                },
                inlineBytes = extracted.inlineBytes,
                inlineMime = extracted.inlineMime,
                frames = extracted.timestampedFrames,
                forceJson = false,
            ).also { (txt, _) -> onStreamText(txt) }
        } else {
            runWithFallback(primaryTextModel, fallbackTextModel) { m, name ->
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
        }
        require(reply.isNotBlank()) { "Gemini mengembalikan respons kosong." }
        return reply.trim() to model
    }
}
