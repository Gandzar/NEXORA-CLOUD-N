package com.nexoracloud.app.data.cloud

import android.content.Context
import android.util.Base64
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class SessionStatus {
    CHECKING,
    REFRESHING,
    CONNECTED,
    OFFLINE_KEPT,
    KEYSTORE_LOCKED,
    REVOKED_401,
    DISCONNECTED,
}

data class ProviderSessionState(
    val provider: String,
    val status: SessionStatus,
    val detail: String = "",
    val checkedAtMs: Long = 0L,
) {
    /** Sesi dianggap masih aktif / dipertahankan kecuali pengguna logout eksplisit atau token dicabut permanen (401). */
    val isPreservedOrActive: Boolean
        get() = status != SessionStatus.DISCONNECTED && status != SessionStatus.REVOKED_401
}

/**
 * Validator startup lintas penyedia cloud (Telegram TDLib, Google Drive, GitHub, WebDAV, FTP/SFTP, S3, Dropbox).
 *
 * Prinsip anti false-logout:
 * - Tidak pernah menghapus token/kredensial saat jaringan lambat, timeout, DNS gagal, atau HTTP 5xx.
 * - Tidak langsung menampilkan "belum terhubung" saat proses cek/refresh berlangsung.
 * - Hanya menandai REVOKED_401 bila server secara eksplisit menolak kredensial (401 / invalid_grant permanen).
 */
object CloudSessionValidator {
    private val _states = MutableStateFlow<Map<String, ProviderSessionState>>(emptyMap())
    val states: StateFlow<Map<String, ProviderSessionState>> = _states.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val hasStarted = AtomicBoolean(false)

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun statusFor(provider: String): ProviderSessionState =
        _states.value[provider] ?: ProviderSessionState(provider, SessionStatus.DISCONNECTED)

    fun setState(provider: String, status: SessionStatus, detail: String = "") {
        val next = ProviderSessionState(
            provider = provider,
            status = status,
            detail = detail,
            checkedAtMs = System.currentTimeMillis(),
        )
        _states.update { it + (provider to next) }
    }

    fun markExplicitLogout(provider: String) {
        setState(provider, SessionStatus.DISCONNECTED, "Logout oleh pengguna")
    }

