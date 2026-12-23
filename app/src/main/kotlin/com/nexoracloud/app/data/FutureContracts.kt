package com.nexoracloud.app.data

import androidx.compose.runtime.Immutable

/**
 * Kontrak struktur persiapan untuk fitur masa depan ("NANTI").
 * Sengaja tidak berisi data dummy atau implementasi palsu.
 */

@Immutable
data class CloudQuotaSnapshot(
    val providerId: String,
    val usedBytes: Long,
    val totalBytes: Long,
) {
    val freeBytes: Long get() = (totalBytes - usedBytes).coerceAtLeast(0L)
}

/** Strategi pemilihan cloud otomatis berdasarkan kuota & jenis berkas. */
interface SmartCloudPickerStrategy {
    fun pickTargetProvider(
        mimeType: String,
        sizeBytes: Long,
        availableQuotas: List<CloudQuotaSnapshot>,
    ): String?
}

@Immutable
data class ParsedSearchQuery(
    val raw: String,
    val keywords: List<String> = emptyList(),
    val mediaTypeFilter: String? = null,
    val sourceFilter: GallerySource? = null,
    val fromEpochMs: Long? = null,
    val toEpochMs: Long? = null,
)

/** Parser pencarian bahasa biasa (offline/lokal) yang akan dihubungkan nanti. */
interface NaturalLanguageSearchParser {
    fun parse(query: String): ParsedSearchQuery
}

/** Kontrak plugin penyedia cloud agar sumber baru dapat ditambahkan secara modular. */
interface CloudProviderPlugin {
    val providerId: String
    val displayName: String
    val supportsUpload: Boolean
    val supportsDelete: Boolean
    fun isConfigured(settings: SettingsStore): Boolean
}

object CloudPluginRegistry {
    private val plugins = LinkedHashMap<String, CloudProviderPlugin>()

    fun register(plugin: CloudProviderPlugin) {
        plugins[plugin.providerId] = plugin
    }

    fun all(): List<CloudProviderPlugin> = plugins.values.toList()
    fun find(providerId: String): CloudProviderPlugin? = plugins[providerId]
}
