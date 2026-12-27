package com.nexoracloud.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Topic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.data.tdlib.FolderMediaStats
import com.nexoracloud.app.data.tdlib.TelegramChatDeleteAction
import com.nexoracloud.app.data.tdlib.TelegramFolderFilter
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Cache sesi untuk hasil probe jumlah media TDLib agar modal terbuka instan di kunjungan berikutnya. */
private val sessionProbeStatsCache = ConcurrentHashMap<Long, FolderMediaStats>()

fun invalidateTelegramProbeCache(canonicalChatId: Long) {
    sessionProbeStatsCache.remove(canonicalChatId)
}

/**
 * Struktur sub-folder, topik forum, root channel, dan kategori media untuk satu sumber chat.
 */
data class ChatSourceStructure(
    val virtualFolders: List<String> = emptyList(),
    val customFolders: Set<String> = emptySet(),
    val forumTopics: List<String> = emptyList(),
    val mediaCategories: List<String> = emptyList(),
    val hasRootMedia: Boolean = false,
    val folderStats: Map<String, FolderMediaStats> = emptyMap(),
    val rootStats: FolderMediaStats = FolderMediaStats(),
    val categoryStats: FolderMediaStats = FolderMediaStats(),
    val isProbing: Boolean = false,
) {
    /** Seluruh token filter aktif yang dapat dicentang untuk perhitungan `TriStateCheckbox`. */
    val allFilterTokens: List<String>
        get() = buildList {
            addAll(virtualFolders)
            forumTopics.forEach { add(TelegramFolderFilter.topicToken(it)) }
            if (showRootNode) add(TelegramFolderFilter.ROOT_TOKEN)
            mediaCategories.forEach { add(TelegramFolderFilter.categoryToken(it)) }
        }

    val showRootNode: Boolean
        get() = virtualFolders.isEmpty() || hasRootMedia

    val hasAnyContentNode: Boolean
        get() = virtualFolders.isNotEmpty() || forumTopics.isNotEmpty() || mediaCategories.isNotEmpty() || hasRootMedia

    fun isCustomFolder(path: String): Boolean =
        customFolders.any { it.equals(path, ignoreCase = true) }

    fun summaryBadge(): String {
        val parts = mutableListOf<String>()
        if (virtualFolders.isNotEmpty()) {
            parts += "${virtualFolders.size} sub-folder"
        } else {
            parts += "Root Channel"
        }
        if (forumTopics.isNotEmpty()) {
            parts += "${forumTopics.size} topik"
        }
        if (mediaCategories.isNotEmpty() && virtualFolders.isEmpty()) {
            parts += "${mediaCategories.size} kategori"
        }
        return parts.joinToString(" • ")
    }
}

data class TelegramChatStructuresCacheState(
    val byChat: Map<Long, ChatSourceStructure> = emptyMap(),
    val loading: Boolean = false,
    val probingCount: Int = 0,
)

