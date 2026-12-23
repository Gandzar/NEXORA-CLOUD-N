package com.nexoracloud.app.data.automation

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class OrganizeSummary(
    val apkCount: Int = 0,
    val photoCount: Int = 0,
    val docCount: Int = 0,
    val totalMoved: Int = 0,
) {
    val totalFound: Int get() = apkCount + photoCount + docCount
}

/**
 * Perapi berkas otomatis: mengelompokkan APK, foto, dan dokumen dari folder Downloads
 * ke Downloads/Nexora/{APK,Foto,Dokumen}. Berhenti total saat sakelar `autoOrganizeEnabled` OFF.
 */
object AutoOrganizer {
    private const val UNIQUE_WORK = "nexora_auto_organizer"

    private val photoExts = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif")
    private val docExts = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "zip", "rar", "7z")

    fun apply(ctx: Context, settings: SettingsStore) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (!settings.appFlags.autoOrganizeEnabled) {
            wm.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val req = PeriodicWorkRequestBuilder<AutoOrganizeWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    suspend fun organizeDownloads(ctx: Context, dryRun: Boolean = false): OrganizeSummary =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 29) {
                organizeViaMediaStore(ctx, dryRun)
            } else {
                organizeLegacy(dryRun)
            }
        }

    private fun classifySubfolder(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "apk" -> "APK"
            ext in photoExts -> "Foto"
            ext in docExts -> "Dokumen"
            else -> null
        }
    }

    private fun organizeViaMediaStore(ctx: Context, dryRun: Boolean): OrganizeSummary {
        if (Build.VERSION.SDK_INT < 29) return OrganizeSummary()
        val resolver = ctx.contentResolver
        val col = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.RELATIVE_PATH,
        )
        var apk = 0
        var photo = 0
        var doc = 0
        var moved = 0
        runCatching {
            resolver.query(col, proj, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val pathIdx = c.getColumnIndexOrThrow(MediaStore.Downloads.RELATIVE_PATH)
                while (c.moveToNext()) {
                    val rel = c.getString(pathIdx).orEmpty()
                    if (rel.contains("Nexora/")) continue
                    if (rel.isNotEmpty() && !rel.trimEnd('/').equals(Environment.DIRECTORY_DOWNLOADS, ignoreCase = true)) continue
                    val name = c.getString(nameIdx).orEmpty()
                    val sub = classifySubfolder(name) ?: continue
                    when (sub) {
                        "APK" -> apk++
                        "Foto" -> photo++
                        "Dokumen" -> doc++
                    }
                    if (!dryRun) {
                        val id = c.getLong(idIdx)
                        val uri = ContentUris.withAppendedId(col, id)
                        val cv = ContentValues().apply {
                            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Nexora/$sub/")
                        }
                        if (runCatching { resolver.update(uri, cv, null, null) }.getOrDefault(0) > 0) moved++
                    }
                }
            }
        }
        return OrganizeSummary(apkCount = apk, photoCount = photo, docCount = doc, totalMoved = moved)
    }

    @Suppress("DEPRECATION")
    private fun organizeLegacy(dryRun: Boolean): OrganizeSummary {
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) ?: return OrganizeSummary()
        val files = root.listFiles()?.filter { it.isFile }.orEmpty()
        var apk = 0
        var photo = 0
        var doc = 0
        var moved = 0
        files.forEach { f ->
            val sub = classifySubfolder(f.name) ?: return@forEach
            when (sub) {
                "APK" -> apk++
                "Foto" -> photo++
                "Dokumen" -> doc++
            }
            if (!dryRun) {
                val targetDir = File(root, "Nexora/$sub").apply { mkdirs() }
                val dest = File(targetDir, f.name)
                if (!dest.exists() && runCatching { f.renameTo(dest) }.getOrDefault(false)) moved++
            }
        }
        return OrganizeSummary(apkCount = apk, photoCount = photo, docCount = doc, totalMoved = moved)
    }
}

class AutoOrganizeWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val s = SettingsStore.getCached(ctx)
        if (!s.appFlags.autoOrganizeEnabled) return Result.success()
        val res = AutoOrganizer.organizeDownloads(ctx, dryRun = false)
        if (res.totalMoved > 0) {
            Graph.log.ok("Rapikan otomatis: ${res.totalMoved} berkas (APK ${res.apkCount}, Foto ${res.photoCount}, Dok ${res.docCount})")
        }
        return Result.success()
    }
}
