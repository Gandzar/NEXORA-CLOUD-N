package com.nexoracloud.app.ai

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nexoracloud.app.data.SettingsStore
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
import com.nexoracloud.app.data.engines.EngineStore
import com.nexoracloud.app.util.mimeFromName
import com.nexoracloud.engine.ActionError
import com.nexoracloud.engine.AiMode
import com.nexoracloud.engine.AiProvider
import com.nexoracloud.engine.AiProviderConfig
import com.nexoracloud.engine.CloudBackend
import com.nexoracloud.engine.CloudBackupVerifier
import com.nexoracloud.engine.CloudFileRef
import com.nexoracloud.engine.CloudProvider
import com.nexoracloud.engine.EngineDiagnostics
import com.nexoracloud.engine.MediaFile
import com.nexoracloud.engine.NexoraEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Bridge singleton yang menghubungkan modul `com.nexoracloud.engine` ke:
 * - SettingsStore (mode AI + Gemini API key milik pengguna, tanpa hardcode key)
 * - 6 Cloud API nyata: Google Drive, Dropbox, S3/R2/MinIO, WebDAV, GitHub, FTP/SFTP
 * - EngineStore.manifest untuk verifikasi backup cloud anti-korup
 */
object NexoraEngineBridge {

    @Volatile
    private var instance: NexoraEngine? = null

    fun get(ctx: Context, settings: SettingsStore): NexoraEngine {
        val existing = instance
        if (existing != null) return existing
        return synchronized(this) {
            instance ?: build(ctx.applicationContext, settings).also { instance = it }
        }
    }

    fun formatUiError(t: Throwable?): String = EngineDiagnostics.from(t).formatted()

    private fun buildConfig(settings: SettingsStore): AiProviderConfig {
        val mode = when (settings.aiEngineMode) {
            SettingsStore.AI_MODE_CLOUD -> AiMode.CLOUD_AI
            SettingsStore.AI_MODE_HYBRID -> AiMode.HYBRID
            else -> AiMode.LOCAL_ONLY
        }
        val key = settings.aiCustomGeminiApiKey.trim()
        return AiProviderConfig(
            mode = mode,
            provider = AiProvider.GEMINI,
            geminiModel = "gemini-2.0-flash",
            geminiApiKey = key,
            requireConfirmation = !settings.aiCommandAutoSafe,
            enableContextMemory = true,
            enableUndo = true,
            language = "id-ID",
        )
    }

    private fun build(appCtx: Context, settings: SettingsStore): NexoraEngine {
        EngineStore.ensureInit(appCtx)
        val verifier = CloudBackupVerifier { file ->
            val manifest = EngineStore.manifest.value
            manifest.any { rec ->
                rec.size == file.size &&
                    rec.sha256.isNotBlank() &&
                    (rec.relativePath.endsWith("/${file.name}") ||
                        rec.relativePath == file.name ||
                        file.path.endsWith(rec.relativePath))
            }
        }
        val engine = NexoraEngine.create(
            context = appCtx,
            config = { buildConfig(settings) },
            cloudBackupVerifier = verifier,
        )
        engine.cloud.register(driveBackend(appCtx, settings))
        engine.cloud.register(dropboxBackend(appCtx, settings))
        engine.cloud.register(s3Backend(appCtx, settings))
        engine.cloud.register(webDavBackend(appCtx, settings))
        engine.cloud.register(gitHubBackend(appCtx, settings))
        engine.cloud.register(ftpBackend(appCtx, settings))
        return engine
    }

