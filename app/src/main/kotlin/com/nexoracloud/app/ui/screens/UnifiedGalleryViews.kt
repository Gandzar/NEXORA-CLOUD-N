@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudFileManager
import com.nexoracloud.app.data.CloudFolderTarget
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.DeviceTagManager
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.vault.SafePartition
import com.nexoracloud.app.ui.components.CrossTargetChoice
import com.nexoracloud.app.ui.components.CrossTargetPickerSheet
import com.nexoracloud.app.ui.components.DuplicateAnalysisPanel
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.NexoraShimmerGrid
import com.nexoracloud.app.ui.components.UnifiedRenameDialog
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ShortcutNavigationBus
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import kotlinx.coroutines.launch

private val cloudSources = listOf(
    GallerySource.TELEGRAM,
    GallerySource.GOOGLE_DRIVE,
    GallerySource.WEBDAV,
    GallerySource.FTP_SFTP,
    GallerySource.S3,
    GallerySource.DROPBOX,
    GallerySource.GITHUB,
)

private fun unifiedCompositeKey(item: CloudMediaItem): String = "${item.source.name}:${item.id}"

private data class UnifiedAlbumBucket(
    val source: GallerySource,
    val folder: String,
    val items: List<CloudMediaItem>,
) {
    val compositeId: String get() = "${source.name}::$folder"
    val title: String get() = "${source.displayName} • ${folder.ifBlank { "Root" }}"
}

@Composable
private fun rememberUnifiedCloudItems(settings: SettingsStore): Pair<List<CloudMediaItem>, Boolean> {
    val auth by Graph.td.auth.collectAsState()
    val tick by Graph.transfers.changeTick.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()

    LaunchedEffect(auth.ready, tick) {
        CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        if (tick > 0) {
            cloudSources.forEach { src ->
                if (CloudGalleryStore.stateOf(src).connected) {
                    CloudGalleryStore.load(src, settings, force = true)
                }
            }
        }
    }

    val states = cloudSources.map { it to CloudGalleryStore.stateOf(it) }
    val anyLoading = states.any { it.second.loading }
    val anyConnected = states.any { it.second.connected || it.second.items.isNotEmpty() }

    val merged = remember(states.map { it.second.items.size to it.second.loading }, safeEntries.size) {
        states.flatMap { (src, st) ->
            val hidden = Graph.safeRegistry.hiddenCloudIds(src)
            st.items.filter { it.id !in hidden }
        }.sortedByDescending { it.dateMs }
    }
    return merged to (anyLoading && merged.isEmpty() && anyConnected)
}

