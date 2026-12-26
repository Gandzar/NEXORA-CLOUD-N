package com.nexoracloud.app.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.CrossTargetChoice
import com.nexoracloud.app.ui.components.CrossTargetPickerSheet
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrivateChannelEditorDialog
import com.nexoracloud.app.ui.components.UnifiedRenameDialog
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch

private data class DeviceCloudFolderGroup(
    val source: GallerySource,
    val fullFolder: String,
    val deviceTag: String,
    val subFolder: String,
    val items: List<CloudMediaItem>,
    val totalBytes: Long,
) {
    val key: String = "${source.name}::$fullFolder"
}

private data class DeviceLocalFolderGroup(
    val bucket: String,
    val items: List<MediaItem>,
    val totalBytes: Long,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeviceChannelManagerScreen(
    settings: SettingsStore,
    allLocalMedia: List<MediaItem>,
    onBack: () -> Unit,
    onRefreshLocalMedia: () -> Unit,
    onOpenCloudItem: (List<CloudMediaItem>, Int) -> Unit,
    onOpenLocalItem: (List<MediaItem>, Int) -> Unit,
    initialTab: Int = 0,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val channels by Graph.privateChannels.channels.collectAsState()
    val entries by Graph.privateChannels.entries.collectAsState()

    // Muat cloud aktif secara otomatis agar Folder HP langsung terisi
    LaunchedEffect(Unit) {
        GallerySource.entries.filter { it != GallerySource.LOCAL }.forEach { src ->
            if (src == GallerySource.TELEGRAM) {
                if (Graph.td.auth.value.ready) CloudGalleryStore.load(src, settings, force = false)
            } else if (settings.isProviderConnected(
                    when (src) {
                        GallerySource.GOOGLE_DRIVE -> SettingsStore.PROVIDER_GDRIVE
                        GallerySource.GITHUB -> SettingsStore.PROVIDER_GITHUB
                        GallerySource.WEBDAV -> SettingsStore.PROVIDER_WEBDAV
                        GallerySource.FTP_SFTP -> SettingsStore.PROVIDER_FTP
                        GallerySource.S3 -> SettingsStore.PROVIDER_S3
                        GallerySource.DROPBOX -> SettingsStore.PROVIDER_DROPBOX
                        else -> ""
                    },
                )
            ) {
                CloudGalleryStore.load(src, settings, force = false)
            }
        }
    }

    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) } // 0 = Folder HP, 1 = Channel Pribadi
    var openedChannelId by remember { mutableStateOf<String?>(null) }
    var showCreateChannelDialog by remember { mutableStateOf(false) }

    // Pengaturan Identitas HP
    val autoDetectedName = remember { DeviceTagManager.detectAutoDeviceName(ctx) }
    var tagEnabled by remember { mutableStateOf(DeviceTagManager.isEnabled(settings)) }
    var tagMode by remember { mutableStateOf(DeviceTagManager.mode(settings)) }
    var customNameInput by remember { mutableStateOf(DeviceTagManager.customName(settings)) }
    val activeDeviceName = remember(tagEnabled, tagMode, customNameInput) {
        DeviceTagManager.activeDeviceName(ctx, settings)
    }

    // Consent launcher MediaStore (Android 10/11+)
    var pendingConsentRetry by remember { mutableStateOf<(() -> Unit)?>(null) }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val action = pendingConsentRetry
        pendingConsentRetry = null
        if (res.resultCode == Activity.RESULT_OK) {
            action?.invoke()
            onRefreshLocalMedia()
        }
    }

    val allCloudItems = GallerySource.entries
        .filter { it != GallerySource.LOCAL }
        .flatMap { CloudGalleryStore.stateOf(it).items }

    val cloudFolderGroups = remember(allCloudItems, activeDeviceName) {
        allCloudItems
            .groupBy { it.source to it.folder.ifBlank { "Root" } }
            .map { (key, list) ->
                val (dev, sub) = DeviceTagManager.extractDeviceAndSubfolder(key.second, fallbackDevice = activeDeviceName)
                DeviceCloudFolderGroup(
                    source = key.first,
                    fullFolder = key.second,
                    deviceTag = dev,
                    subFolder = sub,
                    items = list,
                    totalBytes = list.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                )
            }
            .sortedWith(compareBy<DeviceCloudFolderGroup> { !it.deviceTag.equals(activeDeviceName, true) }.thenBy { it.deviceTag }.thenBy { it.fullFolder })
    }

    val localFolderGroups = remember(allLocalMedia) {
        allLocalMedia
            .groupBy { it.bucket.ifBlank { "Lainnya" } }
            .map { (bucket, list) ->
                DeviceLocalFolderGroup(bucket = bucket, items = list, totalBytes = list.sumOf { it.size.coerceAtLeast(0L) })
            }
            .sortedByDescending { it.items.size }
    }

    val knownDevices = remember(cloudFolderGroups, activeDeviceName) {
        (listOf(activeDeviceName) + cloudFolderGroups.map { it.deviceTag })
            .filter { !it.startsWith("Channel:", ignoreCase = true) }
            .distinct()
    }

    // Tab 1 states (Folder HP)
    var sourceScope by remember { mutableStateOf("cloud") } // cloud | local
    var selectedDeviceFilter by remember { mutableStateOf("Semua") }
    var openedCloudFolderKey by remember { mutableStateOf<String?>(null) }
    var openedLocalBucket by remember { mutableStateOf<String?>(null) }

    var selectedCloudFolderKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedLocalBuckets by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedCloudItemKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedLocalItemIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var targetSheetMode by remember { mutableStateOf<Pair<Boolean, Boolean>?>(null) } // (isCopyDefault, preferChannel)
    var confirmDeleteBatch by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val hasAnySelection = selectedCloudFolderKeys.isNotEmpty() ||
        selectedLocalBuckets.isNotEmpty() ||
        selectedCloudItemKeys.isNotEmpty() ||
        selectedLocalItemIds.isNotEmpty()

    BackHandler {
        when {
            hasAnySelection -> {
                selectedCloudFolderKeys = emptySet()
                selectedLocalBuckets = emptySet()
                selectedCloudItemKeys = emptySet()
                selectedLocalItemIds = emptySet()
            }
            activeTab == 0 && openedCloudFolderKey != null -> openedCloudFolderKey = null
            activeTab == 0 && openedLocalBucket != null -> openedLocalBucket = null
            else -> onBack()
        }
    }

    val filteredCloudFolders = remember(cloudFolderGroups, selectedDeviceFilter) {
        if (selectedDeviceFilter == "Semua") cloudFolderGroups
        else cloudFolderGroups.filter { it.deviceTag.equals(selectedDeviceFilter, ignoreCase = true) }
    }

    val openedCloudGroup = remember(cloudFolderGroups, openedCloudFolderKey) {
        cloudFolderGroups.firstOrNull { it.key == openedCloudFolderKey }
    }
    val openedLocalGroup = remember(localFolderGroups, openedLocalBucket) {
        localFolderGroups.firstOrNull { it.bucket == openedLocalBucket }
    }

    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("device_mgr_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = t.palette.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Lintas HP & Channel Pribadi",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Perangkat aktif: $activeDeviceName",
                        color = t.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(
                    onClick = {
                        GallerySource.entries.filter { it != GallerySource.LOCAL }.forEach {
                            CloudGalleryStore.load(it, settings, force = true)
                        }
                        onRefreshLocalMedia()
                        ToastEngine.show("Menyegarkan data", "Memuat ulang folder lintas HP", ToastKind.INFO, ctx = ctx)
                    },
                    modifier = Modifier.testTag("device_mgr_refresh"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Segarkan", tint = t.palette.text)
                }
                IconButton(
                    onClick = { showCreateChannelDialog = true },
                    modifier = Modifier.testTag("device_mgr_new_channel"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Buat Channel Pribadi", tint = t.accent)
                }
            }

            // Tab Switcher Utama: Folder HP vs Channel Pribadi
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    0 to "Folder HP (${cloudFolderGroups.size + localFolderGroups.size})",
                    1 to "Channel Pribadi (${channels.size})",
                ).forEach { (idx, label) ->
                    val active = activeTab == idx
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) t.accent else t.palette.surface.copy(alpha = 0.65f))
                            .combinedClickable(onClick = { activeTab = idx })
                            .testTag("device_mgr_tab_$idx"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                if (idx == 0) Icons.Rounded.PhoneAndroid else Icons.Rounded.Campaign,
                                contentDescription = null,
                                tint = if (active) Color.White else t.palette.muted,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                label,
                                color = if (active) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            if (activeTab == 1) {
                PrivateChannelTabContent(
                    channels = channels,
                    entries = entries,
                    openedChannelId = openedChannelId,
                    onOpenChannel = { openedChannelId = it },
                    knownDevices = knownDevices,
                    allLocalMedia = allLocalMedia,
                    settings = settings,
                    onOpenCloudItem = onOpenCloudItem,
                    onShowChannelCreate = { showCreateChannelDialog = true },
                    onRequestConsent = { sender, retry ->
                        pendingConsentRetry = retry
                        consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = if (hasAnySelection) 124.dp else 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Kartu Penandaan Perangkat (hanya saat tidak di dalam folder)
                    if (openedCloudGroup == null && openedLocalGroup == null) {
                        item {
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(t.accent.copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = t.accent)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text("Penandaan Folder HP Otomatis", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                            Text(
                                                if (tagEnabled) "Unggahan masuk ke folder '$activeDeviceName/...'" else "Nonaktif (menggunakan folder unggahan standar)",
                                                color = t.palette.muted,
                                                fontSize = 12.sp,
                                            )
                                        }
                                        Switch(
                                            checked = tagEnabled,
                                            onCheckedChange = {
                                                tagEnabled = it
                                                DeviceTagManager.setEnabled(settings, it)
                                            },
                                            modifier = Modifier.testTag("device_tag_enabled_switch"),
                                        )
                                    }

                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(
                                            SettingsStore.DEVICE_TAG_MODE_AUTO to "Auto-Detect ($autoDetectedName)",
                                            SettingsStore.DEVICE_TAG_MODE_CUSTOM to "Nama Custom",
                                        ).forEach { (mId, mLabel) ->
                                            val active = tagMode == mId
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(if (active) t.accent.copy(alpha = 0.16f) else t.palette.surface.copy(alpha = 0.45f))
                                                    .border(1.dp, if (active) t.accent else t.palette.muted.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                                                    .combinedClickable(onClick = {
                                                        tagMode = mId
                                                        DeviceTagManager.setMode(settings, mId)
                                                    })
                                                    .padding(horizontal = 8.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    mLabel,
                                                    color = if (active) t.accent else t.palette.text,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }

                                    if (tagMode == SettingsStore.DEVICE_TAG_MODE_CUSTOM) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedTextField(
                                                value = customNameInput,
                                                onValueChange = { customNameInput = it },
                                                singleLine = true,
                                                label = { Text("Nama HP Custom") },
                                                placeholder = { Text(autoDetectedName) },
                                                modifier = Modifier.weight(1f).testTag("device_custom_name_input"),
                                            )
                                            TextButton(
                                                onClick = {
                                                    DeviceTagManager.setCustomName(settings, customNameInput)
                                                    customNameInput = DeviceTagManager.customName(settings)
                                                    ToastEngine.show("Nama HP disimpan", customNameInput.ifBlank { autoDetectedName }, ToastKind.SUCCESS, ctx = ctx)
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("device_custom_name_save"),
                                            ) {
                                                Text("Simpan", fontWeight = FontWeight.Bold, color = t.accent)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Switcher Sumber: Cloud Terpadu vs Lokal
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("cloud" to "Penyimpanan Cloud (${cloudFolderGroups.size})", "local" to "Folder Lokal (${localFolderGroups.size})").forEach { (id, lbl) ->
                                    val active = sourceScope == id
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .background(if (active) t.accent else t.palette.surface.copy(alpha = 0.55f))
                                            .combinedClickable(onClick = {
                                                sourceScope = id
                                                selectedCloudFolderKeys = emptySet()
                                                selectedLocalBuckets = emptySet()
                                            }),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(lbl, color = if (active) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }

                        if (sourceScope == "cloud") {
                            item {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    (listOf("Semua") + knownDevices).forEach { dev ->
                                        val active = selectedDeviceFilter.equals(dev, true)
                                        Box(
                                            Modifier
                                                .heightIn(min = 48.dp)
                                                .clip(CircleShape)
                                                .background(if (active) t.accent.copy(alpha = 0.18f) else t.palette.surface.copy(alpha = 0.5f))
                                                .border(1.dp, if (active) t.accent else Color.Transparent, CircleShape)
                                                .combinedClickable(onClick = { selectedDeviceFilter = dev })
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                if (dev.equals(activeDeviceName, true)) "$dev (HP Ini)" else dev,
                                                color = if (active) t.accent else t.palette.text,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }

                            if (filteredCloudFolders.isEmpty()) {
                                item {
                                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Cloud, contentDescription = null, tint = t.accent, modifier = Modifier.size(34.dp))
                                            Spacer(Modifier.height(6.dp))
                                            Text("Belum ada folder cloud termuat", color = t.palette.text, fontWeight = FontWeight.Bold)
                                            Text("Hubungkan layanan cloud atau unggah file untuk melihat folder perangkat.", color = t.palette.muted, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }

                            items(filteredCloudFolders, key = { it.key }) { grp ->
                                val picked = grp.key in selectedCloudFolderKeys
                                GlassSurface(
                                    Modifier
                                        .fillMaxWidth()
                                        .border(if (picked) 2.dp else 0.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(18.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (selectedCloudFolderKeys.isNotEmpty()) {
                                                    selectedCloudFolderKeys = if (picked) selectedCloudFolderKeys - grp.key else selectedCloudFolderKeys + grp.key
                                                } else {
                                                    openedCloudFolderKey = grp.key
                                                }
                                            },
                                            onLongClick = {
                                                selectedCloudFolderKeys = if (picked) selectedCloudFolderKeys - grp.key else selectedCloudFolderKeys + grp.key
                                            },
                                        ),
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(t.accent.copy(alpha = if (picked) 0.26f else 0.14f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.Folder, contentDescription = null, tint = t.accent)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(grp.fullFolder, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${grp.deviceTag} • ${grp.source.displayName} • ${grp.items.size} item • ${humanSize(grp.totalBytes)}",
                                                color = t.palette.muted,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            items(localFolderGroups, key = { it.bucket }) { grp ->
                                val picked = grp.bucket in selectedLocalBuckets
                                GlassSurface(
                                    Modifier
                                        .fillMaxWidth()
                                        .border(if (picked) 2.dp else 0.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(18.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (selectedLocalBuckets.isNotEmpty()) {
                                                    selectedLocalBuckets = if (picked) selectedLocalBuckets - grp.bucket else selectedLocalBuckets + grp.bucket
                                                } else {
                                                    openedLocalBucket = grp.bucket
                                                }
                                            },
                                            onLongClick = {
                                                selectedLocalBuckets = if (picked) selectedLocalBuckets - grp.bucket else selectedLocalBuckets + grp.bucket
                                            },
                                        ),
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(t.accent.copy(alpha = if (picked) 0.26f else 0.14f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.Folder, contentDescription = null, tint = t.accent)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(grp.bucket, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                            Text("${grp.items.size} file/media • ${humanSize(grp.totalBytes)}", color = t.palette.muted, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    } else if (openedCloudGroup != null) {
                        // Isi File & Media dalam Folder Cloud
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(onClick = {
                                    openedCloudFolderKey = null
                                    selectedCloudItemKeys = emptySet()
                                }) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali ke daftar folder", tint = t.palette.text)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(openedCloudGroup.fullFolder, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                                    Text("${openedCloudGroup.source.displayName} • ${openedCloudGroup.items.size} file & media", color = t.palette.muted, fontSize = 12.sp)
                                }
                            }
                        }
                        items(openedCloudGroup.items, key = { "${it.source.name}:${it.id}" }) { item ->
                            val k = "${item.source.name}:${item.id}"
                            val picked = k in selectedCloudItemKeys
                            val idx = openedCloudGroup.items.indexOf(item)
                            val iconVec = when {
                                item.isVideo -> Icons.Rounded.PlayCircle
                                !item.isDocument && !item.isAudio -> Icons.Rounded.Image
                                else -> Icons.Rounded.InsertDriveFile
                            }
                            GlassSurface(
                                Modifier
                                    .fillMaxWidth()
                                    .border(if (picked) 2.dp else 0.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(16.dp))
                                    .combinedClickable(
                                        onClick = {
                                            if (selectedCloudItemKeys.isNotEmpty()) {
                                                selectedCloudItemKeys = if (picked) selectedCloudItemKeys - k else selectedCloudItemKeys + k
                                            } else {
                                                onOpenCloudItem(openedCloudGroup.items, idx)
                                            }
                                        },
                                        onLongClick = {
                                            selectedCloudItemKeys = if (picked) selectedCloudItemKeys - k else selectedCloudItemKeys + k
                                        },
                                    ),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(
                                        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(t.accent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(if (picked) Icons.Rounded.CheckCircle else iconVec, contentDescription = null, tint = t.accent)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${humanSize(item.sizeBytes)} • ${item.mime}", color = t.palette.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    } else if (openedLocalGroup != null) {
                        // Isi File & Media dalam Folder Lokal
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(onClick = {
                                    openedLocalBucket = null
                                    selectedLocalItemIds = emptySet()
                                }) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali ke daftar folder", tint = t.palette.text)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(openedLocalGroup.bucket, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                                    Text("Lokal • ${openedLocalGroup.items.size} file & media", color = t.palette.muted, fontSize = 12.sp)
                                }
                            }
                        }
                        items(openedLocalGroup.items, key = { it.id }) { item ->
                            val picked = item.id in selectedLocalItemIds
                            val idx = openedLocalGroup.items.indexOf(item)
                            GlassSurface(
                                Modifier
                                    .fillMaxWidth()
                                    .border(if (picked) 2.dp else 0.dp, if (picked) t.accent else Color.Transparent, RoundedCornerShape(16.dp))
                                    .combinedClickable(
                                        onClick = {
                                            if (selectedLocalItemIds.isNotEmpty()) {
                                                selectedLocalItemIds = if (picked) selectedLocalItemIds - item.id else selectedLocalItemIds + item.id
                                            } else {
                                                onOpenLocalItem(openedLocalGroup.items, idx)
                                            }
                                        },
                                        onLongClick = {
                                            selectedLocalItemIds = if (picked) selectedLocalItemIds - item.id else selectedLocalItemIds + item.id
                                        },
                                    ),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(
                                        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(t.accent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            if (picked) Icons.Rounded.CheckCircle else if (item.isVideo) Icons.Rounded.PlayCircle else Icons.Rounded.Image,
                                            contentDescription = null,
                                            tint = t.accent,
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${humanSize(item.size)} • ${item.mime}", color = t.palette.muted, fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bilah Multi-Select Terpadu untuk Tab Folder HP (Folder maupun File/Media)
        if (activeTab == 0 && hasAnySelection) {
            val selCount = selectedCloudFolderKeys.size + selectedLocalBuckets.size + selectedCloudItemKeys.size + selectedLocalItemIds.size
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                selectedCloudFolderKeys = emptySet()
                                selectedLocalBuckets = emptySet()
                                selectedCloudItemKeys = emptySet()
                                selectedLocalItemIds = emptySet()
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Batal pilih", tint = t.palette.text)
                            }
                            Text("$selCount dipilih", color = t.palette.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                when {
                                    openedCloudGroup != null -> selectedCloudItemKeys = openedCloudGroup.items.map { "${it.source.name}:${it.id}" }.toSet()
                                    openedLocalGroup != null -> selectedLocalItemIds = openedLocalGroup.items.map { it.id }.toSet()
                                    sourceScope == "cloud" -> selectedCloudFolderKeys = filteredCloudFolders.map { it.key }.toSet()
                                    else -> selectedLocalBuckets = localFolderGroups.map { it.bucket }.toSet()
                                }
                            }) {
                                Icon(Icons.Rounded.SelectAll, contentDescription = "Pilih semua", tint = t.accent)
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChip("Ubah Nama", Icons.Rounded.DriveFileRenameOutline, !busy, t.accent) { showRenameDialog = true }
                            ActionChip("Pindah", Icons.AutoMirrored.Rounded.DriveFileMove, !busy, t.accent) { targetSheetMode = false to false }
                            ActionChip("Salin", Icons.Rounded.ContentCopy, !busy, t.accent) { targetSheetMode = true to false }
                            ActionChip("Ke Channel", Icons.Rounded.Campaign, !busy, t.accent) { targetSheetMode = false to true }
                            ActionChip("Hapus", Icons.Rounded.Delete, !busy, Color(0xFFEF4444)) { confirmDeleteBatch = true }
                        }
                    }
                }
            }
        }
    }

    if (showCreateChannelDialog) {
        PrivateChannelEditorDialog(
            isEdit = false,
            onDismiss = { showCreateChannelDialog = false },
            onConfirm = { name, desc ->
                val created = Graph.privateChannels.createChannel(name, desc)
                showCreateChannelDialog = false
                activeTab = 1
                openedChannelId = created.id
                ToastEngine.show("Channel dibuat", created.name, ToastKind.SUCCESS, ctx = ctx)
            },
        )
    }

    if (showRenameDialog && hasAnySelection) {
        val isFolderOp = selectedCloudFolderKeys.isNotEmpty() || selectedLocalBuckets.isNotEmpty()
        val names = when {
            selectedCloudFolderKeys.isNotEmpty() -> cloudFolderGroups.filter { it.key in selectedCloudFolderKeys }.map { it.fullFolder.substringAfterLast('/') }
            selectedLocalBuckets.isNotEmpty() -> selectedLocalBuckets.toList()
            selectedCloudItemKeys.isNotEmpty() -> allCloudItems.filter { "${it.source.name}:${it.id}" in selectedCloudItemKeys }.map { it.name }
            else -> allLocalMedia.filter { it.id in selectedLocalItemIds }.map { it.name }
        }
        UnifiedRenameDialog(
            title = if (isFolderOp) "Ubah Nama Folder" else "Ubah Nama File / Media",
            targetNames = names,
            isFolder = isFolderOp,
            onDismiss = { showRenameDialog = false },
            onConfirm = { pattern ->
                showRenameDialog = false
                busy = true
                scope.launch {
                    val res = when {
                        selectedCloudFolderKeys.isNotEmpty() -> CloudFileManager.renameCloudFolders(
                            ctx,
                            settings,
                            cloudFolderGroups.filter { it.key in selectedCloudFolderKeys }.map { CloudFolderTarget(it.source, it.fullFolder) },
                            pattern,
                        )
                        selectedLocalBuckets.isNotEmpty() -> CloudFileManager.operateLocalBuckets(
                            ctx,
                            allLocalMedia,
                            selectedLocalBuckets.toList(),
                            pattern,
                            isRename = true,
                            isCopy = false,
                        )
                        selectedCloudItemKeys.isNotEmpty() -> CloudFileManager.renameCloudItems(
                            ctx,
                            settings,
                            allCloudItems.filter { "${it.source.name}:${it.id}" in selectedCloudItemKeys },
                            pattern,
                        )
                        else -> CloudFileManager.renameLocalItems(
                            ctx,
                            allLocalMedia.filter { it.id in selectedLocalItemIds },
                            pattern,
                        )
                    }
                    busy = false
                    if (res.consentIntentSender != null) {
                        onRequestConsentHelper(res.consentIntentSender, pendingConsentRetrySetter = { pendingConsentRetry = it }, launcher = consentLauncher) {
                            selectedLocalItemIds = emptySet()
                            selectedLocalBuckets = emptySet()
                        }
                    } else {
                        selectedCloudFolderKeys = emptySet()
                        selectedLocalBuckets = emptySet()
                        selectedCloudItemKeys = emptySet()
                        selectedLocalItemIds = emptySet()
                        onRefreshLocalMedia()
                        ToastEngine.show(
                            title = "Ubah Nama Selesai",
                            message = "${res.succeeded} berhasil, ${res.failed} gagal",
                            kind = if (res.failed == 0) ToastKind.SUCCESS else ToastKind.WARNING,
                            ctx = ctx,
                        )
                    }
                }
            },
        )
    }

    targetSheetMode?.let { (isCopyDefault, preferChannel) ->
        CrossTargetPickerSheet(
            title = if (preferChannel) "Simpan ke Channel Pribadi" else if (isCopyDefault) "Salin Terpilih" else "Pindah Terpilih",
            initialCopy = isCopyDefault,
            settings = settings,
            channels = channels,
            knownDevices = knownDevices,
            initialPreferChannel = preferChannel,
            onCreateChannel = { n, d -> Graph.privateChannels.createChannel(n, d) },
            onDismiss = { targetSheetMode = null },
            onConfirm = { choice ->
                targetSheetMode = null
                busy = true
                scope.launch {
                    val res = when (choice) {
                        is CrossTargetChoice.DeviceFolder -> when {
                            selectedCloudFolderKeys.isNotEmpty() -> CloudFileManager.moveOrCopyCloudFolders(
                                ctx,
                                settings,
                                cloudFolderGroups.filter { it.key in selectedCloudFolderKeys }.map { CloudFolderTarget(it.source, it.fullFolder) },
                                choice.fullFolderPath,
                                isCopy = choice.isCopy,
                            )
                            selectedLocalBuckets.isNotEmpty() -> CloudFileManager.operateLocalBuckets(
                                ctx,
                                allLocalMedia,
                                selectedLocalBuckets.toList(),
                                choice.fullFolderPath,
                                isRename = false,
                                isCopy = choice.isCopy,
                            )
                            selectedCloudItemKeys.isNotEmpty() -> CloudFileManager.moveOrCopyCloudItems(
                                ctx,
                                settings,
                                allCloudItems.filter { "${it.source.name}:${it.id}" in selectedCloudItemKeys },
                                choice.fullFolderPath,
                                isCopy = choice.isCopy,
                            )
                            else -> CloudFileManager.moveOrCopyLocalItems(
                                ctx,
                                allLocalMedia.filter { it.id in selectedLocalItemIds },
                                choice.fullFolderPath,
                                isCopy = choice.isCopy,
                            )
                        }

                        is CrossTargetChoice.Channel -> when {
                            selectedCloudFolderKeys.isNotEmpty() -> CloudFileManager.transferCloudFoldersToChannel(
                                ctx,
                                settings,
                                cloudFolderGroups.filter { it.key in selectedCloudFolderKeys }.map { CloudFolderTarget(it.source, it.fullFolder) },
                                choice.channelId,
                                isMove = !choice.isCopy,
                            )
                            selectedCloudItemKeys.isNotEmpty() -> CloudFileManager.transferCloudItemsToChannel(
                                ctx,
                                settings,
                                allCloudItems.filter { "${it.source.name}:${it.id}" in selectedCloudItemKeys },
                                choice.channelId,
                                isMove = !choice.isCopy,
                            )
                            selectedLocalBuckets.isNotEmpty() -> {
                                val items = allLocalMedia.filter { it.bucket in selectedLocalBuckets }
                                val added = CloudFileManager.addLocalItemsToChannel(ctx, settings, items, choice.channelId)
                                com.nexoracloud.app.data.BatchOpResult(succeeded = added)
                            }
                            else -> {
                                val items = allLocalMedia.filter { it.id in selectedLocalItemIds }
                                val added = CloudFileManager.addLocalItemsToChannel(ctx, settings, items, choice.channelId)
                                com.nexoracloud.app.data.BatchOpResult(succeeded = added)
                            }
                        }
                    }
                    busy = false
                    if (res.consentIntentSender != null) {
                        onRequestConsentHelper(res.consentIntentSender, pendingConsentRetrySetter = { pendingConsentRetry = it }, launcher = consentLauncher) {
                            selectedLocalItemIds = emptySet()
                            selectedLocalBuckets = emptySet()
                        }
                    } else {
                        selectedCloudFolderKeys = emptySet()
                        selectedLocalBuckets = emptySet()
                        selectedCloudItemKeys = emptySet()
                        selectedLocalItemIds = emptySet()
                        onRefreshLocalMedia()
                        ToastEngine.show(
                            title = if (choice is CrossTargetChoice.Channel) "Tersimpan di ${choice.channelName}" else "Proses Selesai",
                            message = "${res.succeeded} berhasil, ${res.failed} gagal",
                            kind = if (res.failed == 0) ToastKind.SUCCESS else ToastKind.WARNING,
                            ctx = ctx,
                        )
                    }
                }
            },
        )
    }

    if (confirmDeleteBatch && hasAnySelection) {
        val selCount = selectedCloudFolderKeys.size + selectedLocalBuckets.size + selectedCloudItemKeys.size + selectedLocalItemIds.size
        AlertDialog(
            onDismissRequest = { confirmDeleteBatch = false },
            title = { Text("Hapus $selCount Item Terpilih?") },
            text = { Text("Operasi ini menghapus berkas atau folder terpilih dari penyimpanan terkait.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteBatch = false
                    busy = true
                    scope.launch {
                        val res = when {
                            selectedCloudFolderKeys.isNotEmpty() -> CloudFileManager.deleteCloudFolders(
                                ctx,
                                settings,
                                cloudFolderGroups.filter { it.key in selectedCloudFolderKeys }.map { CloudFolderTarget(it.source, it.fullFolder) },
                            )
                            selectedLocalBuckets.isNotEmpty() -> CloudFileManager.operateLocalBuckets(
                                ctx,
                                allLocalMedia,
                                selectedLocalBuckets.toList(),
                                "",
                                isRename = false,
                                isCopy = false,
                                isDelete = true,
                            )
                            selectedCloudItemKeys.isNotEmpty() -> CloudFileManager.deleteCloudItems(
                                ctx,
                                settings,
                                allCloudItems.filter { "${it.source.name}:${it.id}" in selectedCloudItemKeys },
                            )
                            else -> CloudFileManager.deleteLocalItems(
                                ctx,
                                allLocalMedia.filter { it.id in selectedLocalItemIds },
                            )
                        }
                        busy = false
                        if (res.consentIntentSender != null) {
                            onRequestConsentHelper(res.consentIntentSender, pendingConsentRetrySetter = { pendingConsentRetry = it }, launcher = consentLauncher) {
                                selectedLocalItemIds = emptySet()
                                selectedLocalBuckets = emptySet()
                            }
                        } else {
                            selectedCloudFolderKeys = emptySet()
                            selectedLocalBuckets = emptySet()
                            selectedCloudItemKeys = emptySet()
                            selectedLocalItemIds = emptySet()
                            onRefreshLocalMedia()
                            ToastEngine.show(
                                title = "Hapus Selesai",
                                message = "${res.succeeded} dihapus, ${res.failed} gagal",
                                kind = if (res.failed == 0) ToastKind.SUCCESS else ToastKind.WARNING,
                                ctx = ctx,
                            )
                        }
                    }
                }) {
                    Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteBatch = false }) { Text("Batal") } },
        )
    }
}

private fun onRequestConsentHelper(
    sender: android.content.IntentSender,
    pendingConsentRetrySetter: ((() -> Unit)?) -> Unit,
    launcher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>,
    onDone: () -> Unit,
) {
    pendingConsentRetrySetter(onDone)
    launcher.launch(IntentSenderRequest.Builder(sender).build())
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = if (enabled) 0.14f else 0.06f))
            .combinedClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(17.dp))
            Text(label, color = tint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}
