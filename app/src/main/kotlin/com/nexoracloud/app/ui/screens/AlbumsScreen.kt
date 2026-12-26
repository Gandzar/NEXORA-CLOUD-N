@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudFileManager
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GalleryDisplayPrefs
import com.nexoracloud.app.data.GalleryGroupMode
import com.nexoracloud.app.data.GalleryPrefsStore
import com.nexoracloud.app.data.GalleryViewMode
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.applyGalleryTransforms
import com.nexoracloud.app.data.index.FaceClusterRecord
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.CrossTargetChoice
import com.nexoracloud.app.ui.components.CrossTargetPickerSheet
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GalleryControlBar
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaGrid
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.UnifiedRenameDialog
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ShortcutNavigationBus
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

private data class SmartCollectionSelection(
    val title: String,
    val localIds: Set<Long>,
)

@Composable
fun AlbumsScreen(
    media: List<MediaItem>,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<MediaItem>, Int) -> Unit,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    settings: SettingsStore? = null,
    onOpenSyncScan: (() -> Unit)? = null,
    onColumnsChange: ((Int) -> Unit)? = null,
    onBatchSelect: ((Set<Long>) -> Unit)? = null,
    onPreviewItem: ((List<MediaItem>, Int) -> Unit)? = null,
    onLongPressEmptySpace: (() -> Unit)? = null,
    onSelectDateGroup: ((List<Long>) -> Unit)? = null,
    onMediaMutated: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var smartCollection by remember { mutableStateOf<SmartCollectionSelection?>(null) }
    var editingFace by remember { mutableStateOf<FaceClusterRecord?>(null) }
    var renameText by remember { mutableStateOf("") }
    var selectedBuckets by remember { mutableStateOf(emptySet<String>()) }
    var showRenameBuckets by remember { mutableStateOf(false) }
    var bucketTargetConfig by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) }
    var showDeleteBucketsConfirm by remember { mutableStateOf(false) }
    val privateChannels by Graph.privateChannels.channels.collectAsState()
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            ToastEngine.show(title = "Perubahan Folder Disetujui", message = "Folder lokal diperbarui.", kind = ToastKind.SUCCESS, ctx = ctx)
            onMediaMutated?.invoke()
        }
    }

    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val aiProgress by SmartGalleryIndexer.progress.collectAsState()
    var aiEnabled by remember {
        mutableStateOf(settings?.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING) ?: FeatureSwitches.smartGalleryAiIndexing)
    }

    LaunchedEffect(media.size, aiEnabled) {
        if (media.isNotEmpty() && settings != null && aiEnabled) {
            SmartGalleryIndexer.schedule(ctx, settings, immediate = false)
        }
    }

    val faceClusters = remember(indexTick) { runCatching { Graph.indexDb.getFaceClusters() }.getOrDefault(emptyList()) }
    val locations = remember(indexTick) { runCatching { Graph.indexDb.getLocationsSummary() }.getOrDefault(emptyList()) }
    val aiTags = remember(indexTick) { runCatching { Graph.indexDb.getTagsSummary() }.getOrDefault(emptyList()) }
    val archiveLocalIds = remember(media) {
        media.filter { m ->
            val magic = MagicBytesInspector.getCachedLocal(m.id, m.size) ?: MagicBytesInspector.quickFilenameCheck(m.name)
            MagicBytesInspector.isArchiveNameOrLabel(m.name, magic)
        }.map { it.id }.toSet()
    }

    val albums = remember(media) { media.groupBy { it.bucket }.entries.sortedByDescending { it.value.size } }
    BackHandler(enabled = selectedBuckets.isNotEmpty()) { selectedBuckets = emptySet() }
    BackHandler(enabled = (selectedAlbum != null || smartCollection != null) && selected.isEmpty() && selectedBuckets.isEmpty()) {
        smartCollection = null
        selectedAlbum = null
    }

    val smart = smartCollection
    val current = selectedAlbum
    when {
        media.isEmpty() -> EmptyState(Icons.Rounded.Collections, "Belum ada album", "Album otomatis dibuat dari folder di perangkat.")
        smart != null -> {
            val list = remember(media, smart) { media.filter { it.id in smart.localIds } }
            Column {
                GlassSurface(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() - 62.dp, bottom = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    onClick = { smartCollection = null },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = t.accent, modifier = Modifier.size(20.dp))
                        Text(smart.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${list.size} item", color = t.palette.muted, fontSize = 12.sp)
                    }
                }
                MediaGrid(
                    items = list,
                    columns = columns,
                    contentPadding = PaddingValues(
                        start = 6.dp,
                        end = 6.dp,
                        top = 4.dp,
                        bottom = padding.calculateBottomPadding(),
                    ),
                    onOpen = { onOpen(list, it) },
                    groupByDay = true,
                    selected = selected,
                    onLongPress = onLongPress,
                    onToggle = onToggle,
                )
            }
        }
        current != null -> {
            val flags = settings?.appFlags
            val albumKey = current.lowercase().replace(Regex("[^a-z0-9]+"), "_")
            var onlyForThisAlbum by remember(albumKey) { mutableStateOf(GalleryPrefsStore.hasAlbumOverride(ctx, albumKey)) }
            var albumPrefs by remember(albumKey, onlyForThisAlbum) {
                mutableStateOf(GalleryPrefsStore.loadPrefs(ctx, if (onlyForThisAlbum) albumKey else null))
            }
            val rawList = remember(media, current) { media.filter { it.bucket == current } }
            val list = remember(rawList, albumPrefs, flags?.gallerySortEnabled, flags?.galleryFilterEnabled) {
                if (flags?.gallerySortEnabled == true || flags?.galleryFilterEnabled == true) {
                    applyGalleryTransforms(rawList, albumPrefs)
                } else rawList
            }
            val savedScroll = remember(albumKey) {
                if (flags?.galleryRememberScrollEnabled == true) GalleryPrefsStore.loadScrollPosition(ctx, "alb_$albumKey") else 0 to 0
            }
            val albumGridState = rememberLazyGridState(
                initialFirstVisibleItemIndex = savedScroll.first,
                initialFirstVisibleItemScrollOffset = savedScroll.second,
            )
            if (flags?.galleryRememberScrollEnabled == true) {
                LaunchedEffect(albumGridState, albumKey) {
                    snapshotFlow { albumGridState.firstVisibleItemIndex to albumGridState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collect { (idx, off) -> GalleryPrefsStore.saveScrollPosition(ctx, "alb_$albumKey", idx, off) }
                }
            }
            MediaGrid(
                items = list,
                columns = columns,
                state = albumGridState,
                contentPadding = padding,
                onOpen = { onOpen(list, it) },
                groupByDay = flags?.galleryGroupByEnabled == true,
                groupMode = if (flags?.galleryGroupByEnabled == true) albumPrefs.groupMode else GalleryGroupMode.DAY,
                viewMode = if (flags?.galleryViewModesEnabled == true) albumPrefs.viewMode else GalleryViewMode.ORI,
                showTimeLabels = flags?.showTimeLabels ?: true,
                pinchEnabled = flags?.galleryPinchColumnsEnabled == true,
                onColumnsChange = onColumnsChange,
                fastScrollerEnabled = flags?.galleryFastScrollerEnabled == true,
                dragSelectEnabled = flags?.selectDragEnabled == true,
                onBatchSelect = onBatchSelect,
                onPreviewItem = if (onPreviewItem != null) { idx -> onPreviewItem(list, idx) } else null,
                onLongPressEmptySpace = onLongPressEmptySpace,
                hapticEnabled = flags?.selectHapticFeedback ?: true,
                onSelectDateGroup = onSelectDateGroup,
                selected = selected,
                onLongPress = onLongPress,
                onToggle = onToggle,
                headerContent = if (flags?.galleryControlsVisible == true) {
                    {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            GalleryControlBar(
                                prefs = albumPrefs,
                                showGroup = flags.galleryGroupByEnabled,
                                showSort = flags.gallerySortEnabled,
                                showFilter = flags.galleryFilterEnabled,
                                showViewModes = flags.galleryViewModesEnabled,
                                albumScopeLabel = current,
                                onlyForThisAlbum = onlyForThisAlbum,
                                onToggleOnlyForThisAlbum = { want ->
                                    onlyForThisAlbum = want
                                    if (want) {
                                        GalleryPrefsStore.savePrefs(ctx, albumPrefs, albumKey)
                                    } else {
                                        GalleryPrefsStore.clearAlbumOverride(ctx, albumKey)
                                        albumPrefs = GalleryPrefsStore.loadPrefs(ctx, null)
                                    }
                                },
                                onChangePrefs = { next ->
                                    albumPrefs = next
                                    GalleryPrefsStore.savePrefs(ctx, next, if (onlyForThisAlbum) albumKey else null)
                                },
                            )
                        }
                    }
                } else null,
            )
        }
        else -> Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SmartGalleryShelf(
                            aiEnabled = aiEnabled,
                            progressText = if (aiProgress.running) "Mengindeks AI: ${aiProgress.processed}/${aiProgress.total} • ${aiProgress.currentLabel}"
                            else if (!aiEnabled) "Indeksasi AI Lokal dijeda"
                            else if (faceClusters.isEmpty() && locations.isEmpty() && aiTags.isEmpty()) "Indeksasi objek, wajah & kota GPS berjalan di latar belakang"
                            else "${faceClusters.size} wajah • ${locations.size} kota • ${aiTags.size} objek terindeks",
                            running = aiProgress.running,
                            fraction = if (aiProgress.total > 0) aiProgress.processed.toFloat() / aiProgress.total else 0f,
                            faces = faceClusters,
                            locations = locations,
                            tags = aiTags,
                            archiveCount = archiveLocalIds.size,
                            onToggleAi = {
                                val next = !aiEnabled
                                aiEnabled = next
                                settings?.setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, next)
                                if (settings != null) SmartGalleryIndexer.schedule(ctx, settings, immediate = next)
                            },
                            onOpenSyncScan = onOpenSyncScan,
                            onPickKeys = { title, keys ->
                                val localIds = keys.mapNotNull { k ->
                                    if (k.startsWith("LOCAL:")) k.removePrefix("LOCAL:").toLongOrNull() else null
                                }.toSet()
                                smartCollection = SmartCollectionSelection(title, localIds)
                            },
                            onOpenArchiveCollection = {
                                smartCollection = SmartCollectionSelection("Arsip & Dokumen ZIP", archiveLocalIds)
                            },
                            onEditFace = { fc ->
                                editingFace = fc
                                renameText = fc.displayName
                            },
                        )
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
                                    Text("Tahan folder di bawah untuk Ubah Nama, Pindah, Salin, ke Channel, atau Hapus.", color = t.palette.muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                itemsIndexed(albums, key = { _, e -> e.key }) { i, entry ->
                    val isSelected = entry.key in selectedBuckets
                    Column(Modifier.staggerIn(i)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(t.radius))
                                .border(if (isSelected) 2.5.dp else 0.dp, if (isSelected) t.accent else Color.Transparent, RoundedCornerShape(t.radius))
                                .combinedClickable(
                                    onClick = {
                                        if (selectedBuckets.isNotEmpty()) {
                                            selectedBuckets = if (isSelected) selectedBuckets - entry.key else selectedBuckets + entry.key
                                        } else {
                                            selectedAlbum = entry.key
                                        }
                                    },
                                    onLongClick = { selectedBuckets = selectedBuckets + entry.key },
                                ),
                        ) {
                            GlassSurface(Modifier.fillMaxSize(), shape = RoundedCornerShape(t.radius)) {
                                MediaThumb(entry.value.first(), 360, Modifier.fillMaxSize().clip(RoundedCornerShape(t.radius)))
                            }
                            if (selectedBuckets.isNotEmpty()) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = if (isSelected) "Folder dipilih" else "Pilih folder",
                                    tint = if (isSelected) t.accent else Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp),
                                )
                            }
                        }
                        Text(
                            entry.key, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                        )
                        Text("${entry.value.size} item", color = t.palette.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }

            AnimatedVisibility(
                visible = selectedBuckets.isNotEmpty(),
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
                            Modifier.size(48.dp).clip(CircleShape).pressable { selectedBuckets = emptySet() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "Batal pilih folder", tint = t.palette.text)
                        }
                        Text("${selectedBuckets.size} folder", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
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

    if (showRenameBuckets && selectedBuckets.isNotEmpty()) {
        val bucketsList = selectedBuckets.toList()
        UnifiedRenameDialog(
            title = if (bucketsList.size > 1) "Ubah Nama ${bucketsList.size} Folder" else "Ubah Nama Folder",
            targetNames = bucketsList,
            isFolder = true,
            onDismiss = { showRenameBuckets = false },
            onConfirm = { newName ->
                showRenameBuckets = false
                scope.launch {
                    val res = CloudFileManager.operateLocalBuckets(
                        ctx = ctx,
                        allMedia = media,
                        buckets = bucketsList,
                        targetNameOrPrefix = newName,
                        isRename = true,
                        isCopy = false,
                    )
                    res.consentIntentSender?.let { sender ->
                        consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    } ?: run {
                        ToastEngine.show(
                            title = "Ubah Nama Folder Selesai",
                            message = "${res.succeeded} berkas dipindah, ${res.failed} gagal",
                            kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                            ctx = ctx,
                        )
                        onMediaMutated?.invoke()
                    }
                    selectedBuckets = emptySet()
                }
            },
        )
    }

    bucketTargetConfig?.let { (initCopy, preferChannel) ->
        if (selectedBuckets.isNotEmpty() && settings != null) {
            val bucketsList = selectedBuckets.toList()
            CrossTargetPickerSheet(
                title = "${bucketsList.size} Folder ke Folder HP / Channel",
                initialCopy = initCopy,
                settings = settings,
                channels = privateChannels,
                knownDevices = emptyList(),
                initialPreferChannel = preferChannel,
                onCreateChannel = { n, d -> Graph.privateChannels.createChannel(n, d) },
                onDismiss = { bucketTargetConfig = null },
                onConfirm = { choice ->
                    bucketTargetConfig = null
                    scope.launch {
                        when (choice) {
                            is CrossTargetChoice.DeviceFolder -> {
                                val res = CloudFileManager.operateLocalBuckets(
                                    ctx = ctx,
                                    allMedia = media,
                                    buckets = bucketsList,
                                    targetNameOrPrefix = choice.fullFolderPath,
                                    isRename = false,
                                    isCopy = choice.isCopy,
                                )
                                res.consentIntentSender?.let { sender ->
                                    consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                } ?: run {
                                    ToastEngine.show(
                                        title = "Operasi Folder Selesai",
                                        message = "${res.succeeded} berkas berhasil, ${res.failed} gagal",
                                        kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                                        ctx = ctx,
                                    )
                                    onMediaMutated?.invoke()
                                }
                            }
                            is CrossTargetChoice.Channel -> {
                                val itemsInBuckets = media.filter { it.bucket in bucketsList.toSet() }
                                val added = CloudFileManager.addLocalItemsToChannel(ctx, settings, itemsInBuckets, choice.channelId)
                                ToastEngine.show(
                                    title = "Ditambahkan ke Channel",
                                    message = "$added item dimasukkan ke \"${choice.channelName}\"",
                                    kind = ToastKind.SUCCESS,
                                    ctx = ctx,
                                )
                            }
                        }
                        selectedBuckets = emptySet()
                    }
                },
            )
        }
    }

    if (showDeleteBucketsConfirm && selectedBuckets.isNotEmpty()) {
        val bucketsList = selectedBuckets.toList()
        AlertDialog(
            onDismissRequest = { showDeleteBucketsConfirm = false },
            title = { Text("Hapus ${bucketsList.size} Folder Lokal?", fontWeight = FontWeight.Bold) },
            text = { Text("Semua media di dalam folder terpilih akan dihapus/dipindahkan ke sampah perangkat.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteBucketsConfirm = false
                    scope.launch {
                        val res = CloudFileManager.operateLocalBuckets(
                            ctx = ctx,
                            allMedia = media,
                            buckets = bucketsList,
                            targetNameOrPrefix = "",
                            isRename = false,
                            isCopy = false,
                            isDelete = true,
                        )
                        res.consentIntentSender?.let { sender ->
                            consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        } ?: run {
                            ToastEngine.show(
                                title = "Hapus Folder Selesai",
                                message = "${res.succeeded} terhapus, ${res.failed} gagal",
                                kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                                ctx = ctx,
                            )
                            onMediaMutated?.invoke()
                        }
                        selectedBuckets = emptySet()
                    }
                }) { Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteBucketsConfirm = false }) { Text("Batal") }
            },
        )
    }

    editingFace?.let { fc ->
        AlertDialog(
            onDismissRequest = { editingFace = null },
            title = { Text("Beri Nama Wajah", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nama ini akan tersimpan lokal & langsung dapat dicari di kolom Pencarian.", color = t.palette.muted, fontSize = 12.5.sp)
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        label = { Text("Nama Orang") },
                        modifier = Modifier.fillMaxWidth().testTag("face_rename_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        Graph.indexDb.renameFaceCluster(fc.clusterId, renameText)
                        editingFace = null
                    },
                ) { Text("Simpan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { editingFace = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun SmartGalleryShelf(
    aiEnabled: Boolean,
    progressText: String,
    running: Boolean,
    fraction: Float,
    faces: List<FaceClusterRecord>,
    locations: List<com.nexoracloud.app.data.index.LocationGroupRecord>,
    tags: List<com.nexoracloud.app.data.index.TagGroupRecord>,
    archiveCount: Int,
    onToggleAi: () -> Unit,
    onOpenSyncScan: (() -> Unit)?,
    onPickKeys: (String, List<String>) -> Unit,
    onOpenArchiveCollection: () -> Unit,
    onEditFace: (FaceClusterRecord) -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(
        Modifier.fillMaxWidth().padding(bottom = 4.dp),
        shape = RoundedCornerShape(22.dp),
        strong = true,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Galeri Pintar (AI Lokal)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text(progressText, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (aiEnabled) t.accent.copy(alpha = 0.15f) else t.palette.variant)
                        .pressable { onToggleAi() }
                        .padding(horizontal = 12.dp)
                        .testTag("smart_gallery_pause_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        if (aiEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (aiEnabled) "Jeda AI" else "Lanjutkan AI",
                        tint = t.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        if (aiEnabled) "Aktif" else "Jeda",
                        color = t.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    )
                }
            }

            if (running) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = t.accent,
                    trackColor = t.accent.copy(alpha = 0.16f),
                )
            }

            if (onOpenSyncScan != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF10B981).copy(alpha = 0.14f))
                        .pressable { onOpenSyncScan() }
                        .padding(horizontal = 12.dp)
                        .testTag("albums_open_sync_scan"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Shield, null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                    Text(
                        "Scan Sinkronisasi & Aman Dihapus",
                        color = Color(0xFF059669),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (faces.isNotEmpty()) {
                Text("Orang & Wajah (tahan untuk beri nama)", color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(faces, key = { it.clusterId }) { fc ->
                        val bmp = remember(fc.avatarPath) {
                            File(fc.avatarPath).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
                        }
                        Column(
                            Modifier
                                .width(68.dp)
                                .combinedClickable(
                                    onClick = { onPickKeys(fc.displayName, fc.itemKeys) },
                                    onLongClick = { onEditFace(fc) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, t.accent.copy(alpha = 0.55f), CircleShape)
                                    .background(t.palette.variant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (bmp != null) {
                                    Image(bmp, fc.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Rounded.Face, fc.displayName, tint = t.accent)
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(t.accent)
                                        .pressable { onEditFace(fc) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Edit, "Ubah nama", tint = Color.White, modifier = Modifier.size(10.dp))
                                }
                            }
                            Text(
                                fc.displayName,
                                color = t.palette.text,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text("${fc.sampleCount} foto", color = t.palette.muted, fontSize = 9.5.sp)
                        }
                    }
                }
            }

            if (locations.isNotEmpty() || tags.isNotEmpty() || archiveCount > 0) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (archiveCount > 0) {
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.16f))
                                .pressable { onOpenArchiveCollection() }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.FolderZip, null, tint = t.accent, modifier = Modifier.size(15.dp))
                            Text("Arsip ($archiveCount)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    locations.forEach { loc ->
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.palette.variant)
                                .pressable { onPickKeys("Lokasi: ${loc.city}", loc.itemKeys) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.LocationOn, null, tint = t.accent, modifier = Modifier.size(15.dp))
                            Text("${loc.city} (${loc.itemCount})", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                    tags.forEach { tag ->
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.palette.variant)
                                .pressable { onPickKeys("Objek: ${tag.tag}", tag.itemKeys) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Label, null, tint = t.accent, modifier = Modifier.size(14.dp))
                            Text("${tag.tag} (${tag.itemCount})", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
