package com.nexoracloud.app.data.tdlib

import androidx.compose.ui.state.ToggleableState
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Model & mesin aturan kanonik untuk filter sumber channel + sub-folder virtual Telegram.
 *
 * Prinsip utama:
 * - Saved Messages selalu dikanonikalisasi ke `chatId = 0L` agar alias `0L` vs `selfChatId`
 *   tidak pernah masuk dua kali ke state, hitungan tombol `Terapkan (X)`, maupun kueri galeri.
 * - Struktur filter berupa `Map<Long, Set<String>>` di mana himpunan kosong atau `setOf("*")`
 *   berarti seluruh isi channel (termasuk semua sub-folder virtual).
 * - Pencocokan sub-folder bersifat rekursif: memilih `Cadangan` otomatis mencakup `Cadangan`,
 *   `Cadangan/Camera`, `Cadangan/WhatsApp Images`, dan seluruh turunannya.
 */
object TelegramFolderFilter {
    const val ALL_FOLDERS = "*"
    const val SAVED_MESSAGES_CANONICAL_ID = 0L
    const val ROOT_TOKEN = "__root__"
    const val CATEGORY_PREFIX = "__cat__:"
    const val TOPIC_PREFIX = "__topic__:"

    private val defaultChatLabels = setOf(
        "saved messages (pribadi)",
        "saved messages",
        "telegram",
    )

    fun categoryToken(catKey: String): String = "$CATEGORY_PREFIX${catKey.trim().lowercase(Locale.ROOT)}"
    fun topicToken(topicName: String): String = "$TOPIC_PREFIX${topicName.trim()}"
    fun isSpecialToken(token: String): Boolean {
        val t = token.trim()
        return t == ROOT_TOKEN || t.startsWith(CATEGORY_PREFIX) || t.startsWith(TOPIC_PREFIX)
    }

    fun categoryLabel(catKey: String): String = when (catKey.trim().lowercase(Locale.ROOT)) {
        "photo", "image" -> "Foto"
        "video" -> "Video"
        "document" -> "Dokumen"
        "audio" -> "Audio"
        else -> catKey.replaceFirstChar { it.uppercaseChar() }
    }

