package com.nexoracloud.app.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class AiVoicePhase {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
}

/**
 * Mesin suara perangkat untuk Nexora AI Live:
 * - SpeechRecognizer (Speech-to-Text id-ID + fallback bahasa perangkat) + level amplitudo RMS real-time
 * - TextToSpeech (id-ID + fallback bahasa perangkat) untuk balasan Mode Live & Mode Medium.
 */
class NexoraVoiceEngine(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var onFinalTranscriptCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null

    private val _phase = MutableStateFlow(AiVoicePhase.IDLE)
    val phase: StateFlow<AiVoicePhase> = _phase.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(false)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    val isRecognitionAvailable: Boolean
        get() = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    val idLocale = Locale("id", "ID")
                    val res = engine.setLanguage(idLocale)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.setLanguage(Locale.getDefault())
                    }
                    engine.setSpeechRate(1.04f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                _phase.value = AiVoicePhase.SPEAKING
                                _amplitude.value = 0.65f
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                if (_phase.value == AiVoicePhase.SPEAKING) {
                                    _phase.value = AiVoicePhase.IDLE
                                }
                                _amplitude.value = 0f
                                onSpeechFinishedCallback?.invoke()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                if (_phase.value == AiVoicePhase.SPEAKING) {
                                    _phase.value = AiVoicePhase.IDLE
                                }
                                _amplitude.value = 0f
                                onSpeechFinishedCallback?.invoke()
                            }
                        }
                    })
                    ttsReady = true
                    _ttsAvailable.value = true
                }
            }
        }
    }

    fun startListening(
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        mainHandler.post {
            stopSpeakingInternal()
            if (!isRecognitionAvailable) {
                _phase.value = AiVoicePhase.IDLE
                onError("Layanan pengenalan suara perangkat tidak tersedia. Gunakan ketik perintah.")
                return@post
            }

            onFinalTranscriptCallback = onFinalResult
            onErrorCallback = onError
            _partialText.value = ""
            _amplitude.value = 0.15f
            _phase.value = AiVoicePhase.LISTENING

            runCatching { speechRecognizer?.destroy() }
            val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrElse {
                _phase.value = AiVoicePhase.IDLE
                _amplitude.value = 0f
                onError("Gagal memulai mikrofon: ${it.localizedMessage ?: "tidak tersedia"}")
                return@post
            }
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _phase.value = AiVoicePhase.LISTENING
                }

                override fun onBeginningOfSpeech() {
                    _amplitude.value = 0.45f
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Normalisasi rmsdB (-2..12 dB) ke 0f..1f untuk animasi gelombang suara
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                    _amplitude.value = norm
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _amplitude.value = 0.12f
                }

                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Gagal merekam audio dari mikrofon."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon belum diberikan."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Jaringan pengenalan suara bermasalah."
                        SpeechRecognizer.ERROR_NO_MATCH -> "Suara belum jelas, coba ulangi."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mesin suara sedang sibuk."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tidak ada suara terdeteksi."
                        else -> "Pengenalan suara berhenti (kode $error)."
                    }
                    _phase.value = AiVoicePhase.IDLE
                    _amplitude.value = 0f
                    _partialText.value = ""
                    onErrorCallback?.invoke(msg)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    _partialText.value = ""
                    _amplitude.value = 0f
                    if (best.isNotEmpty()) {
                        _phase.value = AiVoicePhase.PROCESSING
                        onFinalTranscriptCallback?.invoke(best)
                    } else {
                        _phase.value = AiVoicePhase.IDLE
                        onErrorCallback?.invoke("Suara tidak dikenali, silakan coba lagi.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val part = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (part.isNotEmpty()) {
                        _partialText.value = part
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching {
                recognizer.startListening(intent)
            }.onFailure {
                _phase.value = AiVoicePhase.IDLE
                _amplitude.value = 0f
                onError("Tidak dapat mengaktifkan pengenal suara: ${it.localizedMessage ?: "error"}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            if (_phase.value == AiVoicePhase.LISTENING) {
                _phase.value = AiVoicePhase.IDLE
            }
            _amplitude.value = 0f
        }
    }

    fun setProcessing(processing: Boolean) {
        mainHandler.post {
            if (processing) {
                _phase.value = AiVoicePhase.PROCESSING
            } else if (_phase.value == AiVoicePhase.PROCESSING) {
                _phase.value = AiVoicePhase.IDLE
            }
        }
    }

    fun speak(
        text: String,
        onDone: () -> Unit = {},
    ) {
        val clean = text
            .replace(Regex("[*_`#]"), "")
            .replace("→", " menjadi ")
            .trim()
        if (clean.isEmpty()) {
            onDone()
            return
        }
        mainHandler.post {
            onSpeechFinishedCallback = onDone
            val engine = tts
            if (!ttsReady || engine == null) {
                _phase.value = AiVoicePhase.IDLE
                onDone()
                return@post
            }
            val utteranceId = UUID.randomUUID().toString()
            _phase.value = AiVoicePhase.SPEAKING
            _amplitude.value = 0.6f
            val res = runCatching {
                engine.speak(clean.take(420), TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            }.getOrDefault(TextToSpeech.ERROR)
            if (res == TextToSpeech.ERROR) {
                _phase.value = AiVoicePhase.IDLE
                _amplitude.value = 0f
                onDone()
            }
        }
    }

    fun stopSpeaking() {
        mainHandler.post { stopSpeakingInternal() }
    }

    private fun stopSpeakingInternal() {
        onSpeechFinishedCallback = null
        runCatching { tts?.stop() }
        if (_phase.value == AiVoicePhase.SPEAKING) {
            _phase.value = AiVoicePhase.IDLE
            _amplitude.value = 0f
        }
    }

    fun release() {
        mainHandler.post {
            onFinalTranscriptCallback = null
            onErrorCallback = null
            onSpeechFinishedCallback = null
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            ttsReady = false
            _phase.value = AiVoicePhase.IDLE
            _amplitude.value = 0f
        }
    }
}
