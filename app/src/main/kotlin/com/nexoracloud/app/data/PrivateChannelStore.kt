package com.nexoracloud.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ChannelEntryKind(val wire: String) {
    NOTE("note"),
    FILE("file"),
    MEDIA("media");

    companion object {
        fun fromWire(v: String): ChannelEntryKind =
            entries.firstOrNull { it.wire.equals(v, ignoreCase = true) } ?: FILE
    }
}

data class PrivateChannel(
    val id: String,
    val name: String,
    val description: String = "",
    val accentHex: String = "#7C5CFF",
    val pinned: Boolean = false,
    val telegramChatId: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class PrivateChannelEntry(
    val id: String,
    val channelId: String,
    val kind: ChannelEntryKind,
    val title: String,
    val noteBody: String = "",
    val fileName: String = "",
    val mime: String = "",
    val sizeBytes: Long = 0L,
    val source: GallerySource? = null,
    val originDeviceTag: String = "",
    val folderPath: String = "",
    val remoteItemId: String = "",
    val localUri: String = "",
    val sha256: String = "",
    val chatId: Long = 0L,
    val messageId: Long = 0L,
    val fileId: Int = 0,
    val thumbUrl: String = "",
    val isVideo: Boolean = false,
    val isAudio: Boolean = false,
    val isDocument: Boolean = false,
    val pinned: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun toCloudMediaItemOrNull(): CloudMediaItem? {
        val src = source ?: return null
        if (src == GallerySource.LOCAL || remoteItemId.isBlank()) return null
        return CloudMediaItem(
            source = src,
            id = remoteItemId,
            name = fileName.ifBlank { title },
            folder = folderPath,
            mime = mime,
            sizeBytes = sizeBytes,
            dateMs = updatedAtMs,
            isVideo = isVideo,
            isVault = false,
            sha = sha256,
            messageId = messageId,
            fileId = fileId,
            chatId = chatId,
            thumbUrl = thumbUrl,
            isAudio = isAudio,
            isDocument = isDocument,
        )
    }
}

/**
 * Penyimpanan permanen 'Channel Pribadi' di context.filesDir/nexora_private_channels.json (+ backup .bak).
 * Menyimpan daftar channel buatan pengguna beserta catatan teks, file, dan media lintas perangkat.
 */
class PrivateChannelStore(context: Context) {
    private val appCtx = context.applicationContext
    private val primaryFile = File(appCtx.filesDir, "nexora_private_channels.json")
    private val backupFile = File(appCtx.filesDir, "nexora_private_channels.json.bak")
    private val lock = Any()

    private val _channels = MutableStateFlow<List<PrivateChannel>>(emptyList())
    val channels: StateFlow<List<PrivateChannel>> = _channels.asStateFlow()

    private val _entries = MutableStateFlow<List<PrivateChannelEntry>>(emptyList())
    val entries: StateFlow<List<PrivateChannelEntry>> = _entries.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            val raw = readBestJson()
            if (raw == null) {
                // Buat satu channel bawaan agar ruang siap pakai tanpa menghapus apapun bila sudah ada
                val now = System.currentTimeMillis()
                val starter = PrivateChannel(
                    id = "ch_general_notes",
                    name = "Catatan & Arsip Pribadi",
                    description = "Simpan catatan penting, dokumen, serta media lintas perangkat.",
                    pinned = true,
                    createdAtMs = now,
                    updatedAtMs = now,
                )
                _channels.value = listOf(starter)
                _entries.value = emptyList()
                saveLocked()
                return
            }
            val parsedChannels = ArrayList<PrivateChannel>()
            val cArr = raw.optJSONArray("channels") ?: JSONArray()
            for (i in 0 until cArr.length()) {
                val o = cArr.optJSONObject(i) ?: continue
                parsedChannels += PrivateChannel(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name").ifBlank { "Channel Pribadi" },
                    description = o.optString("description"),
                    accentHex = o.optString("accentHex", "#7C5CFF"),
                    pinned = o.optBoolean("pinned", false),
                    telegramChatId = if (o.has("telegramChatId") && !o.isNull("telegramChatId")) {
                        o.optLong("telegramChatId")
                    } else null,
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                )
            }

            val parsedEntries = ArrayList<PrivateChannelEntry>()
            val eArr = raw.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until eArr.length()) {
                val o = eArr.optJSONObject(i) ?: continue
                val srcName = o.optString("source")
                val src = GallerySource.entries.firstOrNull { it.name == srcName }
                parsedEntries += PrivateChannelEntry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    channelId = o.optString("channelId"),
                    kind = ChannelEntryKind.fromWire(o.optString("kind")),
                    title = o.optString("title"),
                    noteBody = o.optString("noteBody"),
                    fileName = o.optString("fileName"),
                    mime = o.optString("mime"),
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    source = src,
                    originDeviceTag = o.optString("originDeviceTag"),
                    folderPath = o.optString("folderPath"),
                    remoteItemId = o.optString("remoteItemId"),
                    localUri = o.optString("localUri"),
                    sha256 = o.optString("sha256"),
                    chatId = o.optLong("chatId", 0L),
                    messageId = o.optLong("messageId", 0L),
                    fileId = o.optInt("fileId", 0),
                    thumbUrl = o.optString("thumbUrl"),
                    isVideo = o.optBoolean("isVideo", false),
                    isAudio = o.optBoolean("isAudio", false),
                    isDocument = o.optBoolean("isDocument", false),
                    pinned = o.optBoolean("pinned", false),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                )
            }
            _channels.value = sortChannels(parsedChannels)
            _entries.value = sortEntries(parsedEntries)
        }
    }

    private fun readBestJson(): JSONObject? {
        for (f in listOf(primaryFile, backupFile)) {
            if (f.isFile && f.length() > 0L) {
                val obj = runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrNull()
                if (obj != null) return obj
            }
        }
        return null
    }

    private fun sortChannels(list: List<PrivateChannel>): List<PrivateChannel> =
        list.sortedWith(compareByDescending<PrivateChannel> { it.pinned }.thenByDescending { it.updatedAtMs })

    private fun sortEntries(list: List<PrivateChannelEntry>): List<PrivateChannelEntry> =
        list.sortedWith(compareByDescending<PrivateChannelEntry> { it.pinned }.thenByDescending { it.updatedAtMs })

    private fun saveLocked() {
        val root = JSONObject()
        val cArr = JSONArray()
        for (c in _channels.value) {
            cArr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("description", c.description)
                    .put("accentHex", c.accentHex)
                    .put("pinned", c.pinned)
                    .apply { if (c.telegramChatId != null) put("telegramChatId", c.telegramChatId) }
                    .put("createdAtMs", c.createdAtMs)
                    .put("updatedAtMs", c.updatedAtMs),
            )
        }
        val eArr = JSONArray()
        for (e in _entries.value) {
            eArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("channelId", e.channelId)
                    .put("kind", e.kind.wire)
                    .put("title", e.title)
                    .put("noteBody", e.noteBody)
                    .put("fileName", e.fileName)
                    .put("mime", e.mime)
                    .put("sizeBytes", e.sizeBytes)
                    .put("source", e.source?.name.orEmpty())
                    .put("originDeviceTag", e.originDeviceTag)
                    .put("folderPath", e.folderPath)
                    .put("remoteItemId", e.remoteItemId)
                    .put("localUri", e.localUri)
                    .put("sha256", e.sha256)
                    .put("chatId", e.chatId)
                    .put("messageId", e.messageId)
                    .put("fileId", e.fileId)
                    .put("thumbUrl", e.thumbUrl)
                    .put("isVideo", e.isVideo)
                    .put("isAudio", e.isAudio)
                    .put("isDocument", e.isDocument)
                    .put("pinned", e.pinned)
                    .put("createdAtMs", e.createdAtMs)
                    .put("updatedAtMs", e.updatedAtMs),
            )
        }
        root.put("version", 1)
        root.put("channels", cArr)
        root.put("entries", eArr)
        val payload = root.toString()

        if (primaryFile.isFile && primaryFile.length() > 0L) {
            runCatching { primaryFile.copyTo(backupFile, overwrite = true) }
        }
        val tmp = File(appCtx.filesDir, "nexora_private_channels.json.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(primaryFile)) {
            primaryFile.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun channelById(channelId: String): PrivateChannel? = _channels.value.firstOrNull { it.id == channelId }

    fun entriesFor(channelId: String): List<PrivateChannelEntry> = _entries.value.filter { it.channelId == channelId }

    fun createChannel(
        name: String,
        description: String = "",
        accentHex: String = "#7C5CFF",
        telegramChatId: Long? = null,
    ): PrivateChannel {
        val cleanName = name.trim().ifBlank { "Channel Baru" }
        val now = System.currentTimeMillis()
        val created = PrivateChannel(
            id = "ch_${UUID.randomUUID().toString().take(12)}",
            name = cleanName,
            description = description.trim(),
            accentHex = accentHex,
            pinned = false,
            telegramChatId = telegramChatId,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(lock) {
            _channels.value = sortChannels(_channels.value + created)
            saveLocked()
        }
        return created
    }

    fun renameOrEditChannel(channelId: String, newName: String, newDescription: String? = null) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        synchronized(lock) {
            val now = System.currentTimeMillis()
            _channels.value = sortChannels(
                _channels.value.map { ch ->
                    if (ch.id == channelId) {
                        ch.copy(
                            name = clean,
                            description = newDescription?.trim() ?: ch.description,
                            updatedAtMs = now,
                        )
                    } else ch
                },
            )
            saveLocked()
        }
    }

    fun togglePinChannel(channelId: String) {
        synchronized(lock) {
            _channels.value = sortChannels(
                _channels.value.map { if (it.id == channelId) it.copy(pinned = !it.pinned) else it },
            )
            saveLocked()
        }
    }

    fun deleteChannel(channelId: String) {
        synchronized(lock) {
            _channels.value = _channels.value.filterNot { it.id == channelId }
            _entries.value = _entries.value.filterNot { it.channelId == channelId }
            saveLocked()
        }
    }

    fun addNote(
        channelId: String,
        title: String,
        body: String,
        originDeviceTag: String,
    ): PrivateChannelEntry {
        val now = System.currentTimeMillis()
        val cleanTitle = title.trim().ifBlank {
            body.trim().lineSequence().firstOrNull()?.take(40).orEmpty().ifBlank { "Catatan Pribadi" }
        }
        val item = PrivateChannelEntry(
            id = "ent_${UUID.randomUUID().toString().take(12)}",
            channelId = channelId,
            kind = ChannelEntryKind.NOTE,
            title = cleanTitle,
            noteBody = body.trim(),
            originDeviceTag = originDeviceTag,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(lock) {
            _entries.value = sortEntries(_entries.value + item)
            touchChannelLocked(channelId, now)
            saveLocked()
        }
        return item
    }

    fun updateNote(entryId: String, newTitle: String, newBody: String) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            var targetChannel = ""
            _entries.value = sortEntries(
                _entries.value.map { e ->
                    if (e.id == entryId) {
                        targetChannel = e.channelId
                        e.copy(
                            title = newTitle.trim().ifBlank { e.title },
                            noteBody = newBody.trim(),
                            updatedAtMs = now,
                        )
                    } else e
                },
            )
            if (targetChannel.isNotBlank()) touchChannelLocked(targetChannel, now)
            saveLocked()
        }
    }

    fun renameEntry(entryId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        synchronized(lock) {
            val now = System.currentTimeMillis()
            var chId = ""
            _entries.value = sortEntries(
                _entries.value.map { e ->
                    if (e.id == entryId) {
                        chId = e.channelId
                        if (e.kind == ChannelEntryKind.NOTE) {
                            e.copy(title = clean, updatedAtMs = now)
                        } else {
                            e.copy(title = clean, fileName = clean, updatedAtMs = now)
                        }
                    } else e
                },
            )
            if (chId.isNotBlank()) touchChannelLocked(chId, now)
            saveLocked()
        }
    }

    fun togglePinEntry(entryId: String) {
        synchronized(lock) {
            _entries.value = sortEntries(
                _entries.value.map { if (it.id == entryId) it.copy(pinned = !it.pinned) else it },
            )
            saveLocked()
        }
    }

    fun deleteEntries(entryIds: Collection<String>) {
        if (entryIds.isEmpty()) return
        val idSet = entryIds.toSet()
        synchronized(lock) {
            _entries.value = _entries.value.filterNot { it.id in idSet }
            saveLocked()
        }
    }

    fun addCloudItems(
        channelId: String,
        items: List<CloudMediaItem>,
        originDeviceTag: String,
    ): List<PrivateChannelEntry> {
        if (items.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val added = items.mapIndexed { idx, item ->
            val kind = if (!item.isDocument && !item.isAudio) ChannelEntryKind.MEDIA else ChannelEntryKind.FILE
            PrivateChannelEntry(
                id = "ent_${UUID.randomUUID().toString().take(12)}",
                channelId = channelId,
                kind = kind,
                title = item.name,
                fileName = item.name,
                mime = item.mime,
                sizeBytes = item.sizeBytes,
                source = item.source,
                originDeviceTag = originDeviceTag.ifBlank {
                    DeviceTagManager.extractDeviceAndSubfolder(item.folder).first
                },
                folderPath = item.folder,
                remoteItemId = item.id,
                sha256 = item.sha,
                chatId = item.chatId,
                messageId = item.messageId,
                fileId = item.fileId,
                thumbUrl = item.thumbUrl,
                isVideo = item.isVideo,
                isAudio = item.isAudio,
                isDocument = item.isDocument,
                createdAtMs = now + idx,
                updatedAtMs = now + idx,
            )
        }
        synchronized(lock) {
            _entries.value = sortEntries(_entries.value + added)
            touchChannelLocked(channelId, now)
            saveLocked()
        }
        return added
    }

    fun addLocalItems(
        channelId: String,
        items: List<MediaItem>,
        originDeviceTag: String,
    ): List<PrivateChannelEntry> {
        if (items.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val added = items.mapIndexed { idx, item ->
            val kind = if (item.isVideo || item.mime.startsWith("image/")) ChannelEntryKind.MEDIA else ChannelEntryKind.FILE
            val isAud = item.mime.startsWith("audio/")
            val isDoc = !item.isVideo && !isAud && !item.mime.startsWith("image/")
            PrivateChannelEntry(
                id = "ent_${UUID.randomUUID().toString().take(12)}",
                channelId = channelId,
                kind = kind,
                title = item.name,
                fileName = item.name,
                mime = item.mime,
                sizeBytes = item.size,
                source = GallerySource.LOCAL,
                originDeviceTag = originDeviceTag,
                folderPath = item.bucket,
                localUri = item.uri.toString(),
                isVideo = item.isVideo,
                isAudio = isAud,
                isDocument = isDoc,
                createdAtMs = now + idx,
                updatedAtMs = now + idx,
            )
        }
        synchronized(lock) {
            _entries.value = sortEntries(_entries.value + added)
            touchChannelLocked(channelId, now)
            saveLocked()
        }
        return added
    }

    fun addUploadedOrCustomEntry(
        channelId: String,
        kind: ChannelEntryKind,
        fileName: String,
        mime: String,
        sizeBytes: Long,
        source: GallerySource,
        originDeviceTag: String,
        folderPath: String,
        remoteItemId: String = "",
        localUri: String = "",
        sha256: String = "",
        chatId: Long = 0L,
        messageId: Long = 0L,
        fileId: Int = 0,
    ): PrivateChannelEntry {
        val now = System.currentTimeMillis()
        val isVid = mime.startsWith("video/")
        val isAud = mime.startsWith("audio/")
        val isDoc = !isVid && !isAud && !mime.startsWith("image/")
        val entry = PrivateChannelEntry(
            id = "ent_${UUID.randomUUID().toString().take(12)}",
            channelId = channelId,
            kind = kind,
            title = fileName,
            fileName = fileName,
            mime = mime,
            sizeBytes = sizeBytes,
            source = source,
            originDeviceTag = originDeviceTag,
            folderPath = folderPath,
            remoteItemId = remoteItemId,
            localUri = localUri,
            sha256 = sha256,
            chatId = chatId,
            messageId = messageId,
            fileId = fileId,
            isVideo = isVid,
            isAudio = isAud,
            isDocument = isDoc,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(lock) {
            _entries.value = sortEntries(_entries.value + entry)
            touchChannelLocked(channelId, now)
            saveLocked()
        }
        return entry
    }

    fun moveEntriesToChannel(entryIds: Collection<String>, targetChannelId: String) {
        if (entryIds.isEmpty()) return
        val idSet = entryIds.toSet()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            _entries.value = sortEntries(
                _entries.value.map { e ->
                    if (e.id in idSet) e.copy(channelId = targetChannelId, updatedAtMs = now) else e
                },
            )
            touchChannelLocked(targetChannelId, now)
            saveLocked()
        }
    }

    fun copyEntriesToChannel(entryIds: Collection<String>, targetChannelId: String) {
        if (entryIds.isEmpty()) return
        val idSet = entryIds.toSet()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val copies = _entries.value.filter { it.id in idSet }.mapIndexed { idx, e ->
                e.copy(
                    id = "ent_${UUID.randomUUID().toString().take(12)}",
                    channelId = targetChannelId,
                    pinned = false,
                    createdAtMs = now + idx,
                    updatedAtMs = now + idx,
                )
            }
            _entries.value = sortEntries(_entries.value + copies)
            touchChannelLocked(targetChannelId, now)
            saveLocked()
        }
    }

    /** Memperbarui referensi cloud pada entri channel saat file dipindah/diubah nama dari manajer folder. */
    fun updateCloudReference(
        source: GallerySource,
        oldRemoteId: String,
        newRemoteId: String,
        newName: String,
        newFolder: String,
        newChatId: Long = 0L,
        newMessageId: Long = 0L,
        newFileId: Int = 0,
    ) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            var changed = false
            _entries.value = sortEntries(
                _entries.value.map { e ->
                    if (e.source == source && e.remoteItemId == oldRemoteId) {
                        changed = true
                        e.copy(
                            remoteItemId = newRemoteId,
                            title = newName,
                            fileName = newName,
                            folderPath = newFolder,
                            chatId = if (newChatId != 0L) newChatId else e.chatId,
                            messageId = if (newMessageId != 0L) newMessageId else e.messageId,
                            fileId = if (newFileId != 0) newFileId else e.fileId,
                            updatedAtMs = now,
                        )
                    } else e
                },
            )
            if (changed) saveLocked()
        }
    }

    private fun touchChannelLocked(channelId: String, now: Long) {
        _channels.value = sortChannels(
            _channels.value.map { if (it.id == channelId) it.copy(updatedAtMs = now) else it },
        )
    }
}