    fun inferCategoryKey(mediaKind: String, mime: String = "", name: String = ""): String {
        val k = mediaKind.trim().lowercase(Locale.ROOT)
        if (k == "image" || k == "photo") return "photo"
        if (k == "video") return "video"
        if (k == "audio") return "audio"
        if (k == "document") return "document"
        val m = mime.trim().lowercase(Locale.ROOT)
        return when {
            m.startsWith("image/") -> "photo"
            m.startsWith("video/") -> "video"
            m.startsWith("audio/") -> "audio"
            m.isNotEmpty() -> "document"
            name.lowercase(Locale.ROOT).let {
                it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp") || it.endsWith(".heic")
            } -> "photo"
            name.lowercase(Locale.ROOT).let {
                it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".mov") || it.endsWith(".webm")
            } -> "video"
            name.lowercase(Locale.ROOT).let {
                it.endsWith(".mp3") || it.endsWith(".m4a") || it.endsWith(".wav") || it.endsWith(".ogg") || it.endsWith(".flac")
            } -> "audio"
            else -> "document"
        }
    }

    fun canonicalChatId(chatId: Long, selfChatId: Long = 0L): Long {
        return if (chatId == 0L || (selfChatId != 0L && chatId == selfChatId)) {
            SAVED_MESSAGES_CANONICAL_ID
        } else {
            chatId
        }
    }

    /** Kunci deduplikasi kanonik untuk item galeri Telegram dan pengamanan aksi hapus tunggal. */
    fun galleryDedupKey(chatId: Long, messageId: Long, selfChatId: Long = 0L): String =
        "${canonicalChatId(chatId, selfChatId)}_${messageId}"

    fun normalizeFolderPath(raw: String): String {
        val base = raw
            .substringBefore(" • ")
            .replace('\\', '/')
            .trim()
        if (base.isEmpty()) return ""
        return base
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("/")
    }

    /**
     * Mengekstrak path sub-folder virtual murni dan membuang fallback judul channel otomatis
     * agar judul channel tidak tampil berulang sebagai sub-folder palsu.
     */
    fun extractVirtualSubfolder(rawFolder: String, chatTitle: String = ""): String {
        val norm = normalizeFolderPath(rawFolder)
        if (norm.isEmpty()) return ""
        val lower = norm.lowercase(Locale.ROOT)
        if (lower in defaultChatLabels) return ""
        val titleNorm = normalizeFolderPath(chatTitle).lowercase(Locale.ROOT)
        if (titleNorm.isNotEmpty() && lower == titleNorm) return ""
        return norm
    }

    /**
     * Memecah seluruh path anak menjadi daftar pohon lengkap dengan folder induknya
     * dalam urutan hierarki alami (mis. `Cadangan`, `Cadangan/Camera`, `Cadangan/WhatsApp Images`).
     */
    fun expandWithAncestors(paths: Collection<String>): List<String> {
        val byLower = LinkedHashMap<String, String>()
        for (raw in paths) {
            val clean = normalizeFolderPath(raw)
            if (clean.isEmpty()) continue
            val parts = clean.split('/')
            val acc = StringBuilder()
            for (part in parts) {
                if (acc.isNotEmpty()) acc.append('/')
                acc.append(part)
                val built = acc.toString()
                byLower.putIfAbsent(built.lowercase(Locale.ROOT), built)
            }
        }
        return byLower.values.sortedWith(
            Comparator { a, b ->
                val sa = a.split('/')
                val sb = b.split('/')
                val minLen = minOf(sa.size, sb.size)
                for (i in 0 until minLen) {
                    val cmp = sa[i].lowercase(Locale.ROOT).compareTo(sb[i].lowercase(Locale.ROOT))
                    if (cmp != 0) return@Comparator cmp
                }
                sa.size.compareTo(sb.size)
            },
        )
    }

    fun folderDepth(path: String): Int {
        val clean = normalizeFolderPath(path)
        return if (clean.isEmpty()) 0 else clean.count { it == '/' }
    }

    fun isWholeChannelSelected(selectedFolders: Set<String>?): Boolean =
        selectedFolders != null && (selectedFolders.isEmpty() || ALL_FOLDERS in selectedFolders)

    fun canonicalizeFolderMap(
        raw: Map<Long, Set<String>>,
        selfChatId: Long = 0L,
    ): Map<Long, Set<String>> {
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Long, Set<String>>()
        for ((cid, folders) in raw) {
            val canonId = canonicalChatId(cid, selfChatId)
            val existing = out[canonId]
            val incomingClean = if (folders.isEmpty() || ALL_FOLDERS in folders) {
                emptySet()
            } else {
                compactRecursiveSelection(folders)
            }
            out[canonId] = when {
                existing == null -> incomingClean
                existing.isEmpty() || incomingClean.isEmpty() -> emptySet()
                else -> compactRecursiveSelection(existing + incomingClean)
            }
        }
        return out
    }

    fun canonicalizeChatIds(ids: Set<Long>, selfChatId: Long = 0L): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        return ids.mapTo(LinkedHashSet()) { canonicalChatId(it, selfChatId) }
    }

    /** Membuang path anak yang sudah tercakup oleh path induk terpilih agar filter ringkas. */
    fun compactRecursiveSelection(folders: Collection<String>): Set<String> {
        val cleaned = folders
            .map { raw -> if (isSpecialToken(raw)) raw.trim() else normalizeFolderPath(raw) }
            .filter { it.isNotEmpty() && it != ALL_FOLDERS }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedBy { it.length }
        val result = LinkedHashSet<String>()
        for (candidate in cleaned) {
            val covered = result.any { parent -> coversPath(parent, candidate) }
            if (!covered) result += candidate
        }
        return result
    }

    fun coversPath(selectedPath: String, candidatePath: String): Boolean {
        val sRaw = selectedPath.trim()
        val cRaw = candidatePath.trim()
        if (isSpecialToken(sRaw) || isSpecialToken(cRaw)) {
            return sRaw.equals(cRaw, ignoreCase = true)
        }
        val s = normalizeFolderPath(sRaw).lowercase(Locale.ROOT)
        val c = normalizeFolderPath(cRaw).lowercase(Locale.ROOT)
        if (s.isEmpty() || c.isEmpty()) return false
        if (s == ALL_FOLDERS) return true
        return c == s || c.startsWith("$s/")
    }

    /** Pencocokan rekursif terhadap media berdasarkan peta filter channel -> sub-folder / root / kategori / topik. */
    fun matchesFilter(
        filterMap: Map<Long, Set<String>>,
        chatId: Long,
        rawMediaFolder: String,
        chatTitle: String = "",
        selfChatId: Long = 0L,
        mediaKind: String = "",
        mime: String = "",
        name: String = "",
    ): Boolean {
        val canonId = canonicalChatId(chatId, selfChatId)
        val selected = filterMap[canonId] ?: return false
        if (isWholeChannelSelected(selected)) return true
        val mediaFolder = extractVirtualSubfolder(rawMediaFolder, chatTitle)
        val catKey = inferCategoryKey(mediaKind, mime, name)
        return selected.any { sel ->
            when {
                sel == ALL_FOLDERS -> true
                sel == ROOT_TOKEN -> mediaFolder.isEmpty()
                sel.startsWith(CATEGORY_PREFIX) -> sel.removePrefix(CATEGORY_PREFIX).equals(catKey, ignoreCase = true)
                sel.startsWith(TOPIC_PREFIX) -> {
                    val topic = sel.removePrefix(TOPIC_PREFIX).trim()
                    topic.isNotEmpty() && mediaFolder.contains(topic, ignoreCase = true)
                }
                else -> mediaFolder.isNotEmpty() && coversPath(sel, mediaFolder)
            }
        }
    }

    fun leafPaths(expandedPaths: List<String>): List<String> {
        if (expandedPaths.isEmpty()) return emptyList()
        val norm = expandedPaths.map { normalizeFolderPath(it) }.filter { it.isNotEmpty() }
        return norm.filter { p ->
            val prefix = "${p.lowercase(Locale.ROOT)}/"
            norm.none { other -> other.lowercase(Locale.ROOT).startsWith(prefix) }
        }
    }

    fun isSubfolderChecked(selectedFolders: Set<String>?, path: String): Boolean {
        if (selectedFolders == null) return false
        if (isWholeChannelSelected(selectedFolders)) return true
        val clean = if (isSpecialToken(path)) path.trim() else normalizeFolderPath(path)
        return selectedFolders.any { sel -> coversPath(sel, clean) }
    }

    fun subfolderCheckState(
        selectedFolders: Set<String>?,
        path: String,
        allKnownSubfolders: List<String>,
    ): ToggleableState {
        if (selectedFolders == null) return ToggleableState.Off
        if (isWholeChannelSelected(selectedFolders)) return ToggleableState.On
        if (isSpecialToken(path)) {
            return if (isSubfolderChecked(selectedFolders, path)) ToggleableState.On else ToggleableState.Off
        }
        val clean = normalizeFolderPath(path)
        if (isSubfolderChecked(selectedFolders, clean)) return ToggleableState.On
        val descendants = leafPaths(expandWithAncestors(allKnownSubfolders.filterNot { isSpecialToken(it) }))
            .filter { coversPath(clean, it) && !it.equals(clean, ignoreCase = true) }
        if (descendants.isEmpty()) return ToggleableState.Off
        val checkedCount = descendants.count { isSubfolderChecked(selectedFolders, it) }
        return when (checkedCount) {
            0 -> ToggleableState.Off
            descendants.size -> ToggleableState.On
            else -> ToggleableState.Indeterminate
        }
    }

    fun parentCheckState(
        selectedFolders: Set<String>?,
        knownSubfolders: List<String>,
    ): ToggleableState {
        if (selectedFolders == null) return ToggleableState.Off
        if (isWholeChannelSelected(selectedFolders)) return ToggleableState.On
        val specialKnown = knownSubfolders.filter { isSpecialToken(it) }.distinct()
        val pathLeaves = leafPaths(expandWithAncestors(knownSubfolders.filterNot { isSpecialToken(it) }))
        val leaves = pathLeaves + specialKnown
        if (leaves.isNotEmpty() && leaves.all { isSubfolderChecked(selectedFolders, it) }) {
            return ToggleableState.On
        }
        return ToggleableState.Indeterminate
    }

    fun toggleParentChannel(
        current: Map<Long, Set<String>>,
        chatId: Long,
        selfChatId: Long = 0L,
    ): Map<Long, Set<String>> {
        val canonId = canonicalChatId(chatId, selfChatId)
        val next = LinkedHashMap(canonicalizeFolderMap(current, selfChatId))
        val existing = next[canonId]
        if (existing != null && isWholeChannelSelected(existing)) {
            next.remove(canonId)
        } else {
            next[canonId] = emptySet()
        }
        return next
    }

    fun toggleSubfolder(
        current: Map<Long, Set<String>>,
        chatId: Long,
        subfolderPath: String,
        allKnownSubfolders: List<String>,
        selfChatId: Long = 0L,
    ): Map<Long, Set<String>> {
        val canonId = canonicalChatId(chatId, selfChatId)
        val rawTarget = subfolderPath.trim()
        val isSpecial = isSpecialToken(rawTarget)
        val target = if (isSpecial) rawTarget else normalizeFolderPath(rawTarget)
        if (target.isEmpty()) return toggleParentChannel(current, canonId, selfChatId)

        val specialKnown = allKnownSubfolders.filter { isSpecialToken(it) }.distinct()
        val pathKnown = expandWithAncestors(allKnownSubfolders.filterNot { isSpecialToken(it) })
        val expandedKnown = pathKnown + specialKnown
        val leaves = leafPaths(pathKnown) + specialKnown
        val next = LinkedHashMap(canonicalizeFolderMap(current, selfChatId))
        val currentSet = next[canonId]
        val wasChecked = isSubfolderChecked(currentSet, target)

        val updatedLeaves: Set<String> = if (!wasChecked) {
            val base = if (currentSet == null || isWholeChannelSelected(currentSet)) emptySet() else currentSet
            compactRecursiveSelection(base + target)
        } else {
            val baseLeafSet = if (currentSet == null || isWholeChannelSelected(currentSet)) {
                leaves.toSet()
            } else {
                leaves.filter { path -> isSubfolderChecked(currentSet, path) }.toSet()
            }
            // Pertahankan folder selain target, turunannya, dan induk langsung yang tidak lagi penuh.
            val remaining = baseLeafSet.filterNot { candidate ->
                coversPath(target, candidate) || coversPath(candidate, target)
            }
            // Jika sebelumnya ada path spesifik di luar known list, jaga tetap utuh.
            val preservedCustom = if (currentSet != null && !isWholeChannelSelected(currentSet)) {
                currentSet.filterNot { sel ->
                    coversPath(target, sel) || coversPath(sel, target)
                }
            } else {
                emptyList()
            }
            compactRecursiveSelection(remaining + preservedCustom)
        }

        if (updatedLeaves.isEmpty()) {
            next.remove(canonId)
        } else if (
            leaves.isNotEmpty() &&
            leaves.all { path -> updatedLeaves.any { sel -> coversPath(sel, path) } }
        ) {
            // Normalisasi ke "seluruh channel" bila semua sub-folder daun yang diketahui telah dicentang.
            next[canonId] = emptySet()
        } else {
            next[canonId] = updatedLeaves
        }
        return next
    }

    fun encodeFolderMapJson(map: Map<Long, Set<String>>, selfChatId: Long = 0L): String {
        val canon = canonicalizeFolderMap(map, selfChatId)
        val obj = JSONObject()
        for ((cid, folders) in canon) {
            val arr = JSONArray()
            if (folders.isNotEmpty() && ALL_FOLDERS !in folders) {
                folders.forEach { arr.put(it) }
            }
            obj.put(cid.toString(), arr)
        }
        return obj.toString()
    }

    fun decodeFolderMapJson(raw: String, selfChatId: Long = 0L): Map<Long, Set<String>> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<Long, Set<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val cid = key.trim().toLongOrNull() ?: continue
                val arr = obj.optJSONArray(key)
                val folders = LinkedHashSet<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val f = arr.optString(i, "").trim()
                        if (f.isNotEmpty() && f != ALL_FOLDERS) {
                            folders += if (isSpecialToken(f)) f else normalizeFolderPath(f)
                        }
                    }
                }
                map[cid] = folders
            }
            canonicalizeFolderMap(map, selfChatId)
        }.getOrDefault(emptyMap())
    }
}
