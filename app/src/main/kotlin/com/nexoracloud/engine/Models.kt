package com.nexoracloud.engine

import android.app.PendingIntent
import android.net.Uri

data class MediaFile(
    val id: Long,
    val uri: Uri,
    val name: String,
    val path: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val width: Int = 0,
    val height: Int = 0,
) {
    val folder: String get() = path.substringBeforeLast('/').substringAfterLast('/')
    val isImage: Boolean get() = mime.startsWith("image")
    val isVideo: Boolean get() = mime.startsWith("video")
}

sealed class ActionError(message: String) : Exception(message) {
    class PermissionDenied(detail: String) : ActionError("PermissionDenied: $detail")
    class ScopedStorageRequired(detail: String) : ActionError("ScopedStorageRequired: $detail")
    class FileNotFound(detail: String) : ActionError("FileNotFound: $detail")
    class TargetAlreadyExists(detail: String) : ActionError("TargetAlreadyExists: $detail")
    class InvalidRequest(detail: String) : ActionError("InvalidRequest: $detail")
    class FaceModelMissing : ActionError("FaceModelMissing: model wajah belum dipasang")
    class Network(detail: String) : ActionError("Network: $detail")
    class Io(detail: String) : ActionError("Io: $detail")
    class QuotaExceeded(detail: String) : ActionError("QuotaExceeded: $detail")
    class Cancelled : ActionError("Cancelled: dibatalkan pengguna")
    class NotSupported(detail: String) : ActionError("NotSupported: $detail")
    class PersonUnknown(val personName: String, detail: String) : ActionError("PersonUnknown: $detail")
    class Voice(val code: Int, detail: String) : ActionError("VoiceError($code): $detail")
    class MediaStore(detail: String) : ActionError("MediaStore: $detail")
    class Cloud(val provider: String, detail: String) : ActionError("Cloud($provider): $detail")
    class Timeout(detail: String) : ActionError("Timeout: $detail")
    class StorageFull(detail: String) : ActionError("StorageFull: $detail")

    /** Pesan singkat untuk UI (tanpa prefix teknis). */
    fun userMessage(): String = message?.substringAfter(": ").orEmpty().ifBlank { message.orEmpty() }
}

data class ActionOutcome(
    val succeeded: List<MediaFile> = emptyList(),
    val failed: Map<String, String> = emptyMap(),
    val consent: PendingIntent? = null,
    val consentFiles: List<MediaFile> = emptyList(),
    val message: String = "",
    val undoToken: String? = null,
    val groups: List<VisualGroup> = emptyList(),
    val summary: GallerySummary? = null,
    val needPersonPhoto: String? = null,
    val cloudFiles: List<CloudFileRef> = emptyList(),
    val unknownFaceClusters: List<FaceCluster> = emptyList(),
)

data class EngineProgress(
    val phase: String,
    val current: Int = 0,
    val total: Int = 0,
    val detail: String = "",
) {
    val percent: Int get() = if (total <= 0) 0 else ((current * 100L) / total).toInt().coerceIn(0, 100)
}

enum class TaskType {
    CREATE_FOLDER, MOVE, COPY, DELETE, RENAME,
    SEARCH, FILTER_RECENT, FILTER_SIZE,
    FIND_DUPLICATES, FIND_BLURRY, FIND_SIMILAR,
    GROUP_BY_VISUAL, GROUP_BY_DATE, GROUP_BY_FACE,
    SUMMARIZE_GALLERY, COUNT, LIST_FOLDERS,
    UNDO, OPEN_FOLDER, REPLY,
    ENROLL_PERSON, FIND_PERSON, SCAN_UNKNOWN_FACES, LABEL_FACE_CLUSTER,
    CLOUD_LIST, CLOUD_UPLOAD, CLOUD_DOWNLOAD, CLOUD_DELETE, CLOUD_MOVE,
}

enum class ExcludeCondition {
    PASSWORD, RECEIPT, QR, FACE, SCREENSHOT, SELFIE, VIDEO, LARGE
}

data class Task(
    val type: TaskType,
    val query: String = "",
    val sourceFolder: String = "",
    val targetFolder: String = "",
    val newName: String = "",
    val exclude: Set<ExcludeCondition> = emptySet(),
    val limit: Int = 0,
    val days: Int = 0,
    val minBytes: Long = 0,
    val replyText: String = "",
    val personName: String = "",
    val cloudProvider: String = "",
    val cloudPath: String = "",
    val keepPerson: String = "",
    val clusterId: String = "",
)

data class TaskQueue(
    val tasks: List<Task>,
    val skipConfirmation: Boolean,
    val originalCommand: String = "",
)

data class ActionPreview(
    val task: Task,
    val files: List<MediaFile>,
    val protected: Map<MediaFile, String> = emptyMap(),
    val skipped: Int = 0,
    val reason: String = "",
    val estimatedSeconds: Int = 0,
    val groups: List<VisualGroup> = emptyList(),
    val faceClusters: List<FaceCluster> = emptyList(),
) {
    val bytes: Long get() = files.sumOf { it.size }
    val count: Int get() = files.size
}

data class VisualGroup(
    val id: String,
    val label: String,
    val files: List<MediaFile>,
    val score: Float = 1f,
)

data class GallerySummary(
    val totalImages: Int,
    val totalVideos: Int,
    val totalBytes: Long,
    val topFolders: List<Pair<String, Int>>,
    val duplicateGroups: Int = 0,
    val blurryCount: Int = 0,
    val facesDetected: Int = 0,
    val knownPeople: List<String> = emptyList(),
)

data class CloudFileRef(
    val provider: String,
    val id: String,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val mime: String = "",
)

/** Klaster wajah yang belum diberi nama — user bisa label "ini Alia". */
data class FaceCluster(
    val id: String,
    val sampleUris: List<Uri>,
    val mediaIds: List<Long>,
    val faceCount: Int,
    val label: String? = null,
)
