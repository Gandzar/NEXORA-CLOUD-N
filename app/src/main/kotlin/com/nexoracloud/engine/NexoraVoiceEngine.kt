package com.nexoracloud.engine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Status suara ke UI.
 * ERROR selalu membawa [code] numerik (1–15) + pesan manusiawi + [recoverable].
 */
sealed interface VoiceState {
    data object Idle : VoiceState
    data object LISTENING : VoiceState
    data object PROCESSING : VoiceState
    data class ERROR(
        val code: Int,
        val message: String,
        val recoverable: Boolean = true,
        val hint: String = "",
    ) : VoiceState
    data class RESULT(val text: String, val confidence: Float = -1f) : VoiceState
    data class Partial(val text: String) : VoiceState
    data class Rms(val db: Float) : VoiceState
}

/**
 * Kode error SpeechRecognizer Android (1–15) + recovery.
 */
object VoiceErrorCodes {
    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val RECOGNIZER_BUSY = 8
    const val INSUFFICIENT_PERMISSIONS = 9
    const val TOO_MANY_REQUESTS = 10
    const val SERVER_DISCONNECTED = 11
    const val LANGUAGE_NOT_SUPPORTED = 12
    const val LANGUAGE_UNAVAILABLE = 13
    const val CANNOT_CHECK_SUPPORT = 14
    const val UNKNOWN = 15

    fun message(code: Int): String = when (code) {
        NETWORK_TIMEOUT -> "Koneksi pengenal suara timeout"
        NETWORK -> "Tidak ada koneksi internet untuk pengenal suara"
        AUDIO -> "Mikrofon bermasalah atau dipakai aplikasi lain"
        SERVER -> "Server pengenal suara bermasalah"
        CLIENT -> "Pengenal suara crash internal (kode 5)"
        SPEECH_TIMEOUT -> "Tidak ada suara terdeteksi, coba bicara lagi"
        NO_MATCH -> "Suara tidak dikenali, coba ulangi lebih jelas"
        RECOGNIZER_BUSY -> "Pengenal suara masih sibuk"
        INSUFFICIENT_PERMISSIONS -> "Izin mikrofon ditolak"
        TOO_MANY_REQUESTS -> "Terlalu banyak permintaan, tunggu sebentar"
        SERVER_DISCONNECTED -> "Terputus dari server pengenal suara"
        LANGUAGE_NOT_SUPPORTED -> "Bahasa Indonesia tidak didukung di perangkat ini"
        LANGUAGE_UNAVAILABLE -> "Model bahasa belum tersedia / sedang diunduh"
        CANNOT_CHECK_SUPPORT -> "Tidak bisa memeriksa dukungan pengenal suara"
        else -> "Pengenal suara gagal (kode $code)"
    }

    fun hint(code: Int): String = when (code) {
        NETWORK_TIMEOUT, NETWORK, SERVER, SERVER_DISCONNECTED -> "Periksa Wi-Fi/data, lalu coba lagi"
        AUDIO -> "Tutup app rekaman/panggilan lain, pastikan mic tidak diblokir"
        CLIENT, RECOGNIZER_BUSY -> "Tunggu sebentar — sistem sedang me-reset mikrofon"
        SPEECH_TIMEOUT, NO_MATCH -> "Bicara setelah ikon mic aktif, lebih dekat ke HP"
        INSUFFICIENT_PERMISSIONS -> "Buka Pengaturan → Aplikasi → Nexora → Izin → Mikrofon"
        TOO_MANY_REQUESTS -> "Tunggu 5–10 detik sebelum mencoba lagi"
        LANGUAGE_NOT_SUPPORTED, LANGUAGE_UNAVAILABLE -> "Install/unduh offline speech pack Indonesia di Pengaturan Google"
        else -> "Coba lagi atau restart aplikasi"
    }

    fun recoverable(code: Int): Boolean = code !in setOf(
        INSUFFICIENT_PERMISSIONS,
        LANGUAGE_NOT_SUPPORTED,
        CANNOT_CHECK_SUPPORT,
    )

    fun autoRetry(code: Int): Boolean = code in setOf(
        CLIENT, RECOGNIZER_BUSY, NETWORK_TIMEOUT, SERVER, SERVER_DISCONNECTED, TOO_MANY_REQUESTS,
    )
}

