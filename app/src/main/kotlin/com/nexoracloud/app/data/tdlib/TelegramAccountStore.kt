package com.nexoracloud.app.data.tdlib

import android.content.Context
import com.nexoracloud.app.data.DecryptOutcome
import com.nexoracloud.app.data.SessionVaultCrypto
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.UnifiedCredentialStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.util.UUID

/**
 * Representasi satu akun Telegram yang tersimpan secara permanen dengan folder TDLib terisolasi:
 * `context.filesDir/tdlib/account_<accountId>/db` dan `context.filesDir/tdlib/account_<accountId>/files`.
 */
data class TelegramAccount(
    val accountId: String,
    val telegramUserId: Long = 0L,
    val displayName: String = "",
    val username: String = "",
    val phone: String = "",
    val apiId: String = "",
    val apiHash: String = "",
    val proxyType: String = "none",
    val proxyHost: String = "",
    val proxyPort: String = "1080",
    val proxyUser: String = "",
    val proxyPass: String = "",
    val proxySecret: String = "",
    val cloudChatId: Long = 0L,
    val cloudChatTitle: String = "Saved Messages (Pribadi)",
    val readChatIds: Set<Long> = emptySet(),
    val readChatFolders: Map<Long, Set<String>> = emptyMap(),
    val sessionVerified: Boolean = false,
    val addedAtMs: Long = System.currentTimeMillis(),
) {
    val hasValidCreds: Boolean
        get() = (apiId.toIntOrNull() ?: 0) > 0 && apiHash.trim().length == 32

    fun proxyConfig(): ProxyConfig? =
        if (proxyType == "none" || proxyHost.isBlank()) null
        else ProxyConfig(proxyType, proxyHost, proxyPort.toIntOrNull() ?: 1080, proxyUser, proxyPass, proxySecret)

    fun label(): String = when {
        displayName.isNotBlank() -> displayName
        username.isNotBlank() -> username
        phone.isNotBlank() -> phone
        else -> "Akun Telegram"
    }

    fun initial(): String {
        val base = displayName.ifBlank { username.removePrefix("@") }.ifBlank { phone.removePrefix("+") }.trim()
        return base.firstOrNull()?.uppercaseChar()?.toString() ?: "T"
    }

    fun subtitle(): String {
        val parts = listOf(username.trim(), phone.trim()).filter { it.isNotEmpty() }
        return if (parts.isNotEmpty()) parts.joinToString(" • ") else "ID lokal: $accountId"
    }

    fun toJson(includeSecrets: Boolean = true): JSONObject = JSONObject()
        .put("accountId", accountId)
        .put("telegramUserId", telegramUserId)
        .put("displayName", displayName)
        .put("username", username)
        .put("phone", phone)
        .put("apiId", apiId)
        .put("apiHash", if (includeSecrets) apiHash else "")
        .put("proxyType", proxyType)
        .put("proxyHost", proxyHost)
        .put("proxyPort", proxyPort)
        .put("proxyUser", proxyUser)
        .put("proxyPass", if (includeSecrets) proxyPass else "")
        .put("proxySecret", if (includeSecrets) proxySecret else "")
        .put("cloudChatId", cloudChatId)
        .put("cloudChatTitle", cloudChatTitle)
        .put("readChatIds", JSONArray(readChatIds.toList()))
        .put("readChatFolders", JSONObject(TelegramFolderFilter.encodeFolderMapJson(readChatFolders)))
        .put("sessionVerified", sessionVerified)
        .put("addedAtMs", addedAtMs)

    companion object {
        fun fromJson(o: JSONObject): TelegramAccount? {
            val id = o.optString("accountId").trim()
            if (id.isEmpty()) return null
            val foldersObj = o.optJSONObject("readChatFolders")
            val parsedFolders: Map<Long, Set<String>> = if (foldersObj != null) {
                TelegramFolderFilter.decodeFolderMapJson(foldersObj.toString())
            } else {
                val legacy = LinkedHashMap<Long, Set<String>>()
                o.optJSONArray("readChatIds")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val cid = arr.optString(i, "").trim().toLongOrNull() ?: continue
                        legacy[TelegramFolderFilter.canonicalChatId(cid)] = emptySet()
                    }
                }
                legacy
            }
            return TelegramAccount(
                accountId = sanitizeId(id),
                telegramUserId = o.optLong("telegramUserId", 0L),
                displayName = o.optString("displayName", ""),
                username = o.optString("username", ""),
                phone = o.optString("phone", ""),
                apiId = o.optString("apiId", ""),
                apiHash = o.optString("apiHash", ""),
                proxyType = o.optString("proxyType", "none").ifBlank { "none" },
                proxyHost = o.optString("proxyHost", ""),
                proxyPort = o.optString("proxyPort", "1080").ifBlank { "1080" },
                proxyUser = o.optString("proxyUser", ""),
                proxyPass = o.optString("proxyPass", ""),
                proxySecret = o.optString("proxySecret", ""),
                cloudChatId = o.optLong("cloudChatId", 0L),
                cloudChatTitle = o.optString("cloudChatTitle", "Saved Messages (Pribadi)").ifBlank { "Saved Messages (Pribadi)" },
                readChatIds = parsedFolders.keys.toSet(),
                readChatFolders = parsedFolders,
                sessionVerified = o.optBoolean("sessionVerified", false),
                addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis()),
            )
        }

        fun sanitizeId(raw: String): String =
            raw.lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifBlank { "default" }
    }
}

