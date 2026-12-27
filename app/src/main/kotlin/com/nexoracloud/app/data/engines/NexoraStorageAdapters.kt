package com.nexoracloud.app.data.engines

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.LocalFilesRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

private const val STREAM_CHUNK = 64 * 1024

private fun streamInput(
    input: InputStream,
    range: ReadRange?,
    ctl: TaskControl?,
): Flow<ByteArray> = flow {
    input.use { stream ->
        if (range != null && range.start > 0L) {
            var remainingSkip = range.start
            while (remainingSkip > 0L) {
                val skipped = stream.skip(remainingSkip)
                if (skipped <= 0L) break
                remainingSkip -= skipped
            }
        }
        var remaining = if (range != null) (range.end - range.start).coerceAtLeast(0L) else Long.MAX_VALUE
        val buf = ByteArray(STREAM_CHUNK)
        while (remaining > 0L) {
            ctl?.checkpoint()
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            emit(if (n == buf.size) buf.copyOf() else buf.copyOf(n))
            if (range != null) remaining -= n
        }
    }
}.flowOn(Dispatchers.IO)

private suspend fun stageFlowToTemp(
    ctx: Context,
    name: String,
    data: Flow<ByteArray>,
    ctl: TaskControl?,
): File = withContext(Dispatchers.IO) {
    val safeName = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file.bin" }
    val dir = File(ctx.cacheDir, "nx_engine_stage").also { it.mkdirs() }
    val tmp = File(dir, "${System.nanoTime()}_$safeName")
    try {
        FileOutputStream(tmp).use { out ->
            data.collect { chunk ->
                ctl?.checkpoint()
                out.write(chunk)
            }
        }
        tmp
    } catch (t: Throwable) {
        tmp.delete()
        throw t
    }
}

private fun normRel(raw: String): String = runCatching { normalizePath(raw) }.getOrDefault(raw.trim('/'))

/* ============================================================
 * 1. LOCAL (MediaStore + File fallback + Scoped Storage delete)
 * ============================================================ */
