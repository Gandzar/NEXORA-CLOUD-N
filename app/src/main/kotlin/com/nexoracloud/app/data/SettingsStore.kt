package com.nexoracloud.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import com.nexoracloud.app.data.tdlib.ProxyConfig
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.UiThemeId
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Kunci & nilai default untuk seluruh Switch ON/OFF fitur audit Nexora Cloud. */
object FeatureSwitches {
    const val BG_TRANSFER_ANTIKILL = "bg_transfer_antikill"
    const val TRANSFER_NOTIF_CONTROLS = "transfer_notif_controls"
    const val HTTP_AUTO_RETRY = "http_auto_retry"
    const val OAUTH_AUTO_REFRESH = "oauth_auto_refresh"
    const val BATTERY_BANNER_ENABLED = "battery_banner_enabled"
    const val DEBUG_RAM_MONITOR_ENABLED = "debug_ram_monitor_enabled"
    const val DEBUG_RAM_HUD = "debug_ram_hud"
    const val SMOOTH_GLASS_ANIMATIONS = "smooth_glass_animations"
    const val FLOATING_DEBUG_BUTTON = "floating_debug_button"
    const val SMART_GALLERY_AI_INDEXING = "smart_gallery_ai_indexing"
    const val SHOW_FOLDER_MEDIA_COUNTS = "show_folder_media_counts"

    val defaults: Map<String, Boolean> = mapOf(
        BG_TRANSFER_ANTIKILL to true,
        TRANSFER_NOTIF_CONTROLS to true,
        HTTP_AUTO_RETRY to true,
        OAUTH_AUTO_REFRESH to true,
        BATTERY_BANNER_ENABLED to true,
        DEBUG_RAM_MONITOR_ENABLED to true,
        DEBUG_RAM_HUD to false,
        SMOOTH_GLASS_ANIMATIONS to true,
        FLOATING_DEBUG_BUTTON to false,
        SMART_GALLERY_AI_INDEXING to true,
        SHOW_FOLDER_MEDIA_COUNTS to true,
    )

    fun defaultOf(key: String): Boolean = defaults[key] ?: false

    @Volatile var bgTransferAntiKill: Boolean = true
    @Volatile var transferNotifControls: Boolean = true
    @Volatile var httpAutoRetry: Boolean = true
    @Volatile var oauthAutoRefresh: Boolean = true
    @Volatile var batteryBannerEnabled: Boolean = true
    @Volatile var debugRamMonitorEnabled: Boolean = true
    @Volatile var debugRamHud: Boolean = false
    @Volatile var smoothGlassAnimations: Boolean = true
    @Volatile var floatingDebugButton: Boolean = false
    @Volatile var smartGalleryAiIndexing: Boolean = true
    @Volatile var showFolderMediaCounts: Boolean = true

    fun syncFrom(settings: SettingsStore) {
        bgTransferAntiKill = settings.featureEnabled(BG_TRANSFER_ANTIKILL)
        transferNotifControls = settings.featureEnabled(TRANSFER_NOTIF_CONTROLS)
        httpAutoRetry = settings.featureEnabled(HTTP_AUTO_RETRY)
        oauthAutoRefresh = settings.featureEnabled(OAUTH_AUTO_REFRESH)
        batteryBannerEnabled = settings.featureEnabled(BATTERY_BANNER_ENABLED)
        debugRamMonitorEnabled = settings.featureEnabled(DEBUG_RAM_MONITOR_ENABLED)
        debugRamHud = settings.featureEnabled(DEBUG_RAM_HUD)
        smoothGlassAnimations = settings.featureEnabled(SMOOTH_GLASS_ANIMATIONS)
        floatingDebugButton = settings.featureEnabled(FLOATING_DEBUG_BUTTON)
        smartGalleryAiIndexing = settings.featureEnabled(SMART_GALLERY_AI_INDEXING)
        showFolderMediaCounts = settings.featureEnabled(SHOW_FOLDER_MEDIA_COUNTS)
    }
}

/** Pengaturan tampilan, manajemen sesi terisolasi, scope API, & akun cloud. */
class SettingsStore(context: Context) {
    private val appCtx = context.applicationContext
    private val sp = appCtx.getSharedPreferences("nexora_native_settings", Context.MODE_PRIVATE)

    val appVersionName: String
    val appVersionCode: Long

    init {
        val pkg = runCatching { appCtx.packageManager.getPackageInfo(appCtx.packageName, 0) }.getOrNull()
        appVersionName = pkg?.versionName?.takeIf { it.isNotBlank() } ?: "30.0.0-native"
        appVersionCode = pkg?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 30L

        // Migrasi versi aman (ANTI-RESET): JANGAN pernah menghapus sesi/kredensial Telegram
        // yang sudah ada saat update versi atau migrasi skema.
        val cleanedVer = sp.getLong("tg_auth_clean_version", 0L)
        if (cleanedVer < 4L) {
            val hasExistingTdDb = File(appCtx.filesDir, "tdlib/db").exists() || File(appCtx.filesDir, "tdlib/db_test").exists()
            val hasExistingTgCreds = sp.contains("tg_api_id") || sp.contains("tg_api_hash") || sp.getBoolean("tg_session_verified", false)
            if (hasExistingTdDb || hasExistingTgCreds) {
                com.nexoracloud.app.util.DebugLogger.system("INFO", "Migrasi versi melewati wipe Telegram agar sesi tetap aman")
            }
            sp.edit().putLong("tg_auth_clean_version", 4L).apply()
        }

        // Pembersihan eksplisit mode RAM-only & pemulihan brankas cloud dilakukan di blok init paling akhir
        // setelah seluruh properti (kv, keystoreLockedKeys, apiId, apiHash, tgKeystoreLocked) terinisialisasi.
    }

    private fun <E : Enum<E>> readEnum(key: String, default: E, parse: (String) -> E): E =
        runCatching { parse(sp.getString(key, default.name) ?: default.name) }.getOrDefault(default)

    var themeId by mutableStateOf(readEnum("theme", UiThemeId.LIQUID) { UiThemeId.valueOf(it) }); private set
    @set:JvmName("assignDarkMode")
    var darkMode by mutableStateOf(readEnum("dark", DarkMode.SYSTEM) { DarkMode.valueOf(it) }); private set
    @set:JvmName("assignMotion")
    var motion by mutableStateOf(readEnum("motion", MotionLevel.PREMIUM) { MotionLevel.valueOf(it) }); private set
    @set:JvmName("assignAnimatedBg")
    var animatedBg by mutableStateOf(sp.getBoolean("animbg", true)); private set
    @set:JvmName("assignNavLabels")
    var navLabels by mutableStateOf(sp.getBoolean("navlabels", true)); private set
    @set:JvmName("assignGridColumns")
    var gridColumns by mutableStateOf(sp.getInt("cols", 3)); private set
    @set:JvmName("assignCardAlpha")
    var cardAlpha by mutableStateOf(sp.getFloat("alpha", 0.62f)); private set
    @set:JvmName("assignSettingsGridMode")
    var settingsGridMode by mutableStateOf(sp.getBoolean(KEY_SETTINGS_GRID_MODE, false)); private set

    fun setSettingsGridMode(enabled: Boolean) {
        settingsGridMode = enabled
        sp.edit().putBoolean(KEY_SETTINGS_GRID_MODE, enabled).apply()
    }

    // --- Mode Performa (Preset + Switch Manual Kustom) ---
    var performancePreset by mutableStateOf(
        PerformancePreset.fromId(sp.getString(KEY_PERF_PRESET, null)),
    ); private set
    var performanceConfig by mutableStateOf(loadPerformanceConfig()); private set

    private fun loadPerformanceConfig(): PerformanceConfig {
        val basePreset = PerformancePreset.fromId(sp.getString(KEY_PERF_PRESET, PerformancePreset.STANDARD.id))
        val d = basePreset.toConfig()
        return PerformanceConfig(
            animatedMeshBg = sp.getBoolean(KEY_PERF_ANIM_MESH_BG, d.animatedMeshBg),
            glassEffects = sp.getBoolean(KEY_PERF_GLASS_FX, d.glassEffects),
            backgroundBlur = sp.getBoolean(KEY_PERF_BG_BLUR, d.backgroundBlur),
            screenTransitions = sp.getBoolean(KEY_PERF_TRANSITIONS, d.screenTransitions),
            staggerAnimations = sp.getBoolean(KEY_PERF_STAGGER, d.staggerAnimations),
            springInteractions = sp.getBoolean(KEY_PERF_SPRINGS, d.springInteractions),
            themeColorAnimation = sp.getBoolean(KEY_PERF_THEME_COLOR_ANIM, d.themeColorAnimation),
            thumbFadeAnimation = sp.getBoolean(KEY_PERF_THUMB_FADE, d.thumbFadeAnimation),
            highResGridThumbs = sp.getBoolean(KEY_PERF_HIGH_RES_THUMBS, d.highResGridThumbs),
            highFilterQuality = sp.getBoolean(KEY_PERF_HIGH_FILTER, d.highFilterQuality),
            autoMagicBytesOnScroll = sp.getBoolean(KEY_PERF_AUTO_MAGIC_BYTES, d.autoMagicBytesOnScroll),
            autoSmartIndexing = sp.getBoolean(KEY_PERF_AUTO_SMART_INDEX, d.autoSmartIndexing),
            cosmicOrbitFullFx = sp.getBoolean(KEY_PERF_ORBIT_FULL_FX, d.cosmicOrbitFullFx),
            flipToLockSensor = sp.getBoolean(KEY_PERF_FLIP_LOCK_SENSOR, d.flipToLockSensor),
        )
    }

    // --- Mode Aplikasi (Preset sakelar terpisah dari Mode Performa & tampilan galeri) ---
    var appMode by mutableStateOf(
        AppMode.fromId(sp.getString(KEY_APP_MODE, AppMode.ORI.id)),
    ); private set
    var appFlags by mutableStateOf(loadAppFlags()); private set

    private fun loadAppFlags(): AppFeatureFlags {
        val d = AppMode.ORI.toFlags()
        return AppFeatureFlags(
            showTimeLabels = sp.getBoolean(KEY_FLAG_SHOW_TIME_LABELS, d.showTimeLabels),
            orbitTabLongPressEnabled = sp.getBoolean(KEY_FLAG_ORBIT_TAB_LP, d.orbitTabLongPressEnabled),
            orbitEmptySpaceLongPress = sp.getBoolean(KEY_FLAG_ORBIT_EMPTY_LP, d.orbitEmptySpaceLongPress),
            galleryControlsVisible = sp.getBoolean(KEY_FLAG_GAL_CONTROLS, d.galleryControlsVisible),
            galleryGroupByEnabled = sp.getBoolean(KEY_FLAG_GAL_GROUP, d.galleryGroupByEnabled),
            gallerySortEnabled = sp.getBoolean(KEY_FLAG_GAL_SORT, d.gallerySortEnabled),
            galleryFilterEnabled = sp.getBoolean(KEY_FLAG_GAL_FILTER, d.galleryFilterEnabled),
            galleryViewModesEnabled = sp.getBoolean(KEY_FLAG_GAL_VIEW_MODES, d.galleryViewModesEnabled),
            galleryPinchColumnsEnabled = sp.getBoolean(KEY_FLAG_GAL_PINCH, d.galleryPinchColumnsEnabled),
            galleryFastScrollerEnabled = sp.getBoolean(KEY_FLAG_GAL_FAST_SCROLL, d.galleryFastScrollerEnabled),
            galleryRememberScrollEnabled = sp.getBoolean(KEY_FLAG_GAL_REMEMBER_SCROLL, d.galleryRememberScrollEnabled),
            selectDragEnabled = sp.getBoolean(KEY_FLAG_SEL_DRAG, d.selectDragEnabled),
            selectPreviewKeepSelection = sp.getBoolean(KEY_FLAG_SEL_PREVIEW_KEEP, d.selectPreviewKeepSelection),
            selectBulkActionsEnabled = sp.getBoolean(KEY_FLAG_SEL_BULK, d.selectBulkActionsEnabled),
            selectUndoEnabled = sp.getBoolean(KEY_FLAG_SEL_UNDO, d.selectUndoEnabled),
            selectHapticFeedback = sp.getBoolean(KEY_FLAG_SEL_HAPTIC, d.selectHapticFeedback),
            autoUploadEnabled = sp.getBoolean(KEY_FLAG_AUTO_UPLOAD, d.autoUploadEnabled),
            autoUploadWifiOnly = sp.getBoolean(KEY_FLAG_AUTO_UPLOAD_WIFI, d.autoUploadWifiOnly),
            autoUploadChargingOnly = sp.getBoolean(KEY_FLAG_AUTO_UPLOAD_CHARGING, d.autoUploadChargingOnly),
            autoOrganizeEnabled = sp.getBoolean(KEY_FLAG_AUTO_ORGANIZE, d.autoOrganizeEnabled),
            cleanupBeresinEnabled = sp.getBoolean(KEY_FLAG_BERESIN, d.cleanupBeresinEnabled),
            quickShareFavEnabled = sp.getBoolean(KEY_FLAG_QUICK_SHARE_FAV, d.quickShareFavEnabled),
            issueNotificationsEnabled = sp.getBoolean(KEY_FLAG_ISSUE_NOTIF, d.issueNotificationsEnabled),
            widgetEnabled = sp.getBoolean(KEY_FLAG_WIDGET, d.widgetEnabled),
            quickSettingsTileEnabled = sp.getBoolean(KEY_FLAG_QS_TILE, d.quickSettingsTileEnabled),
            openWithMenuEnabled = sp.getBoolean(KEY_FLAG_OW_MENU, d.openWithMenuEnabled),
            openWithShowImage = sp.getBoolean(KEY_FLAG_OW_IMAGE, d.openWithShowImage),
            openWithShowVideoAudio = sp.getBoolean(KEY_FLAG_OW_MEDIA, d.openWithShowVideoAudio),
            openWithShowArchive = sp.getBoolean(KEY_FLAG_OW_ARCHIVE, d.openWithShowArchive),
            openWithShowText = sp.getBoolean(KEY_FLAG_OW_TEXT, d.openWithShowText),
            openWithShowPdf = sp.getBoolean(KEY_FLAG_OW_PDF, d.openWithShowPdf),
            openWithShowInfoMagic = sp.getBoolean(KEY_FLAG_OW_INFO, d.openWithShowInfoMagic),
            openWithShowExternal = sp.getBoolean(KEY_FLAG_OW_EXTERNAL, d.openWithShowExternal),
            playerUseNativeAndroid = sp.getBoolean(KEY_FLAG_PLAYER_NATIVE, d.playerUseNativeAndroid),
            playerFallbackExoAllowed = sp.getBoolean(KEY_FLAG_PLAYER_EXO_FALLBACK, d.playerFallbackExoAllowed),
            privacyEnforceRamOnly = sp.getBoolean(KEY_FLAG_PRIV_RAM_ONLY, d.privacyEnforceRamOnly),
            privacyEnforceFlipToLock = sp.getBoolean(KEY_FLAG_PRIV_FLIP_LOCK, d.privacyEnforceFlipToLock),
        )
    }

