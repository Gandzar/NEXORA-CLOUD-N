package com.nexoracloud.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlin.math.min

/**
 * Klien REST Gemini dengan retry + error spesifik (bukan "Something unexpected").
 *
 * Error yang sering muncul:
 * - 400 invalid argument / image terlalu besar
 * - 401/403 API key
 * - 429 quota
 * - 500/503 server
 * - timeout / IO
 */
class GeminiClient(
    private val config: () -> AiProviderConfig,
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 90_000,
    private val maxRetries: Int = 3,
) {
    private fun endpoint(model: String, key: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"

    suspend fun generate(body: JSONObject): JSONArray = withContext(Dispatchers.IO) {
        val cfg = config()
        if (cfg.apiKey.isBlank()) throw ActionError.InvalidRequest("API key Gemini kosong — isi di pengaturan")
        if (cfg.mode == AiMode.LOCAL_ONLY) throw ActionError.InvalidRequest("Mode LOCAL_ONLY — cloud AI dimatikan")

        val model = cfg.model.ifBlank { "gemini-2.0-flash" }
        var lastError: ActionError? = null

        for (attempt in 0 until maxRetries) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(endpoint(model, cfg.apiKey.trim())).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body.toString()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.use { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText() }.orEmpty()

                when (code) {
                    in 200..299 -> {
                        val json = JSONObject(text)
                        val promptFeedback = json.optJSONObject("promptFeedback")
                        if (promptFeedback?.optString("blockReason")?.isNotBlank() == true) {
                            throw ActionError.InvalidRequest(
                                "Gemini memblokir permintaan (${promptFeedback.optString("blockReason")})"
                            )
                        }
                        val candidates = json.optJSONArray("candidates")
                            ?: throw ActionError.Network("Gemini tidak mengembalikan candidates")
                        if (candidates.length() == 0) {
                            throw ActionError.Network("Gemini candidates kosong")
                        }
                        val content = candidates.getJSONObject(0).optJSONObject("content")
                            ?: throw ActionError.Network("Gemini content kosong")
                        val parts = content.optJSONArray("parts")
                            ?: throw ActionError.Network("Gemini parts kosong")
                        return@withContext parts
                    }
                    400 -> {
                        val detail = extractError(text)
                        throw ActionError.InvalidRequest("Gemini 400: $detail")
                    }
                    401, 403 -> throw ActionError.InvalidRequest(
                        "API key Gemini ditolak (HTTP $code). Periksa key & billing."
                    )
                    429 -> {
                        lastError = ActionError.QuotaExceeded("Gemini kuota/rate limit (429)")
                        delay(backoffMs(attempt) * 2)
                    }
                    in 500..599 -> {
                        lastError = ActionError.Network("Gemini server HTTP $code: ${extractError(text).take(200)}")
                        delay(backoffMs(attempt))
                    }
                    else -> throw ActionError.Network("Gemini HTTP $code: ${extractError(text).take(300)}")
                }
            } catch (e: ActionError) {
                throw e
            } catch (e: SocketTimeoutException) {
                lastError = ActionError.Timeout("Timeout Gemini (${attempt + 1}/$maxRetries) — coba lagi")
                delay(backoffMs(attempt))
            } catch (e: IOException) {
                lastError = ActionError.Network("Jaringan Gemini: ${e.message ?: e.javaClass.simpleName}")
                delay(backoffMs(attempt))
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: ActionError.Network("Gemini gagal setelah $maxRetries percobaan")
    }

    suspend fun generateText(system: String, user: String): String {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", user))),
                ),
            )
        val parts = generate(body)
        return (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
    }

    private fun extractError(text: String): String = try {
        val j = JSONObject(text)
        j.optJSONObject("error")?.optString("message")
            ?: j.optString("message").ifBlank { text.take(400) }
    } catch (_: Exception) {
        text.take(400).ifBlank { "(kosong)" }
    }

    private fun backoffMs(attempt: Int): Long =
        min(10_000L, (400L * (1L shl attempt)) + (Math.random() * 350).toLong())
}
