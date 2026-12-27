package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.data.tdlib.TelegramFolderFilter
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.TelegramChannelTreeRow
import com.nexoracloud.app.ui.components.pressable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SmartToy
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.tdlib.TelegramChatDeleteAction
import com.nexoracloud.app.ui.components.ChatSourceStructure
import com.nexoracloud.app.ui.components.ConfirmDeleteCustomFolderDialog
import com.nexoracloud.app.ui.components.CreateCustomFolderDialog
import com.nexoracloud.app.ui.components.RestoreHiddenChatsDialog
import com.nexoracloud.app.ui.components.TelegramChatDeleteDoubleConfirmDialog
import com.nexoracloud.app.ui.components.executeTelegramChatAction
import com.nexoracloud.app.ui.components.rememberTelegramChatStructuresCache
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ShortcutNavigationBus
import kotlinx.coroutines.launch

private fun chatIcon(type: String): ImageVector = when (type) {
    "saved" -> Icons.Rounded.Bookmark
    "bot" -> Icons.Rounded.SmartToy
    "private" -> Icons.Rounded.Person
    "forum" -> Icons.Rounded.Forum
    "supergroup" -> Icons.Rounded.Group
    else -> Icons.Rounded.Campaign
}

@Composable
fun ChannelsScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()

    var mode by remember { mutableStateOf("write") } // write | read
    var chats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newTitle by remember { mutableStateOf("Nexora Cloud") }
    var creating by remember { mutableStateOf(false) }
    val selfId = auth.selfChatId
    val showMediaCounts = settings.featureEnabled(FeatureSwitches.SHOW_FOLDER_MEDIA_COUNTS)
    var checkedReadFolders by remember(settings.readChatFolders, selfId) {
        mutableStateOf(TelegramFolderFilter.canonicalizeFolderMap(settings.readChatFolders, selfId))
    }
    var expandedChatIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var autoExpandedOnce by remember { mutableStateOf(false) }

    var createFolderForChat by remember { mutableStateOf<CloudChat?>(null) }
    var deleteCustomTarget by remember { mutableStateOf<Pair<CloudChat, String>?>(null) }
    var pendingDelete by remember { mutableStateOf<Pair<CloudChat, TelegramChatDeleteAction>?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var showRestoreHidden by remember { mutableStateOf(false) }

    val hiddenIds = settings.hiddenReadChatIds
    val visibleReadChats = remember(chats, hiddenIds, selfId) {
        chats.filter { c ->
            c.isSavedMessages || TelegramFolderFilter.canonicalChatId(c.chatId, selfId) !in hiddenIds
        }
    }
    val hiddenChats = remember(chats, hiddenIds, selfId) {
        chats.filter { c ->
            !c.isSavedMessages && TelegramFolderFilter.canonicalChatId(c.chatId, selfId) in hiddenIds
        }
    }
    val structuresCache = rememberTelegramChatStructuresCache(
        chats = visibleReadChats,
        settings = settings,
        selfChatId = selfId,
    )

    LaunchedEffect(auth.ready) {
        if (!auth.ready) return@LaunchedEffect
        loading = true
        error = null
        try {
            chats = Graph.td.getChats(150, writableOnly = false).distinctBy {
                TelegramFolderFilter.canonicalChatId(it.chatId, selfId)
            }
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    LaunchedEffect(structuresCache.byChat) {
        if (!autoExpandedOnce && structuresCache.byChat.isNotEmpty()) {
            val partialIds = checkedReadFolders.entries
                .filter { (cid, set) ->
                    set.isNotEmpty() && structuresCache.byChat[cid]?.hasAnyContentNode == true
                }
                .map { it.key }
                .toSet()
            if (partialIds.isNotEmpty()) expandedChatIds = partialIds
            autoExpandedOnce = true
        }
    }

    val shownChats = remember(chats, visibleReadChats, mode) {
        if (mode == "write") chats.filter { it.canPost } else visibleReadChats
    }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        PinnedScreenHeader(
            "Channel Telegram",
            onBack,
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).clipToBounds().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {

        item {
            GlassSurface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                onClick = { ShortcutNavigationBus.emit(ShortcutNavigationBus.ACTION_DEVICE_CHANNELS) },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Campaign, contentDescription = "Channel Pribadi", tint = t.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Channel Pribadi & Folder HP", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "Buat channel khusus catatan, file & media serta pindah/salin antar Folder HP.",
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }
        }

        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape, strong = true) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("write" to "Tujuan Unggah (Tulis)", "read" to "Filter Galeri (Baca)").forEach { (id, label) ->
                        val sel = mode == id
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (sel) t.accent else Color.Transparent)
                                .pressable { mode = id }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (sel) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (mode == "write") {
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Buat channel privat baru", color = t.palette.text, fontWeight = FontWeight.ExtraBold)
                        GlassField(newTitle, { newTitle = it }, "Nama channel")
                        PrimaryButton(
                            "Buat & jadikan tujuan unggah", {
                                scope.launch {
                                    creating = true
                                    try {
                                        val c = Graph.td.createPrivateChannel(newTitle)
                                        settings.setCloudChat(c.chatId, c.title)
                                        Toast.makeText(ctx, "Channel \"${c.title}\" dibuat", Toast.LENGTH_SHORT).show()
                                        onBack()
                                    } catch (e: Exception) {
                                        Toast.makeText(ctx, e.message ?: "Gagal membuat channel", Toast.LENGTH_LONG).show()
                                    } finally { creating = false }
                                }
                            },
                            loading = creating, enabled = auth.ready,
                        )
                    }
                }
            }
            item {
                Text(
                    "Pilih channel tujuan unggahan (hanya chat/channel dengan izin tulis)",
                    color = t.palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp),
                )
            }
        } else {
            item {
                val activeCount = checkedReadFolders.size
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Checklist Channel Galeri Telegram", color = t.palette.text, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Centang channel atau perluas panah untuk memilih sub-folder virtual, topik forum, Root Channel, atau kategori media.",
                            color = t.palette.muted, fontSize = 12.sp,
                        )
                        if (hiddenChats.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(t.accent.copy(alpha = 0.12f))
                                    .clickable { showRestoreHidden = true }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("channels_show_hidden_chip"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = "Pulihkan chat tersembunyi", tint = t.accent, modifier = Modifier.size(18.dp))
                                Text("Tampilkan chat tersembunyi (${hiddenChats.size})", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                        if ((structuresCache.loading || structuresCache.probingCount > 0) && !loading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(14.dp), color = t.accent, strokeWidth = 2.dp)
                                Text(
                                    if (structuresCache.probingCount > 0) {
                                        "Memindai kategori media ringan (${structuresCache.probingCount} chat)…"
                                    } else {
                                        "Memuat indeks sub-folder lokal…"
                                    },
                                    color = t.palette.muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                "Pilih Semua",
                                {
                                    checkedReadFolders = visibleReadChats.associate {
                                        TelegramFolderFilter.canonicalChatId(it.chatId, selfId) to emptySet()
                                    }
                                },
                                Modifier.weight(1f),
                                tonal = true,
                            )
                            PrimaryButton(
                                "Terapkan ($activeCount)",
                                {
                                    val chosen = TelegramFolderFilter.canonicalizeFolderMap(checkedReadFolders, selfId)
                                    if (chosen.isEmpty()) return@PrimaryButton
                                    settings.setReadChatFolders(chosen, selfId)
                                    CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                                    Toast.makeText(ctx, "${chosen.size} sumber channel aktif", Toast.LENGTH_SHORT).show()
                                    onBack()
                                },
                                Modifier.weight(1.2f).testTag("apply_read_channels"),
                                enabled = activeCount > 0,
                            )
                        }
                        if (activeCount == 0) {
                            Text(
                                "Pilih minimal 1 sumber",
                                color = t.accent,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        if (loading) item { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        error?.let { item { Text(it, color = Color(0xFFDC2626), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) } }

        itemsIndexed(
            shownChats,
            key = { _, c -> TelegramFolderFilter.canonicalChatId(c.chatId, selfId) },
        ) { i, c ->
            val canonId = TelegramFolderFilter.canonicalChatId(c.chatId, selfId)
            val accessLabel = if (c.canPost) "Baca & Tulis" else "Baca-saja"
            if (mode == "write") {
                val selected = TelegramFolderFilter.canonicalChatId(settings.cloudChatId, selfId) == canonId
                GlassSurface(
                    Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(20.dp),
                    onClick = {
                        settings.setCloudChat(c.chatId, c.title)
                        onBack()
                    },
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(t.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(chatIcon(c.type), null, tint = t.accent) }
                        Column(Modifier.weight(1f)) {
                            Text(c.title, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.type} • ${c.memberCount} anggota • $accessLabel", color = t.palette.muted, fontSize = 12.sp)
                        }
                        if (selected) Icon(Icons.Rounded.Check, "Dipilih", tint = t.accent)
                    }
                }
            } else {
                val structure = structuresCache.byChat[canonId] ?: ChatSourceStructure()
                GlassSurface(
                    Modifier.fillMaxWidth().staggerIn(i),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    TelegramChannelTreeRow(
                        chat = c,
                        selfChatId = selfId,
                        selectionMap = checkedReadFolders,
                        structure = structure,
                        expanded = canonId in expandedChatIds,
                        showLeadingIcon = true,
                        showMediaCounts = showMediaCounts,
                        subtitleText = "${c.type} • ${c.memberCount} anggota • $accessLabel",
                        onToggleExpand = {
                            expandedChatIds = if (canonId in expandedChatIds) {
                                expandedChatIds - canonId
                            } else {
                                expandedChatIds + canonId
                            }
                        },
                        onToggleParent = {
                            checkedReadFolders = TelegramFolderFilter.toggleParentChannel(
                                current = checkedReadFolders,
                                chatId = canonId,
                                selfChatId = selfId,
                            )
                        },
                        onToggleToken = { token ->
                            checkedReadFolders = TelegramFolderFilter.toggleSubfolder(
                                current = checkedReadFolders,
                                chatId = canonId,
                                subfolderPath = token,
                                allKnownSubfolders = structure.allFilterTokens,
                                selfChatId = selfId,
                            )
                        },
                        onCreateCustomFolder = { createFolderForChat = c },
                        onDeleteCustomFolder = { folder -> deleteCustomTarget = c to folder },
                        onSelectDeleteAction = { action ->
                            deleteError = null
                            pendingDelete = c to action
                        },
                    )
                }
            }
        }
        }
    }

    createFolderForChat?.let { target ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        CreateCustomFolderDialog(
            chatTitle = target.title,
            onDismiss = { createFolderForChat = null },
            onCreate = { rawPath ->
                val added = settings.addCustomChatFolder(canonId, rawPath, selfId)
                if (added != null) {
                    expandedChatIds = expandedChatIds + canonId
                    val curSet = checkedReadFolders[canonId]
                    if (curSet == null) {
                        checkedReadFolders = LinkedHashMap(checkedReadFolders).apply {
                            put(canonId, setOf(added))
                        }
                    } else if (curSet.isNotEmpty()) {
                        checkedReadFolders = LinkedHashMap(checkedReadFolders).apply {
                            put(canonId, TelegramFolderFilter.compactRecursiveSelection(curSet + added))
                        }
                    }
                    Toast.makeText(ctx, "Folder \"$added\" ditambahkan", Toast.LENGTH_SHORT).show()
                }
                createFolderForChat = null
            },
        )
    }

    deleteCustomTarget?.let { (target, folderPath) ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        ConfirmDeleteCustomFolderDialog(
            chatTitle = target.title,
            folderPath = folderPath,
            onDismiss = { deleteCustomTarget = null },
            onConfirm = {
                settings.removeCustomChatFolder(canonId, folderPath, selfId)
                val curSet = checkedReadFolders[canonId]
                if (curSet != null && curSet.isNotEmpty()) {
                    val remaining = curSet.filterNot {
                        TelegramFolderFilter.coversPath(folderPath, it)
                    }.toSet()
                    checkedReadFolders = LinkedHashMap(checkedReadFolders).apply {
                        if (remaining.isEmpty()) remove(canonId) else put(canonId, remaining)
                    }
                }
                deleteCustomTarget = null
            },
        )
    }

    pendingDelete?.let { (target, action) ->
        val canonId = TelegramFolderFilter.canonicalChatId(target.chatId, selfId)
        TelegramChatDeleteDoubleConfirmDialog(
            chat = target,
            action = action,
            busy = deleteBusy,
            errorText = deleteError,
            onDismiss = {
                if (!deleteBusy) {
                    pendingDelete = null
                    deleteError = null
                }
            },
            onExecute = {
                scope.launch {
                    deleteBusy = true
                    deleteError = null
                    val res = executeTelegramChatAction(settings, target, action, selfId)
                    deleteBusy = false
                    res.onSuccess { msg ->
                        checkedReadFolders = LinkedHashMap(checkedReadFolders).apply { remove(canonId) }
                        if (action != TelegramChatDeleteAction.REMOVE_FROM_NEXORA &&
                            action != TelegramChatDeleteAction.CLEAR_HISTORY
                        ) {
                            chats = chats.filterNot {
                                TelegramFolderFilter.canonicalChatId(it.chatId, selfId) == canonId
                            }
                        }
                        pendingDelete = null
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        deleteError = err.message ?: "Terjadi kesalahan TDLib."
                    }
                }
            },
        )
    }

    if (showRestoreHidden) {
        RestoreHiddenChatsDialog(
            hiddenChats = hiddenChats,
            onDismiss = { showRestoreHidden = false },
            onRestoreOne = { c ->
                settings.unhideReadChat(c.chatId, selfId)
                Toast.makeText(ctx, "\"${c.title}\" dipulihkan", Toast.LENGTH_SHORT).show()
            },
            onRestoreAll = {
                settings.unhideAllReadChats()
                showRestoreHidden = false
                Toast.makeText(ctx, "Semua chat tersembunyi dipulihkan", Toast.LENGTH_SHORT).show()
            },
        )
    }
}
