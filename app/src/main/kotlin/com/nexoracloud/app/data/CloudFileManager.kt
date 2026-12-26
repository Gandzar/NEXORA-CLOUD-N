package com.nexoracloud.app.data

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class CloudFolderTarget(
    val source: GallerySource,
    val folder: String,
)

data class BatchOpResult(
    val succeeded: Int = 0,
    val failed: Int = 0,
    val updatedItems: List<CloudMediaItem> = emptyList(),
    val consentIntentSender: IntentSender? = null,
    val errors: List<String> = emptyList(),
)

/**
 * Mesin pengelolaan terpadu lintas perangkat & multi-select untuk Folder, File, dan Media
 * baik pada 7 provider Cloud, MediaStore Lokal, maupun transfer dua arah dengan Channel Pribadi.
 */
object CloudFileManager {

    fun buildBatchTargetNames(originals: List<String>, inputPattern: String, preserveExtension: Boolean): List<String> {
        val cleanInput = DeviceTagManager.sanitizeSegment(inputPattern)
        if (originals.isEmpty() || cleanInput.isBlank()) return originals
        if (originals.size == 1) {
            val orig = originals.first()
            if (!preserveExtension) return listOf(cleanInput)
            val dot = orig.lastIndexOf('.')
            val origExt = if (dot > 0) orig.substring(dot) else ""
            return if (origExt.isNotEmpty() && !cleanInput.contains('.')) {
                listOf("$cleanInput$origExt")
            } else {
                listOf(cleanInput)
            }
        }
        return originals.mapIndexed { idx, orig ->
            val num = String.format(Locale.US, "%02d", idx + 1)
            val dot = if (preserveExtension) orig.lastIndexOf('.') else -1
            val base = if (dot > 0) orig.substring(0, dot) else orig
            val ext = if (dot > 0) orig.substring(dot) else ""
            val resolvedBase = if (cleanInput.contains("{name}")) {
                cleanInput.replace("{name}", base)
            } else {
                "${cleanInput}_$num"
            }
            "$resolvedBase$ext"
        }
    }

    private fun joinPath(folder: String, name: String): String =
        listOf(folder.trim('/'), name.trim('/')).filter { it.isNotEmpty() }.joinToString("/")

    private fun replaceLeafFolder(fullFolder: String, newLeaf: String): String {
        val cleanLeaf = DeviceTagManager.sanitizeSegment(newLeaf)
        if (cleanLeaf.isBlank()) return fullFolder
        val parent = fullFolder.trim('/').substringBeforeLast('/', "")
        return if (parent.isEmpty()) cleanLeaf else "$parent/$cleanLeaf"
    }

    // ------------------------------------------------------------------ Cloud Items

    suspend fun renameCloudItems(
        ctx: Context,
        settings: SettingsStore,
        items: List<CloudMediaItem>,
        newNameOrPrefix: String,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchOpResult()
        val targetNames = buildBatchTargetNames(items.map { it.name }, newNameOrPrefix, preserveExtension = true)
        var ok = 0
        var fail = 0
        val updated = ArrayList<CloudMediaItem>()
        val errs = ArrayList<String>()

        for ((idx, item) in items.withIndex()) {
            val nextName = targetNames[idx]
            if (nextName == item.name) {
                updated += item
                ok++
                continue
            }
            runCatching {
                executeSingleCloudMoveOrCopy(
                    ctx = ctx,
                    settings = settings,
                    item = item,
                    targetFolder = item.folder,
                    targetName = nextName,
                    isCopy = false,
                )
            }.onSuccess { resItem ->
                ok++
                updated += resItem
            }.onFailure { e ->
                fail++
                errs += "${item.name}: ${e.message ?: "gagal"}"
            }
        }
        BatchOpResult(ok, fail, updated, errors = errs)
    }

    suspend fun moveOrCopyCloudItems(
        ctx: Context,
        settings: SettingsStore,
        items: List<CloudMediaItem>,
        targetFolder: String,
        isCopy: Boolean,
        targetChatId: Long? = null,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchOpResult()
        val cleanTarget = DeviceTagManager.joinFolder(targetFolder)
        var ok = 0
        var fail = 0
        val updated = ArrayList<CloudMediaItem>()
        val errs = ArrayList<String>()

        for (item in items) {
            runCatching {
                executeSingleCloudMoveOrCopy(
                    ctx = ctx,
                    settings = settings,
                    item = item,
                    targetFolder = cleanTarget,
                    targetName = item.name,
                    isCopy = isCopy,
                    targetChatId = targetChatId,
                )
            }.onSuccess { resItem ->
                ok++
                updated += resItem
            }.onFailure { e ->
                fail++
                errs += "${item.name}: ${e.message ?: "gagal"}"
            }
        }
        BatchOpResult(ok, fail, updated, errors = errs)
    }