    private fun saveToDownloads(
        ctx: Context,
        tmp: File,
        fileName: String,
        destFolderName: String,
        mime: String,
    ): MediaFile {
        val safeFolder = destFolderName.trim('/').replace(Regex("[\\\\:*?\"<>|]"), "_").ifBlank { "NexoraDownloads" }
        val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file.bin" }
        val resolvedMime = mime.ifBlank { mimeFromName(safeName) }
        val resolver = ctx.contentResolver

        val collection = when {
            resolvedMime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            resolvedMime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            Build.VERSION.SDK_INT >= 29 -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            else -> MediaStore.Files.getContentUri("external")
        }
        val relParent = when {
            resolvedMime.startsWith("image/") -> "${Environment.DIRECTORY_PICTURES}/$safeFolder/"
            resolvedMime.startsWith("video/") -> "${Environment.DIRECTORY_MOVIES}/$safeFolder/"
            else -> "${Environment.DIRECTORY_DOWNLOADS}/$safeFolder/"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relParent)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val baseDir = when {
                    resolvedMime.startsWith("image/") -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    resolvedMime.startsWith("video/") -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                    else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                }
                val dir = File(baseDir, safeFolder).also { it.mkdirs() }
                @Suppress("DEPRECATION")
                put(MediaStore.MediaColumns.DATA, File(dir, safeName).absolutePath)
            }
        }
        val uri = resolver.insert(collection, values)
            ?: throw ActionError.MediaStore("Gagal membuat entri MediaStore untuk $safeName")
        try {
            tmp.inputStream().use { inp ->
                resolver.openOutputStream(uri)?.use { out -> inp.copyTo(out) }
                    ?: throw ActionError.Io("Gagal menulis file $safeName")
            }
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        } finally {
            tmp.delete()
        }

        val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(0L)
        return MediaFile(
            id = id,
            uri = uri,
            name = safeName,
            path = "$relParent$safeName",
            mime = resolvedMime,
            size = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            }.getOrDefault(0L),
            modified = System.currentTimeMillis() / 1000L,
        )
    }

    private fun stageFile(ctx: Context, name: String): File {
        val dir = File(ctx.cacheDir, "nexora_engine_dl").also { it.mkdirs() }
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file.bin" }
        return File(dir, "${System.nanoTime()}_$safe")
    }

    private fun driveBackend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.GDRIVE
        override fun isConnected() =
            settings.str("gdrive_token").isNotBlank() || settings.str("gdrive_refresh_token").isNotBlank()

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            GoogleAuthManager.withFreshDriveToken(settings) { token ->
                DriveApi.listFiles(token)
                    .filter { folderPath.isBlank() || it.folder.contains(folderPath, true) || it.name.contains(folderPath, true) }
                    .map { CloudFileRef("gdrive", it.id, it.name, listOf(it.folder, it.name).filter { s -> s.isNotBlank() }.joinToString("/"), it.sizeBytes, it.mime) }
            }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val target = remoteFolder.ifBlank { settings.str("gdrive_folder", "Nexora") }
            val id = GoogleAuthManager.withFreshDriveToken(settings) { token ->
                DriveApi.upload(ctx, token, local.uri, local.name, local.mime, target, local.size) { _, _ -> }
            }
            CloudFileRef("gdrive", id, local.name, "$target/${local.name}".trim('/'), local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val tmp = stageFile(ctx, remote.name)
            GoogleAuthManager.withFreshDriveToken(settings) { token ->
                DriveApi.download(token, remote.id, remote.mime, tmp, { _, _ -> }, ctx, remote.sizeBytes)
            }
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            GoogleAuthManager.withFreshDriveToken(settings) { token ->
                DriveApi.delete(token, remote.id)
            }
        }
    }

    private fun dropboxBackend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.DROPBOX
        override fun isConnected() =
            settings.str("dropbox_token").isNotBlank() || settings.str("dropbox_refresh_token").isNotBlank()

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            val target = folderPath.ifBlank { settings.str("dropbox_folder", "/NexoraCloud") }
            DropboxAuthManager.withFreshToken(settings) { token ->
                DropboxApi.listFiles(token, target).map {
                    CloudFileRef("dropbox", it.id, it.name, listOf(it.folder, it.name).filter { s -> s.isNotBlank() }.joinToString("/"), it.sizeBytes, it.mime)
                }
            }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val target = remoteFolder.ifBlank { settings.str("dropbox_folder", "/NexoraCloud") }
            val pathId = DropboxAuthManager.withFreshToken(settings) { token ->
                DropboxApi.upload(ctx, token, local.uri, local.name, target, local.size) { _, _ -> }
            }
            CloudFileRef("dropbox", pathId, local.name, pathId.trimStart('/'), local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val tmp = stageFile(ctx, remote.name)
            DropboxAuthManager.withFreshToken(settings) { token ->
                DropboxApi.download(token, remote.id, tmp, { _, _ -> }, ctx, remote.sizeBytes)
            }
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            DropboxAuthManager.withFreshToken(settings) { token ->
                DropboxApi.delete(token, remote.id)
            }
        }
    }

    private fun s3Backend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.S3
        override fun isConnected() = S3Config.fromSettings(settings).isConfigured

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            val cfg = S3Config.fromSettings(settings)
            S3Api.listFiles(cfg)
                .filter { folderPath.isBlank() || it.folder.contains(folderPath, true) || it.id.contains(folderPath, true) }
                .map { CloudFileRef("s3", it.id, it.name, it.id, it.sizeBytes, it.mime) }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val cfg = S3Config.fromSettings(settings)
            val target = remoteFolder.ifBlank { cfg.prefix }
            val key = S3Api.upload(ctx, cfg, local.uri, local.name, target, local.mime, local.size) { _, _ -> }
            CloudFileRef("s3", key, local.name, key, local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val cfg = S3Config.fromSettings(settings)
            val tmp = stageFile(ctx, remote.name)
            S3Api.download(cfg, remote.id, tmp, { _, _ -> }, ctx, remote.sizeBytes)
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            val cfg = S3Config.fromSettings(settings)
            S3Api.delete(cfg, remote.id)
        }
    }

    private fun webDavBackend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.WEBDAV
        override fun isConnected() =
            settings.str("webdav_url").isNotBlank() &&
                settings.str("webdav_user").isNotBlank() &&
                settings.str("webdav_pass").isNotBlank()

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            val url = settings.str("webdav_url")
            val user = settings.str("webdav_user")
            val pass = settings.str("webdav_pass")
            val folder = folderPath.ifBlank { settings.str("webdav_folder", "/NexoraCloud") }
            WebDavApi.listFiles(url, user, pass, folder).map {
                CloudFileRef("webdav", it.id, it.name, it.id, it.sizeBytes, it.mime)
            }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val url = settings.str("webdav_url")
            val user = settings.str("webdav_user")
            val pass = settings.str("webdav_pass")
            val folder = remoteFolder.ifBlank { settings.str("webdav_folder", "/NexoraCloud") }
            val rel = WebDavApi.upload(ctx, url, user, pass, local.uri, local.name, folder, local.mime, local.size) { _, _ -> }
            CloudFileRef("webdav", rel, local.name, rel, local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val url = settings.str("webdav_url")
            val user = settings.str("webdav_user")
            val pass = settings.str("webdav_pass")
            val tmp = stageFile(ctx, remote.name)
            WebDavApi.download(url, user, pass, remote.id, tmp, { _, _ -> }, ctx, remote.sizeBytes)
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            val url = settings.str("webdav_url")
            val user = settings.str("webdav_user")
            val pass = settings.str("webdav_pass")
            WebDavApi.delete(url, user, pass, remote.id)
        }
    }

    private fun gitHubBackend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.GITHUB
        override fun isConnected() =
            settings.str("gh_token").isNotBlank() && settings.str("gh_repo").isNotBlank()

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            val repo = settings.str("gh_repo")
            val branch = settings.str("gh_branch", "main").ifBlank { "main" }
            val token = settings.str("gh_token")
            val api = settings.str("gh_api")
            GitHubApi.listFiles(repo, branch, token, api)
                .filter { folderPath.isBlank() || it.folder.contains(folderPath, true) || it.id.contains(folderPath, true) }
                .map { CloudFileRef("github", "${it.id}::${it.extra}", it.name, it.id, it.sizeBytes, it.mime) }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val repo = settings.str("gh_repo")
            val branch = settings.str("gh_branch", "main").ifBlank { "main" }
            val token = settings.str("gh_token")
            val api = settings.str("gh_api")
            val folder = remoteFolder.ifBlank { settings.str("gh_folder", "Nexora") }.trim('/')
            val path = listOf(folder, local.name).filter { it.isNotBlank() }.joinToString("/")
            val sha = GitHubApi.putFile(ctx, repo, branch, token, path, local.uri, "Upload ${local.name} via Nexora", api)
            CloudFileRef("github", "$path::$sha", local.name, path, local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val repo = settings.str("gh_repo")
            val branch = settings.str("gh_branch", "main").ifBlank { "main" }
            val token = settings.str("gh_token")
            val api = settings.str("gh_api")
            val path = remote.id.substringBefore("::")
            val tmp = stageFile(ctx, remote.name)
            GitHubApi.download(repo, branch, token, path, tmp, api, { _, _ -> }, ctx, remote.sizeBytes)
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            val repo = settings.str("gh_repo")
            val branch = settings.str("gh_branch", "main").ifBlank { "main" }
            val token = settings.str("gh_token")
            val api = settings.str("gh_api")
            val path = remote.id.substringBefore("::")
            val sha = remote.id.substringAfter("::", "")
            require(sha.isNotBlank()) { "SHA file GitHub tidak ditemukan untuk $path" }
            GitHubApi.delete(repo, branch, token, path, sha, api)
        }
    }

    private fun ftpBackend(ctx: Context, settings: SettingsStore) = object : CloudBackend {
        override val provider = CloudProvider.FTP
        override fun isConnected() = FtpConfig.fromSettings(settings).isConfigured

        override suspend fun listFiles(folderPath: String): Result<List<CloudFileRef>> = runCatching {
            val cfg = FtpConfig.fromSettings(settings)
            NexoraNetBridge.listFiles(cfg)
                .filter { folderPath.isBlank() || it.folder.contains(folderPath, true) || it.id.contains(folderPath, true) }
                .map { CloudFileRef("ftp", it.id, it.name, it.id, it.sizeBytes, it.mime) }
        }

        override suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef> = runCatching {
            val cfg = FtpConfig.fromSettings(settings)
            val remotePath = NexoraNetBridge.upload(ctx, cfg, local.uri, local.name, remoteFolder, local.size) { _, _ -> }
            CloudFileRef("ftp", remotePath, local.name, remotePath, local.size, local.mime)
        }

        override suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile> = runCatching {
            val cfg = FtpConfig.fromSettings(settings)
            val tmp = stageFile(ctx, remote.name)
            NexoraNetBridge.download(cfg, remote.id, tmp, { _, _ -> })
            withContext(Dispatchers.IO) { saveToDownloads(ctx, tmp, remote.name, destFolderName, remote.mime) }
        }

        override suspend fun delete(remote: CloudFileRef): Result<Unit> = runCatching {
            val cfg = FtpConfig.fromSettings(settings)
            NexoraNetBridge.delete(cfg, remote.id)
        }
    }
}
