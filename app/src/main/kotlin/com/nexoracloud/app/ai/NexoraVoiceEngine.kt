package com.nexoracloud.app.ai

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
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
 * Mesin suara hemat daya & tahan gangguan untuk Nexora AI Live:
 * - Lazy-init TextToSpeech (tidak mengikat layanan suara saat aplikasi baru dibuka)
 * - Penanganan lengkap kode error Android SpeechRecognizer (1–15) dalam bahasa Indonesia
 * - Pemulihan otomatis (reset binder, cooldown, fallback on-device API 31+, fallback bahasa sistem)
 * - Token sesi (sessionId) agar callback lama tidak pernah memicu error palsu (kode 5 / 11)
 * - Watchdog batas tunggu agar indikator mikrofon tidak pernah macet
 * - AudioFocus transient (ducking sopan saat ada musik atau panggilan)
 * - Pemotongan teks TTS di batas kalimat agar tidak terpotong di tengah kata.
 */
class NexoraVoiceEngine(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private var activeFocusRequest: AudioFocusRequest? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerIsOnDevice = false
    private var preferOnDeviceSession = false
    private var useDeviceDefaultLanguage = false

    private var activeSessionId = 0L
    private var activeRetryRunnable: Runnable? = null
    private var watchdogRunnable: Runnable? = null
    private var lastCancelAtMs = 0L

    private var tts: TextToSpeech? = null
    private var ttsInitializing = false
    private var ttsReady = false
    private val pendingSpeakQueue = ArrayList<Pair<String, () -> Unit>>()

    private var onFinalTranscriptCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onStatusHintCallback: ((String) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null

    private val idleDestroyRunnable = Runnable {
        if (_phase.value == AiVoicePhase.IDLE) {
            destroyRecognizerNow()
            abandonAudioFocus()
        }
    }

    private val _phase = MutableStateFlow(AiVoicePhase.IDLE)
    val phase: StateFlow<AiVoicePhase> = _phase.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(false)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    val isRecognitionAvailable: Boolean
        get() = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false) ||
            isOnDeviceAvailable

    private val isOnDeviceAvailable: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        } else {
            false
        }

    companion object {
        private const val ERR_NETWORK_TIMEOUT = 1
        private const val ERR_NETWORK = 2
        private const val ERR_AUDIO = 3
        private const val ERR_SERVER = 4
        private const val ERR_CLIENT = 5
        private const val ERR_SPEECH_TIMEOUT = 6
        private const val ERR_NO_MATCH = 7
        private const val ERR_RECOGNIZER_BUSY = 8
        private const val ERR_INSUFFICIENT_PERMISSIONS = 9
        private const val ERR_TOO_MANY_REQUESTS = 10
        private const val ERR_SERVER_DISCONNECTED = 11
        private const val ERR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERR_LANGUAGE_UNAVAILABLE = 13
        private const val ERR_CANNOT_CHECK_SUPPORT = 14
        private const val ERR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS = 15

        private const val IDLE_DESTROY_DELAY_MS = 15_000L
        private const val REBIND_COOLDOWN_MS = 180L
        private const val MAX_LISTENING_WATCHDOG_MS = 28_000L
        private const val MAX_AUTO_RETRIES = 2

        private val markdownStripRegex = Regex("[*_`#]")
        private val whitespaceRegex = Regex("\\s+")
    }

    private fun ensureTtsInitialized() {
        if (ttsReady && tts != null) return
        if (ttsInitializing) return
        ttsInitializing = true
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                mainHandler.post {
                    ttsInitializing = false
                    if (status == TextToSpeech.SUCCESS) {
                        val engine = tts
                        if (engine != null) {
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
                                    mainHandler.post { finishSpeakingTurn() }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(utteranceId: String?) {
                                    mainHandler.post { finishSpeakingTurn() }
                                }

                                override fun onError(utteranceId: String?, errorCode: Int) {
                                    mainHandler.post { finishSpeakingTurn() }
                                }
                            })
                            ttsReady = true
                            _ttsAvailable.value = true
                            val queued = pendingSpeakQueue.toList()
                            pendingSpeakQueue.clear()
                            if (queued.isNotEmpty()) {
                                queued.dropLast(1).forEach { it.second() }
                                val (txt, cb) = queued.last()
                                speakInternal(txt, cb)
                            }
                        }
                    } else {
                        ttsReady = false
                        _ttsAvailable.value = false
                        val queued = pendingSpeakQueue.toList()
                        pendingSpeakQueue.clear()
                        queued.forEach { it.second() }
                    }
                }
            }
        }.onFailure {
            ttsInitializing = false
            ttsReady = false
            _ttsAvailable.value = false
            val queued = pendingSpeakQueue.toList()
            pendingSpeakQueue.clear()
            queued.forEach { it.second() }
        }
    }

    private fun finishSpeakingTurn() {
        val cb = onSpeechFinishedCallback
        onSpeechFinishedCallback = null
        if (_phase.value == AiVoicePhase.SPEAKING) {
            _phase.value = AiVoicePhase.IDLE
        }
        _amplitude.value = 0f
        abandonAudioFocus()
        cb?.invoke()
    }

    private fun requestTransientAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            val req = activeFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
                .also { activeFocusRequest = it }
            am.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        val req = activeFocusRequest ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    fun startListening(
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        onStatusHint: ((String) -> Unit)? = null,
    ) {
        mainHandler.post {
            cancelPendingRetryAndWatchdog()
            mainHandler.removeCallbacks(idleDestroyRunnable)
            stopSpeakingInternal()

            if (!isRecognitionAvailable) {
                _phase.value = AiVoicePhase.IDLE
                onError("Layanan pengenalan suara perangkat tidak tersedia. Pastikan layanan Google atau pengenal suara aktif, atau ketik perintah.")
                return@post
            }

            requestTransientAudioFocus()
            onFinalTranscriptCallback = onFinalResult
            onErrorCallback = onError
            onStatusHintCallback = onStatusHint
            _partialText.value = ""
            _amplitude.value = 0.15f
            _phase.value = AiVoicePhase.LISTENING

            val sessionId = ++activeSessionId
            val elapsedSinceCancel = android.os.SystemClock.elapsedRealtime() - lastCancelAtMs
            val startDelay = if (lastCancelAtMs > 0L && elapsedSinceCancel < REBIND_COOLDOWN_MS) {
                REBIND_COOLDOWN_MS - elapsedSinceCancel
            } else {
                0L
            }

            if (startDelay > 0L) {
                val r = Runnable {
                    activeRetryRunnable = null
                    if (sessionId == activeSessionId) {
                        beginRecognizerSession(
                            sessionId = sessionId,
                            retryCount = 0,
                            useOnDevice = preferOnDeviceSession && isOnDeviceAvailable,
                            forceRecreate = false,
                        )
                    }
                }
                activeRetryRunnable = r
                mainHandler.postDelayed(r, startDelay)
            } else {
                beginRecognizerSession(
                    sessionId = sessionId,
                    retryCount = 0,
                    useOnDevice = preferOnDeviceSession && isOnDeviceAvailable,
                    forceRecreate = false,
                )
            }
        }
    }

    private fun beginRecognizerSession(
        sessionId: Long,
        retryCount: Int,
        useOnDevice: Boolean,
        forceRecreate: Boolean,
    ) {
        if (sessionId != activeSessionId) return

        val needNew = forceRecreate || speechRecognizer == null || recognizerIsOnDevice != useOnDevice
        val recognizer: SpeechRecognizer = if (needNew) {
            destroyRecognizerNow()
            createRecognizer(useOnDevice) ?: run {
                // Jika on-device gagal dibuat, coba sekali fallback ke recognizer bawaan sistem
                if (useOnDevice && SpeechRecognizer.isRecognitionAvailable(appContext)) {
                    preferOnDeviceSession = false
                    createRecognizer(false)
                } else {
                    null
                }
            } ?: run {
                deliverTerminalError(
                    sessionId,
                    "Gagal memulai layanan mikrofon. Pastikan layanan pengenalan suara HP aktif.",
                )
                return
            }
        } else {
            val existing = speechRecognizer!!
            runCatching { existing.cancel() }
            existing
        }

        speechRecognizer = recognizer
        recognizerIsOnDevice = useOnDevice

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionId) return
                _phase.value = AiVoicePhase.LISTENING
                scheduleWatchdog(sessionId)
            }

            override fun onBeginningOfSpeech() {
                if (sessionId != activeSessionId) return
                _amplitude.value = 0.45f
                scheduleWatchdog(sessionId)
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (sessionId != activeSessionId) return
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                _amplitude.value = norm
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (sessionId != activeSessionId) return
                _amplitude.value = 0.12f
            }

            override fun onError(error: Int) {
                if (sessionId != activeSessionId) return
                cancelWatchdogOnly()
                handleRecognizerError(
                    sessionId = sessionId,
                    error = error,
                    retryCount = retryCount,
                    currentOnDevice = useOnDevice,
                )
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionId) return
                cancelPendingRetryAndWatchdog()
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull()?.trim().orEmpty()
                val finalCb = onFinalTranscriptCallback
                val errCb = onErrorCallback
                onFinalTranscriptCallback = null
                onErrorCallback = null
                onStatusHintCallback = null
                _partialText.value = ""
                _amplitude.value = 0f
                if (best.isNotEmpty()) {
                    _phase.value = AiVoicePhase.PROCESSING
                    finalCb?.invoke(best)
                } else {
                    _phase.value = AiVoicePhase.IDLE
                    scheduleIdleCleanup()
                    errCb?.invoke("Suara belum jelas, coba ulangi.")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionId) return
                val part = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (part.isNotEmpty()) {
                    _partialText.value = part
                    scheduleWatchdog(sessionId)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = buildRecognizerIntent(useDeviceDefaultLanguage)
        scheduleWatchdog(sessionId)
        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            cancelWatchdogOnly()
            destroyRecognizerNow()
            if (retryCount < 1) {
                scheduleRetry(
                    sessionId = sessionId,
                    delayMs = 350L,
                    retryCount = retryCount + 1,
                    useOnDevice = !useOnDevice && isOnDeviceAvailable,
                    forceRecreate = true,
                    hint = "Menyetel ulang mikrofon…",
                )
            } else {
                deliverTerminalError(
                    sessionId,
                    "Tidak dapat mengaktifkan pengenal suara: ${it.localizedMessage ?: "layanan tidak merespons"}.",
                )
            }
        }
    }

    private fun handleRecognizerError(
        sessionId: Long,
        error: Int,
        retryCount: Int,
        currentOnDevice: Boolean,
    ) {
        // Izin kurang tidak boleh di-retry
        if (error == ERR_INSUFFICIENT_PERMISSIONS) {
            destroyRecognizerNow()
            deliverTerminalError(sessionId, errorMessageForCode(error))
            return
        }

        // Fallback bahasa sistem bila id-ID tidak didukung / belum terunduh (kode 12 / 13)
        if ((error == ERR_LANGUAGE_NOT_SUPPORTED || error == ERR_LANGUAGE_UNAVAILABLE) &&
            !useDeviceDefaultLanguage && retryCount < MAX_AUTO_RETRIES
        ) {
            useDeviceDefaultLanguage = true
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = 280L,
                retryCount = retryCount + 1,
                useOnDevice = currentOnDevice,
                forceRecreate = true,
                hint = "Menyesuaikan bahasa suara perangkat…",
            )
            return
        }

        // Jaringan bermasalah (kode 1 / 2): coba otomatis beralih ke pengenalan offline jika tersedia
        if ((error == ERR_NETWORK || error == ERR_NETWORK_TIMEOUT) &&
            !currentOnDevice && isOnDeviceAvailable && retryCount < MAX_AUTO_RETRIES
        ) {
            preferOnDeviceSession = true
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = 260L,
                retryCount = retryCount + 1,
                useOnDevice = true,
                forceRecreate = true,
                hint = "Jaringan suara lambat — beralih ke mode offline…",
            )
            return
        }

        // Layanan terputus / error server (kode 11 / 4): reset binder dan coba fallback offline bila ada
        if ((error == ERR_SERVER_DISCONNECTED || error == ERR_SERVER) && retryCount < MAX_AUTO_RETRIES) {
            val switchToOnDevice = !currentOnDevice && isOnDeviceAvailable
            if (switchToOnDevice) preferOnDeviceSession = true
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = if (switchToOnDevice) 320L else 420L,
                retryCount = retryCount + 1,
                useOnDevice = if (switchToOnDevice) true else currentOnDevice,
                forceRecreate = true,
                hint = if (switchToOnDevice) {
                    "Layanan suara terputus — beralih ke pengenal offline…"
                } else {
                    "Menyambungkan ulang layanan suara…"
                },
            )
            return
        }

        // Error klien (kode 5): sering terjadi karena start/stop cepat — reset bersih lalu coba ulang sekali
        if (error == ERR_CLIENT && retryCount < 1) {
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = 360L,
                retryCount = retryCount + 1,
                useOnDevice = currentOnDevice,
                forceRecreate = true,
                hint = "Menyetel ulang mikrofon…",
            )
            return
        }

        // Mesin sibuk (kode 8): beri jeda singkat agar sesi lama benar-benar dilepas
        if (error == ERR_RECOGNIZER_BUSY && retryCount < 1) {
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = 520L,
                retryCount = retryCount + 1,
                useOnDevice = currentOnDevice,
                forceRecreate = true,
                hint = "Menunggu mesin suara siap…",
            )
            return
        }

        // Terlalu banyak permintaan (kode 10): beri jeda cooldown lebih panjang sekali
        if (error == ERR_TOO_MANY_REQUESTS && retryCount < 1) {
            destroyRecognizerNow()
            scheduleRetry(
                sessionId = sessionId,
                delayMs = 1_200L,
                retryCount = retryCount + 1,
                useOnDevice = isOnDeviceAvailable,
                forceRecreate = true,
                hint = "Memberi jeda sejenak pada layanan suara…",
            )
            return
        }

        // Untuk error binder lain, bersihkan recognizer agar sesi berikutnya selalu segar
        if (error in setOf(ERR_SERVER, ERR_CLIENT, ERR_RECOGNIZER_BUSY, ERR_SERVER_DISCONNECTED, ERR_TOO_MANY_REQUESTS)) {
            destroyRecognizerNow()
        }
        deliverTerminalError(sessionId, errorMessageForCode(error))
    }

    private fun scheduleRetry(
        sessionId: Long,
        delayMs: Long,
        retryCount: Int,
        useOnDevice: Boolean,
        forceRecreate: Boolean,
        hint: String,
    ) {
        if (sessionId != activeSessionId) return
        _partialText.value = ""
        _amplitude.value = 0.12f
        _phase.value = AiVoicePhase.LISTENING
        onStatusHintCallback?.invoke(hint)
        val r = Runnable {
            activeRetryRunnable = null
            if (sessionId == activeSessionId) {
                beginRecognizerSession(
                    sessionId = sessionId,
                    retryCount = retryCount,
                    useOnDevice = useOnDevice,
                    forceRecreate = forceRecreate,
                )
            }
        }
        activeRetryRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun scheduleWatchdog(sessionId: Long) {
        cancelWatchdogOnly()
        val r = Runnable {
            watchdogRunnable = null
            if (sessionId != activeSessionId || _phase.value != AiVoicePhase.LISTENING) return@Runnable
            destroyRecognizerNow()
            deliverTerminalError(sessionId, "Pengenalan suara tidak merespons. Silakan ketuk mikrofon lagi.")
        }
        watchdogRunnable = r
        mainHandler.postDelayed(r, MAX_LISTENING_WATCHDOG_MS)
    }

    private fun cancelWatchdogOnly() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
    }

    private fun cancelPendingRetryAndWatchdog() {
        activeRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        activeRetryRunnable = null
        cancelWatchdogOnly()
    }

    private fun deliverTerminalError(sessionId: Long, msg: String) {
        if (sessionId != activeSessionId) return
        cancelPendingRetryAndWatchdog()
        val cb = onErrorCallback
        onErrorCallback = null
        onFinalTranscriptCallback = null
        onStatusHintCallback = null
        _phase.value = AiVoicePhase.IDLE
        _amplitude.value = 0f
        _partialText.value = ""
        scheduleIdleCleanup()
        cb?.invoke(msg)
    }

    private fun createRecognizer(useOnDevice: Boolean): SpeechRecognizer? = runCatching {
        if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }
    }.getOrNull()

    private fun destroyRecognizerNow() {
        val rec = speechRecognizer
        speechRecognizer = null
        recognizerIsOnDevice = false
        if (rec != null) {
            lastCancelAtMs = android.os.SystemClock.elapsedRealtime()
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }

    private fun buildRecognizerIntent(useSystemLocale: Boolean): Intent {
        val langTag = if (useSystemLocale) {
            Locale.getDefault().toLanguageTag().ifBlank { "id-ID" }
        } else {
            "id-ID"
        }
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1_200L)
        }
    }

    private fun errorMessageForCode(error: Int): String = when (error) {
        ERR_NETWORK_TIMEOUT -> "Waktu tunggu jaringan pengenalan suara habis. Periksa koneksi internet Anda."
        ERR_NETWORK -> "Koneksi internet untuk pengenalan suara bermasalah."
        ERR_AUDIO -> "Gagal merekam audio dari mikrofon. Pastikan mikrofon tidak dipakai aplikasi lain."
        ERR_SERVER -> "Layanan pengenalan suara sedang bermasalah. Coba ulangi sebentar lagi."
        ERR_CLIENT -> "Koneksi mikrofon terganggu dan sudah disetel ulang. Silakan coba lagi."
        ERR_SPEECH_TIMEOUT -> "Tidak ada suara terdeteksi."
        ERR_NO_MATCH -> "Suara belum jelas, coba ulangi."
        ERR_RECOGNIZER_BUSY -> "Mesin suara sedang sibuk. Tunggu sebentar lalu coba lagi."
        ERR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon belum diberikan."
        ERR_TOO_MANY_REQUESTS -> "Terlalu banyak permintaan suara. Tunggu beberapa detik lalu coba lagi."
        ERR_SERVER_DISCONNECTED -> "Layanan pengenalan suara terputus oleh sistem. Pastikan layanan Google tidak dibatasi baterai."
        ERR_LANGUAGE_NOT_SUPPORTED -> "Bahasa Indonesia belum didukung di layanan suara perangkat ini."
        ERR_LANGUAGE_UNAVAILABLE -> "Paket bahasa pengenalan suara belum terunduh atau tidak tersedia."
        ERR_CANNOT_CHECK_SUPPORT -> "Layanan suara perangkat tidak dapat memeriksa dukungan bahasa."
        ERR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "Gagal memantau unduhan paket bahasa suara."
        else -> "Pengenalan suara berhenti sementara. Silakan coba lagi."
    }

    private fun scheduleIdleCleanup() {
        mainHandler.removeCallbacks(idleDestroyRunnable)
        mainHandler.postDelayed(idleDestroyRunnable, IDLE_DESTROY_DELAY_MS)
    }

    fun stopListening() {
        mainHandler.post {
            activeSessionId++
            cancelPendingRetryAndWatchdog()
            onFinalTranscriptCallback = null
            onErrorCallback = null
            onStatusHintCallback = null
            lastCancelAtMs = android.os.SystemClock.elapsedRealtime()
            runCatching { speechRecognizer?.cancel() }
            if (_phase.value == AiVoicePhase.LISTENING) {
                _phase.value = AiVoicePhase.IDLE
            }
            _partialText.value = ""
            _amplitude.value = 0f
            scheduleIdleCleanup()
        }
    }

    fun setProcessing(processing: Boolean) {
        mainHandler.post {
            if (processing) {
                cancelPendingRetryAndWatchdog()
                mainHandler.removeCallbacks(idleDestroyRunnable)
                _phase.value = AiVoicePhase.PROCESSING
            } else if (_phase.value == AiVoicePhase.PROCESSING) {
                _phase.value = AiVoicePhase.IDLE
                scheduleIdleCleanup()
            }
        }
    }

    fun speak(
        text: String,
        onDone: () -> Unit = {},
    ) {
        val clean = truncateAtSentenceBoundary(
            text.replace(markdownStripRegex, "")
                .replace("→", " menjadi ")
                .replace(whitespaceRegex, " ")
                .trim(),
            maxChars = 420,
        )
        if (clean.isEmpty()) {
            onDone()
            return
        }
        mainHandler.post {
            if (!ttsReady || tts == null) {
                pendingSpeakQueue += (clean to onDone)
                ensureTtsInitialized()
            } else {
                speakInternal(clean, onDone)
            }
        }
    }

    private fun speakInternal(clean: String, onDone: () -> Unit) {
        val engine = tts
        if (!ttsReady || engine == null) {
            _phase.value = AiVoicePhase.IDLE
            onDone()
            return
        }
        requestTransientAudioFocus()
        onSpeechFinishedCallback = onDone
        val utteranceId = UUID.randomUUID().toString()
        _phase.value = AiVoicePhase.SPEAKING
        _amplitude.value = 0.6f
        val res = runCatching {
            engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (res == TextToSpeech.ERROR) {
            finishSpeakingTurn()
        }
    }

    /** Potong teks TTS di batas kalimat/koma terdekat agar tidak memutus kata di tengah. */
    private fun truncateAtSentenceBoundary(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val slice = text.substring(0, maxChars)
        val lastSentence = maxOf(
            slice.lastIndexOf(". "),
            slice.lastIndexOf("! "),
            slice.lastIndexOf("? "),
        )
        if (lastSentence >= maxChars / 2) return slice.substring(0, lastSentence + 1).trim()
        val lastComma = slice.lastIndexOf(", ")
        if (lastComma >= maxChars * 2 / 3) return slice.substring(0, lastComma).trim()
        val lastSpace = slice.lastIndexOf(' ')
        return if (lastSpace > maxChars / 2) slice.substring(0, lastSpace).trim() else slice.trim()
    }

    fun stopSpeaking() {
        mainHandler.post { stopSpeakingInternal() }
    }

    private fun stopSpeakingInternal() {
        onSpeechFinishedCallback = null
        pendingSpeakQueue.clear()
        runCatching { tts?.stop() }
        if (_phase.value == AiVoicePhase.SPEAKING) {
            _phase.value = AiVoicePhase.IDLE
            _amplitude.value = 0f
            abandonAudioFocus()
        }
    }

    fun release() {
        mainHandler.post {
            activeSessionId++
            cancelPendingRetryAndWatchdog()
            mainHandler.removeCallbacks(idleDestroyRunnable)
            onFinalTranscriptCallback = null
            onErrorCallback = null
            onStatusHintCallback = null
            onSpeechFinishedCallback = null
            pendingSpeakQueue.clear()
            destroyRecognizerNow()
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            ttsReady = false
            ttsInitializing = false
            abandonAudioFocus()
            _phase.value = AiVoicePhase.IDLE
            _partialText.value = ""
            _amplitude.value = 0f
        }
    }
}
