package com.nexoracloud.app.data

import androidx.compose.runtime.Immutable

/**
 * Mode Aplikasi (preset sakelar fitur) — terpisah dari [PerformancePreset]
 * dan dari mode tampilan galeri. Semua fitur asli tetap tersedia di setiap mode.
 */
enum class AppMode(
    val id: String,
    val label: String,
    val tagline: String,
) {
    ORI(
        id = "ori",
        label = "Ori",
        tagline = "Polos seperti Nexora sekarang; fitur tambahan baru mati agar layar bersih & luas",
    ),
    SANTAI(
        id = "santai",
        label = "Santai",
        tagline = "Unggah otomatis, rapikan otomatis, Beresin & notifikasi masalah aktif",
    ),
    LENGKAP(
        id = "lengkap",
        label = "Lengkap",
        tagline = "Semua opsi galeri, mode pilih lanjut & menu Buka dengan tampil",
    ),
    PRIVASI(
        id = "privasi",
        label = "Privasi",
        tagline = "Biometrik, Flip-to-Lock & sesi RAM-only aktif; unggah otomatis mati",
    ),
    KUSTOM(
        id = "kustom",
        label = "Kustom",
        tagline = "Aktif otomatis ketika salah satu sakelar diubah manual",
    ),
    ;

    fun toFlags(): AppFeatureFlags = when (this) {
        ORI -> AppFeatureFlags()
        SANTAI -> AppFeatureFlags(
            autoUploadEnabled = true,
            autoUploadWifiOnly = true,
            autoUploadChargingOnly = true,
            autoOrganizeEnabled = true,
            cleanupBeresinEnabled = true,
            issueNotificationsEnabled = true,
            quickShareFavEnabled = true,
        )
        LENGKAP -> AppFeatureFlags(
            galleryControlsVisible = true,
            galleryGroupByEnabled = true,
            gallerySortEnabled = true,
            galleryFilterEnabled = true,
            galleryViewModesEnabled = true,
            galleryPinchColumnsEnabled = true,
            galleryFastScrollerEnabled = true,
            galleryRememberScrollEnabled = true,
            selectDragEnabled = true,
            selectPreviewKeepSelection = true,
            selectBulkActionsEnabled = true,
            selectUndoEnabled = true,
            openWithMenuEnabled = true,
            openWithShowImage = true,
            openWithShowVideoAudio = true,
            openWithShowArchive = true,
            openWithShowText = true,
            openWithShowPdf = true,
            openWithShowInfoMagic = true,
            openWithShowExternal = true,
            playerUseNativeAndroid = true,
            playerFallbackExoAllowed = true,
            orbitEmptySpaceLongPress = true,
            orbitTabLongPressEnabled = true,
        )
        PRIVASI -> AppFeatureFlags(
            autoUploadEnabled = false,
            autoOrganizeEnabled = false,
            privacyEnforceRamOnly = true,
            privacyEnforceFlipToLock = true,
            openWithShowInfoMagic = true,
        )
        KUSTOM -> AppFeatureFlags()
    }

    companion object {
        val selectableModes = listOf(ORI, SANTAI, LENGKAP, PRIVASI)

        fun fromId(id: String?): AppMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ORI
    }
}

/** 7 kategori utama di layar Setelan. */
enum class SettingsCategory(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    MODE("mode", "Mode", "Mode Aplikasi & Mode Performa"),
    TAMPILAN("tampilan", "Tampilan", "Tema Glass UI, ikon, Cosmic Orbit & label jam"),
    GALERI("galeri", "Galeri", "Pengelompokan, urutan, filter, tampilan & mode pilih"),
    OTOMATISASI("otomatisasi", "Otomatisasi", "Unggah otomatis, rapikan file, Beresin & notifikasi"),
    BUKA_DENGAN("buka_dengan", "Buka dengan", "Menu buka berkas & mesin pemutar media"),
    KEAMANAN("keamanan", "Keamanan", "Kunci biometrik, Flip-to-Lock, Brankas & sesi cloud"),
    DEVELOPER("developer", "Developer", "RAM/JVM HUD, log diagnostik, retry & sakelar sistem"),
}

/**
 * Seluruh sakelar kustomisasi fitur lama & baru.
 * Nilai default dirancang persis seperti Mode [AppMode.ORI] (layar bersih & luas).
 */
@Immutable
data class AppFeatureFlags(
    // --- Tampilan ---
    val showTimeLabels: Boolean = true,
    val orbitTabLongPressEnabled: Boolean = true,
    val orbitEmptySpaceLongPress: Boolean = false,

    // --- Galeri & Mode Pilih ---
    val galleryControlsVisible: Boolean = false,
    val galleryGroupByEnabled: Boolean = false,
    val gallerySortEnabled: Boolean = false,
    val galleryFilterEnabled: Boolean = false,
    val galleryViewModesEnabled: Boolean = false,
    val galleryPinchColumnsEnabled: Boolean = false,
    val galleryFastScrollerEnabled: Boolean = false,
    val galleryRememberScrollEnabled: Boolean = false,
    val selectDragEnabled: Boolean = false,
    val selectPreviewKeepSelection: Boolean = false,
    val selectBulkActionsEnabled: Boolean = false,
    val selectUndoEnabled: Boolean = false,
    val selectHapticFeedback: Boolean = true,

    // --- Otomatisasi ---
    val autoUploadEnabled: Boolean = false,
    val autoUploadWifiOnly: Boolean = true,
    val autoUploadChargingOnly: Boolean = true,
    val autoOrganizeEnabled: Boolean = false,
    val cleanupBeresinEnabled: Boolean = false,
    val quickShareFavEnabled: Boolean = false,
    val issueNotificationsEnabled: Boolean = false,
    val widgetEnabled: Boolean = false,
    val quickSettingsTileEnabled: Boolean = false,

    // --- Buka dengan & Pemutar Media ---
    val openWithMenuEnabled: Boolean = false,
    val openWithShowImage: Boolean = true,
    val openWithShowVideoAudio: Boolean = true,
    val openWithShowArchive: Boolean = true,
    val openWithShowText: Boolean = true,
    val openWithShowPdf: Boolean = true,
    val openWithShowInfoMagic: Boolean = true,
    val openWithShowExternal: Boolean = true,
    val playerUseNativeAndroid: Boolean = false,
    val playerFallbackExoAllowed: Boolean = true,

    // --- Keamanan ---
    val privacyEnforceRamOnly: Boolean = false,
    val privacyEnforceFlipToLock: Boolean = false,
) {
    /** Kembalikan preset jika seluruh sakelar inti cocok persis, atau [AppMode.KUSTOM]. */
    fun matchingMode(): AppMode =
        AppMode.selectableModes.firstOrNull { it.toFlags() == this } ?: AppMode.KUSTOM
}