@Composable
fun rememberTelegramChatStructuresCache(
    chats: List<CloudChat>,
    settings: SettingsStore,
    selfChatId: Long,
): TelegramChatStructuresCacheState {
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val customFoldersVersion = settings.customChatFolders
    var state by remember { mutableStateOf(TelegramChatStructuresCacheState(loading = true)) }

    LaunchedEffect(chats, selfChatId, indexTick, customFoldersVersion) {
        val titlesByCanon = chats.associate {
            TelegramFolderFilter.canonicalChatId(it.chatId, selfChatId) to it.title
        }
        val dbSummaries = withContext(Dispatchers.IO) {
            runCatching {
                Graph.indexDb.getTelegramChatStructures(
                    selfChatId = selfChatId,
                    chatTitlesById = titlesByCanon,
                )
            }.getOrDefault(emptyMap())
        }

        fun buildMap(
            probed: Map<Long, FolderMediaStats>,
            probingIds: Set<Long>,
        ): Map<Long, ChatSourceStructure> {
            val out = LinkedHashMap<Long, ChatSourceStructure>()
            for (chat in chats) {
                val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfChatId)
                val db = dbSummaries[canonId]
                val customList = settings.customFoldersForChat(canonId, selfChatId)
                val customSet = customList.toSet()
                val mergedVirtual = TelegramFolderFilter.expandWithAncestors(
                    (db?.virtualFolders.orEmpty() + customList).distinct(),
                )
                val dbStats = db?.categoryStats ?: FolderMediaStats()
                val probeStats = probed[canonId]
                val effectiveStats = when {
                    !dbStats.isEmpty -> dbStats
                    probeStats != null -> probeStats
                    else -> FolderMediaStats()
                }
                val rootSt = when {
                    db != null && !db.rootStats.isEmpty -> db.rootStats
                    mergedVirtual.isEmpty() && !effectiveStats.isEmpty -> effectiveStats
                    else -> FolderMediaStats()
                }
                val categories = effectiveStats.availableCategoryKeys()
                out[canonId] = ChatSourceStructure(
                    virtualFolders = mergedVirtual,
                    customFolders = customSet,
                    forumTopics = chat.forumTopics.filter { it.isNotBlank() }.distinct(),
                    mediaCategories = categories,
                    hasRootMedia = !rootSt.isEmpty,
                    folderStats = db?.folderStats.orEmpty(),
                    rootStats = rootSt,
                    categoryStats = effectiveStats,
                    isProbing = canonId in probingIds,
                )
            }
            return out
        }

        val toProbe = chats.filter { chat ->
            val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfChatId)
            val dbEmpty = dbSummaries[canonId]?.categoryStats?.isEmpty ?: true
            dbEmpty && !sessionProbeStatsCache.containsKey(canonId)
        }
        val initialProbing = toProbe.map {
            TelegramFolderFilter.canonicalChatId(it.chatId, selfChatId)
        }.toSet()

        state = TelegramChatStructuresCacheState(
            byChat = buildMap(sessionProbeStatsCache, initialProbing),
            loading = false,
            probingCount = initialProbing.size,
        )

        if (toProbe.isNotEmpty()) {
            val semaphore = Semaphore(3)
            withContext(Dispatchers.IO) {
                coroutineScope {
                    toProbe.map { chat ->
                        async {
                            val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfChatId)
                            val stats = semaphore.withPermit {
                                runCatching { Graph.td.probeChatMediaCounts(chat.realChatId) }
                                    .getOrDefault(FolderMediaStats())
                            }
                            sessionProbeStatsCache[canonId] = stats
                        }
                    }.awaitAll()
                }
            }
            state = TelegramChatStructuresCacheState(
                byChat = buildMap(sessionProbeStatsCache, emptySet()),
                loading = false,
                probingCount = 0,
            )
        }
    }
    return state
}

private fun channelTypeIcon(type: String): ImageVector = when (type) {
    "saved" -> Icons.Rounded.Bookmark
    "bot" -> Icons.Rounded.SmartToy
    "private" -> Icons.Rounded.Person
    "forum" -> Icons.Rounded.Forum
    "supergroup" -> Icons.Rounded.Group
    else -> Icons.Rounded.Campaign
}

private fun categoryIcon(catKey: String): ImageVector = when (catKey.lowercase()) {
    "photo", "image" -> Icons.Rounded.Image
    "video" -> Icons.Rounded.VideoLibrary
    "audio" -> Icons.Rounded.Audiotrack
    else -> Icons.Rounded.Description
}

/**
 * Baris sumber channel Telegram expandable untuk semua tipe chat (Saved Messages, private/bot,
 * supergroup, forum, channel) lengkap dengan:
 * - Virtual sub-folder + folder custom (`+ Folder Custom` & hapus folder custom)
 * - Topik forum
 * - Node eksplisit `Root Channel` jika belum ada folder virtual
 * - Kategori media otomatis (Foto/Video/Dokumen/Audio) + statistik opsional
 * - Menu `⋮` Hapus Chat (dilindungi khusus Saved Messages)
 */
