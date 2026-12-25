package com.nexoracloud.app.data.engines

import kotlinx.coroutines.flow.Flow

/**
 * Port 1:1 dari `src/types.ts` (Nexora Cloud Engine Suite).
 * Seluruh tipe data murni tanpa ketergantungan UI.
 */
enum class ProviderId(val key: String, val label: String, val isLocal: Boolean) {
    LOCAL("local", "Lokal", true),
    SDCARD("sdcard", "SD Card", true),
    USB("usb", "USB OTG", true),
    TELEGRAM("telegram", "Telegram", false),
    GDRIVE("gdrive", "Google Drive", false),
    GITHUB("github", "GitHub", false),
    WEBDAV("webdav", "WebDAV", false),
    FTP("ftp", "FTP / SFTP", false);

    companion object {
        val localProviders: Set<ProviderId> = setOf(LOCAL, SDCARD, USB)
        val cloudProviders: Set<ProviderId> = setOf(TELEGRAM, GDRIVE, GITHUB, WEBDAV, FTP)

        fun fromKey(key: String?): ProviderId? {
            if (key.isNullOrBlank()) return null
            val k = key.trim().lowercase()
            return entries.firstOrNull { it.key == k || it.name.lowercase() == k }
        }
    }
}

data class FileEntry(
    val provider: ProviderId,
    /** Path relatif terhadap root adapter, pemisah "/", tanpa "/" di depan. */
    val path: String,
    val size: Long,
    val modifiedAt: Long,
    /** SHA-256 hex, HANYA jika provider benar-benar menyediakannya (mis. Drive sha256Checksum). */
    val sha256: String? = null,
    /** ID asli di provider (file_id Drive, message id Telegram, URI lokal, dll). */
    val remoteId: String? = null,
    /** Metadata opsional untuk preview UI (tidak memengaruhi logika engine). */
    val previewUri: String? = null,
    val mime: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
)

/** Batas byte untuk pembacaan sebagian (end eksklusif). */
data class ReadRange(val start: Long, val end: Long)

/** Satu-satunya jembatan ke penyimpanan. Implementasikan per provider; engine tidak menyentuh UI. */
interface StorageAdapter {
    val provider: ProviderId
    fun list(dir: String, ctl: TaskControl? = null): Flow<FileEntry>
    suspend fun stat(path: String, ctl: TaskControl? = null): FileEntry?
    fun openRead(path: String, range: ReadRange? = null, ctl: TaskControl? = null): Flow<ByteArray>
    /** Tidak boleh menimpa file yang sudah ada. Kembalikan entri hasil tulis (path bisa berbeda). */
    suspend fun write(path: String, data: Flow<ByteArray>, size: Long, ctl: TaskControl? = null): FileEntry
    suspend fun delete(path: String, ctl: TaskControl? = null)
    /** Tidak boleh menimpa. */
    suspend fun move(from: String, to: String, ctl: TaskControl? = null)
}

typealias AdapterMap = Map<ProviderId, StorageAdapter>

enum class AutoSort(val key: String, val label: String) {
    NONE("none", "Mirror 1:1 (Asli)"),
    TYPE("type", "Auto-Sort Tipe File"),
    DATE("date", "Auto-Sort Tahun/Bulan"),
    TYPE_DATE("type_date", "Tipe + Tahun/Bulan");

    companion object {
        fun fromKey(key: String?): AutoSort? = entries.firstOrNull { it.key == key }
    }
}

data class EndpointRef(
    val provider: ProviderId,
    val root: String,
)

data class FolderMappingRule(
    val id: String,
    val enabled: Boolean,
    val source: EndpointRef,
    /** root = folder tujuan, atau "channelId/subfolder" untuk Telegram (ditangani adapter). */
    val target: EndpointRef,
    val autoSort: AutoSort,
    /** Pola tambahan: nama segmen atau glob sederhana (* dan ?). */
    val ignore: List<String> = emptyList(),
    /** Label manusia opsional untuk membedakan aturan di UI. */
    val label: String = "",
)

