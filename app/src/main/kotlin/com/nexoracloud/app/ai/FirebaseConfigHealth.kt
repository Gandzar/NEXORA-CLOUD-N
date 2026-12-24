package com.nexoracloud.app.ai

import android.content.Context
import com.google.firebase.FirebaseApp
import com.nexoracloud.app.BuildConfig

class FirebasePlaceholderConfigException(message: String) : IllegalStateException(message)

data class FirebaseConfigStatus(
    val isReady: Boolean,
    val isPlaceholder: Boolean,
    val projectId: String,
    val hasRecaptchaKey: Boolean,
    val badgeText: String,
    val summaryMessage: String,
)

/**
 * Memeriksa status konfigurasi Firebase AI Logic secara otomatis pada runtime
 * (mendeteksi apakah APK dibangun dengan `google-services.json` asli atau placeholder CI).
 */
object FirebaseConfigHealth {

    private const val PLACEHOLDER_PROJECT = "nexora-ci-placeholder"
    private const val PLACEHOLDER_KEY = "CI_PLACEHOLDER_KEY"

    fun status(ctx: Context? = null): FirebaseConfigStatus {
        val options = runCatching {
            if (ctx != null && FirebaseApp.getApps(ctx).isEmpty()) {
                FirebaseApp.initializeApp(ctx)
            }
            FirebaseApp.getInstance().options
        }.getOrNull()

        val projectId = options?.projectId?.takeIf { it.isNotBlank() }
            ?: BuildConfig.FIREBASE_PROJECT_ID.takeIf { it.isNotBlank() }
            ?: "tidak-tersedia"
        val apiKey = options?.apiKey.orEmpty()

        val isPlaceholder = BuildConfig.FIREBASE_CONFIG_PLACEHOLDER ||
            projectId.equals(PLACEHOLDER_PROJECT, ignoreCase = true) ||
            apiKey.equals(PLACEHOLDER_KEY, ignoreCase = true) ||
            (options != null && apiKey.isBlank())

        val hasRecaptcha = if (ctx != null) {
            val resId = ctx.resources.getIdentifier("recaptcha_site_key", "string", ctx.packageName)
            resId != 0 && runCatching { ctx.getString(resId).isNotBlank() }.getOrDefault(false)
        } else {
            false
        }

        val isDebug = BuildConfig.DEBUG
        return when {
            isPlaceholder -> FirebaseConfigStatus(
                isReady = false,
                isPlaceholder = true,
                projectId = projectId,
                hasRecaptchaKey = hasRecaptcha,
                badgeText = "Placeholder CI",
                summaryMessage = "APK ini dibangun tanpa file google-services.json asli (placeholder CI), " +
                    "sehingga panggilan Gemini Cloud tidak bisa terhubung. Gunakan Mode Lokal (ML Kit) " +
                    "atau tambahkan secret GOOGLE_SERVICES_JSON di GitHub Actions lalu build ulang APK.",
            )
            !isDebug && !hasRecaptcha -> FirebaseConfigStatus(
                isReady = true,
                isPlaceholder = false,
                projectId = projectId,
                hasRecaptchaKey = false,
                badgeText = "Siap ($projectId)",
                summaryMessage = "Konfigurasi Firebase aktif untuk proyek $projectId. " +
                    "Catatan: recaptcha_site_key belum diisi untuk App Check rilis; jika server menolak dengan 403, " +
                    "aktifkan App Check rilis atau gunakan build Debug.",
            )
            else -> FirebaseConfigStatus(
                isReady = true,
                isPlaceholder = false,
                projectId = projectId,
                hasRecaptchaKey = hasRecaptcha,
                badgeText = "Aktif ($projectId)",
                summaryMessage = "Konfigurasi Firebase AI Logic aktif & siap digunakan ($projectId).",
            )
        }
    }

    fun isPlaceholder(): Boolean = status(null).isPlaceholder

    fun requireValidConfig() {
        val st = status(null)
        if (st.isPlaceholder) {
            throw FirebasePlaceholderConfigException(st.summaryMessage)
        }
    }
}