/**
 * Penyimpanan permanen daftar multi-akun Telegram (`activeAccountId` & `accountsList`).
 *
 * Jaminan keamanan & anti-reset:
 * - Tidak pernah memanggil `.clear()` saat kegagalan dekripsi / GeneralSecurityException / update APK.
 * - Setiap akun memiliki folder terisolasi di `context.filesDir/tdlib_accounts/<account_id>/`.
 * - Migrasi otomatis dan aman dari format tunggal lama (`context.filesDir/tdlib/`) tanpa menghapus data lama sebelum berhasil disalin.
 */
object TelegramAccountStore {
    private const val PREFS_NAME = "nexora_tg_accounts"
    private const val KEY_ACTIVE_ID = "active_account_id"
    private const val KEY_ACCOUNTS_JSON = "accounts_json"

    private val lock = Any()
    @Volatile private var initialized = false
    @Volatile private var appCtx: Context? = null

    private val _accounts = MutableStateFlow<List<TelegramAccount>>(emptyList())
    val accounts: StateFlow<List<TelegramAccount>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow("")
    val activeAccountId: StateFlow<String> = _activeAccountId.asStateFlow()

    private val _keystoreLocked = MutableStateFlow(false)
    val keystoreLocked: StateFlow<Boolean> = _keystoreLocked.asStateFlow()

    fun activeAccount(): TelegramAccount? {
        val id = _activeAccountId.value
        val list = _accounts.value
        return list.firstOrNull { it.accountId == id } ?: list.firstOrNull()
    }

    fun accountById(id: String): TelegramAccount? =
        _accounts.value.firstOrNull { it.accountId == TelegramAccount.sanitizeId(id) }

    fun newAccountId(): String = "acc_" + UUID.randomUUID().toString().replace("-", "").take(10)

    fun accountRootDir(ctx: Context, accountId: String): File {
        val safe = TelegramAccount.sanitizeId(accountId)
        return File(File(ctx.filesDir, "tdlib"), "account_$safe")
    }

    private fun legacyMultiAccountRootDir(ctx: Context, accountId: String): File {
        val safe = TelegramAccount.sanitizeId(accountId)
        return File(File(ctx.filesDir, "tdlib_accounts"), safe)
    }

    fun dbDir(ctx: Context, accountId: String, useTestDc: Boolean = false): File {
        val suffix = if (useTestDc) "_test" else ""
        return File(accountRootDir(ctx, accountId), "db$suffix")
    }

    fun filesDir(ctx: Context, accountId: String, useTestDc: Boolean = false): File {
        val suffix = if (useTestDc) "_test" else ""
        return File(accountRootDir(ctx, accountId), "files$suffix")
    }

    fun dbKeyBackupFile(ctx: Context, accountId: String): File =
        File(accountRootDir(ctx, accountId), ".dbkey")

    fun legacyDbKeyBackupFile(ctx: Context, accountId: String): File =
        File(legacyMultiAccountRootDir(ctx, accountId), ".dbkey")

    fun hasSubstantialTdBinlog(ctx: Context, accountId: String): Boolean {
        val safe = TelegramAccount.sanitizeId(accountId)
        val candidates = listOf(
            File(dbDir(ctx, safe, false), "td.binlog"),
            File(dbDir(ctx, safe, true), "td.binlog"),
            File(legacyMultiAccountRootDir(ctx, safe), "db/td.binlog"),
            File(legacyMultiAccountRootDir(ctx, safe), "db_test/td.binlog"),
        ) + if (safe == "default") {
            listOf(
                File(ctx.filesDir, "tdlib/db/td.binlog"),
                File(ctx.filesDir, "tdlib/db_test/td.binlog"),
            )
        } else emptyList()
        return candidates.any { it.isFile && it.length() > 4_096L }
    }

    fun hasAccountDbOnDisk(ctx: Context, accountId: String): Boolean {
        val safe = TelegramAccount.sanitizeId(accountId)
        val newHas = dbDir(ctx, safe, false).exists() || dbDir(ctx, safe, true).exists()
        if (newHas) return true
        val oldMulti = legacyMultiAccountRootDir(ctx, safe)
        return File(oldMulti, "db").exists() || File(oldMulti, "db_test").exists()
    }

