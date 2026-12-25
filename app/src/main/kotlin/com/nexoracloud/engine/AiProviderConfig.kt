package com.nexoracloud.engine

enum class AiMode { LOCAL_ONLY, HYBRID, CLOUD_AI }

/** Provider cloud yang dipakai untuk perencanaan & vision. */
enum class AiProvider {
    GEMINI,
    CLAUDE,
    /** Coba Claude dulu; jika gagal/quota → Gemini. */
    AUTO,
}

/**
 * Konfigurasi AI Nexora.
 *
 * - LOCAL_ONLY  → offline penuh (parser + ML Kit)
 * - HYBRID      → cloud hanya bila lokal tidak cukup
 * - CLOUD_AI    → perencanaan & vision penuh di cloud
 *
 * Provider CLAUDE memakai Anthropic Messages API (model setingkat Claude Sonnet/Opus).
 * API key simpan di Keystore / SettingsStore — jangan hardcode.
 */
data class AiProviderConfig(
    val mode: AiMode = AiMode.HYBRID,
    val provider: AiProvider = AiProvider.AUTO,
    val geminiModel: String = "gemini-2.0-flash",
    val claudeModel: String = "claude-sonnet-4-20250514",
    val geminiApiKey: String = "",
    val claudeApiKey: String = "",
    val requireConfirmation: Boolean = true,
    val maxCloudImages: Int = 200,
    val maxVisionBatch: Int = 8,
    val enableContextMemory: Boolean = true,
    val enableUndo: Boolean = true,
    val enableReflectivePlan: Boolean = true,
    val language: String = "id-ID",
) {
    val geminiReady: Boolean get() = geminiApiKey.isNotBlank()
    val claudeReady: Boolean get() = claudeApiKey.isNotBlank()
    val cloudReady: Boolean get() = mode != AiMode.LOCAL_ONLY && (geminiReady || claudeReady)

    /** Key Gemini (kompatibilitas nama lama). */
    val apiKey: String get() = geminiApiKey
    val model: String get() = geminiModel

    override fun toString() =
        "AiProviderConfig(mode=$mode, provider=$provider, gemini=${geminiModel.take(20)}, claude=${claudeModel.take(20)})"
}