class LocalMediaStorageAdapter(
    private val ctx: Context,
    val onNeedsDeletePermission: ((Uri) -> Unit)? = null,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.LOCAL
    private val uriCache = ConcurrentHashMap<String, Uri>()
    private val entryCache = ConcurrentHashMap<String, FileEntry>()
    val pendingPermissionUris: MutableList<Uri> = java.util.Collections.synchronizedList(ArrayList())

    private fun entryPathOf(relDir: String, name: String): String =
        normRel(listOf(relDir.trim('/'), name).filter { it.isNotBlank() }.joinToString("/"))

    private suspend fun refreshIndex() = withContext(Dispatchers.IO) {
        val loaded = LocalFilesRepository.loadFiles(ctx)
        for (f in loaded) {
            val path = entryPathOf(f.relativePath, f.name)
            uriCache[path] = f.uri
            entryCache[path] = FileEntry(
                provider = ProviderId.LOCAL,
                path = path,
                size = f.sizeBytes,
                modifiedAt = f.dateMs,
                remoteId = f.id.toString(),
                previewUri = f.uri.toString(),
                mime = f.mime,
            )
        }
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val cleanDir = normRel(dir)
        ctl?.checkpoint()
        val loaded = LocalFilesRepository.loadFiles(ctx)
        val emitted = HashSet<String>()
        for (f in loaded) {
            ctl?.checkpoint()
            val path = entryPathOf(f.relativePath, f.name)
            if (cleanDir.isNotEmpty() && !path.startsWith("$cleanDir/") && path != cleanDir) continue
            uriCache[path] = f.uri
            val entry = FileEntry(
                provider = ProviderId.LOCAL,
                path = path,
                size = f.sizeBytes,
                modifiedAt = f.dateMs,
                remoteId = f.id.toString(),
                previewUri = f.uri.toString(),
                mime = f.mime,
            )
            entryCache[path] = entry
            emitted.add(path)
            emit(entry)
        }
        // Fallback: juga baca file fisik langsung di external storage bila ada subfolder khusus (mis. dokumen non-media)
        val rootDir = File(Environment.getExternalStorageDirectory(), cleanDir)
        if (cleanDir.isNotEmpty() && rootDir.isDirectory) {
            rootDir.walkTopDown().maxDepth(5).forEach { file ->
                ctl?.checkpoint()
                if (!file.isFile) return@forEach
                val rel = file.absolutePath.removePrefix(Environment.getExternalStorageDirectory().absolutePath).trim('/')
                val norm = normRel(rel)
                if (norm in emitted) return@forEach
                val uri = Uri.fromFile(file)
                uriCache[norm] = uri
                val entry = FileEntry(
                    provider = ProviderId.LOCAL,
                    path = norm,
                    size = file.length(),
                    modifiedAt = file.lastModified(),
                    remoteId = file.absolutePath,
                    previewUri = uri.toString(),
                    mime = mimeFromName(file.name),
                )
                entryCache[norm] = entry
                emit(entry)
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        ctl?.checkpoint()
        val physical = File(Environment.getExternalStorageDirectory(), clean)
        if (physical.isFile) {
            val uri = uriCache[clean] ?: Uri.fromFile(physical)
            return@withContext FileEntry(
                provider = ProviderId.LOCAL,
                path = clean,
                size = physical.length(),
                modifiedAt = physical.lastModified(),
                remoteId = physical.absolutePath,
                previewUri = uri.toString(),
                mime = mimeFromName(physical.name),
            ).also { entryCache[clean] = it; uriCache[clean] = uri }
        }
        entryCache[clean]?.let { cached ->
            val u = uriCache[clean]
            if (u != null && runCatching { ctx.contentResolver.openInputStream(u)?.close(); true }.getOrDefault(false)) {
                return@withContext cached
            }
        }
        refreshIndex()
        entryCache[clean]
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val uri = uriCache[clean] ?: run {
            val physical = File(Environment.getExternalStorageDirectory(), clean)
            if (physical.isFile) Uri.fromFile(physical) else {
                refreshIndex()
                uriCache[clean]
            }
        } ?: throw IOException("File lokal tidak ditemukan: $clean")
        val input = if (uri.scheme == "file") {
            FileInputStream(File(uri.path!!))
        } else {
            ctx.contentResolver.openInputStream(uri)
        } ?: throw IOException("Tidak dapat membuka file lokal: $clean")
        streamInput(input, range, ctl).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            if (stat(clean, ctl) != null) throw IOException("File tujuan sudah ada: $clean")
            val name = baseName(clean)
            val parentRel = clean.substringBeforeLast('/', "")
            val mime = mimeFromName(name)
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                // Gunakan MediaStore RELATIVE_PATH di Android 10+ bila berada di folder standar
                val topSeg = parentRel.substringBefore('/').lowercase()
                val collection = when {
                    mime.startsWith("image/") && topSeg in setOf("dcim", "pictures", "screenshots") ->
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    mime.startsWith("video/") && topSeg in setOf("dcim", "movies", "pictures") ->
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    mime.startsWith("audio/") && topSeg in setOf("music", "audiobooks", "podcasts", "alarms") ->
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    Build.VERSION.SDK_INT >= 29 && topSeg in setOf("download", "downloads", "documents") ->
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    else -> null
                }
                if (Build.VERSION.SDK_INT >= 29 && collection != null) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, if (parentRel.isBlank()) "Download/" else "$parentRel/")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val inserted = ctx.contentResolver.insert(collection, values)
                        ?: throw IOException("Gagal membuat entri MediaStore: $clean")
                    ctx.contentResolver.openOutputStream(inserted)?.use { out ->
                        tmp.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: run {
                        ctx.contentResolver.delete(inserted, null, null)
                        throw IOException("Gagal menulis MediaStore: $clean")
                    }
                    val doneVals = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    ctx.contentResolver.update(inserted, doneVals, null, null)
                    val len = tmp.length()
                    uriCache[clean] = inserted
                    val entry = FileEntry(
                        provider = ProviderId.LOCAL,
                        path = clean,
                        size = len,
                        modifiedAt = System.currentTimeMillis(),
                        remoteId = inserted.lastPathSegment,
                        previewUri = inserted.toString(),
                        mime = mime,
                    )
                    entryCache[clean] = entry
                    return@withContext entry
                }
                // Fallback File langsung
                val dest = File(Environment.getExternalStorageDirectory(), clean)
                dest.parentFile?.mkdirs()
                if (dest.exists()) throw IOException("File tujuan sudah ada: $clean")
                tmp.inputStream().use { inp -> FileOutputStream(dest).use { out -> inp.copyTo(out) } }
                val uri = Uri.fromFile(dest)
                uriCache[clean] = uri
                val entry = FileEntry(
                    provider = ProviderId.LOCAL,
                    path = clean,
                    size = dest.length(),
                    modifiedAt = dest.lastModified(),
                    remoteId = dest.absolutePath,
                    previewUri = uri.toString(),
                    mime = mime,
                )
                entryCache[clean] = entry
                entry
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        ctl?.checkpoint()
        val physical = File(Environment.getExternalStorageDirectory(), clean)
        if (physical.isFile && physical.delete()) {
            uriCache.remove(clean)
            entryCache.remove(clean)
            return@withContext
        }
        val uri = uriCache[clean] ?: run {
            refreshIndex()
            uriCache[clean]
        } ?: throw IOException("File lokal tidak ditemukan untuk dihapus: $clean")
        try {
            val rows = ctx.contentResolver.delete(uri, null, null)
            if (rows > 0) {
                uriCache.remove(clean)
                entryCache.remove(clean)
                return@withContext
            }
        } catch (se: SecurityException) {
            pendingPermissionUris += uri
            onNeedsDeletePermission?.invoke(uri)
            throw IOException("Perlu izin sistem Android untuk menghapus $clean")
        }
        if (physical.isFile && !physical.delete()) {
            pendingPermissionUris += uri
            onNeedsDeletePermission?.invoke(uri)
            throw IOException("Izin hapus ditolak sistem untuk $clean")
        }
        uriCache.remove(clean)
        entryCache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val srcClean = normRel(from)
        val dstClean = normRel(to)
        if (stat(dstClean, ctl) != null) throw IOException("Tujuan lokal sudah ada: $dstClean")
        val srcFile = File(Environment.getExternalStorageDirectory(), srcClean)
        val dstFile = File(Environment.getExternalStorageDirectory(), dstClean)
        dstFile.parentFile?.mkdirs()
        if (srcFile.isFile && srcFile.renameTo(dstFile)) {
            uriCache.remove(srcClean)
            entryCache.remove(srcClean)
            val uri = Uri.fromFile(dstFile)
            uriCache[dstClean] = uri
            entryCache[dstClean] = FileEntry(ProviderId.LOCAL, dstClean, dstFile.length(), dstFile.lastModified(), previewUri = uri.toString(), mime = mimeFromName(dstFile.name))
            return@withContext
        }
        // Fallback salin lalu hapus
        val written = write(dstClean, openRead(srcClean, null, ctl), stat(srcClean, ctl)?.size ?: 0L, ctl)
        if (written.size > 0L) {
            delete(srcClean, ctl)
        }
    }
}

/* ============================================================
 * 2. SAF (SD Card & USB OTG)
 * ============================================================ */
class SafTreeStorageAdapter(
    private val ctx: Context,
    override val provider: ProviderId,
    private val treeUriString: String,
) : StorageAdapter {
    private val rootDoc: DocumentFile? by lazy {
        DocumentFile.fromTreeUri(ctx, Uri.parse(treeUriString))
    }

    private fun walk(dir: DocumentFile, prefix: String, ctl: TaskControl?, out: MutableList<FileEntry>) {
        if (out.size >= 4000) return
        val children = dir.listFiles()
        for (child in children) {
            if (ctl?.aborted == true) throw EngineAbortException()
            val name = child.name ?: continue
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                walk(child, rel, ctl, out)
            } else if (child.isFile) {
                out += FileEntry(
                    provider = provider,
                    path = normRel(rel),
                    size = child.length(),
                    modifiedAt = child.lastModified(),
                    remoteId = child.uri.toString(),
                    previewUri = child.uri.toString(),
                    mime = child.type ?: mimeFromName(name),
                )
            }
        }
    }

    private fun findDoc(path: String, createParents: Boolean = false): DocumentFile? {
        var cur = rootDoc ?: return null
        val segs = normRel(path).split('/').filter { it.isNotBlank() }
        for ((i, seg) in segs.withIndex()) {
            val isLast = i == segs.lastIndex
            val next = cur.findFile(seg)
            if (next != null) {
                cur = next
            } else if (!isLast && createParents) {
                cur = cur.createDirectory(seg) ?: return null
            } else {
                return null
            }
        }
        return cur
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val clean = normRel(dir)
        val start = if (clean.isEmpty()) rootDoc else findDoc(clean)
        if (start == null || !start.isDirectory) return@flow
        val out = ArrayList<FileEntry>()
        walk(start, clean, ctl, out)
        for (e in out) {
            ctl?.checkpoint()
            emit(e)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        val doc = findDoc(clean) ?: return@withContext null
        if (!doc.isFile) return@withContext null
        FileEntry(
            provider = provider,
            path = clean,
            size = doc.length(),
            modifiedAt = doc.lastModified(),
            remoteId = doc.uri.toString(),
            previewUri = doc.uri.toString(),
            mime = doc.type ?: mimeFromName(doc.name.orEmpty()),
        )
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val doc = findDoc(normRel(path)) ?: throw IOException("Berkas ${provider.label} tidak ditemukan: $path")
        val input = ctx.contentResolver.openInputStream(doc.uri)
            ?: throw IOException("Tidak dapat membuka stream ${provider.label}: $path")
        streamInput(input, range, ctl).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            if (findDoc(clean) != null) throw IOException("Tujuan sudah ada di ${provider.label}: $clean")
            val name = baseName(clean)
            val parentPath = clean.substringBeforeLast('/', "")
            val parent = if (parentPath.isEmpty()) rootDoc else findDoc(parentPath, createParents = true)
            if (parent == null) throw IOException("Gagal membuat folder ${provider.label}: $parentPath")
            val doc = parent.createFile(mimeFromName(name), name)
                ?: throw IOException("Gagal membuat berkas di ${provider.label}: $name")
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                ctx.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    tmp.inputStream().use { inp -> inp.copyTo(out) }
                } ?: throw IOException("Gagal menulis berkas ke ${provider.label}: $name")
                FileEntry(
                    provider = provider,
                    path = clean,
                    size = tmp.length(),
                    modifiedAt = System.currentTimeMillis(),
                    remoteId = doc.uri.toString(),
                    previewUri = doc.uri.toString(),
                    mime = doc.type ?: mimeFromName(name),
                )
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val doc = findDoc(normRel(path)) ?: return@withContext
        if (!doc.delete()) throw IOException("Gagal menghapus berkas di ${provider.label}: $path")
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        if (stat(dst, ctl) != null) throw IOException("Tujuan sudah ada di ${provider.label}: $dst")
        val srcSize = stat(src, ctl)?.size ?: 0L
        write(dst, openRead(src, null, ctl), srcSize, ctl)
        delete(src, ctl)
    }
}

