package com.nexoracloud.engine

/**
 * Pemetaan error → pesan UI + kode numerik konsisten.
 * Voice 1–15, engine 100+.
 */
object EngineDiagnostics {
    const val OK = 0

    // Voice mirror 1–15
    // File / media 100–149
    const val PERMISSION = 100
    const val SCOPED_STORAGE = 101
    const val FILE_NOT_FOUND = 102
    const val TARGET_EXISTS = 103
    const val INVALID = 104
    const val IO = 105
    const val STORAGE_FULL = 106
    const val MEDIA_STORE = 107

    // Network / AI 150–179
    const val NETWORK = 150
    const val TIMEOUT = 151
    const val QUOTA = 152
    const val API_KEY = 153

    // Person / face 180–189
    const val PERSON_UNKNOWN = 180
    const val FACE_MODEL = 181

    // Cloud 190–199
    const val CLOUD = 190

    // Generic
    const val CANCELLED = 998
    const val UNKNOWN = 999

    data class UiError(
        val code: Int,
        val title: String,
        val detail: String,
        val recoverable: Boolean,
        val hint: String = "",
    ) {
        fun formatted(): String = buildString {
            append("[#$code] $title: $detail")
            if (hint.isNotBlank()) append(" — $hint")
        }
    }

    fun from(t: Throwable?): UiError {
        if (t == null) return UiError(UNKNOWN, "Error", "Tidak diketahui", true)
        return when (t) {
            is ActionError.PermissionDenied -> UiError(PERMISSION, "Izin ditolak", t.userMessage(), false, "Buka pengaturan aplikasi dan izinkan penyimpanan/mikrofon")
            is ActionError.ScopedStorageRequired -> UiError(SCOPED_STORAGE, "Akses terbatas", t.userMessage(), true, "Setujui dialog sistem Android")
            is ActionError.FileNotFound -> UiError(FILE_NOT_FOUND, "File tidak ada", t.userMessage(), true)
            is ActionError.TargetAlreadyExists -> UiError(TARGET_EXISTS, "Sudah ada", t.userMessage(), true, "Ganti nama tujuan")
            is ActionError.InvalidRequest -> {
                val msg = t.userMessage()
                if (msg.contains("API key", ignoreCase = true) || msg.contains("API_KEY", ignoreCase = true)) {
                    UiError(API_KEY, "API Key AI", msg, false, "Periksa API Key Gemini di Pengaturan / Pusat AI")
                } else {
                    UiError(INVALID, "Permintaan tidak valid", msg, true)
                }
            }
            is ActionError.Io -> UiError(IO, "Gagal I/O", t.userMessage(), true)
            is ActionError.StorageFull -> UiError(STORAGE_FULL, "Penyimpanan penuh", t.userMessage(), false, "Hapus file tidak terpakai")
            is ActionError.MediaStore -> UiError(MEDIA_STORE, "MediaStore", t.userMessage(), true)
            is ActionError.Network -> UiError(NETWORK, "Jaringan / AI", t.userMessage(), true, "Cek internet & API key")
            is ActionError.Timeout -> UiError(TIMEOUT, "Timeout", t.userMessage(), true)
            is ActionError.QuotaExceeded -> UiError(QUOTA, "Kuota habis", t.userMessage(), false, "Tunggu atau ganti key/billing Gemini")
            is ActionError.PersonUnknown -> UiError(PERSON_UNKNOWN, "Orang belum dikenal", t.userMessage(), true, "Kirim foto referensi wajah")
            is ActionError.FaceModelMissing -> UiError(FACE_MODEL, "Model wajah", t.userMessage(), false)
            is ActionError.Cloud -> UiError(CLOUD, "Cloud ${t.provider}", t.userMessage(), true, "Login ulang provider cloud")
            is ActionError.Voice -> UiError(t.code.coerceIn(1, 15), "Suara", t.userMessage(), VoiceErrorCodes.recoverable(t.code), VoiceErrorCodes.hint(t.code))
            is ActionError.Cancelled -> UiError(CANCELLED, "Dibatalkan", "Operasi dibatalkan", true)
            is ActionError.NotSupported -> UiError(INVALID, "Tidak didukung", t.userMessage(), false)
            is ActionError -> UiError(UNKNOWN, "Error", t.userMessage(), true)
            is SecurityException -> UiError(PERMISSION, "Izin", t.message ?: "SecurityException", false)
            is java.io.FileNotFoundException -> UiError(FILE_NOT_FOUND, "File", t.message ?: "File tidak ditemukan", true)
            is java.net.SocketTimeoutException -> UiError(TIMEOUT, "Timeout", t.message ?: "Timeout jaringan", true)
            is java.io.IOException -> {
                val m = t.message.orEmpty()
                if (m.contains("HTTP 429", true) || m.contains("quota", true)) {
                    UiError(QUOTA, "Kuota habis", m, false, "Tunggu sebentar atau ganti API Key/billing")
                } else {
                    UiError(IO, "IO", m.ifBlank { "IOException" }, true)
                }
            }
            else -> {
                val m = t.message.orEmpty()
                when {
                    m.contains("API key", true) || m.contains("API_KEY_INVALID", true) ->
                        UiError(API_KEY, "API Key AI", m, false, "Periksa API Key Gemini di pengaturan")
                    m.contains("quota", true) || m.contains("429", true) ->
                        UiError(QUOTA, "Kuota habis", m, false, "Tunggu atau ganti key/billing Gemini")
                    m.contains("timeout", true) ->
                        UiError(TIMEOUT, "Timeout", m, true, "Periksa koneksi internet lalu coba lagi")
                    else -> UiError(UNKNOWN, t.javaClass.simpleName, m.ifBlank { "tanpa pesan" }, true)
                }
            }
        }
    }

    fun fromVoiceCode(code: Int) = UiError(
        code = code.coerceIn(1, 15),
        title = "Mikrofon",
        detail = VoiceErrorCodes.message(code),
        recoverable = VoiceErrorCodes.recoverable(code),
        hint = VoiceErrorCodes.hint(code),
    )
}
