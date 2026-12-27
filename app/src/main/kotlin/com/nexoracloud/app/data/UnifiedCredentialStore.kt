package com.nexoracloud.app.data

import android.content.Context
import com.nexoracloud.app.data.tdlib.TelegramAccountStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Informasi peringatan saat Android Keystore atau file sesi gagal didekripsi.
 * Digunakan untuk menampilkan dialog peringatan eksplisit agar pengguna tahu
 * data asli di penyimpanan tetap diamankan (tidak dihapus/di-reset).
 */
data class SessionDecryptionWarning(
    val module: String,
    val message: String,
    val affectedProviders: List<String> = emptyList(),
    val technicalDetail: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Single Source of Truth berversi (`storage_version = 2`) untuk seluruh kredensial & sesi cloud:
 * - Telegram (API ID, API Hash, Bot Token, multi-akun & akun aktif, proxy, cloud chat)
 * - Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, Dropbox
 *
 * Prinsip wajib:
 * 1. Nama file SharedPreferences & key schema TIDAK pernah berubah sembarangan antar-update APK.
 * 2. Migrasi otomatis non-destruktif: tidak pernah menghapus data lama sebelum migrasi ke skema v2 terkonfirmasi sukses.
 * 3. Anti-Wipe: kegagalan dekripsi AndroidKeyStore TIDAK pernah menimpa, menghapus, atau mengosongkan blob asli.
 */
object UnifiedCredentialStore {
    const val STORAGE_VERSION = 2
    const val KEY_STORAGE_VERSION = "storage_version"
    const val KEY_MIGRATED_AT_MS = "storage_migrated_at_ms"

    /** Nama SharedPreferences & berkas vault permanen (dikunci selamanya agar update/re-sign APK aman). */
    const val UNIFIED_PREFS_NAME = "nexora_unified_vault_v2"
    const val LEGACY_SETTINGS_PREFS_NAME = "nexora_native_settings"
    const val LEGACY_TG_ACCOUNTS_PREFS_NAME = "nexora_tg_accounts"
    const val LEGACY_TDLIB_PREFS_NAME = "nexora_tdlib_prefs"

    private const val KEY_UNIFIED_SNAPSHOT_ENC = "unified_snapshot_enc"
    private const val UNIFIED_MIRROR_FILENAME = "nexora_unified_vault_v2.enc"

    private val lock = Any()
    @Volatile private var migrationAttempted = false

    private val _decryptionWarning = MutableStateFlow<SessionDecryptionWarning?>(null)
    val decryptionWarning: StateFlow<SessionDecryptionWarning?> = _decryptionWarning.asStateFlow()

    private val _warningDismissed = MutableStateFlow(false)
    val warningDismissed: StateFlow<Boolean> = _warningDismissed.asStateFlow()

    fun reportDecryptionFailure(
        ctx: Context?,
        module: String,
        provider: String?,
        reason: String,
    ) {
        val friendly = "Gagal membaca sesi lama, data asli tetap diamankan"
        val current = _decryptionWarning.value
        val mergedProviders = buildList {
            current?.affectedProviders?.forEach { if (it !in this) add(it) }
            if (!provider.isNullOrBlank() && provider !in this) add(provider)
        }
        val detail = if (reason.isNotBlank()) "$module: $reason" else module
        _decryptionWarning.value = SessionDecryptionWarning(
            module = module,
            message = friendly,
            affectedProviders = mergedProviders,
            technicalDetail = detail,
            timestampMs = System.currentTimeMillis(),
        )
        _warningDismissed.value = false
        DebugLogger.system("WARN", "$friendly [$detail]")
        if (ctx != null) {
            runCatching {
                AppHealthLogger.logError(ctx.applicationContext, module, "$friendly ($reason)")
            }
        }
    }

    fun dismissWarningForSession() {
        _warningDismissed.value = true
    }

    fun clearWarningState() {
        _decryptionWarning.value = null
        _warningDismissed.value = false
    }

    fun unifiedMirrorFile(ctx: Context): File =
        File(ctx.applicationContext.filesDir, UNIFIED_MIRROR_FILENAME)

    fun currentVersion(ctx: Context): Int {
        val c = ctx.applicationContext
        val up = c.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE)
        val sp = c.getSharedPreferences(LEGACY_SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        return maxOf(up.getInt(KEY_STORAGE_VERSION, 0), sp.getInt(KEY_STORAGE_VERSION, 0))
    }

    fun hasAnyKeystoreLock(settings: SettingsStore? = null): Boolean {
        val sLock = settings?.let {
            it.tgKeystoreLocked || it.keystoreLockedKeys.isNotEmpty()
        } ?: false
        return sLock || TelegramAccountStore.keystoreLocked.value || _decryptionWarning.value != null
    }

    /**
     * Migrasi otomatis satu kali saat startup ke skema terpusat `storage_version = 2`.
     * Tidak menghapus key/file lama sebelum migrasi terkonfirmasi sukses,
     * dan tidak menimpa data jika terdeteksi kunci Keystore yang sedang terkunci.
     */
    fun ensureMigratedAndSynced(ctx: Context, settings: SettingsStore) {
        val c = ctx.applicationContext
        synchronized(lock) {
            if (hasAnyKeystoreLock(settings)) {
                DebugLogger.system("WARN", "Migrasi ke storage_version=$STORAGE_VERSION ditunda karena ada kunci Keystore terkunci; data asli aman.")
                return
            }

            // 1. Jika SharedPreferences kosong namun ada unified mirror terenkripsi di filesDir, pulihkan dulu
            restoreFromUnifiedMirrorIfMissing(c, settings)

            val prevVer = currentVersion(c)
            if (prevVer < STORAGE_VERSION || !migrationAttempted) {
                migrationAttempted = true
                val ok = syncUnifiedSnapshotLocked(c, settings)
                if (ok) {
                    val now = System.currentTimeMillis()
                    c.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putInt(KEY_STORAGE_VERSION, STORAGE_VERSION)
                        .putLong(KEY_MIGRATED_AT_MS, now)
                        .commit()
                    c.getSharedPreferences(LEGACY_SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putInt(KEY_STORAGE_VERSION, STORAGE_VERSION)
                        .apply()
                    if (prevVer < STORAGE_VERSION) {
                        DebugLogger.system(
                            "INFO",
                            "Migrasi penyimpanan terpusat dari v$prevVer -> storage_version=$STORAGE_VERSION berhasil tanpa menghapus data lama.",
                        )
                    }
                }
            }
        }
    }

    fun syncAfterMutation(ctx: Context, settings: SettingsStore) {
        val c = ctx.applicationContext
        synchronized(lock) {
            if (hasAnyKeystoreLock(settings)) {
                DebugLogger.system("WARN", "Lewati sinkronisasi UnifiedVault karena Keystore sedang terkunci")
                return
            }
            val ok = syncUnifiedSnapshotLocked(c, settings)
            if (ok) {
                val up = c.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE)
                if (up.getInt(KEY_STORAGE_VERSION, 0) < STORAGE_VERSION) {
                    up.edit()
                        .putInt(KEY_STORAGE_VERSION, STORAGE_VERSION)
                        .putLong(KEY_MIGRATED_AT_MS, System.currentTimeMillis())
                        .commit()
                }
            }
        }
    }

    private fun syncUnifiedSnapshotLocked(ctx: Context, settings: SettingsStore): Boolean {
        return runCatching {
            val payloadJson = exportUnifiedJson(settings, includeSecrets = true).toString()
            val encrypted = SessionVaultCrypto.encrypt(payloadJson)
            val up = ctx.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE)
            val prefSaved = up.edit()
                .putString(KEY_UNIFIED_SNAPSHOT_ENC, encrypted)
                .putInt(KEY_STORAGE_VERSION, STORAGE_VERSION)
                .commit()

            val target = unifiedMirrorFile(ctx)
            val tmp = File(ctx.filesDir, "$UNIFIED_MIRROR_FILENAME.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(encrypted.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            prefSaved && target.isFile && target.length() > 0L
        }.onFailure { err ->
            DebugLogger.system("WARN", "Sinkronisasi UnifiedCredentialStore gagal (${err.javaClass.simpleName})")
            AppHealthLogger.logError(ctx, "UnifiedCredentialStore", "Gagal menyinkronkan vault v2", err)
        }.getOrDefault(false)
    }

    private fun restoreFromUnifiedMirrorIfMissing(ctx: Context, settings: SettingsStore) {
        if (hasAnyKeystoreLock(settings)) return
        val up = ctx.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE)
        val rawPref = up.getString(KEY_UNIFIED_SNAPSHOT_ENC, "").orEmpty()
        val mirror = unifiedMirrorFile(ctx)
        val rawMirror = if (mirror.isFile) runCatching { mirror.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        val chosen = rawPref.ifBlank { rawMirror }
        if (chosen.isBlank()) return

        val decoded = when (val dec = SessionVaultCrypto.tryDecrypt(chosen)) {
            is DecryptOutcome.Ok -> dec.value
            is DecryptOutcome.KeystoreError -> {
                reportDecryptionFailure(ctx, "UnifiedCredentialStore", null, dec.reason)
                return
            }
            DecryptOutcome.Empty -> return
        }
        val root = runCatching { JSONObject(decoded) }.getOrNull() ?: return
        applyUnifiedJsonIfMissing(ctx, settings, root)
    }

    private fun applyUnifiedJsonIfMissing(ctx: Context, settings: SettingsStore, root: JSONObject) {
        var restoredCount = 0
        root.optJSONObject("telegram")?.let { tg ->
            val id = tg.optString("apiId").trim()
            val hash = tg.optString("apiHash").trim()
            if (!settings.hasTelegramCreds && (id.toIntOrNull() ?: 0) > 0 && hash.length == 32 && settings.shouldPersistSession(SettingsStore.PROVIDER_TELEGRAM)) {
                settings.setTelegramCreds(id, hash)
                restoredCount++
            }
            val bot = tg.optString("botToken").trim()
            if (bot.isNotEmpty() && settings.str(SettingsStore.KEY_TG_BOT_TOKEN).isBlank() && settings.shouldPersistSession(SettingsStore.PROVIDER_TELEGRAM)) {
                settings.put(SettingsStore.KEY_TG_BOT_TOKEN, bot)
                restoredCount++
            }
            val verified = tg.optBoolean("sessionVerified", false)
            if (verified && !settings.tgSessionVerified && settings.shouldPersistSession(SettingsStore.PROVIDER_TELEGRAM)) {
                settings.markTelegramSessionVerified(true)
                restoredCount++
            }
            val cid = tg.optLong("cloudChatId", 0L)
            if (cid != 0L && settings.cloudChatId == 0L) {
                settings.setCloudChat(cid, tg.optString("cloudChatTitle", "Saved Messages (Pribadi)").ifBlank { "Saved Messages (Pribadi)" })
                restoredCount++
            }
        }

        val providerBlocks = mapOf(
            SettingsStore.PROVIDER_GDRIVE to "gdrive",
            SettingsStore.PROVIDER_GITHUB to "github",
            SettingsStore.PROVIDER_WEBDAV to "webdav",
            SettingsStore.PROVIDER_FTP to "ftp",
            SettingsStore.PROVIDER_S3 to "s3",
            SettingsStore.PROVIDER_DROPBOX to "dropbox",
        )
        providerBlocks.forEach { (providerId, blockName) ->
            if (!settings.shouldPersistSession(providerId)) return@forEach
            val obj = root.optJSONObject(blockName) ?: return@forEach
            obj.keys().forEach { key ->
                val value = obj.optString(key, "")
                if (value.isNotBlank() && settings.str(key).isBlank() && key !in settings.keystoreLockedKeys) {
                    settings.put(key, value)
                    restoredCount++
                }
            }
        }

        if (restoredCount > 0) {
            DebugLogger.system("INFO", "Memulihkan $restoredCount entri kredensial dari UnifiedCredentialStore v$STORAGE_VERSION")
        }
    }

    /**
     * Mengekspor seluruh kredensial cloud & multi-akun dalam format tunggal terversi `storage_version = 2`.
     */
    fun exportUnifiedJson(settings: SettingsStore, includeSecrets: Boolean): JSONObject {
        val tgBlock = JSONObject()
            .put("apiId", settings.apiId)
            .put("apiHash", if (includeSecrets) settings.apiHash else "")
            .put("botToken", if (includeSecrets) settings.str(SettingsStore.KEY_TG_BOT_TOKEN) else "")
            .put("sessionVerified", settings.tgSessionVerified)
            .put("cloudChatId", settings.cloudChatId)
            .put("cloudChatTitle", settings.cloudChatTitle)
            .put("readChatIds", JSONArray(settings.readChatIds.toList()))
            .put(
                "readChatFolders",
                JSONObject(
                    com.nexoracloud.app.data.tdlib.TelegramFolderFilter.encodeFolderMapJson(
                        settings.readChatFolders,
                    ),
                ),
            )
            .put("proxyType", settings.proxyType)
            .put("proxyHost", settings.proxyHost)
            .put("proxyPort", settings.proxyPort)
            .put("proxyUser", settings.proxyUser)
            .put("proxyPass", if (includeSecrets) settings.proxyPass else "")
            .put("proxySecret", if (includeSecrets) settings.proxySecret else "")
            .put("multiAccounts", TelegramAccountStore.exportJson(includeSecrets))

        val gdriveBlock = JSONObject()
            .put("gdrive_folder", settings.str("gdrive_folder", "Nexora"))
            .put("google_client_id", settings.str("google_client_id"))
            .put("google_client_secret", if (includeSecrets) settings.str("google_client_secret") else "")
            .put("google_redirect_uri", settings.str("google_redirect_uri"))
            .put("gdrive_email", settings.str("gdrive_email"))
            .put("google_account_email", settings.str("google_account_email"))
            .put("gdrive_granted_scopes", settings.str("gdrive_granted_scopes"))
            .put("gdrive_expiry_ms", settings.str("gdrive_expiry_ms"))
            .put("gdrive_token", if (includeSecrets) settings.str("gdrive_token") else "")
            .put("gdrive_refresh_token", if (includeSecrets) settings.str("gdrive_refresh_token") else "")
            .put("google_refresh_token", if (includeSecrets) settings.str("google_refresh_token") else "")

        val githubBlock = JSONObject()
            .put("gh_repo", settings.str("gh_repo"))
            .put("gh_branch", settings.str("gh_branch", "main"))
            .put("gh_api", settings.str("gh_api", "https://api.github.com"))
            .put("gh_folder", settings.str("gh_folder", "Nexora"))
            .put("gh_user", settings.str("gh_user"))
            .put("gh_client_id", settings.str("gh_client_id"))
            .put("gh_client_secret", if (includeSecrets) settings.str("gh_client_secret") else "")
            .put("gh_redirect_uri", settings.str("gh_redirect_uri"))
            .put("gh_token", if (includeSecrets) settings.str("gh_token") else "")

        val webdavBlock = JSONObject()
            .put("webdav_preset", settings.str("webdav_preset", "koofr"))
            .put("webdav_url", settings.str("webdav_url"))
            .put("webdav_folder", settings.str("webdav_folder", "/NexoraCloud"))
            .put("webdav_user", if (includeSecrets) settings.str("webdav_user") else "")
            .put("webdav_pass", if (includeSecrets) settings.str("webdav_pass") else "")

        val ftpBlock = JSONObject()
            .put("ftp_protocol", settings.str("ftp_protocol", "SFTP"))
            .put("ftp_host", settings.str("ftp_host"))
            .put("ftp_port", settings.str("ftp_port", "22"))
            .put("ftp_root", settings.str("ftp_root", "/"))
            .put("ftp_passive", settings.str("ftp_passive", "true"))
            .put("ftp_user", if (includeSecrets) settings.str("ftp_user") else "")
            .put("ftp_pass", if (includeSecrets) settings.str("ftp_pass") else "")
            .put("ftp_private_key", if (includeSecrets) settings.str("ftp_private_key") else "")

        val s3Block = JSONObject()
            .put("s3_preset", settings.str("s3_preset", "r2"))
            .put("s3_endpoint", settings.str("s3_endpoint"))
            .put("s3_bucket", settings.str("s3_bucket"))
            .put("s3_region", settings.str("s3_region", "auto"))
            .put("s3_prefix", settings.str("s3_prefix", "NexoraCloud"))
            .put("s3_public_domain", settings.str("s3_public_domain"))
            .put("s3_access_key", if (includeSecrets) settings.str("s3_access_key") else "")
            .put("s3_secret_key", if (includeSecrets) settings.str("s3_secret_key") else "")

        val dropboxBlock = JSONObject()
            .put("dropbox_app_key", settings.str("dropbox_app_key"))
            .put("dropbox_app_secret", if (includeSecrets) settings.str("dropbox_app_secret") else "")
            .put("dropbox_redirect_uri", settings.str("dropbox_redirect_uri"))
            .put("dropbox_folder", settings.str("dropbox_folder", "/NexoraCloud"))
            .put("dropbox_email", settings.str("dropbox_email"))
            .put("dropbox_expiry_ms", settings.str("dropbox_expiry_ms"))
            .put("dropbox_token", if (includeSecrets) settings.str("dropbox_token") else "")
            .put("dropbox_refresh_token", if (includeSecrets) settings.str("dropbox_refresh_token") else "")

        return JSONObject()
            .put(KEY_STORAGE_VERSION, STORAGE_VERSION)
            .put("telegram", tgBlock)
            .put("gdrive", gdriveBlock)
            .put("github", githubBlock)
            .put("webdav", webdavBlock)
            .put("ftp", ftpBlock)
            .put("s3", s3Block)
            .put("dropbox", dropboxBlock)
    }

    /** Dipanggil hanya saat eksplisit "Buang Data" untuk membersihkan snapshot v2. */
    fun wipeUnifiedSnapshot(ctx: Context) {
        val c = ctx.applicationContext
        c.getSharedPreferences(UNIFIED_PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        runCatching { unifiedMirrorFile(c).delete() }
        clearWarningState()
        migrationAttempted = false
    }
}