    fun hasAnyAccountDbOnDisk(ctx: Context): Boolean {
        val tdRoot = File(ctx.filesDir, "tdlib")
        if (tdRoot.isDirectory) {
            val hasIsolated = tdRoot.listFiles()?.any { dir ->
                dir.isDirectory && dir.name.startsWith("account_") &&
                    (File(dir, "db/td.binlog").let { it.isFile && it.length() > 4_096L } ||
                        File(dir, "db_test/td.binlog").let { it.isFile && it.length() > 4_096L })
            } == true
            if (hasIsolated) return true
        }
        val multiRoot = File(ctx.filesDir, "tdlib_accounts")
        if (multiRoot.isDirectory) {
            val hasMulti = multiRoot.listFiles()?.any { dir ->
                dir.isDirectory &&
                    (File(dir, "db/td.binlog").let { it.isFile && it.length() > 4_096L } ||
                        File(dir, "db_test/td.binlog").let { it.isFile && it.length() > 4_096L })
            } == true
            if (hasMulti) return true
        }
        return File(ctx.filesDir, "tdlib/db/td.binlog").let { it.isFile && it.length() > 4_096L } ||
            File(ctx.filesDir, "tdlib/db_test/td.binlog").let { it.isFile && it.length() > 4_096L }
    }

    private fun registryMirrorFile(ctx: Context): File =
        File(File(ctx.filesDir, "tdlib"), "accounts_registry.enc")

    private fun legacyRegistryMirrorFile(ctx: Context): File =
        File(File(ctx.filesDir, "tdlib_accounts"), "accounts_registry.enc")

    private fun copyDirIfTargetEmpty(src: File, dst: File) {
        if (!src.isDirectory) return
        val hasExisting = dst.isDirectory && (dst.listFiles()?.isNotEmpty() == true)
        if (hasExisting) return
        dst.parentFile?.mkdirs()
        src.copyRecursively(dst, overwrite = false)
    }

    /**
     * Migrasi aman & non-destruktif dari path lama (`tdlib_accounts/<id>` atau `tdlib/db`)
     * ke path permanen `tdlib/account_<id>` TANPA menghapus folder lama sampai data terkonfirmasi tersalin.
     */
    fun migrateAccountDirIfNeeded(ctx: Context, accountId: String) {
        val safe = TelegramAccount.sanitizeId(accountId)
        val newRoot = accountRootDir(ctx, safe)
        val oldMultiRoot = legacyMultiAccountRootDir(ctx, safe)
        if (oldMultiRoot.isDirectory) {
            runCatching {
                copyDirIfTargetEmpty(File(oldMultiRoot, "db"), File(newRoot, "db"))
                copyDirIfTargetEmpty(File(oldMultiRoot, "db_test"), File(newRoot, "db_test"))
                copyDirIfTargetEmpty(File(oldMultiRoot, "files"), File(newRoot, "files"))
                copyDirIfTargetEmpty(File(oldMultiRoot, "files_test"), File(newRoot, "files_test"))
                val oldKey = File(oldMultiRoot, ".dbkey")
                val newKey = File(newRoot, ".dbkey")
                if (oldKey.isFile && !newKey.exists()) {
                    newKey.parentFile?.mkdirs()
                    oldKey.copyTo(newKey, overwrite = false)
                }
            }.onFailure { err ->
                DebugLogger.td("WARN", "Salin migrasi tdlib_accounts/$safe -> tdlib/account_$safe tertunda (${err.javaClass.simpleName}); data asli tetap aman.")
            }
        }
        if (safe == "default") {
            val legacyRoot = File(ctx.filesDir, "tdlib")
            runCatching {
                copyDirIfTargetEmpty(File(legacyRoot, "db"), File(newRoot, "db"))
                copyDirIfTargetEmpty(File(legacyRoot, "db_test"), File(newRoot, "db_test"))
                copyDirIfTargetEmpty(File(legacyRoot, "files"), File(newRoot, "files"))
                copyDirIfTargetEmpty(File(legacyRoot, "files_test"), File(newRoot, "files_test"))
                val legacyKey = File(legacyRoot, ".dbkey")
                val newKey = File(newRoot, ".dbkey")
                if (legacyKey.isFile && !newKey.exists()) {
                    newKey.parentFile?.mkdirs()
                    legacyKey.copyTo(newKey, overwrite = false)
                }
            }.onFailure { err ->
                DebugLogger.td("WARN", "Salin migrasi tdlib lama -> tdlib/account_default tertunda (${err.javaClass.simpleName}); data asli tetap aman.")
            }
        }
    }