    fun syncTelegramAuthStep(settings: SettingsStore, step: String, error: String) {
        if (settings.hasKeystoreLockedProvider(SettingsStore.PROVIDER_TELEGRAM) ||
            com.nexoracloud.app.data.tdlib.TelegramAccountStore.keystoreLocked.value
        ) {
            setState(
                SettingsStore.PROVIDER_TELEGRAM,
                SessionStatus.KEYSTORE_LOCKED,
                "Kunci perangkat berubah — kredensial tetap tersimpan di disk",
            )
            return
        }
        val mapped = when (step) {
            "Ready" -> ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.CONNECTED, "Sesi TDLib aktif")
            "Restoring", "WaitTdlibParameters", "Idle", "Initializing" ->
                if (settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM)) {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.CHECKING, "Memulihkan sesi Telegram…")
                } else {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED)
                }
            "LoggingOut" -> ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED, "Sedang keluar")
            "LoggedOut" ->
                if (settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM)) {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.OFFLINE_KEPT, "Sesi tersimpan dipertahankan")
                } else {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED)
                }
            "Error", "NativeUnavailable" ->
                if (settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM)) {
                    ProviderSessionState(
                        SettingsStore.PROVIDER_TELEGRAM,
                        SessionStatus.OFFLINE_KEPT,
                        error.ifBlank { "Menunggu koneksi — sesi tetap tersimpan" },
                    )
                } else {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED, error)
                }
            else ->
                if (settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM) && !settings.tgSessionVerified) {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED, "Menunggu verifikasi OTP/login")
                } else if (settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM)) {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.CHECKING, "Memeriksa status Telegram…")
                } else {
                    ProviderSessionState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED)
                }
        }
        _states.update { it + (SettingsStore.PROVIDER_TELEGRAM to mapped.copy(checkedAtMs = System.currentTimeMillis())) }
    }

    suspend fun validateAllOnStartup(ctx: Context, settings: SettingsStore, force: Boolean = false) {
        if (!force && !hasStarted.compareAndSet(false, true)) return
        val providers = listOf(
            SettingsStore.PROVIDER_TELEGRAM,
            SettingsStore.PROVIDER_GDRIVE,
            SettingsStore.PROVIDER_GITHUB,
            SettingsStore.PROVIDER_WEBDAV,
            SettingsStore.PROVIDER_FTP,
            SettingsStore.PROVIDER_S3,
            SettingsStore.PROVIDER_DROPBOX,
        )
        val hasAnySaved = providers.any { settings.hasSavedSessionOnDisk(it) }
        if (!hasAnySaved) {
            providers.forEach { setState(it, SessionStatus.DISCONNECTED) }
            return
        }

        // Tandai semua akun yang memiliki data tersimpan sebagai CHECKING agar UI tidak berkedip logout palsu
        providers.forEach { prov ->
            when {
                settings.hasKeystoreLockedProvider(prov) -> setState(
                    prov,
                    SessionStatus.KEYSTORE_LOCKED,
                    "Enkripsi terkunci sementara — token tetap aman di disk",
                )
                settings.hasSavedSessionOnDisk(prov) -> setState(prov, SessionStatus.CHECKING, "Memeriksa sesi…")
                else -> setState(prov, SessionStatus.DISCONNECTED)
            }
        }

        _isChecking.value = true
        try {
            coroutineScope {
                listOf(
                    async(Dispatchers.IO) { validateTelegram(settings) },
                    async(Dispatchers.IO) { validateGoogleDrive(settings) },
                    async(Dispatchers.IO) { validateGitHub(settings) },
                    async(Dispatchers.IO) { validateWebDav(settings) },
                    async(Dispatchers.IO) { validateFtp(settings) },
                    async(Dispatchers.IO) { validateS3(settings) },
                    async(Dispatchers.IO) { validateDropbox(settings) },
                ).awaitAll()
            }
        } finally {
            _isChecking.value = false
        }
        DebugLogger.auth(
            "INFO",
            "Validasi startup selesai",
            _states.value.entries.joinToString { "${it.key}=${it.value.status.name}" },
        )
    }

    private fun validateTelegram(settings: SettingsStore) {
        if (settings.hasKeystoreLockedProvider(SettingsStore.PROVIDER_TELEGRAM)) {
            setState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.KEYSTORE_LOCKED, "Kredensial terenkripsi tetap dipertahankan")
            return
        }
        if (!settings.hasSavedSessionOnDisk(SettingsStore.PROVIDER_TELEGRAM)) {
            setState(SettingsStore.PROVIDER_TELEGRAM, SessionStatus.DISCONNECTED)
            return
        }
        val step = Graph.td.auth.value.step
        syncTelegramAuthStep(settings, step, Graph.td.auth.value.error)
    }

    private suspend fun validateGoogleDrive(settings: SettingsStore) {
        val prov = SettingsStore.PROVIDER_GDRIVE
        if (settings.hasKeystoreLockedProvider(prov)) return
        val token = settings.str("gdrive_token").trim()
        val hasRefresh = (settings.str("gdrive_refresh_token").isNotBlank() || settings.str("google_refresh_token").isNotBlank()) &&
            settings.str("google_client_id").isNotBlank()
        if (token.isBlank() && !hasRefresh) {
            setState(prov, SessionStatus.DISCONNECTED)
            return
        }

        if (token.isNotBlank()) {
            try {
                val enc = URLEncoder.encode(token, "UTF-8")
                val r = Http.request("GET", "https://oauth2.googleapis.com/tokeninfo?access_token=$enc", timeoutMs = 12_000)
                if (r.ok) {
                    val label = runCatching { JSONObject(r.text).optString("email") }.getOrDefault("")
                        .ifBlank { settings.str("gdrive_email", "Google Drive") }
                    setState(prov, SessionStatus.CONNECTED, label)
                    return
                }
                // Jika token kedaluwarsa/401, coba refresh dulu sebelum memutuskan revoked
                if (r.code == 400 || r.code == 401) {
                    if (hasRefresh) {
                        attemptGoogleRefresh(settings)
                    } else {
                        setState(prov, SessionStatus.REVOKED_401, "Token Google Drive berakhir (HTTP ${r.code})")
                    }
                    return
                }
                // Error server sementara (429/5xx): pertahankan sesi!
                setState(prov, SessionStatus.OFFLINE_KEPT, "Server Google sementara sibuk (HTTP ${r.code})")
                return
            } catch (e: IOException) {
                setState(prov, SessionStatus.OFFLINE_KEPT, "Koneksi lambat/offline — sesi tetap tersimpan")
                return
            } catch (e: Exception) {
                setState(prov, SessionStatus.OFFLINE_KEPT, "Cek tertunda — sesi tetap tersimpan")
                return
            }
        }
        attemptGoogleRefresh(settings)
    }

    private suspend fun attemptGoogleRefresh(settings: SettingsStore) {
        val prov = SettingsStore.PROVIDER_GDRIVE
        setState(prov, SessionStatus.REFRESHING, "Memperbarui token Google Drive…")
        when (val res = GoogleAuthManager.refreshTokenDetailed(settings, prov)) {
            GoogleAuthManager.RefreshOutcome.SUCCESS -> setState(prov, SessionStatus.CONNECTED, settings.str("gdrive_email", "Google Drive"))
            GoogleAuthManager.RefreshOutcome.PERMANENT_REVOKED -> setState(prov, SessionStatus.REVOKED_401, "Akses Google Drive dicabut — silakan login ulang")
            GoogleAuthManager.RefreshOutcome.TRANSIENT_ERROR -> setState(prov, SessionStatus.OFFLINE_KEPT, "Refresh tertunda (jaringan) — sesi tetap tersimpan")
        }
    }

    private suspend fun validateGitHub(settings: SettingsStore) = withContext(Dispatchers.IO) {
        val prov = SettingsStore.PROVIDER_GITHUB
        if (settings.hasKeystoreLockedProvider(prov)) return@withContext
        val token = settings.str("gh_token").trim()
        if (token.isBlank()) {
            setState(prov, SessionStatus.DISCONNECTED)
            return@withContext
        }
        val apiBase = settings.str("gh_api", "https://api.github.com").trim().trimEnd('/').ifEmpty { "https://api.github.com" }
        try {
            val r = Http.request(
                "GET",
                "$apiBase/user",
                mapOf(
                    "Authorization" to "Bearer $token",
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28",
                ),
                timeoutMs = 12_000,
            )
            when {
                r.ok -> {
                    val user = runCatching { JSONObject(r.text).optString("login") }.getOrDefault("")
                        .ifBlank { settings.str("gh_user", "GitHub") }
                    if (user.isNotBlank() && user != "GitHub") settings.put("gh_user", user)
                    setState(prov, SessionStatus.CONNECTED, "@$user")
                }
                r.code == 401 -> setState(prov, SessionStatus.REVOKED_401, "PAT GitHub dicabut atau kedaluwarsa (HTTP 401)")
                else -> setState(prov, SessionStatus.OFFLINE_KEPT, "Respons GitHub HTTP ${r.code} — sesi dipertahankan")
            }
        } catch (_: Exception) {
            setState(prov, SessionStatus.OFFLINE_KEPT, "Offline/timeout — PAT GitHub tetap tersimpan")
        }
    }

    private suspend fun validateWebDav(settings: SettingsStore) = withContext(Dispatchers.IO) {
        val prov = SettingsStore.PROVIDER_WEBDAV
        if (settings.hasKeystoreLockedProvider(prov)) return@withContext
        val url = settings.str("webdav_url").trim().trimEnd('/')
        val user = settings.str("webdav_user").trim()
        val pass = settings.str("webdav_pass")
        if (url.isBlank() || user.isBlank() || pass.isBlank()) {
            setState(prov, SessionStatus.DISCONNECTED)
            return@withContext
        }
        try {
            val auth = "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val propBody = """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/></D:prop></D:propfind>"""
                .toByteArray(Charsets.UTF_8)
                .toRequestBody("application/xml; charset=utf-8".toMediaTypeOrNull())
            val req = Request.Builder()
                .url("$url/")
                .method("PROPFIND", propBody)
                .header("Authorization", auth)
                .header("Depth", "0")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299, 404 -> setState(prov, SessionStatus.CONNECTED, url)
                    401 -> setState(prov, SessionStatus.REVOKED_401, "Autentikasi WebDAV ditolak (HTTP 401)")
                    else -> setState(prov, SessionStatus.OFFLINE_KEPT, "Server WebDAV HTTP ${resp.code} — konfigurasi disimpan")
                }
            }
        } catch (_: Exception) {
            setState(prov, SessionStatus.OFFLINE_KEPT, "Server belum terjangkau — konfigurasi WebDAV disimpan")
        }
    }

    private fun validateFtp(settings: SettingsStore) {
        val prov = SettingsStore.PROVIDER_FTP
        if (settings.hasKeystoreLockedProvider(prov)) return
        val cfg = FtpConfig.fromSettings(settings)
        if (!cfg.isConfigured) {
            setState(prov, SessionStatus.DISCONNECTED)
            return
        }
        // Konfigurasi FTP/SFTP disimpan permanen; hindari koneksi SSH/FTP berat saat startup agar tidak memicu false logout.
        setState(prov, SessionStatus.CONNECTED, "${cfg.protocol}://${cfg.host}")
    }

    private fun validateS3(settings: SettingsStore) {
        val prov = SettingsStore.PROVIDER_S3
        if (settings.hasKeystoreLockedProvider(prov)) return
        val cfg = S3Config.fromSettings(settings)
        if (!cfg.isConfigured) {
            setState(prov, SessionStatus.DISCONNECTED)
            return
        }
        setState(prov, SessionStatus.CONNECTED, cfg.bucket)
    }

    private suspend fun validateDropbox(settings: SettingsStore) = withContext(Dispatchers.IO) {
        val prov = SettingsStore.PROVIDER_DROPBOX
        if (settings.hasKeystoreLockedProvider(prov)) return@withContext
        val tok = settings.str("dropbox_token").trim()
        val hasRefresh = settings.str("dropbox_refresh_token").isNotBlank() && settings.str("dropbox_app_key").isNotBlank()
        if (tok.isBlank() && !hasRefresh) {
            setState(prov, SessionStatus.DISCONNECTED)
            return@withContext
        }
        if (tok.isNotBlank()) {
            try {
                val label = DropboxApi.testToken(tok)
                setState(prov, SessionStatus.CONNECTED, label)
                return@withContext
            } catch (e: Exception) {
                val is401 = e.message?.contains("401") == true
                if (!is401) {
                    setState(prov, SessionStatus.OFFLINE_KEPT, "Offline/timeout — sesi Dropbox tetap disimpan")
                    return@withContext
                }
            }
        }
        if (hasRefresh) {
            setState(prov, SessionStatus.REFRESHING, "Memperbarui token Dropbox…")
            val ok = runCatching { DropboxAuthManager.refreshTokenIfPossible(settings) }.getOrDefault(false)
            if (ok) {
                setState(prov, SessionStatus.CONNECTED, settings.str("dropbox_email", "Dropbox"))
            } else {
                setState(prov, SessionStatus.OFFLINE_KEPT, "Refresh Dropbox tertunda — sesi tetap disimpan")
            }
        } else {
            setState(prov, SessionStatus.REVOKED_401, "Token Dropbox berakhir (HTTP 401)")
        }
    }
}
