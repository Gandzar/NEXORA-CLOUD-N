package com.nexoracloud.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Diisi proyek: true hanya bila salinan cloud sudah diverifikasi. */
fun interface CloudBackupVerifier {
    suspend fun isBackedUp(file: MediaFile): Boolean
}

data class CleanupReport(val duplicates: List<List<MediaFile>>, val blurry: List<MediaFile>)

class AndroidFileActionEngine(context: Context, private val verifier: CloudBackupVerifier? = null) {
    private val ctx = context.applicationContext
    private val resolver = ctx.contentResolver

    private suspend fun <T> guard(block: suspend CoroutineScope.() -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ActionError) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(ActionError.PermissionDenied(e.message ?: "akses ditolak — cek izin penyimpanan"))
        } catch (e: FileNotFoundException) {
            Result.failure(ActionError.FileNotFound(e.message ?: "file tidak ditemukan"))
        } catch (e: java.io.IOException) {
            val msg = e.message.orEmpty()
            if (msg.contains("ENOSPC", true) || msg.contains("No space", true)) {
                Result.failure(ActionError.StorageFull("Ruang penyimpanan penuh"))
            } else {
                Result.failure(ActionError.Io("IO: ${e.message}"))
            }
        } catch (e: IllegalArgumentException) {
            Result.failure(ActionError.InvalidRequest(e.message ?: "argumen tidak valid"))
        } catch (e: UnsupportedOperationException) {
            Result.failure(ActionError.NotSupported(e.message ?: "operasi tidak didukung di perangkat ini"))
        } catch (e: Exception) {
            Result.failure(ActionError.Io("${e.javaClass.simpleName}: ${e.message ?: "tanpa pesan"}"))
        }
    }

    suspend fun allMedia(): Result<List<MediaFile>> = guard {
        val out = mutableListOf<MediaFile>()
        for (base in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            @Suppress("DEPRECATION")
            val cols = arrayOf("_id", "_display_name", MediaStore.MediaColumns.DATA, "mime_type", "_size", "date_modified")
            val cursor = resolver.query(base, cols, null, null, "date_modified DESC")
                ?: throw ActionError.Io("MediaStore tidak bisa dibaca")
            cursor.use {
                while (it.moveToNext()) {
                    val id = it.getLong(0)
                    out += MediaFile(
                        id, ContentUris.withAppendedId(base, id), it.getString(1).orEmpty(), it.getString(2).orEmpty(),
                        it.getString(3).orEmpty(), it.getLong(4), it.getLong(5)
                    )
                }
            }
        }
        out
    }

    private fun safeName(name: String): String {
        val n = name.trim()
        if (n.isEmpty() || n.startsWith(".") || n.any { it in "/\\:*?\"<>|" }) {
            throw ActionError.InvalidRequest("nama folder tidak valid: $name")
        }
        return n
    }

    private fun publicDir(parent: String, name: String): File {
        if (parent !in setOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DCIM)) {
            throw ActionError.ScopedStorageRequired("folder media harus di Pictures atau DCIM")
        }
        return File(Environment.getExternalStoragePublicDirectory(parent), safeName(name))
    }

    /** Folder yang sudah ada dianggap berhasil. */
    suspend fun createFolder(name: String, parentPath: String = Environment.DIRECTORY_PICTURES): Result<ActionOutcome> = guard {
        val dir = publicDir(parentPath, name)
        if (dir.isFile) throw ActionError.TargetAlreadyExists("${dir.name} adalah file")
        val existed = dir.isDirectory
        if (!existed && !dir.mkdirs()) throw ActionError.PermissionDenied("tidak bisa membuat ${dir.path}")
        ActionOutcome(message = if (existed) "Folder ${dir.name} sudah ada" else "Folder ${dir.name} dibuat")
    }

    suspend fun moveFilesOrFolder(sourceQuery: String, targetFolder: String): Result<ActionOutcome> {
        val all = allMedia().getOrElse { return Result.failure(it) }
        val files = all.filter { it.folder.equals(sourceQuery, true) }
        if (files.isEmpty()) return Result.failure(ActionError.FileNotFound("folder '$sourceQuery' kosong atau tidak ada"))
        return move(files, targetFolder)
    }

    suspend fun move(files: List<MediaFile>, targetFolder: String): Result<ActionOutcome> = guard {
        val dir = publicDir(Environment.DIRECTORY_PICTURES, targetFolder)
        if (Build.VERSION.SDK_INT < 29 && !dir.isDirectory && !dir.mkdirs()) {
            throw ActionError.PermissionDenied("tidak bisa membuat ${dir.path}")
        }
        val done = mutableListOf<MediaFile>()
        val failed = mutableMapOf<String, String>()
        for ((index, f) in files.withIndex()) {
            ensureActive()
            val target = File(dir, f.name)
            if (target.exists()) {
                failed[f.name] = "TargetAlreadyExists"
                continue
            }
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val v = ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${dir.name}/")
                    }
                    if (resolver.update(f.uri, v, null, null) == 1) done += f else failed[f.name] = "FileNotFound"
                } else {
                    if (File(f.path).renameTo(target)) {
                        MediaScannerConnection.scanFile(ctx, arrayOf(f.path, target.path), null, null)
                        done += f
                    } else failed[f.name] = "PermissionDenied"
                }
            } catch (e: SecurityException) {
                val rest = files.drop(index)
                if (Build.VERSION.SDK_INT >= 30) {
                    val consent = MediaStore.createWriteRequest(resolver, rest.map { it.uri })
                    return@guard ActionOutcome(done, failed, consent, rest, "Izinkan akses, lalu jalankan lagi")
                }
                if (Build.VERSION.SDK_INT == 29 && e is android.app.RecoverableSecurityException) {
                    return@guard ActionOutcome(done, failed, e.userAction.actionIntent, rest, "Izinkan akses, lalu jalankan lagi")
                }
                throw e
            }
        }
        ActionOutcome(done, failed, message = "${done.size} dipindahkan, ${failed.size} gagal")
    }

    suspend fun copyFiles(fileIds: List<Long>, targetFolder: String): Result<ActionOutcome> = guard {
        val files = resolve(fileIds)
        val dir = publicDir(Environment.DIRECTORY_PICTURES, targetFolder)
        val done = mutableListOf<MediaFile>()
        val failed = mutableMapOf<String, String>()
        for (f in files) {
            ensureActive()
            if (File(dir, f.name).exists()) {
                failed[f.name] = "TargetAlreadyExists"
                continue
            }
            val collection = if (f.mime.startsWith("video")) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            var created: android.net.Uri? = null
            try {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, f.mime)
                    if (Build.VERSION.SDK_INT >= 29) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${dir.name}/")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    } else {
                        dir.mkdirs()
                        @Suppress("DEPRECATION")
                        put(MediaStore.MediaColumns.DATA, File(dir, f.name).path)
                    }
                }
                val uri = resolver.insert(collection, v) ?: throw ActionError.Io("gagal membuat salinan")
                created = uri
                val input = resolver.openInputStream(f.uri) ?: throw ActionError.FileNotFound(f.name)
                input.use { i ->
                    val output = resolver.openOutputStream(uri) ?: throw ActionError.Io("tidak bisa menulis")
                    output.use { o -> i.copyTo(o) }
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                }
                done += f
            } catch (e: Exception) {
                created?.let { runCatching { resolver.delete(it, null, null) } }
                failed[f.name] = e.message ?: e.javaClass.simpleName
            }
        }
        ActionOutcome(done, failed, message = "${done.size} disalin, ${failed.size} gagal")
    }

    /** Android 11+: masuk Sampah lewat dialog sistem. Di bawahnya: permanen. */
    suspend fun deleteFiles(fileIds: List<Long>, safeVerifyCloudBackup: Boolean): Result<ActionOutcome> = guard {
        var files = resolve(fileIds)
        val failed = mutableMapOf<String, String>()
        if (safeVerifyCloudBackup) {
            val v = verifier ?: throw ActionError.InvalidRequest("pemeriksa backup cloud belum dipasang")
            files = files.filter { f -> v.isBackedUp(f).also { ok -> if (!ok) failed[f.name] = "belum ada di cloud" } }
        }
        if (files.isEmpty()) return@guard ActionOutcome(failed = failed, message = "Tidak ada yang aman dihapus")
        if (Build.VERSION.SDK_INT >= 30) {
            val consent = MediaStore.createTrashRequest(resolver, files.map { it.uri }, true)
            ActionOutcome(failed = failed, consent = consent, consentFiles = files, message = "Setujui untuk memindahkan ke Sampah")
        } else {
            val done = mutableListOf<MediaFile>()
            for (f in files) {
                try {
                    if (resolver.delete(f.uri, null, null) == 1) done += f else failed[f.name] = "FileNotFound"
                } catch (e: SecurityException) {
                    failed[f.name] = "PermissionDenied"
                }
            }
            ActionOutcome(done, failed, message = "${done.size} dihapus permanen")
        }
    }

    suspend fun findDuplicatesAndBlurry(blurThreshold: Double = 60.0): Result<CleanupReport> {
        val all = allMedia().getOrElse { return Result.failure(it) }
        return guard {
            val duplicates = all.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatMap { group ->
                group.mapNotNull { f -> ensureActive(); runCatching { sha256(f) to f }.getOrNull() }
                    .groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
            }
            val blurry = all.filter { it.mime.startsWith("image") }.filter { f ->
                ensureActive()
                val v = runCatching { sharpness(f) }.getOrNull()
                v != null && v < blurThreshold
            }
            CleanupReport(duplicates, blurry)
        }
    }

    private suspend fun resolve(ids: List<Long>): List<MediaFile> {
        val byId = allMedia().getOrThrow().associateBy { it.id }
        return ids.map { byId[it] ?: throw ActionError.FileNotFound("id $it") }
    }

    private fun sha256(f: MediaFile): String {
        val md = MessageDigest.getInstance("SHA-256")
        (resolver.openInputStream(f.uri) ?: throw FileNotFoundException(f.name)).use { s ->
            val buf = ByteArray(65536)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sharpness(f: MediaFile): Double? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(f.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
        val bmp = resolver.openInputStream(f.uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        bmp.recycle()
        if (w < 3 || h < 3) return null
        val g = IntArray(px.size) { (Color.red(px[it]) * 299 + Color.green(px[it]) * 587 + Color.blue(px[it]) * 114) / 1000 }
        var sum = 0.0
        var sq = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val l = (g[i - 1] + g[i + 1] + g[i - w] + g[i + w] - 4 * g[i]).toDouble()
            sum += l
            sq += l * l
        }
        val n = ((w - 2) * (h - 2)).toDouble()
        return sq / n - (sum / n) * (sum / n)
    }
}