    fun ensureInitialized(ctx: Context, settings: SettingsStore? = null) {
        synchronized(lock) {
            val c = ctx.applicationContext
            appCtx = c
            if (initialized) return
            initialized = true

            val sp = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            var savedActive = sp.getString(KEY_ACTIVE_ID, "")?.trim().orEmpty()
            var rawJson = try {
                sp.getString(KEY_ACCOUNTS_JSON, "") ?: ""
            } catch (e: GeneralSecurityException) {
                _keystoreLocked.value = true
                UnifiedCredentialStore.reportDecryptionFailure(
                    c,
                    "TelegramAccountStore",
                    SettingsStore.PROVIDER_TELEGRAM,
                    e.javaClass.simpleName,
                )
                ""
            } catch (e: Exception) {
                DebugLogger.system("WARN", "Gagal membaca daftar akun Telegram sementara (${e.javaClass.simpleName})")
                ""
            }

            // Pemulihan otomatis dari cermin file permanen (baru maupun legacy) apabila SharedPreferences terpotong
            val mirrorFile = registryMirrorFile(c).takeIf { it.isFile } ?: legacyRegistryMirrorFile(c)
            if (rawJson.isBlank() && !_keystoreLocked.value && mirrorFile.isFile) {
                runCatching {
                    val obj = JSONObject(mirrorFile.readText(Charsets.UTF_8))
                    val mirrorActive = obj.optString("activeAccountId", "").trim()
                    val mirrorPayload = obj.optString("payload", "")
                    if (mirrorPayload.isNotBlank()) {
                        rawJson = mirrorPayload
                        if (savedActive.isBlank() && mirrorActive.isNotBlank()) savedActive = mirrorActive
                        sp.edit()
                            .putString(KEY_ACTIVE_ID, savedActive)
                            .putString(KEY_ACCOUNTS_JSON, mirrorPayload)
                            .commit()
                        DebugLogger.system("INFO", "Daftar akun Telegram dipulihkan dari cermin permanen filesDir")
                    }
                }.onFailure { err ->
                    DebugLogger.system("WARN", "Gagal membaca cermin akun Telegram (${err.javaClass.simpleName})")
                }
            }

            val loaded = mutableListOf<TelegramAccount>()
            if (rawJson.isNotEmpty()) {
                val decoded = when (val out = SessionVaultCrypto.tryDecrypt(rawJson)) {
                    is DecryptOutcome.Ok -> out.value
                    is DecryptOutcome.KeystoreError -> {
                        _keystoreLocked.value = true
                        UnifiedCredentialStore.reportDecryptionFailure(
                            c,
                            "TelegramAccountStore",
                            SettingsStore.PROVIDER_TELEGRAM,
                            out.reason,
                        )
                        ""
                    }
                    DecryptOutcome.Empty -> ""
                }
                if (decoded.isNotBlank()) {
                    runCatching {
                        val arr = JSONArray(decoded)
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { obj ->
                                TelegramAccount.fromJson(obj)?.let { acc ->
                                    migrateAccountDirIfNeeded(c, acc.accountId)
                                    loaded.add(acc)
                                }
                            }
                        }
                    }.onFailure {
                        DebugLogger.system("WARN", "Parsing daftar akun Telegram gagal; tidak menghapus data disk.")
                    }
                }
            }

            // Migrasi otomatis & aman dari single-account lama (filesDir/tdlib/) ke tdlib/account_default/
            // PENTING: Hanya buat entri akun default bila memang terdapat database sesi nyata (bukan sekadar API ID/Hash draft).
            if (loaded.isEmpty() && !_keystoreLocked.value) {
                val legacyDb = File(c.filesDir, "tdlib/db")
                val hasLegacyDisk = legacyDb.exists() || File(c.filesDir, "tdlib/db_test").exists() ||
                    legacyMultiAccountRootDir(c, "default").isDirectory
                val hasRealLegacySession = hasSubstantialTdBinlog(c, "default") &&
                    (settings?.tgSessionVerified == true || settings?.hasTelegramCreds == true)

                if (hasLegacyDisk && hasRealLegacySession) {
                    val migratedId = "default"
                    migrateAccountDirIfNeeded(c, migratedId)
                    runCatching {
                        val targetKey = dbKeyBackupFile(c, migratedId)
                        val legacyPrefs = c.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE)
                        val oldAes = legacyPrefs.getString("tdlib_db_aes_b64", "") ?: ""
                        if (oldAes.isNotEmpty()) {
                            legacyPrefs.edit().putString("tdlib_db_aes_b64_$migratedId", oldAes).apply()
                            if (!targetKey.exists()) {
                                targetKey.parentFile?.mkdirs()
                                targetKey.writeText(oldAes)
                            }
                        }
                        DebugLogger.td("INFO", "Migrasi aman folder TDLib lama ke tdlib/account_$migratedId selesai (data lama tetap aman)")
                    }.onFailure { err ->
                        DebugLogger.td("WARN", "Salin kunci migrasi TDLib tertunda (${err.javaClass.simpleName}); data lama tetap dipertahankan.")
                    }

                    val acc = TelegramAccount(
                        accountId = migratedId,
                        apiId = settings?.apiId.orEmpty(),
                        apiHash = settings?.apiHash.orEmpty(),
                        proxyType = settings?.proxyType ?: "none",
                        proxyHost = settings?.proxyHost.orEmpty(),
                        proxyPort = settings?.proxyPort ?: "1080",
                        proxyUser = settings?.proxyUser.orEmpty(),
                        proxyPass = settings?.proxyPass.orEmpty(),
                        proxySecret = settings?.proxySecret.orEmpty(),
                        cloudChatId = settings?.cloudChatId ?: 0L,
                        cloudChatTitle = settings?.cloudChatTitle ?: "Saved Messages (Pribadi)",
                        readChatIds = settings?.readChatIds ?: emptySet(),
                        readChatFolders = settings?.readChatFolders ?: emptyMap(),
                        sessionVerified = settings?.tgSessionVerified ?: false,
                    )
                    loaded.add(acc)
                    _accounts.value = loaded.toList()
                    _activeAccountId.value = migratedId
                    persistLocked(c)
                    return
                }
            }