@Composable
fun TelegramChannelTreeRow(
    chat: CloudChat,
    selfChatId: Long,
    selectionMap: Map<Long, Set<String>>,
    structure: ChatSourceStructure,
    expanded: Boolean,
    showLeadingIcon: Boolean,
    showMediaCounts: Boolean,
    subtitleText: String,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleToken: (String) -> Unit,
    onCreateCustomFolder: () -> Unit,
    onDeleteCustomFolder: (String) -> Unit,
    onSelectDeleteAction: (TelegramChatDeleteAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfChatId)
    val selectedSet = selectionMap[canonId]
    val allTokens = structure.allFilterTokens
    val checkState = TelegramFolderFilter.parentCheckState(selectedSet, allTokens)
    val isActive = checkState != ToggleableState.Off
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = tween(durationMillis = 200),
        label = "channel_expand_rotation",
    )
    var menuExpanded by remember { mutableStateOf(false) }
    val deleteActions = remember(chat) { availableDeleteActionsFor(chat) }

    val containerBg = when (checkState) {
        ToggleableState.On -> t.accent.copy(alpha = 0.14f)
        ToggleableState.Indeterminate -> t.accent.copy(alpha = 0.09f)
        ToggleableState.Off -> t.palette.variant.copy(alpha = 0.62f)
    }

    val statusSuffix = when {
        checkState == ToggleableState.Indeterminate && selectedSet != null ->
            " • ${selectedSet.size} filter aktif"
        else -> " • ${structure.summaryBadge()}"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(containerBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable { onToggleParent() }
                .padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                .testTag("channel_row_$canonId"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TriStateCheckbox(
                state = checkState,
                onClick = onToggleParent,
                colors = CheckboxDefaults.colors(
                    checkedColor = t.accent,
                    uncheckedColor = t.palette.muted,
                    checkmarkColor = Color.White,
                ),
                modifier = Modifier
                    .testTag("channel_checkbox_$canonId")
                    .semantics {
                        contentDescription = when (checkState) {
                            ToggleableState.On -> "Pilih ${chat.title}, semua isi aktif"
                            ToggleableState.Indeterminate -> "Pilih ${chat.title}, sebagian filter aktif"
                            ToggleableState.Off -> "Pilih ${chat.title}, tidak aktif"
                        }
                    },
            )
            if (showLeadingIcon) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accent.copy(alpha = if (isActive) 0.18f else 0.11f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = channelTypeIcon(chat.type),
                        contentDescription = null,
                        tint = t.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(
                    text = chat.title,
                    color = t.palette.text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "$subtitleText$statusSuffix",
                        color = if (checkState == ToggleableState.Indeterminate) t.accent else t.palette.muted,
                        fontSize = 11.2.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (structure.isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(10.dp),
                            color = t.accent,
                            strokeWidth = 1.6.dp,
                        )
                    }
                }
                if (showMediaCounts && !structure.categoryStats.isEmpty) {
                    Text(
                        text = structure.categoryStats.formatCompact(),
                        color = t.accent.copy(alpha = 0.85f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (chat.isSavedMessages) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("channel_protected_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Dilindungi",
                        tint = t.accent,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = "Dilindungi",
                        color = t.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else if (deleteActions.isNotEmpty()) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("channel_menu_$canonId"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Menu aksi untuk ${chat.title}",
                            tint = t.palette.muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        deleteActions.forEach { action ->
                            val isDanger = action.isDestructiveTdlib
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = action.label,
                                        color = if (isDanger) Color(0xFFDC2626) else t.palette.text,
                                        fontWeight = if (action == TelegramChatDeleteAction.DELETE_CHAT) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.sp,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onSelectDeleteAction(action)
                                },
                                modifier = Modifier.testTag("channel_action_${canonId}_${action.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.testTag("channel_expand_$canonId"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) {
                        "Tutup isi ${chat.title}"
                    } else {
                        "Tampilkan isi ${chat.title}"
                    },
                    tint = t.palette.text,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(arrowRotation),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .padding(horizontal = 6.dp)
                        .background(t.palette.muted.copy(alpha = 0.16f)),
                )
                Spacer(Modifier.height(2.dp))

                // 1. Sub-folder virtual (indeks + custom)
                if (structure.virtualFolders.isNotEmpty()) {
                    structure.virtualFolders.forEach { path ->
                        val depth = TelegramFolderFilter.folderDepth(path).coerceAtMost(4)
                        val sfState = TelegramFolderFilter.subfolderCheckState(selectedSet, path, allTokens)
                        val isCustom = structure.isCustomFolder(path)
                        val stats = structure.folderStats[path]
                        val sfTagSuffix = path.hashCode().toUInt().toString(16)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (sfState != ToggleableState.Off) t.accent.copy(alpha = 0.08f)
                                    else Color.Transparent,
                                )
                                .clickable { onToggleToken(path) }
                                .padding(start = (4 + depth * 12).dp, end = if (isCustom) 0.dp else 8.dp)
                                .testTag("subfolder_row_${canonId}_$sfTagSuffix"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "↳",
                                color = t.palette.muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            TriStateCheckbox(
                                state = sfState,
                                onClick = { onToggleToken(path) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = t.accent,
                                    uncheckedColor = t.palette.muted,
                                    checkmarkColor = Color.White,
                                ),
                                modifier = Modifier
                                    .testTag("subfolder_checkbox_${canonId}_$sfTagSuffix")
                                    .semantics {
                                        contentDescription = when (sfState) {
                                            ToggleableState.On -> "Sub-folder $path dipilih"
                                            ToggleableState.Indeterminate -> "Sub-folder $path sebagian dipilih"
                                            ToggleableState.Off -> "Sub-folder $path tidak dipilih"
                                        }
                                    },
                            )
                            Icon(
                                imageVector = if (isCustom) Icons.Rounded.FolderSpecial else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (sfState != ToggleableState.Off) t.accent else t.palette.muted,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (isCustom) "$path (Custom)" else path,
                                    color = t.palette.text,
                                    fontWeight = if (sfState != ToggleableState.Off) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (showMediaCounts && stats != null && !stats.isEmpty) {
                                    Text(
                                        text = stats.formatCompact(),
                                        color = t.palette.muted,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isCustom) {
                                IconButton(
                                    onClick = { onDeleteCustomFolder(path) },
                                    modifier = Modifier.testTag("delete_custom_folder_${canonId}_$sfTagSuffix"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus folder custom $path",
                                        tint = Color(0xFFDC2626),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Topik Forum (bila supergroup memiliki forumTopics)
                if (structure.forumTopics.isNotEmpty()) {
                    structure.forumTopics.forEach { topic ->
                        val token = TelegramFolderFilter.topicToken(topic)
                        val st = TelegramFolderFilter.subfolderCheckState(selectedSet, token, allTokens)
                        val tag = token.hashCode().toUInt().toString(16)
                        SubTokenRow(
                            icon = Icons.Rounded.Topic,
                            title = topic,
                            subtitle = "Topik Forum",
                            state = st,
                            tag = "topic_row_${canonId}_$tag",
                            onClick = { onToggleToken(token) },
                        )
                    }
                }

                // 3. Node eksplisit Root Channel bila belum ada folder virtual atau ada media di root
                if (structure.showRootNode) {
                    val rootState = TelegramFolderFilter.subfolderCheckState(
                        selectedSet,
                        TelegramFolderFilter.ROOT_TOKEN,
                        allTokens,
                    )
                    val rootSubtitle = buildString {
                        if (structure.virtualFolders.isEmpty()) {
                            append("Belum ada folder virtual — media berada di root channel")
                        } else {
                            append("Media langsung di root channel (tanpa folder)")
                        }
                        if (showMediaCounts && !structure.rootStats.isEmpty) {
                            append(" • ")
                            append(structure.rootStats.formatCompact())
                        }
                    }
                    SubTokenRow(
                        icon = Icons.Rounded.Folder,
                        title = "Root Channel",
                        subtitle = rootSubtitle,
                        state = rootState,
                        tag = "root_channel_row_$canonId",
                        onClick = { onToggleToken(TelegramFolderFilter.ROOT_TOKEN) },
                    )
                }

                // 4. Kategori Media Otomatis (Foto / Video / Dokumen / Audio)
                if (structure.mediaCategories.isNotEmpty()) {
                    structure.mediaCategories.forEach { catKey ->
                        val token = TelegramFolderFilter.categoryToken(catKey)
                        val st = TelegramFolderFilter.subfolderCheckState(selectedSet, token, allTokens)
                        val count = structure.categoryStats.countForCategory(catKey)
                        val sub = if (showMediaCounts && count > 0) "$count item" else "Kategori media"
                        SubTokenRow(
                            icon = categoryIcon(catKey),
                            title = TelegramFolderFilter.categoryLabel(catKey),
                            subtitle = sub,
                            state = st,
                            tag = "category_row_${canonId}_$catKey",
                            onClick = { onToggleToken(token) },
                        )
                    }
                }

                // 5. Tombol Buat Folder Custom (selalu tersedia di setiap channel termasuk Saved Messages)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, start = 4.dp, end = 4.dp)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accent.copy(alpha = 0.12f))
                        .clickable { onCreateCustomFolder() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("add_custom_folder_$canonId"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Buat folder custom di ${chat.title}",
                        tint = t.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Folder Custom",
                        color = t.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubTokenRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    state: ToggleableState,
    tag: String,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (state != ToggleableState.Off) t.accent.copy(alpha = 0.08f) else Color.Transparent)
            .clickable { onClick() }
            .padding(start = 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "↳",
            color = t.palette.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        TriStateCheckbox(
            state = state,
            onClick = onClick,
            colors = CheckboxDefaults.colors(
                checkedColor = t.accent,
                uncheckedColor = t.palette.muted,
                checkmarkColor = Color.White,
            ),
            modifier = Modifier.semantics {
                contentDescription = if (state == ToggleableState.On) "$title dipilih" else "$title tidak dipilih"
            },
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (state != ToggleableState.Off) t.accent else t.palette.muted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = t.palette.text,
                fontWeight = if (state != ToggleableState.Off) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = t.palette.muted,
                fontSize = 10.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
