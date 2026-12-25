package com.nexoracloud.engine

import android.content.Context

/**
 * Satu pintu inisialisasi seluruh engine Nexora.
 */
class NexoraEngine private constructor(
    val config: () -> AiProviderConfig,
    val gemini: GeminiClient,
    val actions: AndroidFileActionEngine,
    val search: VisualSearchEngine,
    val persons: PersonIdentityEngine,
    val cloud: CloudActionEngine,
    val ai: NexoraAiOrchestrator,
) {
    companion object {
        fun create(
            context: Context,
            config: () -> AiProviderConfig,
            cloudBackupVerifier: CloudBackupVerifier? = null,
        ): NexoraEngine {
            val gemini = GeminiClient(config)
            val actions = AndroidFileActionEngine(context, cloudBackupVerifier)
            val search = VisualSearchEngine(context, config, gemini)
            val persons = PersonIdentityEngine(context, gemini, config)
            val cloud = CloudActionEngine()
            val ai = NexoraAiOrchestrator(config, gemini, search, actions, persons, cloud)
            return NexoraEngine(config, gemini, actions, search, persons, cloud, ai)
        }
    }
}
