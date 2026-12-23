package com.nexoracloud.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.data.MediaItem
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Utilitas aksi batch lokal untuk Mode Pilih: Bagikan, Salin/Pindah (SAF), Ganti nama, & Kompres ZIP. */
object LocalMediaActions {

    fun shareMediaItems(ctx: Context, items: List<MediaItem>): Result<Unit> = runCatching {
        require(items.isNotEmpty()) { "Tidak ada berkas dipilih" }
        val intent = if (items.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().mime.ifBlank { if (items.first().isVideo) "video/*" else "image/*" }
                putExtra(Intent.EXTRA_STREAM, items.first().uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val allImg = items.all { !it.isVideo }
            val allVid = items.all { it.isVideo }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = when {
                    allImg -> "image/*"
                    allVid -> "video/*"
                    else -> "*/*"
                }
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(intent, "Bagikan ${items.size} berkas").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    }

    suspend fun copyToDocumentTree(
        ctx: Context,
        treeUri: Uri,
        items: List<MediaItem>,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val dir = DocumentFile.fromTreeUri(ctx, treeUri) ?: return@withContext 0 to items.size
        var ok = 0
        var fail = 0
        val resolver = ctx.contentResolver
        for (m in items) {
            val success = runCatching {
                val mime = m.mime.ifBlank { if (m.isVideo) "video/*" else "image/*" }
                val target = dir.createFile(mime, m.name) ?: error("Gagal membuat berkas")
                resolver.openInputStream(m.uri)?.use { input ->
                    resolver.openOutputStream(target.uri)?.use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    } ?: error("Output stream null")
                } ?: error("Input stream null")
                true
            }.getOrDefault(false)
            if (success) ok++ else fail++
        }
        ok to fail
    }

    suspend fun renameMedia(ctx: Context, item: MediaItem, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = newName.trim().ifBlank { error("Nama tidak boleh kosong") }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
                }
                val updated = ctx.contentResolver.update(item.uri, values, null, null)
                if (updated <= 0) error("Sistem menolak perubahan nama berkas ini")
            }
        }

    suspend fun compressToZip(ctx: Context, items: List<MediaItem>): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(items.isNotEmpty()) { "Tidak ada berkas dipilih" }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val zipName = "Nexora_${stamp}_${items.size}item.zip"
                val resolver = ctx.contentResolver
                val usedNames = HashSet<String>()

                fun uniqueName(raw: String): String {
                    var candidate = raw.ifBlank { "file" }
                    if (usedNames.add(candidate)) return candidate
                    val dot = candidate.lastIndexOf('.')
                    val base = if (dot > 0) candidate.substring(0, dot) else candidate
                    val ext = if (dot > 0) candidate.substring(dot) else ""
                    var i = 1
                    while (true) {
                        val alt = "${base}_$i$ext"
                        if (usedNames.add(alt)) return alt
                        i++
                    }
                }

                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, zipName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Nexora")
                    }
                    val outUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Gagal membuat ZIP di Downloads/Nexora")
                    resolver.openOutputStream(outUri)?.use { out ->
                        ZipOutputStream(out).use { zos ->
                            items.forEach { m ->
                                resolver.openInputStream(m.uri)?.use { input ->
                                    zos.putNextEntry(ZipEntry(uniqueName(m.name)))
                                    input.copyTo(zos, bufferSize = 64 * 1024)
                                    zos.closeEntry()
                                }
                            }
                        }
                    } ?: error("Gagal menulis ZIP")
                    "Downloads/Nexora/$zipName"
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Nexora")
                    dir.mkdirs()
                    val outFile = File(dir, zipName)
                    FileOutputStream(outFile).use { out ->
                        ZipOutputStream(out).use { zos ->
                            items.forEach { m ->
                                resolver.openInputStream(m.uri)?.use { input ->
                                    zos.putNextEntry(ZipEntry(uniqueName(m.name)))
                                    input.copyTo(zos, bufferSize = 64 * 1024)
                                    zos.closeEntry()
                                }
                            }
                        }
                    }
                    outFile.absolutePath
                }
            }
        }
}