/* ============================================================
 * 3. TELEGRAM TDLIB (path: "channelId/subfolder/filename")
 * ============================================================ */
class TelegramStorageAdapter(
    private val ctx: Context,
    private val settings: SettingsStore,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.TELEGRAM
    private val metaCache = ConcurrentHashMap<String, CloudFile>()

    private fun parsePath(raw: String): Triple<Long, String, String> {
        val clean = normRel(raw)
        val first = clean.substringBefore('/')
        val chatId = first.toLongOrNull() ?: settings.cloudChatId
        val rest = if (first.toLongOrNull() != null && clean.contains('/')) clean.substringAfter('/') else clean
        val folder = rest.substringBeforeLast('/', "")
        val name = rest.substringAfterLast('/')
        return Triple(chatId, folder, name)
    }

    private fun makePath(chatId: Long, folder: String, name: String): String =
        normRel(listOf(chatId.toString(), folder.trim('/'), name).filter { it.isNotBlank() }.joinToString("/"))

    private fun toEntry(f: CloudFile): FileEntry {
        val path = makePath(f.chatId, f.folder, f.name)
        metaCache[path] = f
        return FileEntry(
            provider = ProviderId.TELEGRAM,
            path = path,
            size = f.sizeBytes,
            modifiedAt = f.dateMs,
            sha256 = f.sha256.takeIf { it.isNotBlank() },
            remoteId = "${f.chatId}:${f.messageId}:${f.fileId}",
            previewUri = f.localPath.takeIf { it.isNotBlank() && File(it).isFile }?.let { Uri.fromFile(File(it)).toString() },
            mime = f.mime,
            width = f.width,
            height = f.height,
            durationMs = f.durationSec * 1000L,
        )
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        if (!Graph.td.auth.value.ready) return@flow
        val clean = normRel(dir)
        val requestedChat = clean.substringBefore('/').toLongOrNull()
        val chatIds = if (requestedChat != null && requestedChat != 0L) {
            listOf(requestedChat)
        } else {
            val selfId = Graph.td.auth.value.selfChatId
            com.nexoracloud.app.data.tdlib.TelegramFolderFilter
                .canonicalizeChatIds(settings.readChatIds, selfId)
                .toList()
        }
        val subfolderFilter = if (requestedChat != null && clean.contains('/')) clean.substringAfter('/') else ""
        for (cid in chatIds) {
            ctl?.checkpoint()
            val files = runCatching { Graph.td.getChatHistory(cid, 500) }.getOrDefault(emptyList())
            for (f in files) {
                ctl?.checkpoint()
                val fNorm = normRel(f.folder)
                if (subfolderFilter.isNotEmpty() && fNorm != subfolderFilter && !fNorm.startsWith("$subfolderFilter/")) {
                    continue
                }
                emit(toEntry(f))
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        metaCache[clean]?.let { return@withContext toEntry(it) }
        val (chatId, _, _) = parsePath(clean)
        if (chatId == 0L || !Graph.td.auth.value.ready) return@withContext null
        val files = runCatching { Graph.td.getChatHistory(chatId, 500) }.getOrDefault(emptyList())
        for (f in files) {
            val e = toEntry(f)
            if (e.path == clean) return@withContext e
        }
        null
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val meta = metaCache[clean] ?: run {
            stat(clean, ctl)
            metaCache[clean]
        } ?: throw IOException("Berkas Telegram tidak ditemukan: $clean")
        val existing = meta.localPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
        val file = existing ?: File(Graph.td.downloadFile(meta.fileId, meta.name, meta.mime, false) { _, _ -> }.localPath)
        if (!file.isFile) throw IOException("Gagal mengunduh berkas Telegram: ${meta.name}")
        streamInput(FileInputStream(file), range, ctl).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val (chatId, folder, name) = parsePath(path)
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                val res = Graph.td.uploadFile(chatId, Uri.fromFile(tmp), name, folder) { _, _ -> }
                val finalPath = makePath(chatId, folder, name)
                val entry = FileEntry(
                    provider = ProviderId.TELEGRAM,
                    path = finalPath,
                    size = res.sizeBytes,
                    modifiedAt = System.currentTimeMillis(),
                    sha256 = res.sha256.takeIf { it.isNotBlank() },
                    remoteId = "$chatId:${res.messageId}:${res.fileId}",
                    mime = mimeFromName(name),
                )
                metaCache[finalPath] = CloudFile(
                    chatId = chatId,
                    messageId = res.messageId,
                    fileId = res.fileId,
                    name = name,
                    folder = folder,
                    mime = mimeFromName(name),
                    sizeBytes = res.sizeBytes,
                    dateMs = entry.modifiedAt,
                    sha256 = res.sha256,
                    width = 0,
                    height = 0,
                    durationSec = 0,
                    localPath = "",
                )
                entry
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        val meta = metaCache[clean] ?: run {
            stat(clean, ctl)
            metaCache[clean]
        } ?: return@withContext
        Graph.td.deleteMessages(meta.chatId, listOf(meta.messageId))
        metaCache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        if (stat(dst, ctl) != null) throw IOException("Tujuan Telegram sudah ada: $dst")
        val size = stat(src, ctl)?.size ?: 0L
        write(dst, openRead(src, null, ctl), size, ctl)
        delete(src, ctl)
    }
}

/* ============================================================
 * 4. GOOGLE DRIVE
 * ============================================================ */
class DriveStorageAdapter(
    private val ctx: Context,
    private val settings: SettingsStore,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.GDRIVE
    private val cache = ConcurrentHashMap<String, RemoteFile>()

    private fun pathOf(rf: RemoteFile): String =
        normRel(listOf(rf.folder.trim('/'), rf.name).filter { it.isNotBlank() }.joinToString("/"))

    private fun toEntry(rf: RemoteFile): FileEntry {
        val path = pathOf(rf)
        cache[path] = rf
        return FileEntry(
            provider = ProviderId.GDRIVE,
            path = path,
            size = rf.sizeBytes,
            modifiedAt = rf.dateMs,
            remoteId = rf.id,
            mime = rf.mime,
            width = rf.width,
            height = rf.height,
            durationMs = rf.durationMs,
        )
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val clean = normRel(dir)
        val files = GoogleAuthManager.withFreshDriveToken(settings) { tok -> DriveApi.listFiles(tok) }
        for (rf in files) {
            ctl?.checkpoint()
            val e = toEntry(rf)
            if (clean.isNotEmpty() && !e.path.startsWith("$clean/") && e.path != clean) continue
            emit(e)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        cache[clean]?.let { return@withContext toEntry(it) }
        val files = GoogleAuthManager.withFreshDriveToken(settings) { tok -> DriveApi.listFiles(tok) }
        var found: FileEntry? = null
        for (rf in files) {
            val e = toEntry(rf)
            if (e.path == clean) found = e
        }
        found
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val rf = cache[clean] ?: run {
            stat(clean, ctl)
            cache[clean]
        } ?: throw IOException("Berkas Drive tidak ditemukan: $clean")
        val tmp = File(ctx.cacheDir, "nx_drv_read_${System.nanoTime()}")
        try {
            GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                DriveApi.download(tok, rf.id, rf.mime, tmp, { _, _ -> }, ctx, rf.sizeBytes)
            }
            streamInput(FileInputStream(tmp), range, ctl).collect { emit(it) }
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            val name = baseName(clean)
            val folder = clean.substringBeforeLast('/', "")
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                val id = GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                    DriveApi.upload(ctx, tok, Uri.fromFile(tmp), name, mimeFromName(name), folder, tmp.length()) { _, _ -> }
                }
                val rf = RemoteFile("gdrive", id, name, folder, tmp.length(), mimeFromName(name), System.currentTimeMillis())
                cache[clean] = rf
                FileEntry(ProviderId.GDRIVE, clean, tmp.length(), rf.dateMs, remoteId = id, mime = rf.mime)
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        val rf = cache[clean] ?: run {
            stat(clean, ctl)
            cache[clean]
        } ?: return@withContext
        GoogleAuthManager.withFreshDriveToken(settings) { tok -> DriveApi.delete(tok, rf.id) }
        cache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        val rf = cache[src] ?: run {
            stat(src, ctl)
            cache[src]
        } ?: throw IOException("Berkas Drive tidak ditemukan: $src")
        val targetFolder = dst.substringBeforeLast('/', "")
        val newName = baseName(dst)
        GoogleAuthManager.withFreshDriveToken(settings) { tok ->
            DriveApi.moveFile(tok, rf.id, targetFolder, newName)
        }
        cache.remove(src)
        cache[dst] = rf.copy(folder = targetFolder, name = newName)
    }
}

/* ============================================================
 * 5. GITHUB
 * ============================================================ */
class GitHubStorageAdapter(
    private val ctx: Context,
    private val settings: SettingsStore,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.GITHUB
    private val cache = ConcurrentHashMap<String, RemoteFile>()

    private fun repo() = settings.str("gh_repo").trim()
    private fun branch() = settings.str("gh_branch", "main").ifBlank { "main" }
    private fun token() = settings.str("gh_token").trim()
    private fun api() = settings.str("gh_api", "https://api.github.com")

    private fun toEntry(rf: RemoteFile): FileEntry {
        val p = normRel(rf.id)
        cache[p] = rf
        return FileEntry(
            provider = ProviderId.GITHUB,
            path = p,
            size = rf.sizeBytes,
            modifiedAt = rf.dateMs,
            remoteId = rf.extra, // git blob sha
            mime = rf.mime,
        )
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val clean = normRel(dir)
        val files = GitHubApi.listFiles(repo(), branch(), token(), api())
        for (rf in files) {
            ctl?.checkpoint()
            val e = toEntry(rf)
            if (clean.isNotEmpty() && !e.path.startsWith("$clean/") && e.path != clean) continue
            emit(e)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        cache[clean]?.let { return@withContext toEntry(it) }
        val files = GitHubApi.listFiles(repo(), branch(), token(), api())
        var found: FileEntry? = null
        for (rf in files) {
            val e = toEntry(rf)
            if (e.path == clean) found = e
        }
        found
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val tmp = File(ctx.cacheDir, "nx_gh_read_${System.nanoTime()}")
        try {
            GitHubApi.download(repo(), branch(), token(), clean, tmp, api(), { _, _ -> }, ctx)
            streamInput(FileInputStream(tmp), range, ctl).collect { emit(it) }
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            val tmp = stageFlowToTemp(ctx, baseName(clean), data, ctl)
            try {
                val sha = GitHubApi.putFile(ctx, repo(), branch(), token(), clean, Uri.fromFile(tmp), "Backup Nexora: $clean", api())
                val rf = RemoteFile("github", clean, baseName(clean), clean.substringBeforeLast('/', ""), tmp.length(), mimeFromName(clean), System.currentTimeMillis(), sha)
                cache[clean] = rf
                FileEntry(ProviderId.GITHUB, clean, tmp.length(), rf.dateMs, remoteId = sha, mime = rf.mime)
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        val rf = cache[clean] ?: run {
            stat(clean, ctl)
            cache[clean]
        } ?: return@withContext
        GitHubApi.delete(repo(), branch(), token(), clean, rf.extra, api())
        cache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        if (stat(dst, ctl) != null) throw IOException("Tujuan GitHub sudah ada: $dst")
        val size = stat(src, ctl)?.size ?: 0L
        write(dst, openRead(src, null, ctl), size, ctl)
        delete(src, ctl)
    }
}

/* ============================================================
 * 6. WEBDAV
 * ============================================================ */
class WebDavStorageAdapter(
    private val ctx: Context,
    private val settings: SettingsStore,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.WEBDAV
    private val cache = ConcurrentHashMap<String, RemoteFile>()

    private fun url() = settings.str("webdav_url").trim()
    private fun user() = settings.str("webdav_user").trim()
    private fun pass() = settings.str("webdav_pass")

    private fun toEntry(rf: RemoteFile): FileEntry {
        val p = normRel(rf.id)
        cache[p] = rf
        return FileEntry(
            provider = ProviderId.WEBDAV,
            path = p,
            size = rf.sizeBytes,
            modifiedAt = rf.dateMs,
            remoteId = rf.id,
            mime = rf.mime,
        )
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val clean = normRel(dir)
        val files = WebDavApi.listFiles(url(), user(), pass(), clean)
        for (rf in files) {
            ctl?.checkpoint()
            emit(toEntry(rf))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        cache[clean]?.let { return@withContext toEntry(it) }
        val parent = clean.substringBeforeLast('/', "")
        val files = runCatching { WebDavApi.listFiles(url(), user(), pass(), parent) }.getOrDefault(emptyList())
        var found: FileEntry? = null
        for (rf in files) {
            val e = toEntry(rf)
            if (e.path == clean) found = e
        }
        found
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val tmp = File(ctx.cacheDir, "nx_dav_read_${System.nanoTime()}")
        try {
            WebDavApi.download(url(), user(), pass(), clean, tmp, { _, _ -> }, ctx)
            streamInput(FileInputStream(tmp), range, ctl).collect { emit(it) }
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            val name = baseName(clean)
            val folder = clean.substringBeforeLast('/', "")
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                val rel = WebDavApi.upload(ctx, url(), user(), pass(), Uri.fromFile(tmp), name, mimeFromName(name), folder, tmp.length()) { _, _ -> }
                val norm = normRel(rel)
                val rf = RemoteFile("webdav", norm, name, folder, tmp.length(), mimeFromName(name), System.currentTimeMillis())
                cache[norm] = rf
                FileEntry(ProviderId.WEBDAV, norm, tmp.length(), rf.dateMs, remoteId = norm, mime = rf.mime)
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        WebDavApi.delete(url(), user(), pass(), clean)
        cache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        WebDavApi.move(url(), user(), pass(), src, dst)
        val old = cache.remove(src)
        if (old != null) cache[dst] = old.copy(id = dst, name = baseName(dst), folder = dst.substringBeforeLast('/', ""))
    }
}

/* ============================================================
 * 7. FTP / FTPS / SFTP
 * ============================================================ */
class FtpStorageAdapter(
    private val ctx: Context,
    private val settings: SettingsStore,
) : StorageAdapter {
    override val provider: ProviderId = ProviderId.FTP
    private val cache = ConcurrentHashMap<String, RemoteFile>()

    private fun cfg(rootOverride: String? = null): FtpConfig {
        val base = FtpConfig.fromSettings(settings)
        return if (rootOverride != null) base.copy(rootDir = rootOverride) else base
    }

    private fun remoteAbsPath(rel: String): String {
        val baseRoot = FtpConfig.fromSettings(settings).rootDir.trim().trim('/')
        return "/" + listOf(baseRoot, normRel(rel)).filter { it.isNotBlank() }.joinToString("/")
    }

    private fun toEntry(rf: RemoteFile): FileEntry {
        val baseRoot = FtpConfig.fromSettings(settings).rootDir.trim().trim('/')
        val cleanRel = normRel(rf.id.trimStart('/').removePrefix(baseRoot).trim('/'))
        cache[cleanRel] = rf
        return FileEntry(
            provider = ProviderId.FTP,
            path = cleanRel,
            size = rf.sizeBytes,
            modifiedAt = rf.dateMs,
            remoteId = rf.id,
            mime = rf.mime,
        )
    }

    override fun list(dir: String, ctl: TaskControl?): Flow<FileEntry> = flow {
        val clean = normRel(dir)
        val files = NexoraNetBridge.listFiles(cfg())
        for (rf in files) {
            ctl?.checkpoint()
            val e = toEntry(rf)
            if (clean.isNotEmpty() && !e.path.startsWith("$clean/") && e.path != clean) continue
            emit(e)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stat(path: String, ctl: TaskControl?): FileEntry? = withContext(Dispatchers.IO) {
        ctl?.checkpoint()
        val clean = normRel(path)
        cache[clean]?.let { return@withContext toEntry(it) }
        val files = NexoraNetBridge.listFiles(cfg())
        var found: FileEntry? = null
        for (rf in files) {
            val e = toEntry(rf)
            if (e.path == clean) found = e
        }
        found
    }

    override fun openRead(path: String, range: ReadRange?, ctl: TaskControl?): Flow<ByteArray> = flow {
        val clean = normRel(path)
        val abs = cache[clean]?.id ?: remoteAbsPath(clean)
        val tmp = File(ctx.cacheDir, "nx_ftp_read_${System.nanoTime()}")
        try {
            NexoraNetBridge.download(cfg(), abs, tmp, { _, _ -> })
            streamInput(FileInputStream(tmp), range, ctl).collect { emit(it) }
        } finally {
            tmp.delete()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl?): FileEntry =
        withContext(Dispatchers.IO) {
            val clean = normRel(path)
            val name = baseName(clean)
            val subfolder = clean.substringBeforeLast('/', "")
            val tmp = stageFlowToTemp(ctx, name, data, ctl)
            try {
                val abs = NexoraNetBridge.upload(ctx, cfg(), Uri.fromFile(tmp), name, subfolder, tmp.length()) { _, _ -> }
                val rf = RemoteFile("ftp", abs, name, subfolder, tmp.length(), mimeFromName(name), System.currentTimeMillis())
                cache[clean] = rf
                FileEntry(ProviderId.FTP, clean, tmp.length(), rf.dateMs, remoteId = abs, mime = rf.mime)
            } finally {
                tmp.delete()
            }
        }

    override suspend fun delete(path: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val clean = normRel(path)
        val abs = cache[clean]?.id ?: remoteAbsPath(clean)
        NexoraNetBridge.delete(cfg(), abs)
        cache.remove(clean)
    }

    override suspend fun move(from: String, to: String, ctl: TaskControl?): Unit = withContext(Dispatchers.IO) {
        val src = normRel(from)
        val dst = normRel(to)
        val srcAbs = cache[src]?.id ?: remoteAbsPath(src)
        val dstAbs = remoteAbsPath(dst)
        NexoraNetBridge.move(cfg(), srcAbs, dstAbs)
        val old = cache.remove(src)
        if (old != null) cache[dst] = old.copy(id = dstAbs, name = baseName(dst), folder = dst.substringBeforeLast('/', ""))
    }
}

/* ============================================================
 * Factory & status helpers
 * ============================================================ */

fun isProviderReady(ctx: Context, settings: SettingsStore, provider: ProviderId): Boolean {
    EngineStore.ensureInit(ctx)
    return when (provider) {
        ProviderId.LOCAL -> true
        ProviderId.SDCARD -> !EngineStore.safUris.value[ProviderId.SDCARD].isNullOrBlank()
        ProviderId.USB -> !EngineStore.safUris.value[ProviderId.USB].isNullOrBlank()
        ProviderId.TELEGRAM -> Graph.td.auth.value.ready
        ProviderId.GDRIVE -> settings.str("gdrive_token").isNotBlank() || settings.str("google_refresh_token").isNotBlank() || settings.str("gdrive_refresh_token").isNotBlank()
        ProviderId.GITHUB -> settings.str("gh_repo").contains('/') && settings.str("gh_token").isNotBlank()
        ProviderId.WEBDAV -> settings.str("webdav_url").isNotBlank() && settings.str("webdav_user").isNotBlank() && settings.str("webdav_pass").isNotBlank()
        ProviderId.FTP -> FtpConfig.fromSettings(settings).isConfigured
    }
}

fun buildActiveAdapters(ctx: Context, settings: SettingsStore): AdapterMap {
    EngineStore.ensureInit(ctx)
    val map = LinkedHashMap<ProviderId, StorageAdapter>()
    map[ProviderId.LOCAL] = LocalMediaStorageAdapter(ctx)
    EngineStore.safUris.value[ProviderId.SDCARD]?.takeIf { it.isNotBlank() }?.let {
        map[ProviderId.SDCARD] = SafTreeStorageAdapter(ctx, ProviderId.SDCARD, it)
    }
    EngineStore.safUris.value[ProviderId.USB]?.takeIf { it.isNotBlank() }?.let {
        map[ProviderId.USB] = SafTreeStorageAdapter(ctx, ProviderId.USB, it)
    }
    if (isProviderReady(ctx, settings, ProviderId.TELEGRAM)) {
        map[ProviderId.TELEGRAM] = TelegramStorageAdapter(ctx, settings)
    }
    if (isProviderReady(ctx, settings, ProviderId.GDRIVE)) {
        map[ProviderId.GDRIVE] = DriveStorageAdapter(ctx, settings)
    }
    if (isProviderReady(ctx, settings, ProviderId.GITHUB)) {
        map[ProviderId.GITHUB] = GitHubStorageAdapter(ctx, settings)
    }
    if (isProviderReady(ctx, settings, ProviderId.WEBDAV)) {
        map[ProviderId.WEBDAV] = WebDavStorageAdapter(ctx, settings)
    }
    if (isProviderReady(ctx, settings, ProviderId.FTP)) {
        map[ProviderId.FTP] = FtpStorageAdapter(ctx, settings)
    }
    return map
}