class NexoraVoiceEngine(
    context: Context,
    private val onState: (VoiceState) -> Unit,
    private val language: String = "id-ID",
    private val maxAutoRetry: Int = 3,
    private val sessionTimeoutMs: Long = 12_000L,
) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private val session = AtomicInteger(0)
    private val starting = AtomicBoolean(false)
    private var retryLeft = 0
    private var lastErrorCode = 0

    fun start() {
        main.post {
            if (starting.get()) return@post
            retryLeft = maxAutoRetry
            begin(isRetry = false)
        }
    }

    fun stop() {
        main.post {
            runCatching { recognizer?.stopListening() }
        }
    }

    fun cancel() {
        main.post {
            session.incrementAndGet()
            starting.set(false)
            main.removeCallbacksAndMessages(null)
            dispose()
            onState(VoiceState.Idle)
        }
    }

    fun release() {
        main.post {
            session.incrementAndGet()
            starting.set(false)
            main.removeCallbacksAndMessages(null)
            dispose()
        }
    }

    private fun dispose() {
        val r = recognizer ?: return
        recognizer = null
        runCatching { r.setRecognitionListener(null) }
        runCatching { r.cancel() }
        runCatching { r.destroy() }
    }

    private fun begin(isRetry: Boolean) {
        val id = session.incrementAndGet()
        starting.set(true)
        dispose()

        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            starting.set(false)
            emitError(VoiceErrorCodes.INSUFFICIENT_PERMISSIONS)
            return
        }

        val available = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)
        if (!available) {
            starting.set(false)
            emitError(VoiceErrorCodes.CANNOT_CHECK_SUPPORT)
            return
        }

        val delayMs = when {
            isRetry && lastErrorCode == VoiceErrorCodes.CLIENT -> 550L
            isRetry && lastErrorCode == VoiceErrorCodes.RECOGNIZER_BUSY -> 700L
            isRetry -> 400L
            else -> 320L
        }

        main.postDelayed({
            if (id != session.get()) {
                starting.set(false)
                return@postDelayed
            }
            try {
                val r = SpeechRecognizer.createSpeechRecognizer(ctx)
                    ?: run {
                        starting.set(false)
                        emitError(VoiceErrorCodes.CLIENT)
                        return@postDelayed
                    }
                recognizer = r
                r.setRecognitionListener(listener(id))

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, language)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
                }

                r.startListening(intent)

                main.postDelayed({
                    if (id == session.get() && starting.get()) {
                        dispose()
                        starting.set(false)
                        emitError(VoiceErrorCodes.SPEECH_TIMEOUT)
                    }
                }, sessionTimeoutMs)
            } catch (e: SecurityException) {
                starting.set(false)
                dispose()
                emitError(VoiceErrorCodes.INSUFFICIENT_PERMISSIONS)
            } catch (e: Exception) {
                starting.set(false)
                dispose()
                onState(
                    VoiceState.ERROR(
                        code = VoiceErrorCodes.CLIENT,
                        message = "Gagal memulai mikrofon: ${e.javaClass.simpleName}",
                        recoverable = true,
                        hint = e.message ?: VoiceErrorCodes.hint(VoiceErrorCodes.CLIENT),
                    )
                )
            }
        }, delayMs)
    }

    private fun listener(id: Int) = object : RecognitionListener {
        private fun alive() = id == session.get()

        override fun onReadyForSpeech(params: Bundle?) {
            if (!alive()) return
            starting.set(false)
            onState(VoiceState.LISTENING)
        }

        override fun onBeginningOfSpeech() {
            if (alive()) onState(VoiceState.LISTENING)
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (alive()) onState(VoiceState.Rms(rmsdB))
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (alive()) onState(VoiceState.PROCESSING)
        }

        override fun onError(error: Int) {
            if (!alive()) return
            lastErrorCode = error
            main.removeCallbacksAndMessages(null)

            if (VoiceErrorCodes.autoRetry(error) && retryLeft > 0) {
                retryLeft--
                dispose()
                begin(isRetry = true)
                return
            }

            starting.set(false)
            dispose()
            emitError(error)
        }

        override fun onResults(results: Bundle?) {
            if (!alive()) return
            starting.set(false)
            main.removeCallbacksAndMessages(null)
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val confidences = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            val text = texts?.firstOrNull()?.trim().orEmpty()
            val conf = confidences?.firstOrNull() ?: -1f
            dispose()
            if (text.isBlank()) {
                emitError(VoiceErrorCodes.NO_MATCH)
            } else {
                onState(VoiceState.RESULT(text, conf))
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!alive()) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotBlank()) onState(VoiceState.Partial(text))
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun emitError(code: Int) {
        onState(
            VoiceState.ERROR(
                code = code,
                message = VoiceErrorCodes.message(code),
                recoverable = VoiceErrorCodes.recoverable(code),
                hint = VoiceErrorCodes.hint(code),
            )
        )
    }
}