    suspend fun deleteCloudItems(
        ctx: Context,
        settings: SettingsStore,
        items: List<CloudMediaItem>,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()
        for (item in items) {
            runCatching {
                CloudGalleryStore.deleteItem(ctx, settings, item)
            }.onSuccess {
                ok++
            }.onFailure { e ->
                fail++
                errs += "${item.name}: ${e.message ?: "gagal"}"
            }
        }
        BatchOpResult(ok, fail, errors = errs)
    }

    private suspend fun executeSingleCloudMoveOrCopy(
        ctx: Context,
        settings: SettingsStore,
        item: CloudMediaItem,
        targetFolder: String,
        targetName: String,
        isCopy: Boolean,
        targetChatId: Long? = null,
    ): CloudMediaItem {
        val cleanFolder = DeviceTagManager.joinFolder(targetFolder)
        val cleanName = targetName.trim().ifBlank { item.name }
        val newItem: CloudMediaItem = when (item.source) {
            GallerySource.GOOGLE_DRIVE -> {
                val newId = GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                    if (isCopy) {
                        DriveApi.copyFile(tok, item.id, cleanFolder, cleanName)
                    } else {
                        DriveApi.moveFile(tok, item.id, cleanFolder, cleanName)
                        item.id
                    }
                }
                item.copy(
                    id = newId.ifBlank { item.id },
                    name = cleanName,
                    folder = cleanFolder.ifBlank { "Root" },
                    mime = mimeFromName(cleanName),
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.WEBDAV -> {
                val baseUrl = settings.str("webdav_url")
                val user = settings.str("webdav_user")
                val pass = settings.str("webdav_pass")
                val newRel = joinPath(cleanFolder, cleanName)
                if (isCopy) {
                    val copiedViaDav = runCatching { WebDavApi.copy(baseUrl, user, pass, item.id, newRel) }.isSuccess
                    if (!copiedViaDav) {
                        val tmp = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                        WebDavApi.upload(
                            ctx = ctx,
                            baseUrl = baseUrl,
                            user = user,
                            pass = pass,
                            uri = Uri.fromFile(tmp),
                            name = cleanName,
                            folder = cleanFolder,
                            mime = item.mime,
                            size = tmp.length(),
                            onProgress = { _, _ -> },
                        )
                    }
                } else {
                    WebDavApi.move(baseUrl, user, pass, item.id, newRel)
                }
                item.copy(
                    id = newRel,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { "NexoraCloud" },
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.FTP_SFTP -> {
                val cfg = FtpConfig.fromSettings(settings)
                val destPath = "/" + joinPath(cleanFolder, cleanName)
                if (isCopy) {
                    val tmp = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                    NexoraNetBridge.upload(
                        ctx = ctx,
                        cfg = cfg,
                        uri = Uri.fromFile(tmp),
                        name = cleanName,
                        targetSubfolder = cleanFolder.trim('/'),
                        size = tmp.length(),
                        onProgress = { _, _ -> },
                    )
                } else {
                    NexoraNetBridge.move(cfg, item.id, destPath)
                }
                item.copy(
                    id = destPath,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { cfg.rootDir },
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.DROPBOX -> {
                val targetPath = "/" + joinPath(cleanFolder, cleanName)
                val finalPath = DropboxAuthManager.withFreshToken(settings) { tok ->
                    if (isCopy) DropboxApi.copy(tok, item.id, targetPath)
                    else DropboxApi.moveOrRename(tok, item.id, targetPath)
                }
                item.copy(
                    id = finalPath,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { "NexoraCloud" },
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.GITHUB -> {
                val repo = settings.str("gh_repo")
                val branch = settings.str("gh_branch", "main").ifEmpty { "main" }
                val token = settings.str("gh_token")
                val destPath = joinPath(cleanFolder, cleanName)
                val tmp = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                val newSha = GitHubApi.putFile(
                    ctx = ctx,
                    repo = repo,
                    branch = branch,
                    token = token,
                    path = destPath,
                    uri = Uri.fromFile(tmp),
                    message = if (isCopy) "Salin $cleanName via Nexora" else "Pindah/Ubah nama $cleanName via Nexora",
                )
                if (!isCopy && destPath != item.id && item.sha.isNotBlank()) {
                    runCatching { GitHubApi.delete(repo, branch, token, item.id, item.sha) }
                }
                item.copy(
                    id = destPath,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { repo.substringAfter('/') },
                    sha = newSha.ifBlank { item.sha },
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.S3 -> {
                val cfg = S3Config.fromSettings(settings)
                val tmp = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                val newKey = S3Api.upload(
                    ctx = ctx,
                    cfg = cfg,
                    uri = Uri.fromFile(tmp),
                    name = cleanName,
                    targetFolder = cleanFolder,
                    mime = item.mime,
                    size = tmp.length(),
                    onProgress = { _, _ -> },
                )
                if (!isCopy && newKey != item.id) {
                    runCatching { S3Api.delete(cfg, item.id) }
                }
                item.copy(
                    id = newKey,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { cfg.bucket },
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.TELEGRAM -> {
                val tmp = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                val dstChat = targetChatId ?: item.chatId
                val up = Graph.td.uploadFile(
                    chatId = dstChat,
                    uri = Uri.fromFile(tmp),
                    fileName = cleanName,
                    folder = cleanFolder,
                    onProgress = { _, _ -> },
                )
                if (!isCopy && item.messageId != 0L) {
                    runCatching { Graph.td.deleteMessages(item.chatId, listOf(item.messageId)) }
                }
                val newId = "$dstChat:${up.messageId}"
                item.copy(
                    id = newId,
                    name = cleanName,
                    folder = cleanFolder.ifBlank { item.originChatTitle.ifBlank { "Telegram" } },
                    sha = up.sha256,
                    chatId = dstChat,
                    messageId = up.messageId,
                    fileId = up.fileId,
                    localPath = tmp.absolutePath,
                    dateMs = System.currentTimeMillis(),
                )
            }

            GallerySource.LOCAL -> item
        }

        withContext(Dispatchers.Main) {
            if (isCopy) {
                CloudGalleryStore.addOrUpdateItem(item.source, newItem)
            } else {
                CloudGalleryStore.applyItemReplacement(item.source, item.id, newItem)
                Graph.privateChannels.updateCloudReference(
                    source = item.source,
                    oldRemoteId = item.id,
                    newRemoteId = newItem.id,
                    newName = newItem.name,
                    newFolder = newItem.folder,
                    newChatId = newItem.chatId,
                    newMessageId = newItem.messageId,
                    newFileId = newItem.fileId,
                )
            }
        }
        runCatching { Graph.indexDb.upsertCloudItems(newItem.source, listOf(newItem)) }
        return newItem
    }

    // ------------------------------------------------------------------ Cloud Folders (Batch)

    private fun itemsUnderFolder(source: GallerySource, folder: String): List<CloudMediaItem> {
        val all = CloudGalleryStore.stateOf(source).items
        val clean = folder.trim('/')
        return all.filter {
            val f = it.folder.trim('/')
            f.equals(clean, ignoreCase = true) || f.startsWith("$clean/", ignoreCase = true)
        }
    }

    suspend fun renameCloudFolders(
        ctx: Context,
        settings: SettingsStore,
        folders: List<CloudFolderTarget>,
        newNameOrPrefix: String,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext BatchOpResult()
        val leafNames = folders.map { it.folder.trim('/').substringAfterLast('/', it.folder) }
        val targetLeaves = buildBatchTargetNames(leafNames, newNameOrPrefix, preserveExtension = false)

        var ok = 0
        var fail = 0
        val updated = ArrayList<CloudMediaItem>()
        val errs = ArrayList<String>()

        folders.forEachIndexed { idx, target ->
            val oldPrefix = target.folder.trim('/')
            val newBase = replaceLeafFolder(oldPrefix, targetLeaves[idx])
            val children = itemsUnderFolder(target.source, oldPrefix)
            for (item in children) {
                val fClean = item.folder.trim('/')
                val suffix = fClean.removePrefix(oldPrefix).trim('/')
                val nextFolder = DeviceTagManager.joinFolder(newBase, suffix)
                runCatching {
                    executeSingleCloudMoveOrCopy(
                        ctx = ctx,
                        settings = settings,
                        item = item,
                        targetFolder = nextFolder,
                        targetName = item.name,
                        isCopy = false,
                    )
                }.onSuccess {
                    ok++
                    updated += it
                }.onFailure { e ->
                    fail++
                    errs += "${item.name}: ${e.message ?: "gagal"}"
                }
            }
        }
        BatchOpResult(ok, fail, updated, errors = errs)
    }

    suspend fun moveOrCopyCloudFolders(
        ctx: Context,
        settings: SettingsStore,
        folders: List<CloudFolderTarget>,
        targetParentFolder: String,
        isCopy: Boolean,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext BatchOpResult()
        val parentClean = DeviceTagManager.joinFolder(targetParentFolder)
        var ok = 0
        var fail = 0
        val updated = ArrayList<CloudMediaItem>()
        val errs = ArrayList<String>()

        for (target in folders) {
            val oldPrefix = target.folder.trim('/')
            val leaf = oldPrefix.substringAfterLast('/', oldPrefix)
            val newBase = DeviceTagManager.joinFolder(parentClean, leaf)
            val children = itemsUnderFolder(target.source, oldPrefix)
            for (item in children) {
                val fClean = item.folder.trim('/')
                val suffix = fClean.removePrefix(oldPrefix).trim('/')
                val nextFolder = DeviceTagManager.joinFolder(newBase, suffix)
                runCatching {
                    executeSingleCloudMoveOrCopy(
                        ctx = ctx,
                        settings = settings,
                        item = item,
                        targetFolder = nextFolder,
                        targetName = item.name,
                        isCopy = isCopy,
                    )
                }.onSuccess {
                    ok++
                    updated += it
                }.onFailure { e ->
                    fail++
                    errs += "${item.name}: ${e.message ?: "gagal"}"
                }
            }
        }
        BatchOpResult(ok, fail, updated, errors = errs)
    }

    suspend fun deleteCloudFolders(
        ctx: Context,
        settings: SettingsStore,
        folders: List<CloudFolderTarget>,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        val allItems = folders.flatMap { itemsUnderFolder(it.source, it.folder) }.distinctBy { "${it.source.name}:${it.id}" }
        deleteCloudItems(ctx, settings, allItems)
    }

    // ------------------------------------------------------------------ Local MediaStore File & Folder Ops

    suspend fun renameLocalItems(
        ctx: Context,
        items: List<MediaItem>,
        newNameOrPrefix: String,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchOpResult()
        val targetNames = buildBatchTargetNames(items.map { it.name }, newNameOrPrefix, preserveExtension = true)
        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()
        val resolver = ctx.contentResolver

        for ((idx, item) in items.withIndex()) {
            val nextName = targetNames[idx]
            try {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, nextName)
                }
                val rows = resolver.update(item.uri, cv, null, null)
                if (rows > 0) ok++ else {
                    fail++
                    errs += "${item.name}: sistem menolak ubah nama"
                }
            } catch (sec: SecurityException) {
                val rest = items.drop(idx)
                val sender = when {
                    Build.VERSION.SDK_INT >= 30 -> MediaStore.createWriteRequest(resolver, rest.map { it.uri }).intentSender
                    Build.VERSION.SDK_INT == 29 && sec is RecoverableSecurityException -> sec.userAction.actionIntent.intentSender
                    else -> null
                }
                if (sender != null) {
                    return@withContext BatchOpResult(ok, fail, consentIntentSender = sender, errors = errs)
                }
                fail++
                errs += "${item.name}: akses ditolak"
            } catch (e: Exception) {
                fail++
                errs += "${item.name}: ${e.message ?: "gagal"}"
            }
        }
        BatchOpResult(ok, fail, errors = errs)
    }

    suspend fun moveOrCopyLocalItems(
        ctx: Context,
        items: List<MediaItem>,
        targetSubfolder: String,
        isCopy: Boolean,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchOpResult()
        val cleanSub = DeviceTagManager.joinFolder(targetSubfolder).ifBlank { "Nexora" }
        val relPath = "${Environment.DIRECTORY_PICTURES}/$cleanSub/"
        val resolver = ctx.contentResolver
        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()

        for ((idx, item) in items.withIndex()) {
            if (!isCopy) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val cv = ContentValues().apply {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                        }
                        if (resolver.update(item.uri, cv, null, null) > 0) ok++ else {
                            fail++
                            errs += "${item.name}: gagal dipindah"
                        }
                    } else {
                        fail++
                        errs += "${item.name}: pindah folder MediaStore butuh Android 10+"
                    }
                } catch (sec: SecurityException) {
                    val rest = items.drop(idx)
                    val sender = when {
                        Build.VERSION.SDK_INT >= 30 -> MediaStore.createWriteRequest(resolver, rest.map { it.uri }).intentSender
                        Build.VERSION.SDK_INT == 29 && sec is RecoverableSecurityException -> sec.userAction.actionIntent.intentSender
                        else -> null
                    }
                    if (sender != null) {
                        return@withContext BatchOpResult(ok, fail, consentIntentSender = sender, errors = errs)
                    }
                    fail++
                    errs += "${item.name}: akses ditolak"
                } catch (e: Exception) {
                    fail++
                    errs += "${item.name}: ${e.message ?: "gagal"}"
                }
            } else {
                var inserted: Uri? = null
                try {
                    val collection = when {
                        item.isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        item.mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    }
                    val targetRel = if (collection == MediaStore.Downloads.EXTERNAL_CONTENT_URI) {
                        "${Environment.DIRECTORY_DOWNLOADS}/$cleanSub/"
                    } else relPath
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, item.mime.ifBlank { mimeFromName(item.name) })
                        if (Build.VERSION.SDK_INT >= 29) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, targetRel)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val uri = resolver.insert(collection, cv) ?: error("Gagal membuat berkas tujuan")
                    inserted = uri
                    resolver.openInputStream(item.uri)?.use { inp ->
                        resolver.openOutputStream(uri)?.use { out ->
                            inp.copyTo(out, 64 * 1024)
                        } ?: error("Output stream null")
                    } ?: error("Input stream null")
                    if (Build.VERSION.SDK_INT >= 29) {
                        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    }
                    ok++
                } catch (e: Exception) {
                    inserted?.let { runCatching { resolver.delete(it, null, null) } }
                    fail++
                    errs += "${item.name}: ${e.message ?: "gagal"}"
                }
            }
        }
        BatchOpResult(ok, fail, errors = errs)
    }

    suspend fun deleteLocalItems(
        ctx: Context,
        items: List<MediaItem>,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchOpResult()
        val resolver = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 30) {
            val sender = MediaStore.createTrashRequest(resolver, items.map { it.uri }, true).intentSender
            return@withContext BatchOpResult(succeeded = 0, consentIntentSender = sender)
        }
        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()
        for (item in items) {
            runCatching {
                if (resolver.delete(item.uri, null, null) > 0) ok++ else {
                    fail++
                    errs += "${item.name}: tidak ditemukan"
                }
            }.onFailure { e ->
                fail++
                errs += "${item.name}: ${e.message ?: "gagal"}"
            }
        }
        BatchOpResult(ok, fail, errors = errs)
    }

    suspend fun operateLocalBuckets(
        ctx: Context,
        allMedia: List<MediaItem>,
        buckets: List<String>,
        targetNameOrPrefix: String,
        isRename: Boolean,
        isCopy: Boolean,
        isDelete: Boolean = false,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        val bucketSet = buckets.toSet()
        val matching = allMedia.filter { it.bucket in bucketSet }
        if (matching.isEmpty()) return@withContext BatchOpResult(errors = listOf("Folder lokal kosong"))
        if (isDelete) return@withContext deleteLocalItems(ctx, matching)

        if (isRename && buckets.size == 1) {
            val clean = DeviceTagManager.sanitizeSegment(targetNameOrPrefix)
            return@withContext moveOrCopyLocalItems(ctx, matching, clean, isCopy = false)
        }

        val targetLeafs = buildBatchTargetNames(buckets, targetNameOrPrefix, preserveExtension = false)
        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()
        for ((idx, bucket) in buckets.withIndex()) {
            val sub = if (isRename) targetLeafs[idx] else DeviceTagManager.joinFolder(targetNameOrPrefix, bucket)
            val batch = allMedia.filter { it.bucket == bucket }
            val res = moveOrCopyLocalItems(ctx, batch, sub, isCopy = isCopy)
            ok += res.succeeded
            fail += res.failed
            errs += res.errors
            if (res.consentIntentSender != null) {
                return@withContext BatchOpResult(ok, fail, consentIntentSender = res.consentIntentSender, errors = errs)
            }
        }
        BatchOpResult(ok, fail, errors = errs)
    }

    // ------------------------------------------------------------------ Bridge Folder HP <-> Channel Pribadi

    suspend fun transferCloudItemsToChannel(
        ctx: Context,
        settings: SettingsStore,
        items: List<CloudMediaItem>,
        channelId: String,
        isMove: Boolean,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        val channel = Graph.privateChannels.channelById(channelId)
            ?: return@withContext BatchOpResult(failed = items.size, errors = listOf("Channel Pribadi tidak ditemukan"))
        val safeChannelFolder = "Channels/${DeviceTagManager.sanitizeSegment(channel.name).ifBlank { "Pribadi" }}"
        val activeTag = DeviceTagManager.activeDeviceName(ctx, settings)

        val moveRes = moveOrCopyCloudItems(
            ctx = ctx,
            settings = settings,
            items = items,
            targetFolder = safeChannelFolder,
            isCopy = !isMove,
            targetChatId = channel.telegramChatId,
        )
        if (moveRes.updatedItems.isNotEmpty()) {
            Graph.privateChannels.addCloudItems(
                channelId = channelId,
                items = moveRes.updatedItems,
                originDeviceTag = activeTag,
            )
        }
        moveRes
    }

    suspend fun transferCloudFoldersToChannel(
        ctx: Context,
        settings: SettingsStore,
        folders: List<CloudFolderTarget>,
        channelId: String,
        isMove: Boolean,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        val items = folders.flatMap { itemsUnderFolder(it.source, it.folder) }
            .distinctBy { "${it.source.name}:${it.id}" }
        transferCloudItemsToChannel(ctx, settings, items, channelId, isMove)
    }

    fun addLocalItemsToChannel(
        ctx: Context,
        settings: SettingsStore,
        items: List<MediaItem>,
        channelId: String,
    ): Int {
        val tag = DeviceTagManager.activeDeviceName(ctx, settings)
        return Graph.privateChannels.addLocalItems(channelId, items, tag).size
    }

    suspend fun transferChannelEntriesToDeviceFolder(
        ctx: Context,
        settings: SettingsStore,
        entries: List<PrivateChannelEntry>,
        deviceFolder: String,
        allLocalMedia: List<MediaItem>,
        isMove: Boolean,
    ): BatchOpResult = withContext(Dispatchers.IO) {
        val cloudEntries = entries.mapNotNull { e -> e.toCloudMediaItemOrNull()?.let { e to it } }
        val localEntries = entries.filter { it.source == GallerySource.LOCAL && it.localUri.isNotBlank() }

        var ok = 0
        var fail = 0
        val errs = ArrayList<String>()
        var consent: IntentSender? = null
        val movedEntryIds = ArrayList<String>()

        if (cloudEntries.isNotEmpty()) {
            val res = moveOrCopyCloudItems(
                ctx = ctx,
                settings = settings,
                items = cloudEntries.map { it.second },
                targetFolder = deviceFolder,
                isCopy = !isMove,
            )
            ok += res.succeeded
            fail += res.failed
            errs += res.errors
            if (isMove && res.succeeded > 0 && res.failed == 0) {
                movedEntryIds += cloudEntries.map { it.first.id }
            }
        }

        if (localEntries.isNotEmpty()) {
            val localByUri = allLocalMedia.associateBy { it.uri.toString() }
            val matchedMedia = localEntries.mapNotNull { localByUri[it.localUri] }
            if (matchedMedia.isNotEmpty()) {
                val res = moveOrCopyLocalItems(
                    ctx = ctx,
                    items = matchedMedia,
                    targetSubfolder = deviceFolder,
                    isCopy = !isMove,
                )
                ok += res.succeeded
                fail += res.failed
                errs += res.errors
                consent = res.consentIntentSender
                if (isMove && res.succeeded > 0 && res.failed == 0 && consent == null) {
                    movedEntryIds += localEntries.map { it.id }
                }
            }
        }

        // Untuk catatan teks atau entri lokal tanpa berkas fisik, pindahkan/salin referensi atau beri info jelas
        val noteCount = entries.count { it.kind == ChannelEntryKind.NOTE }
        if (noteCount > 0 && cloudEntries.isEmpty() && localEntries.isEmpty()) {
            errs += "Catatan teks hanya tersimpan di Channel Pribadi (gunakan Pindah ke Channel lain)."
            fail += noteCount
        }

        if (movedEntryIds.isNotEmpty()) {
            Graph.privateChannels.deleteEntries(movedEntryIds)
        }
        BatchOpResult(ok, fail, consentIntentSender = consent, errors = errs)
    }
}
