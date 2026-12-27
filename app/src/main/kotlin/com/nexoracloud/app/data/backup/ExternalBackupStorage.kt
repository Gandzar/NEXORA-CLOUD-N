package com.nexoracloud.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.DownloadStorageManager
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExternalBackupFileInfo(
    val name: String,
    val uriString: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

/**
 * Pengelola penyimpanan cadangan JSON di luar folder data aplikasi (berbasis SAF OpenDocumentTree),
 * sehingga cadangan kredensial & sesi tetap selamat meski aplikasi di-uninstall atau di-downgrade.
 */
object ExternalBackupStorage {
    fun persistFolderPermission(ctx: Context, uri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }
        return DownloadStorageManager.describeTreeUri(ctx, uri)
    }

    fun isFolderWritable(ctx: Context, treeUriString: String): Boolean {
        if (treeUriString.isBlank()) return false
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        val doc = DocumentFile.fromTreeUri(ctx, uri) ?: return false
        return doc.exists() && doc.canWrite()
    }

    fun defaultBackupFileName(encrypted: Boolean): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return if (encrypted) "nexora_backup_encrypted_$stamp.json" else "nexora_backup_$stamp.json"
    }

    fun writeBackupJson(
        ctx: Context,
        treeUriString: String,
        fileName: String,
        jsonContent: String,
    ): Result<String> = runCatching {
        require(treeUriString.isNotBlank()) { "Folder backup eksternal belum dipilih." }
        val treeUri = Uri.parse(treeUriString)
        val rootDoc = DocumentFile.fromTreeUri(ctx, treeUri)
            ?: throw IOException("Izin folder backup eksternal tidak valid atau dicabut.")
        if (!rootDoc.exists() || !rootDoc.canWrite()) {
            throw IOException("Folder backup eksternal tidak dapat ditulisi. Pilih ulang folder.")
        }
        val cleanName = fileName.ifBlank { defaultBackupFileName(encrypted = false) }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val uniqueName = resolveUniqueName(rootDoc, cleanName)
        val outDoc = rootDoc.createFile("application/json", uniqueName)
            ?: throw IOException("Gagal membuat berkas $uniqueName di folder eksternal.")
        val os = ctx.contentResolver.openOutputStream(outDoc.uri)
            ?: throw IOException("Gagal membuka stream tulis untuk $uniqueName.")
        os.use {
            it.write(jsonContent.toByteArray(Charsets.UTF_8))
            it.flush()
        }
        DebugLogger.system("INFO", "Backup JSON berhasil ditulis ke folder eksternal: $uniqueName")
        uniqueName
    }

    fun listRecentBackups(ctx: Context, treeUriString: String, limit: Int = 5): List<ExternalBackupFileInfo> {
        if (treeUriString.isBlank()) return emptyList()
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return emptyList()
        val rootDoc = DocumentFile.fromTreeUri(ctx, uri) ?: return emptyList()
        if (!rootDoc.exists()) return emptyList()
        return rootDoc.listFiles()
            .filter { it.isFile && (it.name?.endsWith(".json", ignoreCase = true) == true || it.name?.endsWith(".nexora", ignoreCase = true) == true) }
            .sortedByDescending { it.lastModified() }
            .take(limit)
            .map {
                ExternalBackupFileInfo(
                    name = it.name ?: "backup.json",
                    uriString = it.uri.toString(),
                    sizeBytes = it.length(),
                    lastModifiedMs = it.lastModified(),
                )
            }
    }

    private fun resolveUniqueName(dir: DocumentFile, rawName: String): String {
        if (dir.findFile(rawName) == null) return rawName
        val dot = rawName.lastIndexOf('.')
        val stem = if (dot > 0) rawName.substring(0, dot) else rawName
        val ext = if (dot > 0) rawName.substring(dot) else ".json"
        for (i in 1..99) {
            val cand = "${stem}_$i$ext"
            if (dir.findFile(cand) == null) return cand
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }
}