    // Daftar kunci terenkripsi yang gagal didekripsi akibat invalidasi AndroidKeyStore sementara (data asli tetap utuh di disk)
    val keystoreLockedKeys = mutableStateMapOf<String, String>()

    // --- Penyimpanan kunci-nilai generik + sesi terisolasi (terenkripsi di disk atau RAM-only) ---
    private val kv = mutableStateMapOf<String, String>().also { m ->
        sp.all.forEach { (k, v) ->
            if (k.startsWith("kv_") && v != null) {
                val plainKey = k.removePrefix("kv_")
                val raw = v.toString()
                if (raw.startsWith("encv1:")) {
                    when (val dec = SessionVaultCrypto.tryDecrypt(raw)) {
                        is DecryptOutcome.Ok -> if (dec.value.isNotEmpty()) m[plainKey] = dec.value
                        is DecryptOutcome.KeystoreError -> {
                            // Pertahankan ciphertext asli di SharedPreferences; tandai agar UI tidak salah menganggap logout
                            keystoreLockedKeys[plainKey] = dec.reason
                            val affectedProv = providerForSecretKey(plainKey)
                                ?: if (plainKey == KEY_TG_BOT_TOKEN) PROVIDER_TELEGRAM
                                else if (plainKey in legacyGoogleSecretKeys) PROVIDER_GDRIVE
                                else null
                            UnifiedCredentialStore.reportDecryptionFailure(appCtx, "SettingsStore", affectedProv, dec.reason)
                        }
                        DecryptOutcome.Empty -> Unit
                    }
                } else if (raw.isNotEmpty()) {
                    m[plainKey] = raw
                }
            }
        }
        // Gabungkan nilai sesi aktif dari RAM (menjaga sinkronisasi antar instance SettingsStore)
        RamSessionStore.snapshot().forEach { (rk, rv) ->
            if (!rk.startsWith("tg_ram_")) {
                m[rk] = rv
                keystoreLockedKeys.remove(rk)
            }
        }
        // Pastikan nilai default plug & play tersedia
        defaultPlugAndPlayPairs.forEach { (dk, dv) ->
            if (dk !in m && dk !in keystoreLockedKeys) m[dk] = dv
        }
    }

    init {
        // Hapus sisa legacy Google Photos jika ada dari versi sebelumnya
        listOf(
            "kv_gphotos_token", "kv_gphotos_refresh_token", "kv_gphotos_expiry_ms",
            "kv_gphotos_email", "kv_gphotos_granted_scopes", "kv_gphotos_picker_session_id",
            "kv_gphotos_picked_cache", "kv_save_session_gphotos",
            "kv_scope_photospicker_readonly", "kv_scope_photos_appendonly",
        ).forEach { legacyKey ->
            if (sp.contains(legacyKey)) sp.edit().remove(legacyKey).apply()
        }

        // Jika Simpan Sesi untuk suatu layanan SECARA EKSPLISIT dimatikan pengguna ("false"), bersihkan residu disknya.
        // Jangan pernah menghapus sesi akibat nilai kosong/korup/error Keystore.
        runCatching {
            allCloudProviders.forEach { prov ->
                if (isSessionExplicitlyDisabledOnDisk(prov) && !hasKeystoreLockedProvider(prov)) {
                    scrubProviderSecretsFromDiskOnly(prov)
                    if (RamSessionStore.get("ram_boot_checked_$prov") == null) {
                        secretKeysFor(prov).forEach { sk -> kv.remove(sk) }
                    }
                }
                RamSessionStore.put("ram_boot_checked_$prov", "1")
            }
        }.onFailure { err ->
            AppHealthLogger.logError(appCtx, "SettingsStore", "Pembersihan residu sesi gagal", err)
        }
    }

    private fun isSessionExplicitlyDisabledOnDisk(provider: String): Boolean {
        val rawGlobal = sp.getString("kv_$KEY_SAVE_SESSION_GLOBAL", null)
        val rawLocal = sp.getString("kv_${saveSessionKeyFor(provider)}", null)
        return rawGlobal.equals("false", ignoreCase = true) || rawLocal.equals("false", ignoreCase = true)
    }

    fun hasKeystoreLockedProvider(provider: String): Boolean = when (provider) {
        PROVIDER_TELEGRAM -> tgKeystoreLocked
        else -> secretKeysFor(provider).any { it in keystoreLockedKeys }
    }

    fun hasSavedSessionOnDisk(provider: String): Boolean = when (provider) {
        "local" -> true
        PROVIDER_TELEGRAM -> (hasTelegramCreds && tgSessionVerified) ||
            tgKeystoreLocked ||
            sp.contains("tg_api_id") ||
            com.nexoracloud.app.data.tdlib.TelegramAccountStore.hasAnyAccountDbOnDisk(appCtx)
        PROVIDER_GDRIVE -> str("gdrive_token").isNotBlank() ||
            str("gdrive_refresh_token").isNotBlank() ||
            str("google_refresh_token").isNotBlank() ||
            hasKeystoreLockedProvider(PROVIDER_GDRIVE)
        PROVIDER_GITHUB -> str("gh_token").isNotBlank() ||
            hasKeystoreLockedProvider(PROVIDER_GITHUB)
        PROVIDER_WEBDAV -> (str("webdav_url").isNotBlank() && str("webdav_user").isNotBlank() && str("webdav_pass").isNotBlank()) ||
            hasKeystoreLockedProvider(PROVIDER_WEBDAV)
        PROVIDER_FTP -> (str("ftp_host").isNotBlank() && str("ftp_user").isNotBlank() &&
            (str("ftp_pass").isNotBlank() || str("ftp_private_key").isNotBlank())) ||
            hasKeystoreLockedProvider(PROVIDER_FTP)
        PROVIDER_S3 -> (str("s3_endpoint").isNotBlank() && str("s3_bucket").isNotBlank() &&
            str("s3_access_key").isNotBlank() && str("s3_secret_key").isNotBlank()) ||
            hasKeystoreLockedProvider(PROVIDER_S3)
        PROVIDER_DROPBOX -> str("dropbox_token").isNotBlank() ||
            str("dropbox_refresh_token").isNotBlank() ||
            hasKeystoreLockedProvider(PROVIDER_DROPBOX)
        else -> false
    }

    fun str(k: String, d: String = ""): String {
        if (isSecretKey(k)) {
            RamSessionStore.get(k)?.let { return it }
        }
        return kv[k] ?: defaultPlugAndPlayPairs[k] ?: d
    }

    fun bool(k: String, d: Boolean = false): Boolean = kv[k]?.toBooleanStrictOrNull()
        ?: defaultPlugAndPlayPairs[k]?.toBooleanStrictOrNull()
        ?: d

    fun int(k: String, d: Int = 0): Int = kv[k]?.toIntOrNull() ?: d
    fun long(k: String, d: Long = 0L): Long = kv[k]?.toLongOrNull() ?: d
    fun featureEnabled(k: String): Boolean = bool(k, FeatureSwitches.defaultOf(k))
    fun setFeatureEnabled(k: String, enabled: Boolean) = put(k, enabled)

    fun put(k: String, v: Any) {
        val strVal = v.toString()
        val provider = providerForSecretKey(k)
        if (provider != null) {
            if (strVal.isEmpty()) {
                RamSessionStore.remove(k)
                kv.remove(k)
                keystoreLockedKeys.remove(k)
                sp.edit().remove("kv_$k").commit()
            } else {
                RamSessionStore.put(k, strVal)
                kv[k] = strVal
                keystoreLockedKeys.remove(k)
                if (shouldPersistSession(provider)) {
                    sp.edit().putString("kv_$k", SessionVaultCrypto.encrypt(strVal)).commit()
                } else {
                    sp.edit().remove("kv_$k").commit()
                }
            }
            persistCloudVaultMirror()
            return
        }
        if (k == KEY_TG_BOT_TOKEN) {
            if (strVal.isEmpty()) {
                RamSessionStore.remove(k)
                kv.remove(k)
                keystoreLockedKeys.remove(k)
                sp.edit().remove("kv_$k").commit()
            } else {
                RamSessionStore.put(k, strVal)
                kv[k] = strVal
                keystoreLockedKeys.remove(k)
                if (shouldPersistSession(PROVIDER_TELEGRAM)) {
                    sp.edit().putString("kv_$k", SessionVaultCrypto.encrypt(strVal)).commit()
                } else {
                    sp.edit().remove("kv_$k").commit()
                }
            }
            persistCloudVaultMirror()
            return
        }
        if (k in legacyGoogleSecretKeys) {
            if (strVal.isEmpty()) {
                RamSessionStore.remove(k)
                kv.remove(k)
                sp.edit().remove("kv_$k").commit()
            } else {
                RamSessionStore.put(k, strVal)
                kv[k] = strVal
                if (shouldPersistSession(PROVIDER_GDRIVE)) {
                    sp.edit().putString("kv_$k", SessionVaultCrypto.encrypt(strVal)).commit()
                } else {
                    sp.edit().remove("kv_$k").commit()
                }
            }
            persistCloudVaultMirror()
            return
        }
        kv[k] = strVal
        val isCloudMetaKey = isCloudConfigMetaKey(k)
        if (isCloudMetaKey) {
            sp.edit().putString("kv_$k", strVal).commit()
            persistCloudVaultMirror()
        } else {
            sp.edit().putString("kv_$k", strVal).apply()
        }
        if (k in FeatureSwitches.defaults) FeatureSwitches.syncFrom(this)
    }

    fun remove(k: String) {
        RamSessionStore.remove(k)
        kv.remove(k)
        if (providerForSecretKey(k) != null || k == KEY_TG_BOT_TOKEN || k in legacyGoogleSecretKeys || isCloudConfigMetaKey(k)) {
            sp.edit().remove("kv_$k").commit()
            persistCloudVaultMirror()
        } else {
            sp.edit().remove("kv_$k").apply()
        }
        if (k in FeatureSwitches.defaults) FeatureSwitches.syncFrom(this)
    }

    fun strSet(k: String): Set<String> = str(k).split("\u001f").filter { it.isNotEmpty() }.toSet()
    fun putStrSet(k: String, v: Set<String>) = put(k, v.joinToString("\u001f"))

    // --- Manajemen Switch "Simpan Sesi" (Default = ON) ---

    fun isSaveSessionGlobal(): Boolean = bool(KEY_SAVE_SESSION_GLOBAL, true)

    fun saveSessionKeyFor(provider: String): String = when (provider) {
        PROVIDER_GDRIVE -> KEY_SAVE_SESSION_GDRIVE
        PROVIDER_GITHUB -> KEY_SAVE_SESSION_GITHUB
        PROVIDER_TELEGRAM -> KEY_SAVE_SESSION_TELEGRAM
        PROVIDER_WEBDAV -> KEY_SAVE_SESSION_WEBDAV
        PROVIDER_FTP -> KEY_SAVE_SESSION_FTP
        PROVIDER_S3 -> KEY_SAVE_SESSION_S3
        PROVIDER_DROPBOX -> KEY_SAVE_SESSION_DROPBOX
        else -> KEY_SAVE_SESSION_GLOBAL
    }

    fun isSaveSessionProvider(provider: String): Boolean = bool(saveSessionKeyFor(provider), true)

    fun shouldPersistSession(provider: String): Boolean = isSaveSessionGlobal() && isSaveSessionProvider(provider)

    fun setSaveSessionGlobal(enabled: Boolean) {
        put(KEY_SAVE_SESSION_GLOBAL, enabled)
        (allCloudProviders + PROVIDER_TELEGRAM).forEach { prov ->
            syncPersistenceStateForProvider(prov)
        }
    }

    fun setSaveSessionProvider(provider: String, enabled: Boolean) {
        put(saveSessionKeyFor(provider), enabled)
        syncPersistenceStateForProvider(provider)
    }

    private fun syncPersistenceStateForProvider(provider: String) {
        if (hasKeystoreLockedProvider(provider)) {
            com.nexoracloud.app.util.DebugLogger.system(
                "WARN",
                "Lewati perubahan disk '$provider' karena enkripsi terkunci Keystore; data asli aman.",
            )
            return
        }
        val persist = shouldPersistSession(provider)
        if (provider == PROVIDER_TELEGRAM) {
            if (!persist) {
                sp.edit()
                    .remove("tg_api_id")
                    .remove("tg_api_hash")
                    .remove("tg_session_verified")
                    .commit()
            } else {
                val ed = sp.edit()
                if (apiId.isNotEmpty()) ed.putString("tg_api_id", SessionVaultCrypto.encrypt(apiId))
                if (apiHash.isNotEmpty()) ed.putString("tg_api_hash", SessionVaultCrypto.encrypt(apiHash))
                ed.putBoolean("tg_session_verified", tgSessionVerified)
                ed.commit()
            }
            persistCloudVaultMirror()
            return
        }
        val keys = secretKeysFor(provider)
        if (!persist) {
            scrubProviderSecretsFromDiskOnly(provider)
            if (provider == PROVIDER_GDRIVE) {
                val ed = sp.edit()
                legacyGoogleSecretKeys.forEach { ed.remove("kv_$it") }
                ed.commit()
            }
        } else {
            val ed = sp.edit()
            keys.forEach { sk ->
                val cur = RamSessionStore.get(sk) ?: kv[sk]
                if (!cur.isNullOrEmpty()) ed.putString("kv_$sk", SessionVaultCrypto.encrypt(cur))
            }
            ed.commit()
        }
        persistCloudVaultMirror()
    }

    private fun scrubProviderSecretsFromDiskOnly(provider: String) {
        val ed = sp.edit()
        secretKeysFor(provider).forEach { ed.remove("kv_$it") }
        ed.commit()
    }

    fun clearProviderSession(provider: String) {
        if (provider == PROVIDER_TELEGRAM) {
            clearTelegramAuthData()
            CloudGalleryStore.clearSource(GallerySource.TELEGRAM)
            return
        }
        val keys = secretKeysFor(provider)
        RamSessionStore.removeAll(keys)
        val ed = sp.edit()
        keys.forEach { k ->
            kv.remove(k)
            ed.remove("kv_$k")
        }
        ed.commit()
        when (provider) {
            PROVIDER_GDRIVE -> {
                CloudGalleryStore.clearSource(GallerySource.GOOGLE_DRIVE)
                clearLegacyGoogleSharedKeys()
            }
            PROVIDER_GITHUB -> {
                CloudGalleryStore.clearSource(GallerySource.GITHUB)
                appCtx.getSharedPreferences("nexora_github_oauth", Context.MODE_PRIVATE).edit().clear().commit()
            }
            PROVIDER_WEBDAV -> {
                CloudGalleryStore.clearSource(GallerySource.WEBDAV)
            }
            PROVIDER_FTP -> {
                CloudGalleryStore.clearSource(GallerySource.FTP_SFTP)
            }
            PROVIDER_S3 -> {
                CloudGalleryStore.clearSource(GallerySource.S3)
            }
            PROVIDER_DROPBOX -> {
                CloudGalleryStore.clearSource(GallerySource.DROPBOX)
                appCtx.getSharedPreferences("nexora_dropbox_oauth_pkce", Context.MODE_PRIVATE).edit().clear().commit()
            }
        }
        persistCloudVaultMirror()
    }