enum class RestoreMode(val key: String, val label: String, val description: String) {
    RESTORE_ORIGINAL(
        "restore_original",
        "Restore ke folder asli",
        "Mengembalikan setiap file persis ke path asalnya sesuai metadata manifest.",
    ),
    PRESERVE_IN_NEW_FOLDER(
        "preserve_in_new_folder",
        "Pertahankan struktur di folder baru",
        "Menyalin seluruh subfolder relatif ke dalam satu folder tujuan pilihan.",
    ),
    FLAT(
        "flat",
        "Flat / gabung satu folder",
        "Menggabungkan semua file langsung ke dalam satu folder tanpa subfolder.",
    ),
}

enum class ConflictPolicy(val key: String, val label: String) {
    SKIP("skip", "Lewati jika sudah ada"),
    RENAME("rename", "Ganti nama otomatis (1)"),
}

data class RestoreOptions(
    val mode: RestoreMode,
    /** Wajib untuk preserve_in_new_folder dan flat. */
    val destination: EndpointRef? = null,
    val conflict: ConflictPolicy = ConflictPolicy.RENAME,
)

data class RecordSource(val provider: ProviderId, val path: String)
data class RecordTarget(val provider: ProviderId, val path: String, val remoteId: String? = null)

/** Manifest backup: wajib disimpan aplikasi agar restore bisa mengembalikan lokasi asli. */
data class BackupRecord(
    val source: RecordSource,
    val relativePath: String,
    val target: RecordTarget,
    val size: Long,
    val sha256: String,
    val savedAt: Long = System.currentTimeMillis(),
)

enum class PlanAction(val key: String, val label: String) {
    UPLOAD("upload", "Baru (Unggah)"),
    RENAME("rename", "Konflik Nama (Simpan Baru)"),
    SKIP_IDENTICAL("skip_identical", "Identik (Dilewati)"),
    SKIP_CONFLICT("skip_conflict", "Konflik (Dilewati)"),
}

data class PlanItem(
    val source: FileEntry,
    val relativePath: String,
    val target: RecordSource,
    val action: PlanAction,
)

enum class DuplicateRecommendation { KEEP, DELETE }

data class DuplicateLocation(
    val file: FileEntry,
    val recommendation: DuplicateRecommendation,
    val reason: String,
)

data class DuplicateGroup(
    val key: String, // sha256:size
    val sha256: String,
    val size: Long,
    val locations: List<DuplicateLocation>,
    val reclaimableBytes: Long,
)

enum class VerificationStatus { PENDING, VERIFIED, CLOUD_PROBLEM }

enum class VerificationFailure(val code: String, val shortLabel: String) {
    LOCAL_MISSING("LOCAL_MISSING", "File lokal tidak ditemukan"),
    CLOUD_MISSING("CLOUD_MISSING", "File hilang di cloud"),
    ZERO_BYTE("ZERO_BYTE", "Ukuran 0 byte (kosong/korup)"),
    SIZE_MISMATCH("SIZE_MISMATCH", "Ukuran byte tidak cocok"),
    HASH_MISMATCH("HASH_MISMATCH", "SHA-256 tidak cocok (korup)"),
    BAD_HEADER("BAD_HEADER", "Magic bytes / header tidak valid"),
    SAME_LOCATION("SAME_LOCATION", "Bukan pasangan lokal & cloud"),
    READ_ERROR("READ_ERROR", "Gagal membaca stream"),
}

data class VerificationResult(
    val local: FileEntry,
    val cloud: RecordSource,
    val status: VerificationStatus,
    /** true = dilarang dihapus otomatis. */
    val locked: Boolean,
    val label: String,
    val failure: VerificationFailure? = null,
    val detail: String? = null,
    val sha256: String? = null,
    val checkedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val LABEL_VERIFIED = "Aman Dihapus"
        const val LABEL_PROBLEM = "Cloud Bermasalah"
        const val LABEL_PENDING = "Menunggu Verifikasi"
    }
}

enum class AlignActionType { MOVE_REMOTE, MOVE_LOCAL }

data class AlignAction(
    val type: AlignActionType,
    val provider: ProviderId,
    val from: String,
    val to: String,
    val label: String,
)

data class LocationMismatch(
    val local: FileEntry,
    val remote: FileEntry,
    val sha256: String,
    val expectedRemotePath: String,
    val actions: List<AlignAction>,
    val ruleId: String = "",
) {
    val stableId: String get() = "${local.provider.key}:${local.path}|${remote.provider.key}:${remote.path}"
}

data class EngineFailure(
    val provider: ProviderId,
    val path: String,
    val error: String,
)
