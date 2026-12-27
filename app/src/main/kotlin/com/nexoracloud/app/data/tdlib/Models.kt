package com.nexoracloud.app.data.tdlib

data class AuthState(
    val linked: Boolean = false,
    val step: String = "LoggedOut",
    val accountId: String = "",
    val telegramUserId: Long = 0L,
    val displayName: String = "",
    val username: String = "",
    val phone: String = "",
    val qrLink: String = "",
    val passwordHint: String = "",
    val error: String = "",
    val selfChatId: Long = 0L,
) {
    val ready: Boolean get() = step == "Ready"

    fun accountSummary(): String {
        val parts = listOf(displayName.trim(), phone.trim()).filter { it.isNotEmpty() }.distinct()
        return if (parts.isNotEmpty()) parts.joinToString(" / ") else "Telegram"
    }
}

data class CloudChat(
    val chatId: Long,
    val realChatId: Long,
    val title: String,
    val type: String, // saved | bot | private | forum | supergroup | channel
    val memberCount: Int,
    val forumTopics: List<String>,
    val canPost: Boolean = true,
    val isCreator: Boolean = false,
    val isBot: Boolean = false,
    val supergroupId: Long = 0L,
) {
    val isSavedMessages: Boolean get() = type == "saved"
}

data class FolderMediaStats(
    val photos: Int = 0,
    val videos: Int = 0,
    val documents: Int = 0,
    val audio: Int = 0,
) {
    val total: Int get() = photos + videos + documents + audio
    val isEmpty: Boolean get() = total <= 0

    operator fun plus(other: FolderMediaStats): FolderMediaStats = FolderMediaStats(
        photos = photos + other.photos,
        videos = videos + other.videos,
        documents = documents + other.documents,
        audio = audio + other.audio,
    )

    fun formatCompact(): String {
        val parts = ArrayList<String>(4)
        if (photos > 0) parts += "$photos foto"
        if (videos > 0) parts += "$videos video"
        if (documents > 0) parts += "$documents dok"
        if (audio > 0) parts += "$audio audio"
        return parts.joinToString(" • ")
    }

    fun availableCategoryKeys(): List<String> = buildList {
        if (photos > 0) add("photo")
        if (videos > 0) add("video")
        if (documents > 0) add("document")
        if (audio > 0) add("audio")
    }

    fun countForCategory(catKey: String): Int = when (catKey.lowercase()) {
        "photo", "image" -> photos
        "video" -> videos
        "document" -> documents
        "audio" -> audio
        else -> 0
    }
}

enum class TelegramChatDeleteAction(val label: String, val isDestructiveTdlib: Boolean) {
    REMOVE_FROM_NEXORA("Hapus dari Daftar Sumber Nexora", false),
    CLEAR_HISTORY("Hapus Riwayat Chat (Akun Sendiri)", true),
    LEAVE_CHAT("Keluar dari Channel / Grup", true),
    DELETE_CHAT("Hapus Permanen Chat / Channel", true),
}

data class CloudFile(
    val messageId: Long,
    val fileId: Int,
    val chatId: Long,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val folder: String,
    val sha256: String,
    val width: Int,
    val height: Int,
    val durationSec: Int,
    val localPath: String,
    val thumbFileId: Int = 0,
    val thumbLocalPath: String = "",
    val labels: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
    val caption: String = "",
)

data class UploadResult(val messageId: Long, val fileId: Int, val sha256: String, val sizeBytes: Long)

data class DownloadResult(val localPath: String, val downloadsUri: String, val sizeBytes: Long)

data class ProxyConfig(
    val type: String = "none", // none | socks5 | mtproto
    val host: String = "",
    val port: Int = 1080,
    val user: String = "",
    val pass: String = "",
    val secret: String = "",
)
