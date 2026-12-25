package com.nexoracloud.engine

/**
 * Abstraksi cloud netral.
 * Implementasi di layer app menyambungkan token + DriveApi / DropboxApi / S3Api / WebDavApi / GitHubApi / NexoraNetBridge (FTP).
 */
enum class CloudProvider(val id: String, val label: String) {
    GDRIVE("gdrive", "Google Drive"),
    DROPBOX("dropbox", "Dropbox"),
    S3("s3", "S3 / R2 / MinIO"),
    WEBDAV("webdav", "WebDAV"),
    GITHUB("github", "GitHub"),
    FTP("ftp", "FTP / SFTP");

    companion object {
        fun from(raw: String): CloudProvider? =
            entries.find { it.id.equals(raw, true) || it.name.equals(raw, true) || it.label.contains(raw, true) }
    }
}

interface CloudBackend {
    val provider: CloudProvider
    /** true jika user sudah login / token tersedia */
    fun isConnected(): Boolean
    suspend fun listFiles(folderPath: String = ""): Result<List<CloudFileRef>>
    suspend fun upload(local: MediaFile, remoteFolder: String): Result<CloudFileRef>
    suspend fun download(remote: CloudFileRef, destFolderName: String): Result<MediaFile>
    suspend fun delete(remote: CloudFileRef): Result<Unit>
}

/**
 * Registry backend cloud yang terpasang di runtime.
 * App mendaftarkan adapter per provider saat startup.
 */
class CloudActionEngine {
    private val backends = linkedMapOf<CloudProvider, CloudBackend>()

    fun register(backend: CloudBackend) {
        backends[backend.provider] = backend
    }

    fun connectedProviders(): List<CloudProvider> =
        backends.values.filter { it.isConnected() }.map { it.provider }

    fun get(provider: CloudProvider): CloudBackend? = backends[provider]?.takeIf { it.isConnected() }

    fun resolve(raw: String): CloudBackend? {
        val p = CloudProvider.from(raw) ?: return backends.values.firstOrNull { it.isConnected() }
        return get(p)
    }

    suspend fun list(providerRaw: String, folder: String = ""): Result<List<CloudFileRef>> {
        val b = resolve(providerRaw)
            ?: return Result.failure(ActionError.Cloud(
                providerRaw.ifBlank { "cloud" },
                "Cloud belum terhubung. Hubungkan dulu: ${CloudProvider.entries.joinToString { it.label }}"
            ))
        return b.listFiles(folder)
    }

    suspend fun upload(providerRaw: String, files: List<MediaFile>, remoteFolder: String): Result<ActionOutcome> {
        val b = resolve(providerRaw)
            ?: return Result.failure(ActionError.Cloud(providerRaw, "Cloud tidak terhubung: $providerRaw"))
        val ok = mutableListOf<MediaFile>()
        val failed = mutableMapOf<String, String>()
        val cloud = mutableListOf<CloudFileRef>()
        for (f in files) {
            b.upload(f, remoteFolder).fold(
                onSuccess = { cloud += it; ok += f },
                onFailure = { failed[f.name] = EngineDiagnostics.from(it).formatted() },
            )
        }
        return Result.success(
            ActionOutcome(
                succeeded = ok,
                failed = failed,
                message = "${ok.size} diunggah ke ${b.provider.label}/$remoteFolder",
                cloudFiles = cloud,
            )
        )
    }

    suspend fun download(providerRaw: String, remotes: List<CloudFileRef>, destFolder: String): Result<ActionOutcome> {
        val b = resolve(providerRaw)
            ?: return Result.failure(ActionError.Cloud(providerRaw, "Cloud tidak terhubung: $providerRaw"))
        val ok = mutableListOf<MediaFile>()
        val failed = mutableMapOf<String, String>()
        for (r in remotes) {
            b.download(r, destFolder).fold(
                onSuccess = { ok += it },
                onFailure = { failed[r.name] = EngineDiagnostics.from(it).formatted() },
            )
        }
        return Result.success(ActionOutcome(ok, failed, message = "${ok.size} diunduh dari ${b.provider.label}"))
    }

    suspend fun delete(providerRaw: String, remotes: List<CloudFileRef>): Result<ActionOutcome> {
        val b = resolve(providerRaw)
            ?: return Result.failure(ActionError.Cloud(providerRaw, "Cloud tidak terhubung: $providerRaw"))
        val failed = mutableMapOf<String, String>()
        var n = 0
        for (r in remotes) {
            b.delete(r).fold(
                onSuccess = { n++ },
                onFailure = { failed[r.name] = EngineDiagnostics.from(it).formatted() },
            )
        }
        return Result.success(ActionOutcome(failed = failed, message = "$n dihapus dari ${b.provider.label}", cloudFiles = remotes))
    }
}

class ExampleDriveBackend(
    private val tokenProvider: () -> String?,
    private val listFn: suspend (token: String) -> List<CloudFileRef>,
    private val uploadFn: suspend (token: String, local: MediaFile, folder: String) -> CloudFileRef,
    private val downloadFn: suspend (token: String, remote: CloudFileRef, dest: String) -> MediaFile,
    private val deleteFn: suspend (token: String, remote: CloudFileRef) -> Unit,
) : CloudBackend {
    override val provider = CloudProvider.GDRIVE
    override fun isConnected() = !tokenProvider().isNullOrBlank()
    override suspend fun listFiles(folderPath: String) = runCatching {
        val t = tokenProvider() ?: error("Token Drive kosong")
        listFn(t).filter { folderPath.isBlank() || it.path.contains(folderPath, true) }
    }
    override suspend fun upload(local: MediaFile, remoteFolder: String) = runCatching {
        val t = tokenProvider() ?: error("Token Drive kosong")
        uploadFn(t, local, remoteFolder)
    }
    override suspend fun download(remote: CloudFileRef, destFolderName: String) = runCatching {
        val t = tokenProvider() ?: error("Token Drive kosong")
        downloadFn(t, remote, destFolderName)
    }
    override suspend fun delete(remote: CloudFileRef) = runCatching {
        val t = tokenProvider() ?: error("Token Drive kosong")
        deleteFn(t, remote)
    }
}
