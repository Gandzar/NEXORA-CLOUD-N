package com.nexoracloud.app.ai

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Cadangan REST resmi Google Gemini untuk kasus APK dibangun tanpa `google-services.json`
 * (placeholder CI) dan pengguna memilih memasukkan API Key Gemini miliknya sendiri secara lokal.
 * Kunci tidak pernah di-hardcode atau dicatat ke log.
 */
object ManualGeminiRestClient {

    private const val PRIMARY_MODEL = "gemini-4-hydrogen"
    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun testApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = apiKey.trim()
            require(clean.length >= 16) { "Format API Key terlalu pendek." }
            val (text, usedModel) = generateText(
                apiKey = clean,
                systemPrompt = "Balas singkat dalam 1 kalimat bahasa Indonesia.",
                userPrompt = "Konfirmasi bahwa koneksi Gemini API di Nexora Cloud aktif.",
                bitmap = null,
                forceJson = false,
            )
            require(text.isNotBlank()) { "API Key valid tetapi respons kosong." }
            "$text ($usedModel)"
        }
    }

    suspend fun generateText(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        bitmap: Bitmap? = null,
        forceJson: Boolean = false,
        inlineBytes: ByteArray? = null,
        inlineMime: String? = null,
        frames: List<Pair<String, Bitmap>> = emptyList(),
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        require(clean.isNotEmpty()) { "API Key Gemini manual belum diisi." }

        val firstAttempt = runCatching {
            executeOnce(
                apiKey = clean,
                model = PRIMARY_MODEL,
                thinkingLevel = "LOW",
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                bitmap = bitmap,
                forceJson = forceJson,
                inlineBytes = inlineBytes,
                inlineMime = inlineMime,
                frames = frames,
            )
        }
        if (firstAttempt.isSuccess) return@withContext firstAttempt.getOrThrow() to PRIMARY_MODEL

        val err = firstAttempt.exceptionOrNull()
        if (err is CancellationException) throw err
        val msg = err?.message.orEmpty()
        if (msg.contains("API key not valid", ignoreCase = true) ||
            msg.contains("API_KEY_INVALID", ignoreCase = true) ||
            msg.contains("HTTP 400", ignoreCase = true) ||
            msg.contains("HTTP 403", ignoreCase = true)
        ) {
            throw err ?: IllegalStateException("API Key Gemini manual tidak valid.")
        }

        val fallbackRes = executeOnce(
            apiKey = clean,
            model = FALLBACK_MODEL,
            thinkingLevel = "MINIMAL",
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            bitmap = bitmap,
            forceJson = forceJson,
            inlineBytes = inlineBytes,
            inlineMime = inlineMime,
            frames = frames,
        )
        fallbackRes to FALLBACK_MODEL
    }

    private suspend fun executeOnce(
        apiKey: String,
        model: String,
        thinkingLevel: String,
        systemPrompt: String,
        userPrompt: String,
        bitmap: Bitmap?,
        forceJson: Boolean,
        inlineBytes: ByteArray?,
        inlineMime: String?,
        frames: List<Pair<String, Bitmap>>,
    ): String {
        val parts = JSONArray()
        if (inlineBytes != null && inlineMime != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", inlineMime)
                        .put("data", Base64.encodeToString(inlineBytes, Base64.NO_WRAP)),
                ),
            )
        }
        if (bitmap != null) {
            parts.put(bitmapToInlinePart(bitmap))
        }
        frames.forEach { (label, bmp) ->
            parts.put(JSONObject().put("text", "[Segmen $label]"))
            parts.put(bitmapToInlinePart(bmp))
        }
        parts.put(JSONObject().put("text", userPrompt))

        val genCfg = JSONObject().apply {
            put("maxOutputTokens", 4096)
            put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
            if (forceJson) put("responseMimeType", "application/json")
        }

        val payload = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
                )
            }
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            put("generationConfig", genCfg)
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        val call = client.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        try {
                            val bodyStr = resp.body?.string().orEmpty()
                            if (!resp.isSuccessful) {
                                val apiMsg = runCatching {
                                    JSONObject(bodyStr).optJSONObject("error")?.optString("message").orEmpty()
                                }.getOrDefault("")
                                throw IllegalStateException(
                                    apiMsg.ifBlank { "HTTP ${resp.code}: Gagal menghubungi Gemini API." },
                                )
                            }
                            val root = JSONObject(bodyStr)
                            val candidates = root.optJSONArray("candidates")
                            if (candidates == null || candidates.length() == 0) {
                                if (cont.isActive) cont.resume("")
                                return
                            }
                            val contentParts = candidates.optJSONObject(0)
                                ?.optJSONObject("content")
                                ?.optJSONArray("parts")
                            if (contentParts == null) {
                                if (cont.isActive) cont.resume("")
                                return
                            }
                            val sb = StringBuilder()
                            for (i in 0 until contentParts.length()) {
                                val p = contentParts.optJSONObject(i) ?: continue
                                val txt = p.optString("text", "")
                                if (txt.isNotEmpty() && !p.optBoolean("thought", false)) {
                                    sb.append(txt)
                                }
                            }
                            if (cont.isActive) cont.resume(sb.toString().trim())
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        }
                    }
                }
            })
        }
    }

    private fun bitmapToInlinePart(bmp: Bitmap): JSONObject {
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return JSONObject().put(
            "inline_data",
            JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", b64),
        )
    }
}