    private fun clearLegacyGoogleSharedKeys() {
        RamSessionStore.removeAll(legacyGoogleSecretKeys)
        val ed = sp.edit()
        legacyGoogleSecretKeys.forEach { k ->
            kv.remove(k)
            ed.remove("kv_$k")
        }
        ed.commit()
        appCtx.getSharedPreferences("nexora_google_oauth_pkce", Context.MODE_PRIVATE).edit().clear().commit()
    }

    fun clearAllCloudSessions() {
        allCloudProviders.forEach { clearProviderSession(it) }
        clearProviderSession(PROVIDER_TELEGRAM)
        clearLegacyGoogleSharedKeys()
        persistCloudVaultMirror()
    }

    fun isProviderConnected(provider: String): Boolean = when (provider) {
        "local" -> true
        PROVIDER_TELEGRAM -> hasTelegramCreds && tgSessionVerified
        PROVIDER_GDRIVE -> str("gdrive_token").isNotBlank()
        PROVIDER_GITHUB -> str("gh_token").isNotBlank() && str("gh_repo").isNotBlank()
        PROVIDER_WEBDAV -> str("webdav_url").isNotBlank() && str("webdav_user").isNotBlank() && str("webdav_pass").isNotBlank()
        PROVIDER_FTP -> str("ftp_host").isNotBlank() && str("ftp_user").isNotBlank() &&
            (str("ftp_pass").isNotBlank() || str("ftp_private_key").isNotBlank())
        PROVIDER_S3 -> str("s3_endpoint").isNotBlank() && str("s3_bucket").isNotBlank() &&
            str("s3_access_key").isNotBlank() && str("s3_secret_key").isNotBlank()
        PROVIDER_DROPBOX -> str("dropbox_token").isNotBlank() || str("dropbox_refresh_token").isNotBlank()
        else -> false
    }

    // --- Kustomisasi Izin API / OAuth Scopes (Default: Semua Scope Utama Tercentang) ---

    fun customScopes(): List<String> =
        str(KEY_CUSTOM_OAUTH_SCOPES).split("\u001f").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun addCustomScope(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        val next = (customScopes() + clean).distinct()
        put(KEY_CUSTOM_OAUTH_SCOPES, next.joinToString("\u001f"))
        return true
    }

    fun removeCustomScope(scope: String) {
        val next = customScopes().filterNot { it == scope }
        put(KEY_CUSTOM_OAUTH_SCOPES, next.joinToString("\u001f"))
    }

    fun activeDriveScopes(): List<String> {
        val out = LinkedHashSet<String>()
        if (bool(SCOPE_DRIVE_FULL, true)) out += URL_DRIVE_FULL
        customScopes().forEach { sc ->
            if (sc.startsWith("https://") && "photos" !in sc.lowercase()) {
                out += sc
            }
        }
        return out.toList()
    }

