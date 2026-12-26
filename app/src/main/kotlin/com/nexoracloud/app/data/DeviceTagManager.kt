package com.nexoracloud.app.data

import android.content.Context
import android.os.Build
import android.provider.Settings

/**
 * Manajemen identitas & penandaan perangkat lintas HP:
 * - Mendeteksi otomatis nama perangkat yang ramah (Settings.Global.DEVICE_NAME atau Brand + Model)
 * - Mendukung nama custom yang ditentukan pengguna di UI & tersimpan persisten di SettingsStore
 * - Merutekan unggahan otomatis ke folder sesuai nama HP agar tergabung rapi dalam satu penyimpanan cloud
 */
object DeviceTagManager {

    private val systemRootPrefixes = setOf(
        "cadangan",
        "nexora",
        "nexoracloud",
        "root",
        "saved messages (pribadi)",
    )

    fun sanitizeSegment(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return cleaned.take(48)
    }

    fun detectAutoDeviceName(ctx: Context): String {
        val fromGlobal = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME)
            } else {
                null
            }
        }.getOrNull()?.trim().orEmpty()

        if (fromGlobal.isNotBlank() &&
            !fromGlobal.equals("android", ignoreCase = true) &&
            !fromGlobal.equals("unknown", ignoreCase = true) &&
            fromGlobal.length <= 48
        ) {
            val sanitized = sanitizeSegment(fromGlobal)
            if (sanitized.isNotBlank()) return sanitized
        }

        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val combined = when {
            mfg.isBlank() && model.isBlank() -> "Android Device"
            mfg.isBlank() -> model
            model.isBlank() -> mfg
            model.lowercase().startsWith(mfg.lowercase()) -> model
            else -> "${mfg.replaceFirstChar { it.uppercase() }} $model"
        }
        return sanitizeSegment(combined).ifBlank { "Perangkat Android" }
    }

    fun isEnabled(settings: SettingsStore): Boolean =
        settings.bool(SettingsStore.KEY_DEVICE_TAG_ENABLED, true)

    fun setEnabled(settings: SettingsStore, enabled: Boolean) {
        settings.put(SettingsStore.KEY_DEVICE_TAG_ENABLED, enabled)
    }

    fun mode(settings: SettingsStore): String =
        settings.str(SettingsStore.KEY_DEVICE_TAG_MODE, SettingsStore.DEVICE_TAG_MODE_AUTO)
            .takeIf { it == SettingsStore.DEVICE_TAG_MODE_CUSTOM || it == SettingsStore.DEVICE_TAG_MODE_AUTO }
            ?: SettingsStore.DEVICE_TAG_MODE_AUTO

    fun setMode(settings: SettingsStore, mode: String) {
        val safe = if (mode == SettingsStore.DEVICE_TAG_MODE_CUSTOM) {
            SettingsStore.DEVICE_TAG_MODE_CUSTOM
        } else {
            SettingsStore.DEVICE_TAG_MODE_AUTO
        }
        settings.put(SettingsStore.KEY_DEVICE_TAG_MODE, safe)
    }

    fun customName(settings: SettingsStore): String =
        sanitizeSegment(settings.str(SettingsStore.KEY_DEVICE_CUSTOM_NAME, ""))

    fun setCustomName(settings: SettingsStore, name: String) {
        settings.put(SettingsStore.KEY_DEVICE_CUSTOM_NAME, sanitizeSegment(name))
    }

    fun activeDeviceName(ctx: Context, settings: SettingsStore): String {
        val autoName = detectAutoDeviceName(ctx)
        if (mode(settings) == SettingsStore.DEVICE_TAG_MODE_CUSTOM) {
            val custom = customName(settings)
            if (custom.isNotBlank()) return custom
        }
        return autoName
    }

    fun joinFolder(vararg parts: String): String =
        parts.flatMap { it.split('/') }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "/" && it != "." }
            .joinToString("/")

    /**
     * Menghasilkan folder target unggahan dengan menyisipkan nama HP aktif secara otomatis
     * tanpa duplikasi bila path sudah mengandung nama HP atau merupakan subfolder Channel Pribadi.
     */
    fun resolveUploadFolder(
        ctx: Context,
        settings: SettingsStore,
        rawFolder: String,
        includeDeviceTag: Boolean = isEnabled(settings),
    ): String {
        val cleanRaw = joinFolder(rawFolder)
        if (!includeDeviceTag) return cleanRaw

        val segments = cleanRaw.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return activeDeviceName(ctx, settings)

        // Jangan sisipkan tag perangkat jika eksplisit menuju ruang Channel Pribadi
        if (segments.first().equals("Channels", ignoreCase = true) ||
            segments.first().equals("Channel Pribadi", ignoreCase = true)
        ) {
            return cleanRaw
        }

        val device = activeDeviceName(ctx, settings)
        if (segments.any { it.equals(device, ignoreCase = true) }) {
            return cleanRaw
        }

        // Jika segmen pertama adalah root prefix sistem ("Cadangan", "Nexora", dll.), letakkan nama HP setelah prefix
        return if (segments.first().lowercase() in systemRootPrefixes) {
            val rest = segments.drop(1).joinToString("/")
            joinFolder(segments.first(), device, rest)
        } else {
            joinFolder(device, cleanRaw)
        }
    }

    /**
     * Memecah folder cloud menjadi (Nama Perangkat / Kelompok, Subfolder) untuk tampilan Lintas Perangkat.
     */
    fun extractDeviceAndSubfolder(folder: String, fallbackDevice: String = "Lainnya"): Pair<String, String> {
        val segments = folder.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) return fallbackDevice to ""
        if (segments.first().equals("Channels", ignoreCase = true) ||
            segments.first().equals("Channel Pribadi", ignoreCase = true)
        ) {
            val chName = segments.getOrNull(1) ?: "Channel Pribadi"
            val sub = segments.drop(2).joinToString("/")
            return "Channel: $chName" to sub
        }
        val effective = if (segments.size > 1 && segments.first().lowercase() in systemRootPrefixes) {
            segments.drop(1)
        } else {
            segments
        }
        val device = effective.firstOrNull().orEmpty().ifBlank { fallbackDevice }
        val sub = effective.drop(1).joinToString("/")
        return device to sub
    }
}