            _accounts.value = loaded.toList()
            _activeAccountId.value = when {
                savedActive.isNotBlank() && loaded.any { it.accountId == savedActive } -> savedActive
                loaded.isNotEmpty() -> loaded.first().accountId
                else -> ""
            }
            if (!_keystoreLocked.value) {
                cleanupGhostSessionsLocked(c, emptySet())
            }
        }
    }

    /**
     * Filter & bersihkan otomatis ghost session (entri/folder sementara berstatus LoggedOut / WaitPhoneNumber
     * yang belum pernah terverifikasi & belum memiliki userId valid).
     * Akun yang sudah AuthorizationStateReady atau memiliki userId valid tidak pernah disentuh.
     */
    fun cleanupGhostSessions(ctx: Context, protectedAccountIds: Set<String> = emptySet()): Int {
        synchronized(lock) {
            ensureInitialized(ctx)
            if (_keystoreLocked.value) return 0
            return cleanupGhostSessionsLocked(ctx.applicationContext, protectedAccountIds)
        }
    }

    private fun isVerifiedOrProtected(
        ctx: Context,
        acc: TelegramAccount,
        protectedSafeIds: Set<String>,
    ): Boolean {
        if (acc.sessionVerified || acc.telegramUserId != 0L) return true
        if (acc.accountId in protectedSafeIds) return true
        if (acc.accountId == "default" && acc.hasValidCreds && hasSubstantialTdBinlog(ctx, "default")) return true
        return false
    }

    private fun cleanupGhostSessionsLocked(ctx: Context, protectedAccountIds: Set<String>): Int {
        val protectedSafe = protectedAccountIds
            .filter { it.isNotBlank() }
            .map { TelegramAccount.sanitizeId(it) }
            .toSet()

        val current = _accounts.value
        val kept = mutableListOf<TelegramAccount>()
        val removed = mutableListOf<TelegramAccount>()
        current.forEach { acc ->
            if (isVerifiedOrProtected(ctx, acc, protectedSafe)) kept.add(acc) else removed.add(acc)
        }

        var cleanedCount = 0
        removed.forEach { ghost ->
            deleteAccountFiles(ctx, ghost.accountId)
            cleanedCount++
        }

        // Bersihkan folder yatim sementara (tdlib/account_acc_*) yang tidak terdaftar di daftar akun terverifikasi
        val validIds = kept.map { it.accountId }.toSet() + protectedSafe
        val tdRoot = File(ctx.filesDir, "tdlib")
        if (tdRoot.isDirectory) {
            tdRoot.listFiles()?.forEach { dir ->
                if (!dir.isDirectory || !dir.name.startsWith("account_")) return@forEach
                val id = TelegramAccount.sanitizeId(dir.name.removePrefix("account_"))
                if (id in validIds) return@forEach
                if (id == "default" && hasSubstantialTdBinlog(ctx, "default")) return@forEach
                runCatching { dir.deleteRecursively() }
                ctx.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE)
                    .edit().remove("tdlib_db_aes_b64_$id").apply()
                cleanedCount++
            }
        }
        val oldMultiRoot = File(ctx.filesDir, "tdlib_accounts")
        if (oldMultiRoot.isDirectory) {
            oldMultiRoot.listFiles()?.forEach { dir ->
                if (!dir.isDirectory) return@forEach
                val id = TelegramAccount.sanitizeId(dir.name)
                if (id in validIds) return@forEach
                if (id == "default" && hasSubstantialTdBinlog(ctx, "default")) return@forEach
                runCatching { dir.deleteRecursively() }
                cleanedCount++
            }
        }

        if (removed.isNotEmpty()) {
            _accounts.value = kept
            val nextActive = when {
                _activeAccountId.value in kept.map { it.accountId } -> _activeAccountId.value
                kept.isNotEmpty() -> kept.first().accountId
                else -> ""
            }
            _activeAccountId.value = nextActive
            persistLocked(ctx)
        }
        if (cleanedCount > 0) {
            DebugLogger.td("INFO", "Pembersihan otomatis ghost session selesai ($cleanedCount entri/folder sementara dihapus)")
        }
        return cleanedCount
    }

    private fun persistLocked(ctx: Context) {
        if (_keystoreLocked.value) {
            // Jangan menimpa blob lama yang gagal didekripsi saat Keystore terkunci sementara
            DebugLogger.system("WARN", "Lewati penimpaan registry akun Telegram karena Keystore sedang terkunci")
            return
        }
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        _accounts.value.forEach { arr.put(it.toJson(includeSecrets = true)) }
        val encoded = try {
            SessionVaultCrypto.encrypt(arr.toString())
        } catch (e: GeneralSecurityException) {
            DebugLogger.system("WARN", "Fallback penyimpanan akun Telegram tanpa enkripsi Keystore sementara")
            arr.toString()
        }
        // commit() sinkron agar data akun aman langsung tertulis ke disk sebelum proses berakhir/force close
        sp.edit()
            .putString(KEY_ACTIVE_ID, _activeAccountId.value)
            .putString(KEY_ACCOUNTS_JSON, encoded)
            .commit()

        // Tulis juga cermin atomik ke filesDir/tdlib/accounts_registry.enc
        runCatching {
            val target = registryMirrorFile(ctx)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "accounts_registry.tmp")
            val wrapper = JSONObject()
                .put(UnifiedCredentialStore.KEY_STORAGE_VERSION, UnifiedCredentialStore.STORAGE_VERSION)
                .put("activeAccountId", _activeAccountId.value)
                .put("payload", encoded)
                .toString()
            FileOutputStream(tmp).use { fos ->
                fos.write(wrapper.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        runCatching {
            SettingsStore.getCached(ctx).let { s ->
                UnifiedCredentialStore.syncAfterMutation(ctx, s)
            }
        }
    }

    fun upsertAccount(ctx: Context, account: TelegramAccount, makeActive: Boolean = false) {
        synchronized(lock) {
            ensureInitialized(ctx)
            _keystoreLocked.value = false
            val clean = account.copy(accountId = TelegramAccount.sanitizeId(account.accountId))
            val cur = _accounts.value.toMutableList()
            val idx = cur.indexOfFirst { it.accountId == clean.accountId }
            if (idx >= 0) cur[idx] = clean else cur.add(clean)
            _accounts.value = cur
            if (makeActive || _activeAccountId.value.isBlank()) {
                _activeAccountId.value = clean.accountId
            }
            persistLocked(ctx)
        }
    }

    fun setActiveAccount(ctx: Context, accountId: String) {
        synchronized(lock) {
            ensureInitialized(ctx)
            val safe = TelegramAccount.sanitizeId(accountId)
            if (_activeAccountId.value != safe) {
                _activeAccountId.value = safe
                persistLocked(ctx)
            }
        }
    }

    fun updateAccount(ctx: Context, accountId: String, transform: (TelegramAccount) -> TelegramAccount) {
        synchronized(lock) {
            ensureInitialized(ctx)
            val safe = TelegramAccount.sanitizeId(accountId)
            val cur = _accounts.value.toMutableList()
            val idx = cur.indexOfFirst { it.accountId == safe }
            if (idx < 0) return
            cur[idx] = transform(cur[idx])
            _accounts.value = cur
            persistLocked(ctx)
        }
    }

    fun updateActiveProfile(
        ctx: Context,
        accountId: String,
        telegramUserId: Long,
        displayName: String,
        username: String,
        phone: String,
        selfChatId: Long,
    ) {
        updateAccount(ctx, accountId) { acc ->
            acc.copy(
                telegramUserId = if (telegramUserId != 0L) telegramUserId else acc.telegramUserId,
                displayName = displayName.ifBlank { acc.displayName },
                username = username.ifBlank { acc.username },
                phone = phone.ifBlank { acc.phone },
                cloudChatId = if (acc.cloudChatId == 0L && selfChatId != 0L) selfChatId else acc.cloudChatId,
                sessionVerified = true,
            )
        }
    }

    /**
     * Mendaftarkan/memperbarui akun terverifikasi secara sinkron & langsung commit ke penyimpanan permanen
     * begitu TDLib mencapai `AuthorizationStateReady`, agar tidak pernah hilang saat app ditutup/force close.
     */
    fun registerVerifiedAccount(
        ctx: Context,
        accountId: String,
        apiId: String,
        apiHash: String,
        phone: String = "",
        proxy: ProxyConfig? = null,
        telegramUserId: Long = 0L,
        displayName: String = "",
        username: String = "",
        selfChatId: Long = 0L,
        makeActive: Boolean = true,
    ) {
        synchronized(lock) {
            ensureInitialized(ctx)
            _keystoreLocked.value = false
            val safe = TelegramAccount.sanitizeId(accountId)
            val cur = _accounts.value.toMutableList()
            val idx = cur.indexOfFirst { it.accountId == safe }
            val existing = if (idx >= 0) cur[idx] else null
            val merged = (existing ?: TelegramAccount(accountId = safe)).copy(
                telegramUserId = if (telegramUserId != 0L) telegramUserId else existing?.telegramUserId ?: 0L,
                displayName = displayName.ifBlank { existing?.displayName.orEmpty() },
                username = username.ifBlank { existing?.username.orEmpty() },
                phone = phone.ifBlank { existing?.phone.orEmpty() },
                apiId = apiId.ifBlank { existing?.apiId.orEmpty() },
                apiHash = apiHash.ifBlank { existing?.apiHash.orEmpty() },
                proxyType = proxy?.type ?: existing?.proxyType ?: "none",
                proxyHost = proxy?.host ?: existing?.proxyHost.orEmpty(),
                proxyPort = proxy?.port?.toString() ?: existing?.proxyPort ?: "1080",
                proxyUser = proxy?.user ?: existing?.proxyUser.orEmpty(),
                proxyPass = proxy?.pass ?: existing?.proxyPass.orEmpty(),
                proxySecret = proxy?.secret ?: existing?.proxySecret.orEmpty(),
                cloudChatId = if ((existing?.cloudChatId ?: 0L) == 0L && selfChatId != 0L) selfChatId else existing?.cloudChatId ?: 0L,
                sessionVerified = true,
            )
            if (idx >= 0) cur[idx] = merged else cur.add(merged)
            _accounts.value = cur
            if (makeActive || _activeAccountId.value.isBlank()) {
                _activeAccountId.value = safe
            }
            persistLocked(ctx)
        }
    }

    /**
     * Menandai sessionVerified secara sinkron dan langsung di-flush ke disk begitu AuthorizationStateReady diterima,
     * sehingga force-close sesaat setelah OTP tetap mempertahankan sesi login.
     */
    fun markSessionVerified(
        ctx: Context,
        accountId: String,
        verified: Boolean,
        fallbackApiId: String = "",
        fallbackApiHash: String = "",
        fallbackPhone: String = "",
        fallbackProxy: ProxyConfig? = null,
    ) {
        if (verified) {
            registerVerifiedAccount(
                ctx = ctx,
                accountId = accountId,
                apiId = fallbackApiId,
                apiHash = fallbackApiHash,
                phone = fallbackPhone,
                proxy = fallbackProxy,
                makeActive = true,
            )
            return
        }
        synchronized(lock) {
            ensureInitialized(ctx)
            val safe = TelegramAccount.sanitizeId(accountId)
            val cur = _accounts.value.toMutableList()
            val idx = cur.indexOfFirst { it.accountId == safe }
            if (idx < 0) return
            cur[idx] = cur[idx].copy(sessionVerified = false)
            _accounts.value = cur
            persistLocked(ctx)
        }
    }

    /** Menghitung total pemakaian disk TDLib lintas seluruh akun permanen di filesDir. */
    fun totalStorageBytes(ctx: Context): Long {
        fun dirBytes(f: File): Long = when {
            !f.exists() -> 0L
            f.isFile -> f.length()
            else -> f.listFiles()?.sumOf { dirBytes(it) } ?: 0L
        }
        return dirBytes(File(ctx.filesDir, "tdlib")) + dirBytes(File(ctx.filesDir, "tdlib_accounts"))
    }

    /** Membersihkan cache sementara & thumbnail TDLib TANPA menyentuh folder `db` atau `.dbkey` akun mana pun. */
    fun clearTempCachesOnly(ctx: Context) {
        runCatching { File(ctx.filesDir, "tdlib/temp").deleteRecursively() }
        runCatching { File(ctx.filesDir, "tdlib/thumbnails").deleteRecursively() }
        File(ctx.filesDir, "tdlib").listFiles()?.forEach { accDir ->
            if (accDir.isDirectory && accDir.name.startsWith("account_")) {
                listOf("files", "files_test").forEach { filesSub ->
                    val base = File(accDir, filesSub)
                    runCatching { File(base, "temp").deleteRecursively() }
                    runCatching { File(base, "thumbnails").deleteRecursively() }
                }
            }
        }
        File(ctx.filesDir, "tdlib_accounts").listFiles()?.forEach { accDir ->
            if (accDir.isDirectory) {
                listOf("files", "files_test").forEach { filesSub ->
                    val base = File(accDir, filesSub)
                    runCatching { File(base, "temp").deleteRecursively() }
                    runCatching { File(base, "thumbnails").deleteRecursively() }
                }
            }
        }
    }

    /** Menghapus direktori TDLib dan kunci DB milik SATU akun tertentu (dipanggil hanya saat logout/hapus eksplisit). */
    fun deleteAccountFiles(ctx: Context, accountId: String) {
        val safe = TelegramAccount.sanitizeId(accountId)
        runCatching { accountRootDir(ctx, safe).deleteRecursively() }
        runCatching { legacyMultiAccountRootDir(ctx, safe).deleteRecursively() }
        val prefs = ctx.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE)
        prefs.edit().remove("tdlib_db_aes_b64_$safe").commit()
        if (safe == "default") {
            prefs.edit().remove("tdlib_db_aes_b64").commit()
            runCatching { File(ctx.filesDir, "tdlib/db").deleteRecursively() }
            runCatching { File(ctx.filesDir, "tdlib/files").deleteRecursively() }
            runCatching { File(ctx.filesDir, "tdlib/db_test").deleteRecursively() }
            runCatching { File(ctx.filesDir, "tdlib/files_test").deleteRecursively() }
            runCatching { File(ctx.filesDir, "tdlib/.dbkey").delete() }
        }
        DebugLogger.td("INFO", "Folder sesi TDLib akun '$safe' telah dihapus atas permintaan pengguna")
    }

    /** Menghapus akun dari daftar & menghapus foldernya. Mengembalikan akun aktif berikutnya (bila masih ada). */
    fun removeAccount(ctx: Context, accountId: String): TelegramAccount? {
        synchronized(lock) {
            ensureInitialized(ctx)
            val safe = TelegramAccount.sanitizeId(accountId)
            deleteAccountFiles(ctx, safe)
            val remaining = _accounts.value.filterNot { it.accountId == safe }
            _accounts.value = remaining
            val nextActive = if (_activeAccountId.value == safe) remaining.firstOrNull() else activeAccount()
            _activeAccountId.value = nextActive?.accountId.orEmpty()
            persistLocked(ctx)
            return nextActive
        }
    }

    fun syncAccountToSettings(settings: SettingsStore, account: TelegramAccount?, clearIfNull: Boolean = false) {
        if (account == null) {
            if (clearIfNull) settings.clearTelegramAuthData()
            return
        }
        if (account.hasValidCreds) {
            settings.setTelegramCreds(account.apiId, account.apiHash)
        }
        settings.setProxy(
            account.proxyType,
            account.proxyHost,
            account.proxyPort,
            account.proxyUser,
            account.proxyPass,
            account.proxySecret,
        )
        settings.setCloudChat(account.cloudChatId, account.cloudChatTitle)
        val mergedFolders = if (account.readChatFolders.isNotEmpty()) {
            account.readChatFolders
        } else {
            account.readChatIds.associateWith { emptySet<String>() }
        }
        settings.setReadChatFolders(mergedFolders)
        settings.markTelegramSessionVerified(account.sessionVerified)
    }

    fun exportJson(includeSecrets: Boolean): JSONObject {
        val arr = JSONArray()
        _accounts.value.forEach { arr.put(it.toJson(includeSecrets)) }
        return JSONObject()
            .put("activeAccountId", _activeAccountId.value)
            .put("accounts", arr)
    }

    fun importJson(ctx: Context, obj: JSONObject, settings: SettingsStore, replace: Boolean = false) {
        synchronized(lock) {
            ensureInitialized(ctx)
            val arr = obj.optJSONArray("accounts") ?: return
            _keystoreLocked.value = false
            val merged = if (replace) mutableMapOf() else _accounts.value.associateBy { it.accountId }.toMutableMap()
            for (i in 0 until arr.length()) {
                val accObj = arr.optJSONObject(i) ?: continue
                val imported = TelegramAccount.fromJson(accObj) ?: continue
                val existing = merged[imported.accountId]
                merged[imported.accountId] = if (existing != null) {
                    imported.copy(
                        apiHash = imported.apiHash.ifBlank { existing.apiHash },
                        proxyPass = imported.proxyPass.ifBlank { existing.proxyPass },
                        proxySecret = imported.proxySecret.ifBlank { existing.proxySecret },
                    )
                } else imported
            }
            _accounts.value = merged.values.toList()
            val desiredActive = obj.optString("activeAccountId").trim()
            _activeAccountId.value = when {
                desiredActive.isNotBlank() && merged.containsKey(desiredActive) -> desiredActive
                else -> _accounts.value.firstOrNull()?.accountId.orEmpty()
            }
            persistLocked(ctx)
            activeAccount()?.let { syncAccountToSettings(settings, it) }
        }
    }
}