@Composable
fun UnifiedPhotosView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    gridState: LazyGridState = rememberLazyGridState(),
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenHubOverview: () -> Unit,
) {
    val t = Nx.tokens
    val (allCloudItems, initialLoading) = rememberUnifiedCloudItems(settings)
    var sourceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var typeFilter by rememberSaveable { mutableStateOf(OnlineMediaFilter.ALL) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }

    val activeSourceEnum = remember(sourceFilter) {
        sourceFilter?.let { nm -> cloudSources.firstOrNull { it.name == nm } }
    }

    val sourceFiltered = remember(allCloudItems, activeSourceEnum) {
        if (activeSourceEnum == null) allCloudItems else allCloudItems.filter { it.source == activeSourceEnum }
    }
    val visibleItems = remember(sourceFiltered, typeFilter) {
        when (typeFilter) {
            OnlineMediaFilter.ALL -> sourceFiltered
            OnlineMediaFilter.MEDIA -> sourceFiltered.filter { !it.isDocument && !it.isAudio && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DOCS -> sourceFiltered.filter { (it.isDocument || it.isAudio) && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DISGUISED -> sourceFiltered.filter { it.magic.status == MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DUPLICATES -> emptyList()
        }
    }
    val selectedItems = remember(visibleItems, selectedKeys) {
        visibleItems.filter { unifiedCompositeKey(it) in selectedKeys }
    }

    val headerChips: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChipPill("Semua (${allCloudItems.size})", sourceFilter == null) { sourceFilter = null }
                cloudSources.forEach { src ->
                    val count = allCloudItems.count { it.source == src }
                    if (count > 0 || CloudGalleryStore.stateOf(src).connected) {
                        FilterChipPill("${src.displayName} ($count)", sourceFilter == src.name) {
                            sourceFilter = if (sourceFilter == src.name) null else src.name
                        }
                    }
                }
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(t.palette.surface.copy(alpha = 0.72f))
                        .pressable {
                            cloudSources.forEach { src ->
                                if (CloudGalleryStore.stateOf(src).connected) {
                                    CloudGalleryStore.load(src, settings, force = true)
                                }
                            }
                        }
                        .testTag("unified_refresh_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, "Muat ulang semua cloud", tint = t.palette.text, modifier = Modifier.size(18.dp))
                }
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f))
                        .pressable(onClick = onOpenHubOverview)
                        .testTag("unified_hub_settings_chip"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Settings, "Ringkasan Hub Cloud", tint = t.accent, modifier = Modifier.size(18.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OnlineMediaFilter.entries.forEach { f ->
                    FilterChipPill(
                        label = f.label,
                        selected = typeFilter == f,
                        showDupIcon = f == OnlineMediaFilter.DUPLICATES,
                        testTag = "unified_type_filter_${f.name.lowercase()}",
                    ) { typeFilter = f }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            initialLoading -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
            allCloudItems.isEmpty() -> EmptyState(
                icon = Icons.Rounded.Cloud,
                title = "Belum ada cloud terhubung",
                message = "Hubungkan Telegram, Google Drive, WebDAV, FTP/SFTP, S3/R2, Dropbox, atau GitHub untuk melihat semua media di satu galeri terpadu.",
                actionLabel = "Kelola Hub Cloud",
                onAction = onOpenHubOverview,
                modifier = Modifier.testTag("unified_empty_state"),
            )
            typeFilter == OnlineMediaFilter.DUPLICATES -> DuplicateAnalysisPanel(
                sourceLabel = activeSourceEnum?.displayName ?: "Unified Cloud",
                cloudItems = sourceFiltered,
                isLocal = false,
                settings = settings,
                contentPadding = padding,
                headerSlot = headerChips,
                onDeletedCloud = {
                    cloudSources.forEach { src ->
                        if (CloudGalleryStore.stateOf(src).connected) {
                            CloudGalleryStore.load(src, settings, force = true)
                        }
                    }
                },
            )
            else -> CloudMediaGrid(
                items = visibleItems,
                settings = settings,
                columns = columns,
                contentPadding = padding,
                onOpen = onOpen,
                state = gridState,
                groupByDay = true,
                showSourceBadge = true,
                selectedIds = visibleItems.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                onToggle = { item ->
                    val k = unifiedCompositeKey(item)
                    selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                },
                headerContent = {
                    item(span = { GridItemSpan(maxLineSpan) }) { headerChips() }
                },
            )
        }

        if (typeFilter != OnlineMediaFilter.DUPLICATES) {
            CloudSelectionToolbar(
                selectedItems = selectedItems,
                source = activeSourceEnum ?: GallerySource.TELEGRAM,
                settings = settings,
                onClear = { selectedKeys = emptySet() },
                onOpenTelegramLogin = onOpenTelegramLogin,
                modifier = Modifier.align(Alignment.BottomCenter),
                sourceLabel = "Unified Cloud",
            )
        }
    }
}

@Composable
fun UnifiedSafeView(
    settings: SettingsStore,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
) {
    SafeScreen(
        settings = settings,
        padding = padding,
        initialPartition = SafePartition.GOOGLE_DRIVE,
        onOpenCloud = onOpen,
    )
}

@Composable
fun UnifiedAlbumsView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenHubOverview: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val (allCloudItems, initialLoading) = rememberUnifiedCloudItems(settings)
    val privateChannels by Graph.privateChannels.channels.collectAsState()
    var selectedBucketId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKeys by remember(selectedBucketId) { mutableStateOf(emptySet<String>()) }
    var deviceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedBucketIds by remember { mutableStateOf(emptySet<String>()) }
    var showRenameBuckets by remember { mutableStateOf(false) }
    var bucketTargetConfig by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }
    var showDeleteBucketsConfirm by remember { mutableStateOf(false) }

    val deviceNames = remember(allCloudItems) {
        allCloudItems.mapNotNull { DeviceTagManager.extractDeviceAndSubfolder(it.folder)?.first }.distinct().sorted()
    }

    val albums = remember(allCloudItems, deviceFilter) {
        allCloudItems
            .filter { item ->
                deviceFilter == null || DeviceTagManager.extractDeviceAndSubfolder(item.folder)?.first.equals(deviceFilter, true)
            }
            .groupBy { it.source to it.folder.ifBlank { "Root" } }
            .entries
            .map { (k, items) -> UnifiedAlbumBucket(k.first, k.second, items) }
            .sortedByDescending { it.items.size }
    }

    val activeBucket = remember(albums, selectedBucketId) {
        selectedBucketId?.let { id -> albums.firstOrNull { it.compositeId == id } }
    }

    BackHandler(enabled = selectedBucketIds.isNotEmpty()) { selectedBucketIds = emptySet() }
    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }
    BackHandler(enabled = activeBucket != null && selectedKeys.isEmpty()) { selectedBucketId = null }

    when {
        initialLoading -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
        allCloudItems.isEmpty() -> EmptyState(
            icon = Icons.Rounded.Collections,
            title = "Belum ada album cloud",
            message = "Folder, channel Telegram, repo GitHub, atau bucket S3 dari semua cloud terhubung akan tampil di sini.",
            actionLabel = "Kelola Hub Cloud",
            onAction = onOpenHubOverview,
        )
        activeBucket != null -> {
            val selectedItems = remember(activeBucket.items, selectedKeys) {
                activeBucket.items.filter { unifiedCompositeKey(it) in selectedKeys }
            }
            Box(Modifier.fillMaxSize()) {
                CloudMediaGrid(
                    items = activeBucket.items,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    groupByDay = true,
                    showSourceBadge = true,
                    selectedIds = activeBucket.items.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                    onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                    onToggle = { item ->
                        val k = unifiedCompositeKey(item)
                        selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                    },
                    headerContent = {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            GlassSurface(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(16.dp),
                                onClick = { selectedBucketId = null },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali ke album", tint = t.accent, modifier = Modifier.size(20.dp))
                                    Text(activeBucket.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${activeBucket.items.size} item", color = t.palette.muted, fontSize = 12.sp)
                                }
                            }
                        }
                    },
                )
                CloudSelectionToolbar(
                    selectedItems = selectedItems,
                    source = activeBucket.source,
                    settings = settings,
                    onClear = { selectedKeys = emptySet() },
                    onOpenTelegramLogin = onOpenTelegramLogin,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    sourceLabel = activeBucket.title,
                )
            }
        }
        else -> Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.testTag("unified_albums_grid"),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassSurface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            onClick = { ShortcutNavigationBus.emit(ShortcutNavigationBus.ACTION_DEVICE_CHANNELS) },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = t.accent, modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Manajemen Folder HP & Channel Pribadi", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("Tahan folder untuk Ubah Nama, Pindah, Salin, ke Channel, atau Hapus.", color = t.palette.muted, fontSize = 11.sp)
                                }
                            }
                        }
                        if (deviceNames.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val allSelected = deviceFilter == null
                                Box(
                                    Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (allSelected) t.accent else t.palette.surface.copy(alpha = 0.6f))
                                        .clickable { deviceFilter = null }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("Semua HP", color = if (allSelected) Color.White else t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                                deviceNames.forEach { dev ->
                                    val picked = deviceFilter.equals(dev, true)
                                    Box(
                                        Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .background(if (picked) t.accent else t.palette.surface.copy(alpha = 0.6f))
                                            .clickable { deviceFilter = dev }
                                            .padding(horizontal = 14.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(dev, color = if (picked) Color.White else t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                itemsIndexed(albums, key = { _, b -> b.compositeId }) { i, bucket ->
                    val cover = bucket.items.firstOrNull { it.magic.status != MagicStatus.DISGUISED_FILE } ?: bucket.items.firstOrNull()
                    val isSelected = bucket.compositeId in selectedBucketIds
                    Column(Modifier.staggerIn(i)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(t.radius))
                                .border(if (isSelected) 2.5.dp else 0.dp, if (isSelected) t.accent else Color.Transparent, RoundedCornerShape(t.radius))
                                .combinedClickable(
                                    onClick = {
                                        if (selectedBucketIds.isNotEmpty()) {
                                            selectedBucketIds = if (isSelected) selectedBucketIds - bucket.compositeId else selectedBucketIds + bucket.compositeId
                                        } else {
                                            selectedBucketId = bucket.compositeId
                                        }
                                    },
                                    onLongClick = { selectedBucketIds = selectedBucketIds + bucket.compositeId },
                                ),
                        ) {
                            GlassSurface(Modifier.fillMaxSize(), shape = RoundedCornerShape(t.radius)) {
                                if (cover != null) {
                                    CloudThumb(cover, settings, 360, Modifier.fillMaxSize().clip(RoundedCornerShape(t.radius)))
                                } else {
                                    Box(Modifier.fillMaxSize().background(t.palette.variant), contentAlignment = Alignment.Center) {
                                        Icon(bucket.source.icon, bucket.title, tint = t.accent.copy(alpha = 0.7f), modifier = Modifier.size(38.dp))
                                    }
                                }
                            }
                            if (selectedBucketIds.isNotEmpty()) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = if (isSelected) "Folder dipilih" else "Pilih folder",
                                    tint = if (isSelected) t.accent else Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp),
                                )
                            }
                        }
                        Text(
                            bucket.title,
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                        )
                        Text(
                            "${bucket.items.size} item",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = selectedBucketIds.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
            ) {
                GlassSurface(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 88.dp),
                    shape = CircleShape,
                    strong = true,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).pressable { selectedBucketIds = emptySet() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "Batal pilih", tint = t.palette.text)
                        }
                        Text("${selectedBucketIds.size} folder", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                        listOf(
                            Triple("Ubah Nama", Icons.Rounded.DriveFileRenameOutline) { showRenameBuckets = true },
                            Triple("Pindah", Icons.AutoMirrored.Rounded.DriveFileMove) { bucketTargetConfig = false to false },
                            Triple("Salin", Icons.Rounded.ContentCopy) { bucketTargetConfig = true to false },
                            Triple("Ke Channel", Icons.Rounded.Campaign) { bucketTargetConfig = false to true },
                        ).forEach { (lbl, ic, act) ->
                            Row(
                                Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.16f))
                                    .pressable { act() }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(ic, lbl, tint = t.accent, modifier = Modifier.size(18.dp))
                                Text(lbl, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                        Row(
                            Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                                .pressable { showDeleteBucketsConfirm = true }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, "Hapus", tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("Hapus", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    val pickedBuckets = remember(albums, selectedBucketIds) { albums.filter { it.compositeId in selectedBucketIds } }

    if (showRenameBuckets && pickedBuckets.isNotEmpty()) {
        val targets = pickedBuckets.map { CloudFolderTarget(it.source, it.folder) }
        UnifiedRenameDialog(
            title = if (targets.size > 1) "Ubah Nama ${targets.size} Folder" else "Ubah Nama Folder",
            targetNames = targets.map { it.folder },
            isFolder = true,
            onDismiss = { showRenameBuckets = false },
            onConfirm = { newName ->
                showRenameBuckets = false
                scope.launch {
                    val res = CloudFileManager.renameCloudFolders(ctx, settings, targets, newName)
                    ToastEngine.show(
                        title = "Ubah Nama Folder Selesai",
                        message = "${res.succeeded} item diperbarui, ${res.failed} gagal",
                        kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                        ctx = ctx,
                    )
                    selectedBucketIds = emptySet()
                }
            },
        )
    }

    bucketTargetConfig?.let { (initCopy, preferChannel) ->
        if (pickedBuckets.isNotEmpty()) {
            val targets = pickedBuckets.map { CloudFolderTarget(it.source, it.folder) }
            CrossTargetPickerSheet(
                title = "${targets.size} Folder ke Folder HP / Channel",
                initialCopy = initCopy,
                settings = settings,
                channels = privateChannels,
                knownDevices = deviceNames,
                initialPreferChannel = preferChannel,
                onCreateChannel = { n, d -> Graph.privateChannels.createChannel(n, d) },
                onDismiss = { bucketTargetConfig = null },
                onConfirm = { choice ->
                    bucketTargetConfig = null
                    scope.launch {
                        val res = when (choice) {
                            is CrossTargetChoice.DeviceFolder -> CloudFileManager.moveOrCopyCloudFolders(
                                ctx = ctx,
                                settings = settings,
                                folders = targets,
                                targetParentFolder = choice.fullFolderPath,
                                isCopy = choice.isCopy,
                            )
                            is CrossTargetChoice.Channel -> CloudFileManager.transferCloudFoldersToChannel(
                                ctx = ctx,
                                settings = settings,
                                folders = targets,
                                channelId = choice.channelId,
                                isMove = !choice.isCopy,
                            )
                        }
                        ToastEngine.show(
                            title = "Operasi Folder Selesai",
                            message = "${res.succeeded} item berhasil, ${res.failed} gagal",
                            kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                            ctx = ctx,
                        )
                        selectedBucketIds = emptySet()
                    }
                },
            )
        }
    }

    if (showDeleteBucketsConfirm && pickedBuckets.isNotEmpty()) {
        val targets = pickedBuckets.map { CloudFolderTarget(it.source, it.folder) }
        AlertDialog(
            onDismissRequest = { showDeleteBucketsConfirm = false },
            title = { Text("Hapus ${targets.size} Folder Cloud?", fontWeight = FontWeight.Bold) },
            text = { Text("Semua file di dalam folder terpilih akan dihapus dari cloud asalnya.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteBucketsConfirm = false
                    scope.launch {
                        val res = CloudFileManager.deleteCloudFolders(ctx, settings, targets)
                        ToastEngine.show(
                            title = "Hapus Folder Selesai",
                            message = "${res.succeeded} terhapus, ${res.failed} gagal",
                            kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                            ctx = ctx,
                        )
                        selectedBucketIds = emptySet()
                    }
                }) { Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteBucketsConfirm = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
fun UnifiedSearchView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenOrbit: () -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenAiLive: (() -> Unit)? = null,
    aiLiveActive: Boolean = false,
) {
    val t = Nx.tokens
    val (allCloudItems, _) = rememberUnifiedCloudItems(settings)
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val tgState = CloudGalleryStore.stateOf(GallerySource.TELEGRAM)

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(OnlineSearchFilter.ALL) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var serverHits by remember(query) { mutableStateOf<List<CloudMediaItem>>(emptyList()) }
    var serverSearching by remember(query) { mutableStateOf(false) }

    LaunchedEffect(query, tgState.connected) {
        val q = query.trim()
        if (!tgState.connected || q.length < 2) {
            serverHits = emptyList()
            serverSearching = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350L)
        serverSearching = true
        serverHits = runCatching { CloudGalleryStore.searchTelegramServer(settings, q) }.getOrDefault(emptyList())
        serverSearching = false
    }

    val matchedKeys = remember(query, indexTick, serverHits) {
        if (query.isBlank()) emptySet()
        else runCatching { Graph.indexDb.matchingKeysForQuery(query, null) }.getOrDefault(emptySet())
    }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }

    val results = remember(allCloudItems, serverHits, query, filter, matchedKeys) {
        val hiddenMap = cloudSources.associateWith { Graph.safeRegistry.hiddenCloudIds(it) }
        val combined = LinkedHashMap<String, CloudMediaItem>()
        allCloudItems.forEach { combined[unifiedCompositeKey(it)] = it }
        serverHits.forEach { hit ->
            val hidden = hiddenMap[hit.source].orEmpty()
            val ck = unifiedCompositeKey(hit)
            if (hit.id !in hidden && !combined.containsKey(ck)) combined[ck] = hit
        }

        combined.values.filter { item ->
            val dbKey = NexoraIndexDb.cloudItemKey(item.source, item.id)
            val matchQuery = query.isBlank() || dbKey in matchedKeys || cloudMatchesQuery(item, query)
            val isArch = MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic)
            val matchFilter = when (filter) {
                OnlineSearchFilter.ALL -> true
                OnlineSearchFilter.PHOTO -> !item.isVideo && !item.isAudio && !item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.VIDEO -> item.isVideo && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.AUDIO -> item.isAudio && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.DOCS -> item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.ARCHIVE -> isArch
                OnlineSearchFilter.DISGUISED -> item.magic.status == MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.DUPLICATES -> false
            }
            matchQuery && matchFilter
        }.sortedByDescending { it.dateMs }
    }
    val selectedItems = remember(results, selectedKeys) {
        results.filter { unifiedCompositeKey(it) in selectedKeys }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().fillMaxSize()) {
            GlassSurface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                shape = CircleShape,
                strong = true,
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Cari di semua Cloud terhubung…", color = t.palette.muted) },
                    leadingIcon = if (onOpenAiLive != null) {
                        {
                            IconButton(
                                onClick = onOpenAiLive,
                                modifier = Modifier.testTag("unified_search_ai_trigger"),
                            ) {
                                com.nexoracloud.app.ui.ai.NexoraAiSparkleLogo(active = aiLiveActive, size = 24.dp)
                            }
                        }
                    } else {
                        { Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted) }
                    },
                    trailingIcon = {
                        IconButton(onClick = onOpenOrbit) {
                            Icon(Icons.Rounded.Cloud, "Ganti sumber: Unified Cloud", tint = t.accent)
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = t.accent,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("unified_search_input"),
                )
            }
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnlineSearchFilter.entries.forEach { f ->
                    FilterChipPill(
                        label = f.label,
                        selected = f == filter,
                        showDupIcon = f == OnlineSearchFilter.DUPLICATES,
                        testTag = "unified_search_filter_${f.name.lowercase()}",
                    ) { filter = f }
                }
            }
            if (serverSearching) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = t.accent, strokeWidth = 2.dp)
                    Text("Mencari Hybrid (Semua Cloud + TDLib)…", color = t.palette.muted, fontSize = 11.5.sp)
                }
            }

            when {
                filter == OnlineSearchFilter.DUPLICATES -> DuplicateAnalysisPanel(
                    sourceLabel = "Unified Cloud",
                    cloudItems = allCloudItems,
                    isLocal = false,
                    settings = settings,
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
                    onDeletedCloud = {
                        cloudSources.forEach { src ->
                            if (CloudGalleryStore.stateOf(src).connected) {
                                CloudGalleryStore.load(src, settings, force = true)
                            }
                        }
                    },
                )
                results.isEmpty() && !serverSearching -> EmptyState(
                    Icons.Rounded.Search,
                    "Tidak ada hasil di Unified Cloud",
                    "Coba kata kunci lain (nama, jam 1950, -lbl-, kota, atau objek).",
                )
                else -> CloudMediaGrid(
                    items = results,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    showSourceBadge = true,
                    selectedIds = results.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                    onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                    onToggle = { item ->
                        val k = unifiedCompositeKey(item)
                        selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                    },
                )
            }
        }

        if (filter != OnlineSearchFilter.DUPLICATES) {
            CloudSelectionToolbar(
                selectedItems = selectedItems,
                source = GallerySource.TELEGRAM,
                settings = settings,
                onClear = { selectedKeys = emptySet() },
                onOpenTelegramLogin = onOpenTelegramLogin,
                modifier = Modifier.align(Alignment.BottomCenter),
                sourceLabel = "Unified Cloud",
            )
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    showDupIcon: Boolean = false,
    testTag: String? = null,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.72f))
            .pressable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
            .let { m -> if (testTag != null) m.testTag(testTag) else m },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showDupIcon) {
            Icon(
                Icons.Rounded.ContentCopy,
                contentDescription = "Analisis Duplikat",
                tint = if (selected) Color.White else t.accent,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(label, color = if (selected) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