    fun activeGitHubScopes(): List<String> {
        val out = LinkedHashSet<String>()
        if (bool(SCOPE_GITHUB_DEFAULT, true)) {
            out += "repo"
            out += "read:user"
        }
        customScopes().forEach { sc ->
            if (!sc.startsWith("https://")) {
                sc.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += it }
            }
        }
        return out.toList()
    }

    fun resetToPlugAndPlayDefaults() {
        put(SCOPE_DRIVE_FULL, true)
        put(SCOPE_GITHUB_DEFAULT, true)
        put(KEY_CUSTOM_OAUTH_SCOPES, "")
        put(KEY_SAVE_SESSION_GLOBAL, true)
        put(KEY_SAVE_SESSION_GDRIVE, true)
        put(KEY_SAVE_SESSION_GITHUB, true)
        put(KEY_SAVE_SESSION_TELEGRAM, true)
        put(KEY_SAVE_SESSION_WEBDAV, true)
        put(KEY_SAVE_SESSION_FTP, true)
        put(KEY_SAVE_SESSION_S3, true)
        put(KEY_SAVE_SESSION_DROPBOX, true)
        put("gh_api", "https://api.github.com")
        put("gh_branch", "main")
        put("gh_folder", "Nexora")
        put("gdrive_folder", "Nexora")
        put("upload_prefix", "Cadangan")
        put("webdav_preset", "koofr")
        put("webdav_url", "https://app.koofr.net/dav/Koofr")
        put("webdav_folder", "/NexoraCloud")
        put("ftp_protocol", "SFTP")
        put("ftp_port", "22")
        put("ftp_root", "/")
        put("ftp_passive", "true")
        put("s3_preset", "r2")
        put("s3_region", "auto")
        put("s3_prefix", "NexoraCloud")
        put("dropbox_folder", "/NexoraCloud")
    }

    // --- Telegram / cloud ---
    var tgKeystoreLocked by mutableStateOf(false); private set

    var apiId by mutableStateOf(
        RamSessionStore.get("tg_api_id") ?: run {
            val raw = sp.getString("tg_api_id", "") ?: ""
            when (val dec = SessionVaultCrypto.tryDecrypt(raw)) {
                is DecryptOutcome.Ok -> dec.value
                is DecryptOutcome.KeystoreError -> {
                    tgKeystoreLocked = true
                    UnifiedCredentialStore.reportDecryptionFailure(appCtx, "SettingsStore.Telegram", PROVIDER_TELEGRAM, dec.reason)
                    ""
                }
                DecryptOutcome.Empty -> ""
            }
        },
    ); private set

    var apiHash by mutableStateOf(
        RamSessionStore.get("tg_api_hash") ?: run {
            val raw = sp.getString("tg_api_hash", "") ?: ""
            when (val dec = SessionVaultCrypto.tryDecrypt(raw)) {
                is DecryptOutcome.Ok -> dec.value
                is DecryptOutcome.KeystoreError -> {
                    tgKeystoreLocked = true
                    UnifiedCredentialStore.reportDecryptionFailure(appCtx, "SettingsStore.Telegram", PROVIDER_TELEGRAM, dec.reason)
                    ""
                }
                DecryptOutcome.Empty -> ""
            }
        },
    ); private set

    var tgSessionVerified by mutableStateOf(
        RamSessionStore.get("tg_session_verified")?.toBooleanStrictOrNull()
            ?: sp.getBoolean("tg_session_verified", false),
    ); private set

    var cloudChatId by mutableStateOf(sp.getLong("cloud_chat_id", 0L)); private set
    var cloudChatTitle by mutableStateOf(sp.getString("cloud_chat_title", "Saved Messages (Pribadi)") ?: "Saved Messages (Pribadi)"); private set
    var readChatFolders by mutableStateOf(loadReadChatFolders()); private set
    var readChatIds by mutableStateOf(readChatFolders.keys.toSet()); private set
    var customChatFolders by mutableStateOf(loadCustomChatFolders()); private set
    var hiddenReadChatIds by mutableStateOf(loadHiddenReadChatIds()); private set

    private fun loadCustomChatFolders(): Map<Long, Set<String>> {
        val raw = sp.getString("tg_custom_chat_folders", "") ?: ""
        return com.nexoracloud.app.data.tdlib.TelegramFolderFilter.decodeFolderMapJson(raw)
    }

    private fun loadHiddenReadChatIds(): Set<Long> {
        val raw = sp.getString("tg_hidden_read_chat_ids", "") ?: ""
        if (raw.isBlank()) return emptySet()
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }
            .filter { it != 0L }
            .toSet()
    }

    fun addCustomChatFolder(chatId: Long, rawPath: String, selfChatId: Long = 0L): String? {
        val clean = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.normalizeFolderPath(rawPath)
        if (clean.isEmpty() || com.nexoracloud.app.data.tdlib.TelegramFolderFilter.isSpecialToken(clean)) return null
        val canonId = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(chatId, selfChatId)
        val next = LinkedHashMap(com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalizeFolderMap(customChatFolders, selfChatId))
        val set = LinkedHashSet(next[canonId].orEmpty())
        set += clean
        next[canonId] = set
        customChatFolders = next
        sp.edit()
            .putString(
                "tg_custom_chat_folders",
                com.nexoracloud.app.data.tdlib.TelegramFolderFilter.encodeFolderMapJson(next, selfChatId),
            )
            .commit()
        UnifiedCredentialStore.syncAfterMutation(appCtx, this)
        return clean
    }

    fun removeCustomChatFolder(chatId: Long, rawPath: String, selfChatId: Long = 0L) {
        val clean = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.normalizeFolderPath(rawPath)
        val canonId = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(chatId, selfChatId)
        val next = LinkedHashMap(com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalizeFolderMap(customChatFolders, selfChatId))
        val remaining = next[canonId].orEmpty().filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        if (remaining.isEmpty()) next.remove(canonId) else next[canonId] = remaining
        customChatFolders = next
        sp.edit()
            .putString(
                "tg_custom_chat_folders",
                com.nexoracloud.app.data.tdlib.TelegramFolderFilter.encodeFolderMapJson(next, selfChatId),
            )
            .commit()
        // Sinkronkan filter aktif jika path custom tersebut sedang dipilih secara spesifik.
        val activeForChat = readChatFolders[canonId]
        if (activeForChat != null && activeForChat.any { it.equals(clean, ignoreCase = true) }) {
            val updated = LinkedHashMap(readChatFolders)
            val newActive = activeForChat.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            if (newActive.isEmpty()) updated.remove(canonId) else updated[canonId] = newActive
            setReadChatFolders(updated, selfChatId)
        } else {
            UnifiedCredentialStore.syncAfterMutation(appCtx, this)
        }
    }

    fun customFoldersForChat(chatId: Long, selfChatId: Long = 0L): List<String> {
        val canonId = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(chatId, selfChatId)
        return com.nexoracloud.app.data.tdlib.TelegramFolderFilter.expandWithAncestors(customChatFolders[canonId].orEmpty())
    }

    fun hideReadChat(chatId: Long, selfChatId: Long = 0L) {
        val canonId = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(chatId, selfChatId)
        if (canonId == 0L) return // Saved Messages selalu dilindungi.
        hiddenReadChatIds = hiddenReadChatIds + canonId
        sp.edit().putString("tg_hidden_read_chat_ids", hiddenReadChatIds.joinToString(",")).commit()
        if (canonId in readChatFolders) {
            setReadChatFolders(readChatFolders - canonId, selfChatId)
        }
    }

    fun unhideReadChat(chatId: Long, selfChatId: Long = 0L) {
        val canonId = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(chatId, selfChatId)
        hiddenReadChatIds = hiddenReadChatIds - canonId
        sp.edit().putString("tg_hidden_read_chat_ids", hiddenReadChatIds.joinToString(",")).commit()
    }

    fun unhideAllReadChats() {
        hiddenReadChatIds = emptySet()
        sp.edit().remove("tg_hidden_read_chat_ids").commit()
    }

    private fun loadReadChatFolders(): Map<Long, Set<String>> {
        if (sp.contains("tg_read_chat_folders")) {
            val rawJson = sp.getString("tg_read_chat_folders", "") ?: ""
            return com.nexoracloud.app.data.tdlib.TelegramFolderFilter.decodeFolderMapJson(rawJson)
        }
        if (sp.contains("tg_read_chat_ids")) {
            val raw = sp.getString("tg_read_chat_ids", "") ?: ""
            if (raw.isBlank()) return emptyMap()
            val out = LinkedHashMap<Long, Set<String>>()
            raw.split(',').mapNotNull { it.trim().toLongOrNull() }.forEach { cid ->
                out[com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(cid)] = emptySet()
            }
            return out
        }
        // Inisialisasi eksplisit awal agar default Saved Messages / tujuan unggah langsung tercentang visual.
        val initialDefault = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalChatId(
            sp.getLong("cloud_chat_id", 0L),
        )
        return mapOf(initialDefault to emptySet())
    }

    var proxyType by mutableStateOf(sp.getString("px_type", "none") ?: "none"); private set
    var proxyHost by mutableStateOf(sp.getString("px_host", "") ?: ""); private set
    var proxyPort by mutableStateOf(sp.getString("px_port", "1080") ?: "1080"); private set
    var proxyUser by mutableStateOf(sp.getString("px_user", "") ?: ""); private set
    var proxyPass by mutableStateOf(sp.getString("px_pass", "") ?: ""); private set
    var proxySecret by mutableStateOf(sp.getString("px_secret", "") ?: ""); private set

    fun setProxy(type: String, host: String, port: String, user: String, pass: String, secret: String) {
        proxyType = type; proxyHost = host.trim(); proxyPort = port.trim(); proxyUser = user; proxyPass = pass; proxySecret = secret.trim()
        sp.edit().putString("px_type", type).putString("px_host", proxyHost).putString("px_port", proxyPort)
            .putString("px_user", user).putString("px_pass", pass).putString("px_secret", proxySecret).commit()
        UnifiedCredentialStore.syncAfterMutation(appCtx, this)
    }

    fun setTelegramCreds(id: String, hash: String) {
        apiId = id.trim(); apiHash = hash.trim()
        if (apiId.isNotEmpty() || apiHash.isNotEmpty()) tgKeystoreLocked = false
        RamSessionStore.put("tg_ram_active", "1")
        RamSessionStore.put("tg_api_id", apiId)
        RamSessionStore.put("tg_api_hash", apiHash)
        if (shouldPersistSession(PROVIDER_TELEGRAM)) {
            sp.edit()
                .putString("tg_api_id", SessionVaultCrypto.encrypt(apiId))
                .putString("tg_api_hash", SessionVaultCrypto.encrypt(apiHash))
                .commit()
        } else {
            sp.edit().remove("tg_api_id").remove("tg_api_hash").commit()
        }
        persistCloudVaultMirror()
    }

    fun markTelegramSessionVerified(verified: Boolean) {
        val changed = tgSessionVerified != verified
        tgSessionVerified = verified
        RamSessionStore.put("tg_ram_active", "1")
        RamSessionStore.put("tg_session_verified", verified.toString())
        if (shouldPersistSession(PROVIDER_TELEGRAM)) {
            if (changed || !sp.contains("tg_session_verified")) {
                sp.edit().putBoolean("tg_session_verified", verified).commit()
                persistCloudVaultMirror()
            }
        } else {
            sp.edit().remove("tg_session_verified").commit()
        }
    }

    fun proxyConfig(): ProxyConfig? =
        if (proxyType == "none" || proxyHost.isBlank()) null
        else ProxyConfig(proxyType, proxyHost, proxyPort.toIntOrNull() ?: 1080, proxyUser, proxyPass, proxySecret)

    fun setCloudChat(id: Long, title: String) {
        cloudChatId = id; cloudChatTitle = title
        sp.edit().putLong("cloud_chat_id", id).putString("cloud_chat_title", title).commit()
    }

    fun setReadChatFolders(map: Map<Long, Set<String>>, selfChatId: Long = 0L) {
        val canon = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalizeFolderMap(map, selfChatId)
        readChatFolders = canon
        readChatIds = canon.keys.toSet()
        sp.edit()
            .putString(
                "tg_read_chat_folders",
                com.nexoracloud.app.data.tdlib.TelegramFolderFilter.encodeFolderMapJson(canon, selfChatId),
            )
            .putString("tg_read_chat_ids", readChatIds.joinToString(","))
            .commit()
        UnifiedCredentialStore.syncAfterMutation(appCtx, this)
    }

    fun setReadChats(ids: Set<Long>, selfChatId: Long = 0L) {
        val canonIds = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalizeChatIds(ids, selfChatId)
        val merged = LinkedHashMap<Long, Set<String>>()
        val currentCanon = com.nexoracloud.app.data.tdlib.TelegramFolderFilter.canonicalizeFolderMap(readChatFolders, selfChatId)
        for (cid in canonIds) {
            merged[cid] = currentCanon[cid] ?: emptySet()
        }
        setReadChatFolders(merged, selfChatId)
    }

    fun normalizeSavedMessagesAlias(selfChatId: Long) {
        if (selfChatId == 0L) return
        if (selfChatId !in readChatFolders && selfChatId !in readChatIds) return
        setReadChatFolders(readChatFolders, selfChatId)
    }

    fun clearTelegramAuthData() {
        apiId = ""
        apiHash = ""
        tgKeystoreLocked = false
        tgSessionVerified = false
        cloudChatId = 0L
        cloudChatTitle = "Saved Messages (Pribadi)"
        readChatFolders = emptyMap()
        readChatIds = emptySet()
        keystoreLockedKeys.remove(KEY_TG_BOT_TOKEN)
        kv.remove(KEY_TG_BOT_TOKEN)
        RamSessionStore.removeAll(listOf("tg_ram_active", "tg_api_id", "tg_api_hash", "tg_session_verified", KEY_TG_BOT_TOKEN))
        sp.edit()
            .remove("tg_api_id")
            .remove("tg_api_hash")
            .remove("kv_$KEY_TG_BOT_TOKEN")
            .putBoolean("tg_session_verified", false)
            .putLong("cloud_chat_id", 0L)
            .putString("cloud_chat_title", "Saved Messages (Pribadi)")
            .remove("tg_read_chat_ids")
            .remove("tg_read_chat_folders")
            .commit()
        persistCloudVaultMirror()
    }

    val hasTelegramCreds: Boolean get() = (apiId.toIntOrNull() ?: 0) > 0 && apiHash.length == 32

    fun setTheme(v: UiThemeId) { themeId = v; sp.edit().putString("theme", v.name).apply() }
    fun setDarkMode(v: DarkMode) { darkMode = v; sp.edit().putString("dark", v.name).apply() }
    fun setMotion(v: MotionLevel) { motion = v; sp.edit().putString("motion", v.name).apply() }
    fun setAnimatedBg(v: Boolean) { animatedBg = v; sp.edit().putBoolean("animbg", v).apply() }
    fun setNavLabels(v: Boolean) { navLabels = v; sp.edit().putBoolean("navlabels", v).apply() }
    fun setGridColumns(v: Int) { gridColumns = v.coerceIn(2, 5); sp.edit().putInt("cols", gridColumns).apply() }
    fun setCardAlpha(v: Float) { cardAlpha = v.coerceIn(0.3f, 0.95f); sp.edit().putFloat("alpha", cardAlpha).apply() }

    private fun savePerformanceFlags(preset: PerformancePreset, cfg: PerformanceConfig, markInitialized: Boolean = true) {
        performancePreset = preset
        performanceConfig = cfg
        PerformanceRuntime.sync(preset, cfg)
        sp.edit()
            .putBoolean(KEY_PERF_INITIALIZED, markInitialized)
            .putString(KEY_PERF_PRESET, preset.id)
            .putBoolean(KEY_PERF_ANIM_MESH_BG, cfg.animatedMeshBg)
            .putBoolean(KEY_PERF_GLASS_FX, cfg.glassEffects)
            .putBoolean(KEY_PERF_BG_BLUR, cfg.backgroundBlur)
            .putBoolean(KEY_PERF_TRANSITIONS, cfg.screenTransitions)
            .putBoolean(KEY_PERF_STAGGER, cfg.staggerAnimations)
            .putBoolean(KEY_PERF_SPRINGS, cfg.springInteractions)
            .putBoolean(KEY_PERF_THEME_COLOR_ANIM, cfg.themeColorAnimation)
            .putBoolean(KEY_PERF_THUMB_FADE, cfg.thumbFadeAnimation)
            .putBoolean(KEY_PERF_HIGH_RES_THUMBS, cfg.highResGridThumbs)
            .putBoolean(KEY_PERF_HIGH_FILTER, cfg.highFilterQuality)
            .putBoolean(KEY_PERF_AUTO_MAGIC_BYTES, cfg.autoMagicBytesOnScroll)
            .putBoolean(KEY_PERF_AUTO_SMART_INDEX, cfg.autoSmartIndexing)
            .putBoolean(KEY_PERF_ORBIT_FULL_FX, cfg.cosmicOrbitFullFx)
            .putBoolean(KEY_PERF_FLIP_LOCK_SENSOR, cfg.flipToLockSensor)
            .apply()
    }

    fun applyPerformancePreset(preset: PerformancePreset, markInitialized: Boolean = true) {
        val targetPreset = if (preset == PerformancePreset.CUSTOM) PerformancePreset.STANDARD else preset
        val cfg = targetPreset.toConfig()
        savePerformanceFlags(targetPreset, cfg, markInitialized)
        // Sinkronisasi ke setelan lama agar seluruh komponen & backup konsisten
        setMotion(targetPreset.toMotionLevel())
        setAnimatedBg(cfg.animatedMeshBg)
        put(KEY_PHOTO_HIGH_FILTER_QUALITY, cfg.highFilterQuality)
        setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, cfg.autoSmartIndexing)
        updateCosmicOrbitConfig(targetPreset.applyToOrbit(cosmicOrbitConfig))
    }

    fun updatePerformanceConfig(cfg: PerformanceConfig) {
        val resolvedPreset = cfg.matchingPreset()
        savePerformanceFlags(resolvedPreset, cfg, markInitialized = true)
        setAnimatedBg(cfg.animatedMeshBg)
        val derivedMotion = when {
            !cfg.screenTransitions && !cfg.springInteractions && !cfg.staggerAnimations -> MotionLevel.OFF
            cfg.staggerAnimations && cfg.animatedMeshBg -> MotionLevel.PREMIUM
            cfg.screenTransitions -> MotionLevel.CALM
            else -> MotionLevel.OFF
        }
        setMotion(derivedMotion)
        put(KEY_PHOTO_HIGH_FILTER_QUALITY, cfg.highFilterQuality)
        setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, cfg.autoSmartIndexing)
        val orbitNow = cosmicOrbitConfig
        val nextOrbit = if (cfg.cosmicOrbitFullFx) {
            orbitNow.copy(
                particleEnabled = true,
                particleCount = orbitNow.particleCount.coerceAtLeast(48),
                ringsEnabled = true,
                ringCount = orbitNow.ringCount.coerceAtLeast(4),
                backgroundBlur = if (cfg.backgroundBlur) orbitNow.backgroundBlur.coerceAtLeast(12f) else 0f,
                reduceMotion = false,
                targetFps = orbitNow.targetFps.coerceAtLeast(60),
            )
        } else {
            orbitNow.copy(
                particleEnabled = cfg.screenTransitions,
                particleCount = if (cfg.screenTransitions) 24 else 0,
                ringsEnabled = cfg.screenTransitions,
                ringCount = if (cfg.screenTransitions) 2 else 1,
                backgroundBlur = 0f,
                bloomIntensity = if (cfg.screenTransitions) 0.2f else 0f,
                reduceMotion = !cfg.screenTransitions,
                targetFps = if (cfg.screenTransitions) 45 else 30,
            )
        }
        updateCosmicOrbitConfig(nextOrbit)
    }

    fun applyAutoRecommendedPerformance(): PerformancePreset {
        val tier = DevicePerformanceDetector.detect(appCtx)
        applyPerformancePreset(tier.recommended, markInitialized = true)
        return tier.recommended
    }

    val downloadTreeUri: String get() = str(KEY_DOWNLOAD_TREE_URI)
    val downloadTreeLabel: String get() = str(KEY_DOWNLOAD_TREE_LABEL)
    val askDownloadLocation: Boolean get() = bool(KEY_ASK_DOWNLOAD_LOCATION, false)

    fun setCustomDownloadTree(uri: String, label: String) {
        put(KEY_DOWNLOAD_TREE_URI, uri.trim())
        put(KEY_DOWNLOAD_TREE_LABEL, label.trim())
    }

    fun clearCustomDownloadTree() {
        remove(KEY_DOWNLOAD_TREE_URI)
        remove(KEY_DOWNLOAD_TREE_LABEL)
    }

    fun setAskDownloadLocation(enabled: Boolean) {
        put(KEY_ASK_DOWNLOAD_LOCATION, enabled)
    }

    // --- Lokasi Folder Backup Eksternal SAF (Di Luar Data Aplikasi) ---
    val backupTreeUri: String get() = str(KEY_BACKUP_TREE_URI)
    val backupTreeLabel: String get() = str(KEY_BACKUP_TREE_LABEL)
    val backupLastExternalMs: Long get() = long(KEY_BACKUP_LAST_EXTERNAL_MS, 0L)

    fun setExternalBackupTree(uri: String, label: String) {
        put(KEY_BACKUP_TREE_URI, uri.trim())
        put(KEY_BACKUP_TREE_LABEL, label.trim())
    }

    fun clearExternalBackupTree() {
        remove(KEY_BACKUP_TREE_URI)
        remove(KEY_BACKUP_TREE_LABEL)
    }

    fun markExternalBackupSaved(timestampMs: Long = System.currentTimeMillis()) {
        put(KEY_BACKUP_LAST_EXTERNAL_MS, timestampMs)
    }

    // --- Pengaturan AI Hibrida (ML Kit Lokal + Firebase AI Logic Gemini) ---
    val aiEngineMode: String get() = str(KEY_AI_ENGINE_MODE, AI_MODE_LOCAL)
    val aiFaceEnabled: Boolean get() = bool(KEY_AI_FACE_ENABLED, true)
    val aiFaceCloudAssist: Boolean get() = bool(KEY_AI_FACE_CLOUD_ASSIST, false)
    val aiFilenameSuggest: Boolean get() = bool(KEY_AI_FILENAME_SUGGEST, true)
    val aiIdentityEnabled: Boolean get() = bool(KEY_AI_IDENTITY_ENABLED, true)
    val aiIdentityAllowCloud: Boolean get() = bool(KEY_AI_IDENTITY_ALLOW_CLOUD, false)
    val aiFolderSuggest: Boolean get() = bool(KEY_AI_FOLDER_SUGGEST, true)
    val aiAssistantEnabled: Boolean get() = bool(KEY_AI_ASSISTANT_ENABLED, true)
    val aiCommandAutoSafe: Boolean get() = bool(KEY_AI_COMMAND_AUTO_SAFE, true)
    val aiWifiOnly: Boolean get() = bool(KEY_AI_WIFI_ONLY, true)
    val aiConfirmSensitive: Boolean get() = bool(KEY_AI_CONFIRM_SENSITIVE, true)
    val aiBypassDirect: Boolean get() = bool(KEY_AI_BYPASS_DIRECT, false)
    val aiAuthAppSettings: Boolean get() = bool(KEY_AI_AUTH_APP_SETTINGS, true)
    val aiAuthMediaFs: Boolean get() = bool(KEY_AI_AUTH_MEDIA_FS, true)
    val aiVoiceTts: Boolean get() = bool(KEY_AI_VOICE_TTS, true)
    val aiCustomGeminiApiKey: String get() = str(KEY_AI_CUSTOM_GEMINI_API_KEY, "").trim()
    val aiPreferCustomKey: Boolean get() = bool(KEY_AI_PREFER_CUSTOM_KEY, false)

    fun setAiCustomGeminiApiKey(key: String, preferCustom: Boolean = key.isNotBlank()) {
        val clean = key.trim()
        put(KEY_AI_CUSTOM_GEMINI_API_KEY, clean)
        put(KEY_AI_PREFER_CUSTOM_KEY, preferCustom && clean.isNotBlank())
    }

    // --- Kustomisasi Tata Letak Pusat AI ---
    val aiHubDefaultTab: String get() = str(KEY_AI_HUB_DEFAULT_TAB, AI_HUB_TAB_ASSISTANT)
    val aiHubShowChips: Boolean get() = bool(KEY_AI_HUB_SHOW_CHIPS, true)
    val aiHubShowPowerTab: Boolean get() = bool(KEY_AI_HUB_SHOW_POWER_TAB, true)
    val aiHubExpandAllGroups: Boolean get() = bool(KEY_AI_HUB_EXPAND_ALL_GROUPS, false)
    val aiHubShowStatusPill: Boolean get() = bool(KEY_AI_HUB_SHOW_STATUS_PILL, true)

    fun setAiHubDefaultTab(tab: String) {
        val valid = when (tab) {
            AI_HUB_TAB_ASSISTANT, AI_HUB_TAB_SWITCHES, AI_HUB_TAB_STATS, AI_HUB_TAB_POWER -> tab
            else -> AI_HUB_TAB_ASSISTANT
        }
        put(KEY_AI_HUB_DEFAULT_TAB, valid)
    }

    fun resetAiHubLayout() {
        put(KEY_AI_HUB_DEFAULT_TAB, AI_HUB_TAB_ASSISTANT)
        put(KEY_AI_HUB_SHOW_CHIPS, true)
        put(KEY_AI_HUB_SHOW_POWER_TAB, true)
        put(KEY_AI_HUB_EXPAND_ALL_GROUPS, false)
        put(KEY_AI_HUB_SHOW_STATUS_PILL, true)
    }

    val aiCloudAllowed: Boolean
        get() = aiEngineMode == AI_MODE_HYBRID || aiEngineMode == AI_MODE_CLOUD

    fun setAiEngineMode(mode: String) {
        val valid = when (mode) {
            AI_MODE_LOCAL, AI_MODE_HYBRID, AI_MODE_CLOUD -> mode
            else -> AI_MODE_LOCAL
        }
        put(KEY_AI_ENGINE_MODE, valid)
    }

    // --- Pengaturan Wake Lock 3-Mode & Layar Tetap Menyala ---
    val wakeCpuGlobal: Boolean get() = bool(KEY_WAKE_CPU_GLOBAL, false)
    val keepScreenOnMode: String get() = str(KEY_KEEP_SCREEN_ON_MODE, KEEP_SCREEN_OFF)
    val wakeAutoTransfer: Boolean get() = bool(KEY_WAKE_AUTO_TRANSFER, true)
    val wakeAutoBackup: Boolean get() = bool(KEY_WAKE_AUTO_BACKUP, true)
    val wakeAutoAiIndex: Boolean get() = bool(KEY_WAKE_AUTO_AI_INDEX, true)
    val wakeTimeoutMinutes: Int get() = int(KEY_WAKE_TIMEOUT_MINUTES, 30)

    fun setWakeCpuGlobal(enabled: Boolean) {
        put(KEY_WAKE_CPU_GLOBAL, enabled)
        com.nexoracloud.app.util.WakeLockManager.syncGlobal(appCtx, this)
    }

    fun setKeepScreenOnMode(mode: String) {
        val valid = when (mode) {
            KEEP_SCREEN_OFF, KEEP_SCREEN_MEDIA, KEEP_SCREEN_ALWAYS -> mode
            else -> KEEP_SCREEN_OFF
        }
        put(KEY_KEEP_SCREEN_ON_MODE, valid)
    }

    fun setWakeTimeoutMinutes(minutes: Int) {
        val valid = when (minutes) {
            10, 30, 60, -1 -> minutes
            else -> 30
        }
        put(KEY_WAKE_TIMEOUT_MINUTES, valid)
        com.nexoracloud.app.util.WakeLockManager.syncGlobal(appCtx, this)
    }

    // --- Pengelola Mode Aplikasi, Sakelar & Reset Aman (tanpa menghapus data) ---
    private fun persistAppFlags(mode: AppMode, flags: AppFeatureFlags) {
        appMode = mode
        appFlags = flags
        sp.edit()
            .putString(KEY_APP_MODE, mode.id)
            .putBoolean(KEY_FLAG_SHOW_TIME_LABELS, flags.showTimeLabels)
            .putBoolean(KEY_FLAG_ORBIT_TAB_LP, flags.orbitTabLongPressEnabled)
            .putBoolean(KEY_FLAG_ORBIT_EMPTY_LP, flags.orbitEmptySpaceLongPress)
            .putBoolean(KEY_FLAG_GAL_CONTROLS, flags.galleryControlsVisible)
            .putBoolean(KEY_FLAG_GAL_GROUP, flags.galleryGroupByEnabled)
            .putBoolean(KEY_FLAG_GAL_SORT, flags.gallerySortEnabled)
            .putBoolean(KEY_FLAG_GAL_FILTER, flags.galleryFilterEnabled)
            .putBoolean(KEY_FLAG_GAL_VIEW_MODES, flags.galleryViewModesEnabled)
            .putBoolean(KEY_FLAG_GAL_PINCH, flags.galleryPinchColumnsEnabled)
            .putBoolean(KEY_FLAG_GAL_FAST_SCROLL, flags.galleryFastScrollerEnabled)
            .putBoolean(KEY_FLAG_GAL_REMEMBER_SCROLL, flags.galleryRememberScrollEnabled)
            .putBoolean(KEY_FLAG_SEL_DRAG, flags.selectDragEnabled)
            .putBoolean(KEY_FLAG_SEL_PREVIEW_KEEP, flags.selectPreviewKeepSelection)
            .putBoolean(KEY_FLAG_SEL_BULK, flags.selectBulkActionsEnabled)
            .putBoolean(KEY_FLAG_SEL_UNDO, flags.selectUndoEnabled)
            .putBoolean(KEY_FLAG_SEL_HAPTIC, flags.selectHapticFeedback)
            .putBoolean(KEY_FLAG_AUTO_UPLOAD, flags.autoUploadEnabled)
            .putBoolean(KEY_FLAG_AUTO_UPLOAD_WIFI, flags.autoUploadWifiOnly)
            .putBoolean(KEY_FLAG_AUTO_UPLOAD_CHARGING, flags.autoUploadChargingOnly)
            .putBoolean(KEY_FLAG_AUTO_ORGANIZE, flags.autoOrganizeEnabled)
            .putBoolean(KEY_FLAG_BERESIN, flags.cleanupBeresinEnabled)
            .putBoolean(KEY_FLAG_QUICK_SHARE_FAV, flags.quickShareFavEnabled)
            .putBoolean(KEY_FLAG_ISSUE_NOTIF, flags.issueNotificationsEnabled)
            .putBoolean(KEY_FLAG_WIDGET, flags.widgetEnabled)
            .putBoolean(KEY_FLAG_QS_TILE, flags.quickSettingsTileEnabled)
            .putBoolean(KEY_FLAG_OW_MENU, flags.openWithMenuEnabled)
            .putBoolean(KEY_FLAG_OW_IMAGE, flags.openWithShowImage)
            .putBoolean(KEY_FLAG_OW_MEDIA, flags.openWithShowVideoAudio)
            .putBoolean(KEY_FLAG_OW_ARCHIVE, flags.openWithShowArchive)
            .putBoolean(KEY_FLAG_OW_TEXT, flags.openWithShowText)
            .putBoolean(KEY_FLAG_OW_PDF, flags.openWithShowPdf)
            .putBoolean(KEY_FLAG_OW_INFO, flags.openWithShowInfoMagic)
            .putBoolean(KEY_FLAG_OW_EXTERNAL, flags.openWithShowExternal)
            .putBoolean(KEY_FLAG_PLAYER_NATIVE, flags.playerUseNativeAndroid)
            .putBoolean(KEY_FLAG_PLAYER_EXO_FALLBACK, flags.playerFallbackExoAllowed)
            .putBoolean(KEY_FLAG_PRIV_RAM_ONLY, flags.privacyEnforceRamOnly)
            .putBoolean(KEY_FLAG_PRIV_FLIP_LOCK, flags.privacyEnforceFlipToLock)
            .apply()
    }

    fun applyAppMode(mode: AppMode) {
        val target = if (mode == AppMode.KUSTOM) AppMode.ORI else mode
        val next = target.toFlags()
        persistAppFlags(target, next)
        when (target) {
            AppMode.ORI -> {
                put("ab_enabled", false)
                com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
            }
            AppMode.SANTAI -> {
                put("ab_enabled", next.autoUploadEnabled)
                put("ab_wifi", next.autoUploadWifiOnly)
                put("ab_charging", next.autoUploadChargingOnly)
                com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
            }
            AppMode.LENGKAP -> {
                com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
            }
            AppMode.PRIVASI -> {
                put("ab_enabled", false)
                put("flip_to_lock", true)
                put("app_lock", true)
                setSaveSessionGlobal(false)
                com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
            }
            AppMode.KUSTOM -> Unit
        }
        com.nexoracloud.app.data.automation.AutoOrganizer.apply(appCtx, this)
        com.nexoracloud.app.widget.NexoraQuickWidget.refreshAll(appCtx)
    }

    fun updateAppFlags(transform: AppFeatureFlags.() -> AppFeatureFlags) {
        val next = appFlags.transform()
        val resolvedMode = next.matchingMode()
        persistAppFlags(resolvedMode, next)
        if (!next.autoUploadEnabled && bool("ab_enabled")) {
            put("ab_enabled", false)
            com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
        } else if (next.autoUploadEnabled) {
            put("ab_wifi", next.autoUploadWifiOnly)
            put("ab_charging", next.autoUploadChargingOnly)
            if (bool("ab_enabled")) com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
        }
        if (next.privacyEnforceFlipToLock) put("flip_to_lock", true)
        if (next.privacyEnforceRamOnly && isSaveSessionGlobal()) setSaveSessionGlobal(false)
        com.nexoracloud.app.data.automation.AutoOrganizer.apply(appCtx, this)
        com.nexoracloud.app.widget.NexoraQuickWidget.refreshAll(appCtx)
    }

    fun setSantaiDefaults(targetProvider: String, folderPrefix: String, localFolders: Set<String>) {
        put("ab_target", targetProvider.ifBlank { PROVIDER_TELEGRAM })
        put("upload_prefix", folderPrefix.trim().ifEmpty { "Cadangan" })
        putStrSet("ab_buckets", localFolders)
        put("ab_enabled", true)
        put("ab_wifi", true)
        put("ab_charging", true)
        persistAppFlags(
            AppMode.SANTAI,
            appFlags.copy(
                autoUploadEnabled = true,
                autoUploadWifiOnly = true,
                autoUploadChargingOnly = true,
                autoOrganizeEnabled = true,
                cleanupBeresinEnabled = true,
                issueNotificationsEnabled = true,
                quickShareFavEnabled = true,
            ),
        )
        com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
        com.nexoracloud.app.data.automation.AutoOrganizer.apply(appCtx, this)
        com.nexoracloud.app.widget.NexoraQuickWidget.refreshAll(appCtx)
    }

    /** Reset satu kategori setelan ke bawaan tanpa menghapus data/file/brankas pengguna. */
    fun resetCategory(category: SettingsCategory) {
        val ori = AppMode.ORI.toFlags()
        when (category) {
            SettingsCategory.MODE -> {
                applyAppMode(AppMode.ORI)
                applyAutoRecommendedPerformance()
                put(KEY_WAKE_CPU_GLOBAL, false)
                put(KEY_KEEP_SCREEN_ON_MODE, KEEP_SCREEN_OFF)
                put(KEY_WAKE_AUTO_TRANSFER, true)
                put(KEY_WAKE_AUTO_BACKUP, true)
                put(KEY_WAKE_AUTO_AI_INDEX, true)
                put(KEY_WAKE_TIMEOUT_MINUTES, 30)
                com.nexoracloud.app.util.WakeLockManager.syncGlobal(appCtx, this)
            }
            SettingsCategory.TAMPILAN -> {
                setTheme(UiThemeId.LIQUID)
                setDarkMode(DarkMode.SYSTEM)
                setNavLabels(true)
                setGridColumns(3)
                setCardAlpha(0.62f)
                setSettingsGridMode(false)
                updateAppFlags {
                    copy(
                        showTimeLabels = ori.showTimeLabels,
                        orbitTabLongPressEnabled = ori.orbitTabLongPressEnabled,
                        orbitEmptySpaceLongPress = ori.orbitEmptySpaceLongPress,
                    )
                }
            }
            SettingsCategory.GALERI -> {
                setGridColumns(3)
                updateAppFlags {
                    copy(
                        galleryControlsVisible = ori.galleryControlsVisible,
                        galleryGroupByEnabled = ori.galleryGroupByEnabled,
                        gallerySortEnabled = ori.gallerySortEnabled,
                        galleryFilterEnabled = ori.galleryFilterEnabled,
                        galleryViewModesEnabled = ori.galleryViewModesEnabled,
                        galleryPinchColumnsEnabled = ori.galleryPinchColumnsEnabled,
                        galleryFastScrollerEnabled = ori.galleryFastScrollerEnabled,
                        galleryRememberScrollEnabled = ori.galleryRememberScrollEnabled,
                        selectDragEnabled = ori.selectDragEnabled,
                        selectPreviewKeepSelection = ori.selectPreviewKeepSelection,
                        selectBulkActionsEnabled = ori.selectBulkActionsEnabled,
                        selectUndoEnabled = ori.selectUndoEnabled,
                        selectHapticFeedback = ori.selectHapticFeedback,
                    )
                }
            }
            SettingsCategory.OTOMATISASI -> {
                put("ab_enabled", false)
                put("ab_wifi", true)
                put("ab_charging", false)
                com.nexoracloud.app.data.backup.AutoBackup.apply(appCtx, this)
                put(KEY_AI_ENGINE_MODE, AI_MODE_LOCAL)
                put(KEY_AI_FACE_ENABLED, true)
                put(KEY_AI_FACE_CLOUD_ASSIST, false)
                put(KEY_AI_FILENAME_SUGGEST, true)
                put(KEY_AI_IDENTITY_ENABLED, true)
                put(KEY_AI_IDENTITY_ALLOW_CLOUD, false)
                put(KEY_AI_FOLDER_SUGGEST, true)
                put(KEY_AI_ASSISTANT_ENABLED, true)
                put(KEY_AI_COMMAND_AUTO_SAFE, true)
                put(KEY_AI_WIFI_ONLY, true)
                updateAppFlags {
                    copy(
                        autoUploadEnabled = false,
                        autoUploadWifiOnly = true,
                        autoUploadChargingOnly = true,
                        autoOrganizeEnabled = false,
                        cleanupBeresinEnabled = false,
                        quickShareFavEnabled = false,
                        issueNotificationsEnabled = false,
                        widgetEnabled = false,
                        quickSettingsTileEnabled = false,
                    )
                }
            }
            SettingsCategory.BUKA_DENGAN -> {
                updateAppFlags {
                    copy(
                        openWithMenuEnabled = false,
                        openWithShowImage = true,
                        openWithShowVideoAudio = true,
                        openWithShowArchive = true,
                        openWithShowText = true,
                        openWithShowPdf = true,
                        openWithShowInfoMagic = true,
                        openWithShowExternal = true,
                        playerUseNativeAndroid = false,
                        playerFallbackExoAllowed = true,
                    )
                }
                val editor = sp.edit()
                sp.all.keys.filter { it.startsWith("ow_default_") }.forEach { editor.remove(it) }
                editor.apply()
            }
            SettingsCategory.KEAMANAN -> {
                put("confirm_delete", true)
                updateAppFlags {
                    copy(
                        privacyEnforceRamOnly = false,
                        privacyEnforceFlipToLock = false,
                    )
                }
            }
            SettingsCategory.DEVELOPER -> {
                setFeatureEnabled(FeatureSwitches.DEBUG_RAM_HUD, false)
                setFeatureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON, false)
                setFeatureEnabled(FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED, true)
                setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, true)
                setFeatureEnabled(FeatureSwitches.TRANSFER_NOTIF_CONTROLS, true)
                setFeatureEnabled(FeatureSwitches.HTTP_AUTO_RETRY, true)
                setFeatureEnabled(FeatureSwitches.OAUTH_AUTO_REFRESH, true)
                setFeatureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED, true)
                setFeatureEnabled(FeatureSwitches.SMOOTH_GLASS_ANIMATIONS, true)
                setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, true)
                com.nexoracloud.app.data.index.SmartGalleryIndexer.schedule(appCtx, this)
            }
        }
    }

    /** Reset seluruh preferensi/sakelar ke bawaan aman tanpa menghapus data atau sesi pengguna. */
    fun resetAllPreferences() {
        SettingsCategory.entries.forEach { resetCategory(it) }
    }

    /** Reset pengaturan transfer & performa lanjutan ke nilai bawaan aman. */
    fun resetAdvancedTransferSettings() {
        put(KEY_TRANSFER_BW_ENABLED, false)
        put(KEY_TRANSFER_BW_PRESET, BW_PRESET_MAX)
        put(KEY_TRANSFER_BW_UPLOAD_KBPS, 0)
        put(KEY_TRANSFER_BW_DOWNLOAD_KBPS, 0)
        put(KEY_TRANSFER_BW_SYNC_BOTH, false)
        put(KEY_TRANSFER_THERMAL_ENABLED, false)
        put(KEY_TRANSFER_THERMAL_TEMP_C, 41)
        put(KEY_TRANSFER_THERMAL_DROP_PCT, 50)
        setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, true)
        put(KEY_TRANSFER_WIFI_LOCK, true)
        put(KEY_TRANSFER_AUTO_RETRY_ENABLED, true)
        setFeatureEnabled(FeatureSwitches.HTTP_AUTO_RETRY, true)
        put(KEY_TRANSFER_RETRY_MAX, 3)
        put(KEY_TRANSFER_RETRY_DELAY_SEC, 10)
        put(KEY_TRANSFER_WIFI_ONLY, false)
        put(KEY_TRANSFER_CHARGING_ONLY, false)
        put(KEY_TRANSFER_SCHEDULER_ENABLED, false)
        put(KEY_TRANSFER_SCHED_START_MIN, 22 * 60)
        put(KEY_TRANSFER_SCHED_END_MIN, 6 * 60)
        put(KEY_TRANSFER_SCHED_LARGE_ONLY, false)
        put(KEY_TRANSFER_CHECKSUM_ENABLED, true)
        put(KEY_TRANSFER_CHECKSUM_SCOPE, CHECKSUM_SCOPE_ALL)
        put(KEY_TRANSFER_HISTORY_CLICK_ACTION, HISTORY_CLICK_DETAIL)
    }

    // --- Cosmic Storage Orbit configuration ---
    var cosmicOrbitConfig by mutableStateOf(loadCosmicConfig())
        private set

    init {
        // Jalankan setelah SELURUH properti delegate (kv, keystoreLockedKeys, apiId, apiHash,
        // tgSessionVerified, dan cosmicOrbitConfig) selesai diinisialisasi agar tidak terjadi NullPointerException.
        // Bersihkan sisa sesi disk Telegram pada cold-start HANYA jika mode RAM-only aktif secara eksplisit
        // dan TIDAK ada kondisi Keystore terkunci.
        val rawTgGlobal = sp.getString("kv_$KEY_SAVE_SESSION_GLOBAL", null)
        val rawTgLocal = sp.getString("kv_$KEY_SAVE_SESSION_TELEGRAM", null)
        val tgExplicitlyOff = rawTgGlobal.equals("false", ignoreCase = true) || rawTgLocal.equals("false", ignoreCase = true)
        if (RamSessionStore.get("tg_ram_active") == null && tgExplicitlyOff && !tgKeystoreLocked && keystoreLockedKeys.isEmpty()) {
            wipeTelegramDiskState(appCtx)
            apiId = ""
            apiHash = ""
            sp.edit()
                .remove("tg_api_id")
                .remove("tg_api_hash")
                .remove("tg_session_verified")
                .remove("tg_read_chat_ids")
                .commit()
        }
        runCatching { restoreCloudVaultMirrorIfNeeded() }
            .onFailure { err ->
                AppHealthLogger.logError(appCtx, "SettingsStore", "Gagal memulihkan brankas mirror", err)
                com.nexoracloud.app.util.DebugLogger.system("WARN", "Pemulihan brankas mirror dilewati: ${err.message}")
            }
        runCatching { UnifiedCredentialStore.ensureMigratedAndSynced(appCtx, this) }
            .onFailure { err ->
                AppHealthLogger.logError(appCtx, "UnifiedCredentialStore", "Migrasi skema gagal", err)
            }
        runCatching { FeatureSwitches.syncFrom(this) }
            .onFailure { err ->
                AppHealthLogger.logError(appCtx, "FeatureSwitches", "Sinkronisasi gagal", err)
            }
        runCatching {
            if (!sp.getBoolean(KEY_PERF_INITIALIZED, false)) {
                val tier = DevicePerformanceDetector.detect(appCtx)
                applyPerformancePreset(tier.recommended, markInitialized = true)
            } else {
                PerformanceRuntime.sync(performancePreset, performanceConfig)
            }
        }.onFailure { err ->
            AppHealthLogger.logError(appCtx, "PerformanceRuntime", "Init performa gagal", err)
        }
        // Publikasikan cachedInstance paling akhir agar thread lain tidak pernah menerima objek setengah jadi.
        cachedInstance = this
    }

    private fun loadCosmicConfig(): com.nexoracloud.app.ui.orbit.CosmicOrbitConfig {
        val d = com.nexoracloud.app.ui.orbit.CosmicOrbitConfig()
        return com.nexoracloud.app.ui.orbit.CosmicOrbitConfig(
            enabled = sp.getBoolean("co_enabled", d.enabled),
            useAppTheme = sp.getBoolean("co_app_theme", d.useAppTheme),
            autoClose = sp.getBoolean("co_auto_close", d.autoClose),
            longPressDuration = sp.getLong("co_lp_ms", d.longPressDuration),
            orbitRadius = sp.getFloat("co_orbit_r", d.orbitRadius),
            centerOrbSize = sp.getFloat("co_center_sz", d.centerOrbSize),
            nodeSize = sp.getFloat("co_node_sz", d.nodeSize),
            nodeSpacing = sp.getFloat("co_node_sp", d.nodeSpacing),
            orbitRotation = sp.getFloat("co_rot", d.orbitRotation),
            openingDuration = sp.getInt("co_open_ms", d.openingDuration),
            closingDuration = sp.getInt("co_close_ms", d.closingDuration),
            nodeStaggerDelay = sp.getInt("co_stagger_ms", d.nodeStaggerDelay),
            animationSpeed = sp.getFloat("co_anim_spd", d.animationSpeed),
            springDamping = sp.getFloat("co_damping", d.springDamping),
            springStiffness = sp.getFloat("co_stiffness", d.springStiffness),
            particleEnabled = sp.getBoolean("co_pt_on", d.particleEnabled),
            particleCount = sp.getInt("co_pt_cnt", d.particleCount),
            particleSpeed = sp.getFloat("co_pt_spd", d.particleSpeed),
            particleSize = sp.getFloat("co_pt_sz", d.particleSize),
            particleOpacity = sp.getFloat("co_pt_op", d.particleOpacity),
            ringsEnabled = sp.getBoolean("co_rings_on", d.ringsEnabled),
            ringCount = sp.getInt("co_ring_cnt", d.ringCount),
            ringThickness = sp.getFloat("co_ring_th", d.ringThickness),
            ringRotationSpeed = sp.getFloat("co_ring_spd", d.ringRotationSpeed),
            ringGlow = sp.getFloat("co_ring_glow", d.ringGlow),
            backgroundBlur = sp.getFloat("co_blur", d.backgroundBlur),
            backgroundDim = sp.getFloat("co_dim", d.backgroundDim),
            glowIntensity = sp.getFloat("co_glow", d.glowIntensity),
            glassOpacity = sp.getFloat("co_glass", d.glassOpacity),
            bloomIntensity = sp.getFloat("co_bloom", d.bloomIntensity),
            hapticEnabled = sp.getBoolean("co_haptic", d.hapticEnabled),
            nodeScaleOnPress = sp.getFloat("co_press_sc", d.nodeScaleOnPress),
            dismissOnOutsideTap = sp.getBoolean("co_outside", d.dismissOnOutsideTap),
            targetFps = sp.getInt("co_fps", d.targetFps),
            reduceMotion = sp.getBoolean("co_reduce", d.reduceMotion),
        )
    }

    fun updateCosmicOrbitConfig(cfg: com.nexoracloud.app.ui.orbit.CosmicOrbitConfig) {
        cosmicOrbitConfig = cfg
        sp.edit()
            .putBoolean("co_enabled", cfg.enabled)
            .putBoolean("co_app_theme", cfg.useAppTheme)
            .putBoolean("co_auto_close", cfg.autoClose)
            .putLong("co_lp_ms", cfg.longPressDuration)
            .putFloat("co_orbit_r", cfg.orbitRadius)
            .putFloat("co_center_sz", cfg.centerOrbSize)
            .putFloat("co_node_sz", cfg.nodeSize)
            .putFloat("co_node_sp", cfg.nodeSpacing)
            .putFloat("co_rot", cfg.orbitRotation)
            .putInt("co_open_ms", cfg.openingDuration)
            .putInt("co_close_ms", cfg.closingDuration)
            .putInt("co_stagger_ms", cfg.nodeStaggerDelay)
            .putFloat("co_anim_spd", cfg.animationSpeed)
            .putFloat("co_damping", cfg.springDamping)
            .putFloat("co_stiffness", cfg.springStiffness)
            .putBoolean("co_pt_on", cfg.particleEnabled)
            .putInt("co_pt_cnt", cfg.particleCount)
            .putFloat("co_pt_spd", cfg.particleSpeed)
            .putFloat("co_pt_sz", cfg.particleSize)
            .putFloat("co_pt_op", cfg.particleOpacity)
            .putBoolean("co_rings_on", cfg.ringsEnabled)
            .putInt("co_ring_cnt", cfg.ringCount)
            .putFloat("co_ring_th", cfg.ringThickness)
            .putFloat("co_ring_spd", cfg.ringRotationSpeed)
            .putFloat("co_ring_glow", cfg.ringGlow)
            .putFloat("co_blur", cfg.backgroundBlur)
            .putFloat("co_dim", cfg.backgroundDim)
            .putFloat("co_glow", cfg.glowIntensity)
            .putFloat("co_glass", cfg.glassOpacity)
            .putFloat("co_bloom", cfg.bloomIntensity)
            .putBoolean("co_haptic", cfg.hapticEnabled)
            .putFloat("co_press_sc", cfg.nodeScaleOnPress)
            .putBoolean("co_outside", cfg.dismissOnOutsideTap)
            .putInt("co_fps", cfg.targetFps)
            .putBoolean("co_reduce", cfg.reduceMotion)
            .apply()
    }

    fun resetCosmicOrbitConfig() = updateCosmicOrbitConfig(com.nexoracloud.app.ui.orbit.CosmicOrbitConfig())

    fun kvCount(): Int = kv.size

    private fun vaultMirrorFile(): File = File(appCtx.filesDir, "nexora_session_vault.enc")

    private fun isCloudConfigMetaKey(k: String): Boolean =
        k.startsWith("gdrive_") || k.startsWith("google_") || k.startsWith("gh_") ||
            k.startsWith("webdav_") || k.startsWith("ftp_") || k.startsWith("s3_") ||
            k.startsWith("dropbox_") || k.startsWith("save_session_") || k == KEY_TG_BOT_TOKEN

    private fun persistCloudVaultMirror() {
        // ANTI-WIPE: Jika ada kredensial terenkripsi yang gagal dibuka Keystore, DILARANG menimpa vault mirror.
        if (tgKeystoreLocked || keystoreLockedKeys.isNotEmpty() || UnifiedCredentialStore.hasAnyKeystoreLock(this)) {
            com.nexoracloud.app.util.DebugLogger.system(
                "WARN",
                "Penulisan ulang brankas dilewati: kredensial terkunci Keystore tetap dipertahankan utuh di disk.",
            )
            return
        }
        runCatching {
            val secrets = JSONObject()
            val meta = JSONObject()
            allCloudProviders.forEach { prov ->
                if (!shouldPersistSession(prov)) return@forEach
                secretKeysFor(prov).forEach { sk ->
                    val v = kv[sk].orEmpty()
                    if (v.isNotBlank()) secrets.put(sk, v)
                }
            }
            if (shouldPersistSession(PROVIDER_GDRIVE)) {
                legacyGoogleSecretKeys.forEach { sk ->
                    val v = kv[sk].orEmpty()
                    if (v.isNotBlank()) secrets.put(sk, v)
                }
            }
            if (shouldPersistSession(PROVIDER_TELEGRAM)) {
                kv[KEY_TG_BOT_TOKEN]?.takeIf { it.isNotBlank() }?.let { secrets.put(KEY_TG_BOT_TOKEN, it) }
                if (apiId.isNotBlank()) secrets.put("tg_api_id", apiId)
                if (apiHash.isNotBlank()) secrets.put("tg_api_hash", apiHash)
            }
            kv.forEach { (k, v) ->
                if (isCloudConfigMetaKey(k) && !isSecretKey(k) && v.isNotBlank()) {
                    meta.put(k, v)
                }
            }
            val payload = JSONObject()
                .put(KEY_STORAGE_VERSION, UnifiedCredentialStore.STORAGE_VERSION)
                .put("secrets", secrets)
                .put("meta", meta)
                .put("tgVerified", tgSessionVerified && shouldPersistSession(PROVIDER_TELEGRAM))
                .toString()
            val encrypted = SessionVaultCrypto.encrypt(payload)
            val target = vaultMirrorFile()
            val tmp = File(appCtx.filesDir, "nexora_session_vault.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(encrypted.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            UnifiedCredentialStore.syncAfterMutation(appCtx, this)
        }
    }

    private fun restoreCloudVaultMirrorIfNeeded() {
        val f = vaultMirrorFile()
        if (!f.isFile) return
        val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
        if (raw.isBlank()) return
        val jsonStr = when (val dec = SessionVaultCrypto.tryDecrypt(raw)) {
            is DecryptOutcome.Ok -> dec.value
            is DecryptOutcome.KeystoreError -> {
                allCloudProviders.forEach { prov ->
                    if (!isSessionExplicitlyDisabledOnDisk(prov)) {
                        secretKeysFor(prov).firstOrNull()?.let { keystoreLockedKeys[it] = dec.reason }
                    }
                }
                if (!isSessionExplicitlyDisabledOnDisk(PROVIDER_TELEGRAM)) {
                    tgKeystoreLocked = true
                }
                UnifiedCredentialStore.reportDecryptionFailure(appCtx, "SettingsStore.VaultMirror", null, dec.reason)
                return
            }
            DecryptOutcome.Empty -> return
        }
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return
        val secrets = root.optJSONObject("secrets")
        val meta = root.optJSONObject("meta")
        val ed = sp.edit()
        var restored = 0
        meta?.keys()?.forEach { mk ->
            val mv = meta.optString(mk, "")
            if (mv.isNotBlank() && kv[mk].isNullOrBlank()) {
                kv[mk] = mv
                ed.putString("kv_$mk", mv)
                restored++
            }
        }
        secrets?.keys()?.forEach { sk ->
            val sv = secrets.optString(sk, "")
            if (sv.isBlank()) return@forEach
            when (sk) {
                "tg_api_id" -> if (apiId.isBlank() && !tgKeystoreLocked && shouldPersistSession(PROVIDER_TELEGRAM)) {
                    apiId = sv
                    ed.putString("tg_api_id", SessionVaultCrypto.encrypt(sv))
                    restored++
                }
                "tg_api_hash" -> if (apiHash.isBlank() && !tgKeystoreLocked && shouldPersistSession(PROVIDER_TELEGRAM)) {
                    apiHash = sv
                    ed.putString("tg_api_hash", SessionVaultCrypto.encrypt(sv))
                    restored++
                }
                else -> {
                    val prov = providerForSecretKey(sk)
                        ?: if (sk == KEY_TG_BOT_TOKEN) PROVIDER_TELEGRAM
                        else if (sk in legacyGoogleSecretKeys) PROVIDER_GDRIVE
                        else null
                    val allow = prov == null || shouldPersistSession(prov)
                    if (allow && kv[sk].isNullOrBlank() && sk !in keystoreLockedKeys) {
                        kv[sk] = sv
                        ed.putString("kv_$sk", SessionVaultCrypto.encrypt(sv))
                        restored++
                    }
                }
            }
        }
        if (root.optBoolean("tgVerified", false) && !tgSessionVerified && shouldPersistSession(PROVIDER_TELEGRAM)) {
            tgSessionVerified = true
            ed.putBoolean("tg_session_verified", true)
            restored++
        }
        if (restored > 0) {
            ed.commit()
            com.nexoracloud.app.util.DebugLogger.system("INFO", "Pulihkan $restored kredensial cloud dari brankas permanen filesDir")
        }
    }

    fun clearAllUserData() {
        clearTelegramAuthData()
        RamSessionStore.clearAll()
        kv.clear()
        runCatching { vaultMirrorFile().delete() }
        UnifiedCredentialStore.wipeUnifiedSnapshot(appCtx)
        sp.edit().clear().putLong("tg_auth_clean_version", 4L).commit()
        appCtx.getSharedPreferences("nexora_github_oauth", Context.MODE_PRIVATE).edit().clear().commit()
        appCtx.getSharedPreferences("nexora_google_oauth_pkce", Context.MODE_PRIVATE).edit().clear().commit()
        appCtx.getSharedPreferences("nexora_dropbox_oauth_pkce", Context.MODE_PRIVATE).edit().clear().commit()
        themeId = UiThemeId.LIQUID
        darkMode = DarkMode.SYSTEM
        motion = MotionLevel.PREMIUM
        animatedBg = true
        navLabels = true
        gridColumns = 3
        cardAlpha = 0.62f
        cosmicOrbitConfig = com.nexoracloud.app.ui.orbit.CosmicOrbitConfig()
        setProxy("none", "", "1080", "", "", "")
        resetToPlugAndPlayDefaults()
        applyAutoRecommendedPerformance()
        FeatureSwitches.syncFrom(this)
    }

    companion object {
        @Volatile
        private var cachedInstance: SettingsStore? = null

        fun getCached(ctx: Context): SettingsStore {
            cachedInstance?.let { return it }
            return synchronized(this) {
                cachedInstance ?: SettingsStore(ctx.applicationContext).also { cachedInstance = it }
            }
        }

        // --- Kunci Mode Performa ---
        const val KEY_PERF_INITIALIZED = "perf_initialized"
        const val KEY_PERF_PRESET = "perf_preset"
        const val KEY_PERF_ANIM_MESH_BG = "perf_anim_mesh_bg"
        const val KEY_PERF_GLASS_FX = "perf_glass_fx"
        const val KEY_PERF_BG_BLUR = "perf_bg_blur"
        const val KEY_PERF_TRANSITIONS = "perf_transitions"
        const val KEY_PERF_STAGGER = "perf_stagger"
        const val KEY_PERF_SPRINGS = "perf_springs"
        const val KEY_PERF_THEME_COLOR_ANIM = "perf_theme_color_anim"
        const val KEY_PERF_THUMB_FADE = "perf_thumb_fade"
        const val KEY_PERF_HIGH_RES_THUMBS = "perf_high_res_thumbs"
        const val KEY_PERF_HIGH_FILTER = "perf_high_filter"
        const val KEY_PERF_AUTO_MAGIC_BYTES = "perf_auto_magic_bytes"
        const val KEY_PERF_AUTO_SMART_INDEX = "perf_auto_smart_index"
        const val KEY_PERF_ORBIT_FULL_FX = "perf_orbit_full_fx"
        const val KEY_PERF_FLIP_LOCK_SENSOR = "perf_flip_lock_sensor"

        // --- Kunci Mode Aplikasi & Sakelar Fitur Baru ---
        const val KEY_SETTINGS_GRID_MODE = "settings_grid_mode"
        const val KEY_APP_MODE = "app_mode_preset"
        const val KEY_FLAG_SHOW_TIME_LABELS = "flag_show_time_labels"
        const val KEY_FLAG_ORBIT_TAB_LP = "flag_orbit_tab_lp"
        const val KEY_FLAG_ORBIT_EMPTY_LP = "flag_orbit_empty_lp"
        const val KEY_FLAG_GAL_CONTROLS = "flag_gal_controls"
        const val KEY_FLAG_GAL_GROUP = "flag_gal_group"
        const val KEY_FLAG_GAL_SORT = "flag_gal_sort"
        const val KEY_FLAG_GAL_FILTER = "flag_gal_filter"
        const val KEY_FLAG_GAL_VIEW_MODES = "flag_gal_view_modes"
        const val KEY_FLAG_GAL_PINCH = "flag_gal_pinch"
        const val KEY_FLAG_GAL_FAST_SCROLL = "flag_gal_fast_scroll"
        const val KEY_FLAG_GAL_REMEMBER_SCROLL = "flag_gal_remember_scroll"
        const val KEY_FLAG_SEL_DRAG = "flag_sel_drag"
        const val KEY_FLAG_SEL_PREVIEW_KEEP = "flag_sel_preview_keep"
        const val KEY_FLAG_SEL_BULK = "flag_sel_bulk"
        const val KEY_FLAG_SEL_UNDO = "flag_sel_undo"
        const val KEY_FLAG_SEL_HAPTIC = "flag_sel_haptic"
        const val KEY_FLAG_AUTO_UPLOAD = "flag_auto_upload"
        const val KEY_FLAG_AUTO_UPLOAD_WIFI = "flag_auto_upload_wifi"
        const val KEY_FLAG_AUTO_UPLOAD_CHARGING = "flag_auto_upload_charging"
        const val KEY_FLAG_AUTO_ORGANIZE = "flag_auto_organize"
        const val KEY_FLAG_BERESIN = "flag_beresin"
        const val KEY_FLAG_QUICK_SHARE_FAV = "flag_quick_share_fav"
        const val KEY_FLAG_ISSUE_NOTIF = "flag_issue_notif"
        const val KEY_FLAG_WIDGET = "flag_widget"
        const val KEY_FLAG_QS_TILE = "flag_qs_tile"
        const val KEY_FLAG_OW_MENU = "flag_ow_menu"
        const val KEY_FLAG_OW_IMAGE = "flag_ow_image"
        const val KEY_FLAG_OW_MEDIA = "flag_ow_media"
        const val KEY_FLAG_OW_ARCHIVE = "flag_ow_archive"
        const val KEY_FLAG_OW_TEXT = "flag_ow_text"
        const val KEY_FLAG_OW_PDF = "flag_ow_pdf"
        const val KEY_FLAG_OW_INFO = "flag_ow_info"
        const val KEY_FLAG_OW_EXTERNAL = "flag_ow_external"
        const val KEY_FLAG_PLAYER_NATIVE = "flag_player_native"
        const val KEY_FLAG_PLAYER_EXO_FALLBACK = "flag_player_exo_fallback"
        const val KEY_FLAG_PRIV_RAM_ONLY = "flag_priv_ram_only"
        const val KEY_FLAG_PRIV_FLIP_LOCK = "flag_priv_flip_lock"

        const val PROVIDER_GDRIVE = "gdrive"
        const val PROVIDER_GITHUB = "github"
        const val PROVIDER_TELEGRAM = "telegram"
        const val PROVIDER_WEBDAV = "webdav"
        const val PROVIDER_FTP = "ftp"
        const val PROVIDER_S3 = "s3"
        const val PROVIDER_DROPBOX = "dropbox"

        val allCloudProviders = listOf(
            PROVIDER_GDRIVE,
            PROVIDER_GITHUB,
            PROVIDER_WEBDAV,
            PROVIDER_FTP,
            PROVIDER_S3,
            PROVIDER_DROPBOX,
        )

        const val KEY_SAVE_SESSION_GLOBAL = "save_session_global"
        const val KEY_SAVE_SESSION_GDRIVE = "save_session_gdrive"
        const val KEY_SAVE_SESSION_GITHUB = "save_session_github"
        const val KEY_SAVE_SESSION_TELEGRAM = "save_session_telegram"
        const val KEY_SAVE_SESSION_WEBDAV = "save_session_webdav"
        const val KEY_SAVE_SESSION_FTP = "save_session_ftp"
        const val KEY_SAVE_SESSION_S3 = "save_session_s3"
        const val KEY_SAVE_SESSION_DROPBOX = "save_session_dropbox"
        const val KEY_TG_BOT_TOKEN = "tg_bot_token"

        const val SCOPE_DRIVE_FULL = "scope_drive_full"
        const val SCOPE_GITHUB_DEFAULT = "scope_github_default"
        const val KEY_CUSTOM_OAUTH_SCOPES = "custom_oauth_scopes"
        const val KEY_STORAGE_VERSION = "storage_version"
        const val KEY_DOWNLOAD_TREE_URI = "download_tree_uri"
        const val KEY_DOWNLOAD_TREE_LABEL = "download_tree_label"
        const val KEY_ASK_DOWNLOAD_LOCATION = "ask_download_location"
        const val KEY_BACKUP_TREE_URI = "backup_tree_uri"
        const val KEY_BACKUP_TREE_LABEL = "backup_tree_label"
        const val KEY_BACKUP_LAST_EXTERNAL_MS = "backup_last_external_ms"

        // --- Identitas Aplikasi, Ikon & Privasi ---
        const val KEY_APP_ICON_ID = "app_icon_id"
        const val KEY_APP_LABEL_PRESET = "app_label_preset"
        const val KEY_APP_CUSTOM_NAME = "app_custom_name"
        const val KEY_APP_CUSTOM_TAGLINE = "app_custom_tagline"
        const val KEY_ICON_FOLLOW_THEME = "icon_follow_theme"
        const val KEY_QUICK_SHARE_SYNC_ICON = "quick_share_sync_icon"
        const val KEY_PRIVACY_FLAG_SECURE = "privacy_flag_secure"
        const val KEY_PRIVACY_FLIP_TO_LOCK = "privacy_flip_to_lock"
        const val KEY_PRIVACY_LOG_CHANGES = "privacy_log_changes"

        // --- Mode Download Turbo Dual-Lane (Anti-Batas RAM) ---
        const val KEY_TURBO_ENABLED = "turbo_download_enabled"
        const val KEY_TURBO_CONNECTIONS = "turbo_parallel_connections"
        const val KEY_TURBO_BUFFER_KB = "turbo_disk_buffer_kb"
        const val KEY_TURBO_MIN_SIZE_KB = "turbo_min_size_kb"
        const val KEY_TURBO_FAST_SMALL_BATCH = "turbo_fast_small_batch"
        const val KEY_TURBO_SINGLE_PASS_PROBE = "turbo_single_pass_probe"
        const val KEY_TURBO_WORK_STEALING = "turbo_work_stealing"
        const val KEY_TURBO_RESUME_NXPART = "turbo_resume_nxpart"
        const val KEY_TURBO_AUTO_FALLBACK_429 = "turbo_auto_fallback_429"
        const val KEY_TURBO_VERIFY_INTEGRITY = "turbo_verify_integrity"
        const val KEY_TURBO_PREFLIGHT_STATFS = "turbo_preflight_statfs"
        const val KEY_TURBO_WIFI_ONLY = "turbo_wifi_only"

        // --- Kualitas & Ketajaman Foto (Anti-Burem) ---
        const val KEY_PHOTO_QUALITY_MODE = "photo_quality_mode"
        const val KEY_PHOTO_EXIF_AUTO_ROTATE = "photo_exif_auto_rotate"
        const val KEY_PHOTO_HIGH_FILTER_QUALITY = "photo_high_filter_quality"
        const val KEY_PHOTO_CRISP_GRID_THUMBS = "photo_crisp_grid_thumbs"
        const val KEY_PHOTO_ZOOM_UPGRADE_FULL = "photo_zoom_upgrade_full"
        const val KEY_PHOTO_CLOUD_FULL_AUTO = "photo_cloud_full_auto"
        const val KEY_PHOTO_SHOW_RES_BADGE = "photo_show_res_badge"

        // --- AI Hibrida (ML Kit Lokal + Firebase AI Logic) ---
        const val AI_MODE_LOCAL = "local"
        const val AI_MODE_HYBRID = "hybrid"
        const val AI_MODE_CLOUD = "cloud"
        const val KEY_AI_ENGINE_MODE = "ai_engine_mode"
        const val KEY_AI_FACE_ENABLED = "ai_face_enabled"
        const val KEY_AI_FACE_CLOUD_ASSIST = "ai_face_cloud_assist"
        const val KEY_AI_FILENAME_SUGGEST = "ai_filename_suggest"
        const val KEY_AI_IDENTITY_ENABLED = "ai_identity_enabled"
        const val KEY_AI_IDENTITY_ALLOW_CLOUD = "ai_identity_allow_cloud"
        const val KEY_AI_FOLDER_SUGGEST = "ai_folder_suggest"
        const val KEY_AI_ASSISTANT_ENABLED = "ai_assistant_enabled"
        const val KEY_AI_COMMAND_AUTO_SAFE = "ai_command_auto_safe"
        const val KEY_AI_WIFI_ONLY = "ai_wifi_only"
        const val KEY_AI_CONFIRM_SENSITIVE = "ai_confirm_sensitive"
        const val KEY_AI_BYPASS_DIRECT = "ai_bypass_direct"
        const val KEY_AI_AUTH_APP_SETTINGS = "ai_auth_app_settings"
        const val KEY_AI_AUTH_MEDIA_FS = "ai_auth_media_fs"
        const val KEY_AI_VOICE_TTS = "ai_voice_tts"
        const val KEY_AI_CUSTOM_GEMINI_API_KEY = "ai_custom_gemini_api_key"
        const val KEY_AI_PREFER_CUSTOM_KEY = "ai_prefer_custom_key"
        const val AI_HUB_TAB_ASSISTANT = "asisten"
        const val AI_HUB_TAB_SWITCHES = "sakelar"
        const val AI_HUB_TAB_STATS = "statistik"
        const val AI_HUB_TAB_POWER = "daya"
        const val KEY_AI_HUB_DEFAULT_TAB = "ai_hub_default_tab"
        const val KEY_AI_HUB_SHOW_CHIPS = "ai_hub_show_chips"
        const val KEY_AI_HUB_SHOW_POWER_TAB = "ai_hub_show_power_tab"
        const val KEY_AI_HUB_EXPAND_ALL_GROUPS = "ai_hub_expand_all_groups"
        const val KEY_AI_HUB_SHOW_STATUS_PILL = "ai_hub_show_status_pill"

        // --- Wake Lock 3-Mode & Layar Tetap Menyala ---
        const val KEEP_SCREEN_OFF = "off"
        const val KEEP_SCREEN_MEDIA = "media"
        const val KEEP_SCREEN_ALWAYS = "always"
        const val KEY_WAKE_CPU_GLOBAL = "wake_cpu_global"
        const val KEY_KEEP_SCREEN_ON_MODE = "keep_screen_on_mode"
        const val KEY_WAKE_AUTO_TRANSFER = "wake_auto_transfer"
        const val KEY_WAKE_AUTO_BACKUP = "wake_auto_backup"
        const val KEY_WAKE_AUTO_AI_INDEX = "wake_auto_ai_index"
        const val KEY_WAKE_TIMEOUT_MINUTES = "wake_timeout_minutes"

        // --- Pengaturan Transfer & Performa Lanjutan + Unified History ---
        const val BW_PRESET_HEMAT = "hemat"
        const val BW_PRESET_SEDANG = "sedang"
        const val BW_PRESET_MAX = "maksimal"
        const val BW_PRESET_CUSTOM = "custom"
        const val KEY_TRANSFER_BW_ENABLED = "transfer_bw_limit_enabled"
        const val KEY_TRANSFER_BW_PRESET = "transfer_bw_preset"
        const val KEY_TRANSFER_BW_UPLOAD_KBPS = "transfer_bw_upload_kbps"
        const val KEY_TRANSFER_BW_DOWNLOAD_KBPS = "transfer_bw_download_kbps"
        const val KEY_TRANSFER_BW_SYNC_BOTH = "transfer_bw_sync_both"
        const val KEY_TRANSFER_THERMAL_ENABLED = "transfer_thermal_enabled"
        const val KEY_TRANSFER_THERMAL_TEMP_C = "transfer_thermal_temp_c"
        const val KEY_TRANSFER_THERMAL_DROP_PCT = "transfer_thermal_drop_pct"
        const val KEY_TRANSFER_WIFI_LOCK = "transfer_wifi_lock_enabled"
        const val KEY_TRANSFER_AUTO_RETRY_ENABLED = "transfer_auto_retry_enabled"
        const val KEY_TRANSFER_RETRY_MAX = "transfer_retry_max"
        const val KEY_TRANSFER_RETRY_DELAY_SEC = "transfer_retry_delay_sec"
        const val KEY_TRANSFER_WIFI_ONLY = "transfer_cond_wifi_only"
        const val KEY_TRANSFER_CHARGING_ONLY = "transfer_cond_charging_only"
        const val KEY_TRANSFER_SCHEDULER_ENABLED = "transfer_scheduler_enabled"
        const val KEY_TRANSFER_SCHED_START_MIN = "transfer_sched_start_min"
        const val KEY_TRANSFER_SCHED_END_MIN = "transfer_sched_end_min"
        const val KEY_TRANSFER_SCHED_LARGE_ONLY = "transfer_sched_large_only"
        const val CHECKSUM_SCOPE_ALL = "all"
        const val CHECKSUM_SCOPE_LARGE = "large"
        const val KEY_TRANSFER_CHECKSUM_ENABLED = "transfer_checksum_enabled"
        const val KEY_TRANSFER_CHECKSUM_SCOPE = "transfer_checksum_scope"
        const val HISTORY_CLICK_OPEN = "open"
        const val HISTORY_CLICK_FOLDER = "folder"
        const val HISTORY_CLICK_DETAIL = "detail"
        const val KEY_TRANSFER_HISTORY_CLICK_ACTION = "transfer_history_click_action"

        // --- Penandaan Perangkat Lintas HP (Auto-Folder Nama HP) ---
        const val DEVICE_TAG_MODE_AUTO = "auto"
        const val DEVICE_TAG_MODE_CUSTOM = "custom"
        const val KEY_DEVICE_TAG_ENABLED = "device_tag_enabled"
        const val KEY_DEVICE_TAG_MODE = "device_tag_mode"
        const val KEY_DEVICE_CUSTOM_NAME = "device_custom_name"

        const val URL_DRIVE_FULL = "https://www.googleapis.com/auth/drive"

        val defaultPlugAndPlayPairs: Map<String, String> = mapOf(
            KEY_SAVE_SESSION_GLOBAL to "true",
            KEY_SAVE_SESSION_GDRIVE to "true",
            KEY_SAVE_SESSION_GITHUB to "true",
            KEY_SAVE_SESSION_TELEGRAM to "true",
            KEY_SAVE_SESSION_WEBDAV to "true",
            KEY_SAVE_SESSION_FTP to "true",
            KEY_SAVE_SESSION_S3 to "true",
            KEY_SAVE_SESSION_DROPBOX to "true",
            SCOPE_DRIVE_FULL to "true",
            SCOPE_GITHUB_DEFAULT to "true",
            KEY_APP_ICON_ID to "lavender",
            KEY_APP_LABEL_PRESET to "nexora_cloud",
            KEY_ICON_FOLLOW_THEME to "false",
            KEY_QUICK_SHARE_SYNC_ICON to "true",
            KEY_PRIVACY_FLAG_SECURE to "false",
            KEY_PRIVACY_FLIP_TO_LOCK to "false",
            KEY_PRIVACY_LOG_CHANGES to "true",
            KEY_TURBO_ENABLED to "true",
            KEY_TURBO_CONNECTIONS to "6",
            KEY_TURBO_BUFFER_KB to "256",
            KEY_TURBO_MIN_SIZE_KB to "2048",
            KEY_TURBO_FAST_SMALL_BATCH to "true",
            KEY_TURBO_SINGLE_PASS_PROBE to "true",
            KEY_TURBO_WORK_STEALING to "true",
            KEY_TURBO_RESUME_NXPART to "true",
            KEY_TURBO_AUTO_FALLBACK_429 to "true",
            KEY_TURBO_VERIFY_INTEGRITY to "true",
            KEY_TURBO_PREFLIGHT_STATFS to "true",
            KEY_TURBO_WIFI_ONLY to "false",
            KEY_PHOTO_QUALITY_MODE to "sharp",
            KEY_PHOTO_EXIF_AUTO_ROTATE to "true",
            KEY_PHOTO_HIGH_FILTER_QUALITY to "true",
            KEY_PHOTO_CRISP_GRID_THUMBS to "false",
            KEY_PHOTO_ZOOM_UPGRADE_FULL to "true",
            KEY_PHOTO_CLOUD_FULL_AUTO to "true",
            KEY_PHOTO_SHOW_RES_BADGE to "true",
            KEY_AI_ENGINE_MODE to AI_MODE_LOCAL,
            KEY_AI_FACE_ENABLED to "true",
            KEY_AI_FACE_CLOUD_ASSIST to "false",
            KEY_AI_FILENAME_SUGGEST to "true",
            KEY_AI_IDENTITY_ENABLED to "true",
            KEY_AI_IDENTITY_ALLOW_CLOUD to "false",
            KEY_AI_FOLDER_SUGGEST to "true",
            KEY_AI_ASSISTANT_ENABLED to "true",
            KEY_AI_COMMAND_AUTO_SAFE to "true",
            KEY_AI_WIFI_ONLY to "true",
            KEY_AI_CONFIRM_SENSITIVE to "true",
            KEY_AI_BYPASS_DIRECT to "false",
            KEY_AI_AUTH_APP_SETTINGS to "true",
            KEY_AI_AUTH_MEDIA_FS to "true",
            KEY_AI_VOICE_TTS to "true",
            KEY_AI_CUSTOM_GEMINI_API_KEY to "",
            KEY_AI_PREFER_CUSTOM_KEY to "false",
            KEY_AI_HUB_DEFAULT_TAB to AI_HUB_TAB_ASSISTANT,
            KEY_AI_HUB_SHOW_CHIPS to "true",
            KEY_AI_HUB_SHOW_POWER_TAB to "true",
            KEY_AI_HUB_EXPAND_ALL_GROUPS to "false",
            KEY_AI_HUB_SHOW_STATUS_PILL to "true",
            KEY_WAKE_CPU_GLOBAL to "false",
            KEY_KEEP_SCREEN_ON_MODE to KEEP_SCREEN_OFF,
            KEY_WAKE_AUTO_TRANSFER to "true",
            KEY_WAKE_AUTO_BACKUP to "true",
            KEY_WAKE_AUTO_AI_INDEX to "true",
            KEY_WAKE_TIMEOUT_MINUTES to "30",
            KEY_TRANSFER_BW_ENABLED to "false",
            KEY_TRANSFER_BW_PRESET to BW_PRESET_MAX,
            KEY_TRANSFER_BW_UPLOAD_KBPS to "0",
            KEY_TRANSFER_BW_DOWNLOAD_KBPS to "0",
            KEY_TRANSFER_BW_SYNC_BOTH to "false",
            KEY_TRANSFER_THERMAL_ENABLED to "false",
            KEY_TRANSFER_THERMAL_TEMP_C to "41",
            KEY_TRANSFER_THERMAL_DROP_PCT to "50",
            KEY_TRANSFER_WIFI_LOCK to "true",
            KEY_TRANSFER_AUTO_RETRY_ENABLED to "true",
            KEY_TRANSFER_RETRY_MAX to "3",
            KEY_TRANSFER_RETRY_DELAY_SEC to "10",
            KEY_TRANSFER_WIFI_ONLY to "false",
            KEY_TRANSFER_CHARGING_ONLY to "false",
            KEY_TRANSFER_SCHEDULER_ENABLED to "false",
            KEY_TRANSFER_SCHED_START_MIN to "1320",
            KEY_TRANSFER_SCHED_END_MIN to "360",
            KEY_TRANSFER_SCHED_LARGE_ONLY to "false",
            KEY_TRANSFER_CHECKSUM_ENABLED to "true",
            KEY_TRANSFER_CHECKSUM_SCOPE to CHECKSUM_SCOPE_ALL,
            KEY_TRANSFER_HISTORY_CLICK_ACTION to HISTORY_CLICK_DETAIL,
            KEY_DEVICE_TAG_ENABLED to "true",
            KEY_DEVICE_TAG_MODE to DEVICE_TAG_MODE_AUTO,
            KEY_DEVICE_CUSTOM_NAME to "",
            "gh_api" to "https://api.github.com",
            "gh_branch" to "main",
            "gh_folder" to "Nexora",
            "gdrive_folder" to "Nexora",
            "upload_prefix" to "Cadangan",
            "webdav_preset" to "koofr",
            "webdav_url" to "https://app.koofr.net/dav/Koofr",
            "webdav_folder" to "/NexoraCloud",
            "ftp_protocol" to "SFTP",
            "ftp_port" to "22",
            "ftp_root" to "/",
            "ftp_passive" to "true",
            "s3_preset" to "r2",
            "s3_region" to "auto",
            "s3_prefix" to "NexoraCloud",
            "dropbox_folder" to "/NexoraCloud",
        )

        private val gdriveSecretKeys = setOf(
            "gdrive_token",
            "gdrive_refresh_token",
            "gdrive_expiry_ms",
            "gdrive_email",
            "gdrive_granted_scopes",
        )

        private val githubSecretKeys = setOf(
            "gh_token",
            "gh_user",
            "gh_repos_cache",
        )

        private val webdavSecretKeys = setOf(
            "webdav_user",
            "webdav_pass",
        )

        private val ftpSecretKeys = setOf(
            "ftp_user",
            "ftp_pass",
            "ftp_private_key",
        )

        private val s3SecretKeys = setOf(
            "s3_access_key",
            "s3_secret_key",
        )

        private val dropboxSecretKeys = setOf(
            "dropbox_token",
            "dropbox_refresh_token",
            "dropbox_expiry_ms",
            "dropbox_email",
        )

        private val legacyGoogleSecretKeys = setOf(
            "google_refresh_token",
            "google_token_expiry_ms",
            "google_account_email",
        )

        fun secretKeysFor(provider: String): Set<String> = when (provider) {
            PROVIDER_GDRIVE -> gdriveSecretKeys
            PROVIDER_GITHUB -> githubSecretKeys
            PROVIDER_WEBDAV -> webdavSecretKeys
            PROVIDER_FTP -> ftpSecretKeys
            PROVIDER_S3 -> s3SecretKeys
            PROVIDER_DROPBOX -> dropboxSecretKeys
            else -> emptySet()
        }

        fun providerForSecretKey(k: String): String? = when (k) {
            in gdriveSecretKeys -> PROVIDER_GDRIVE
            in githubSecretKeys -> PROVIDER_GITHUB
            in webdavSecretKeys -> PROVIDER_WEBDAV
            in ftpSecretKeys -> PROVIDER_FTP
            in s3SecretKeys -> PROVIDER_S3
            in dropboxSecretKeys -> PROVIDER_DROPBOX
            else -> null
        }

        fun isSecretKey(k: String): Boolean =
            k in gdriveSecretKeys ||
                k in githubSecretKeys ||
                k in webdavSecretKeys ||
                k in ftpSecretKeys ||
                k in s3SecretKeys ||
                k in dropboxSecretKeys ||
                k in legacyGoogleSecretKeys ||
                k == KEY_TG_BOT_TOKEN

        fun wipeTelegramDiskState(ctx: Context) {
            ctx.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE).edit().clear().commit()
            ctx.getSharedPreferences("nexora_tg_accounts", Context.MODE_PRIVATE).edit().clear().commit()
            File(ctx.filesDir, "tdlib").deleteRecursively()
            File(ctx.filesDir, "tdlib_accounts").deleteRecursively()
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (f.name == "td_upload_stage" || f.name.startsWith("cloud_prev_TELEGRAM")) {
                    f.deleteRecursively()
                }
            }
            File(ctx.filesDir, "cloud_offline_cache").listFiles()?.forEach { f ->
                if (f.name.startsWith("TELEGRAM_")) f.deleteRecursively()
            }
        }
    }
}
