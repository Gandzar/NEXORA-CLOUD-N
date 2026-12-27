package com.nexoracloud.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.data.tdlib.TelegramAccountStore
import com.nexoracloud.app.ui.components.CosmicDestinationSheet
import com.nexoracloud.app.ui.components.CosmicTransferMode
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MandatoryDownloadConfirmSheet
import com.nexoracloud.app.ui.components.TelegramAccountSwitcherSheet
import com.nexoracloud.app.ui.components.ToastEngineOverlay
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.screens.ToastEngineSettingsScreen
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.data.CloudFileManager
import com.nexoracloud.app.data.DeviceTagManager
import com.nexoracloud.app.data.UnifiedCredentialStore
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.ui.components.CrossTargetChoice
import com.nexoracloud.app.ui.components.CrossTargetPickerSheet
import com.nexoracloud.app.ui.components.SessionDecryptionWarningDialog
import com.nexoracloud.app.ui.components.UnifiedRenameDialog
import com.nexoracloud.app.ui.screens.ActivityScreen
import com.nexoracloud.app.ui.screens.AiHubScreen
import com.nexoracloud.app.ui.screens.AppHealthLogScreen
import com.nexoracloud.app.ui.screens.BackupScreen
import com.nexoracloud.app.ui.screens.DeviceChannelManagerScreen
import com.nexoracloud.app.ui.screens.DuplicatesScreen
import com.nexoracloud.app.ui.screens.GeneralScreen
import com.nexoracloud.app.ui.screens.SourcesScreen
import com.nexoracloud.app.ui.screens.StorageScreen
import com.nexoracloud.app.ui.screens.TrashScreen
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.MeshBackground as LockBackdrop
import com.nexoracloud.app.util.authenticate
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.launch
import com.nexoracloud.app.ui.screens.ChannelsScreen
import com.nexoracloud.app.ui.screens.CloudScreen
import com.nexoracloud.app.ui.screens.TelegramLoginScreen
import com.nexoracloud.app.ui.screens.TransfersScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import com.nexoracloud.app.data.SettingsCategory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GalleryPrefsStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.NexoraViewModel
import com.nexoracloud.app.data.OpenWithKind
import com.nexoracloud.app.data.OpenWithStore
import com.nexoracloud.app.data.SelectionActionId
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.applyGalleryTransforms
import com.nexoracloud.app.data.automation.AutoOrganizer
import com.nexoracloud.app.data.automation.BeresinDialog
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.data.mediaPermissions
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.components.ArchiveInspectorDialog
import com.nexoracloud.app.ui.components.FloatingNav
import com.nexoracloud.app.ui.components.GlassTopBar
import com.nexoracloud.app.ui.components.MediaInfoDialog
import com.nexoracloud.app.ui.components.MeshBackground
import com.nexoracloud.app.ui.components.OpenWithDialog
import com.nexoracloud.app.ui.components.PdfPreviewDialog
import com.nexoracloud.app.ui.components.RenameMediaDialog
import com.nexoracloud.app.ui.components.SafeDeleteSheet
import com.nexoracloud.app.ui.components.SelectionActionOrderDialog
import com.nexoracloud.app.ui.components.SelectionBarExtended
import com.nexoracloud.app.ui.components.Tab
import com.nexoracloud.app.ui.components.TextPreviewDialog
import com.nexoracloud.app.ui.components.UndoBanner
import com.nexoracloud.app.ui.components.launchExternalViewer
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.blur
import com.nexoracloud.app.ui.orbit.CosmicOrbitOverlay
import com.nexoracloud.app.ui.orbit.StorageDestination
import com.nexoracloud.app.ui.orbit.cosmicThemeFromTokens
import com.nexoracloud.app.ui.orbit.rememberCosmicOrbitController
import com.nexoracloud.app.share.QuickShareBus
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.QuickShareSheet
import com.nexoracloud.app.ui.screens.AboutScreen
import com.nexoracloud.app.ui.screens.AdvancedTransferSettingsScreen
import com.nexoracloud.app.ui.screens.AlbumsScreen
import com.nexoracloud.app.ui.screens.ApiScopesScreen
import com.nexoracloud.app.ui.screens.AppIdentityScreen
import com.nexoracloud.app.ui.screens.AppearanceScreen
import com.nexoracloud.app.ui.screens.CloudMediaViewer
import com.nexoracloud.app.ui.screens.CosmicOrbitSettingsScreen
import com.nexoracloud.app.ui.screens.CrossFolderScannerScreen
import com.nexoracloud.app.ui.screens.DebugScreen
import com.nexoracloud.app.ui.screens.DropboxScreen
import com.nexoracloud.app.ui.screens.FolderRulesScreen
import com.nexoracloud.app.ui.screens.FtpSftpScreen
import com.nexoracloud.app.ui.screens.GitHubStorageScreen
import com.nexoracloud.app.ui.screens.GoogleDriveScreen
import com.nexoracloud.app.ui.screens.IndexedDbScreen
import com.nexoracloud.app.ui.screens.LocalStorageScreen
import com.nexoracloud.app.ui.screens.MediaViewer
import com.nexoracloud.app.ui.screens.OnlineAlbumsView
import com.nexoracloud.app.ui.screens.OnlinePhotosView
import com.nexoracloud.app.ui.screens.OnlineSafeView
import com.nexoracloud.app.ui.screens.OnlineSearchView
import com.nexoracloud.app.ui.screens.PerformanceModeScreen
import com.nexoracloud.app.ui.screens.PhotosScreen
import com.nexoracloud.app.ui.screens.S3StorageScreen
import com.nexoracloud.app.ui.screens.SafeScreen
import com.nexoracloud.app.ui.screens.ScreenHeader
import com.nexoracloud.app.ui.screens.SearchScreen
import com.nexoracloud.app.ui.screens.SettingsScreen
import com.nexoracloud.app.ui.screens.SyncSafeDeleteScreen
import com.nexoracloud.app.ui.screens.UnifiedAlbumsView
import com.nexoracloud.app.ui.screens.UnifiedCloudScreen
import com.nexoracloud.app.ui.screens.UnifiedPhotosView
import com.nexoracloud.app.ui.screens.UnifiedSafeView
import com.nexoracloud.app.ui.screens.UnifiedSearchView
import com.nexoracloud.app.ui.screens.WebDavScreen
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.AppIdentityManager
import com.nexoracloud.app.util.DisguisedArchiveGuard
import com.nexoracloud.app.util.DownloadLocationBus
import com.nexoracloud.app.util.DownloadStorageManager
import com.nexoracloud.app.util.LocalMediaActions
import com.nexoracloud.app.util.PickedSafFile
import com.nexoracloud.app.util.ShortcutNavigationBus
import com.nexoracloud.app.util.WakeLockManager
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.readSafFileMeta

private data class ViewerState(val items: List<MediaItem>, val index: Int)
private data class CloudViewerState(val items: List<CloudMediaItem>, val index: Int)

private val orbitRoutes = setOf(
    "orbit_cloud", "orbit_local", "orbit_telegram", "orbit_drive",
    "orbit_github", "orbit_cache", "orbit_vault",
    "orbit_webdav", "orbit_ftp", "orbit_s3", "orbit_dropbox",
)

/** Kedalaman layar: menentukan arah transisi (maju = geser dari kanan). */
private val subRoutes = setOf(
    "performance", "appearance", "app_identity", "cloud", "transfers", "transfer_advanced", "device_channels", "sources", "api_scopes", "duplicates", "trash", "activity", "storage",
    "sync_scan", "backup", "folder_rules", "cross_folder", "general", "behavior", "privacy", "memory", "about", "debug", "orbit_settings", "ai_hub", "health_logs",
)

private fun depth(key: String) = when {
    key == "settings" || key in orbitRoutes -> 1
    key == "app_identity" || key == "transfer_advanced" -> 3
    key in subRoutes -> 2
    key == "login" || key == "login_add" || key == "channels" -> 3
    else -> 0
}

private fun parentOf(
    route: String,
    returnToUnified: Boolean,
    telegramParent: String,
    syncScanParent: String,
    orbitSettingsParent: String,
    transferAdvParent: String,
) = when {
    route == "orbit_cloud" -> ""
    route in orbitRoutes -> if (returnToUnified) "orbit_cloud" else ""
    route == "app_identity" -> "appearance"
    route == "orbit_settings" -> orbitSettingsParent
    route == "transfer_advanced" -> transferAdvParent
    route == "sync_scan" -> syncScanParent
    route in subRoutes -> "settings"
    route == "login" || route == "login_add" || route == "channels" -> telegramParent
    else -> ""
}

@Composable
fun NexoraApp(settings: SettingsStore) {
    val ctx = LocalContext.current
    val vm: NexoraViewModel = viewModel()
    val t = Nx.tokens
    val perf = t.perf
    val off = t.motion == MotionLevel.OFF || !perf.screenTransitions

    var activeSource by rememberSaveable { mutableStateOf(GallerySource.LOCAL) }
    var unifiedCloudMode by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(Tab.PHOTOS) }
    var route by rememberSaveable { mutableStateOf("") }
    var returnToUnified by rememberSaveable { mutableStateOf(false) }
    var providerSettingsFromGallery by rememberSaveable { mutableStateOf(false) }
    var telegramParent by rememberSaveable { mutableStateOf("cloud") }
    var syncScanParent by rememberSaveable { mutableStateOf("settings") }
    var orbitSettingsParent by rememberSaveable { mutableStateOf("settings") }
    var transferAdvParent by rememberSaveable { mutableStateOf("settings") }
    val settingsScroll = rememberScrollState()
    var settingsExpandedCategory by remember { mutableStateOf<SettingsCategory?>(SettingsCategory.MODE) }
    var settingsSearchQuery by remember { mutableStateOf("") }
    val appearanceScroll = rememberScrollState()
    val cloudListState = rememberLazyListState()
    val storageScroll = rememberScrollState()
    LaunchedEffect(route) {
        if (route.isEmpty()) {
            settingsScroll.scrollTo(0)
            appearanceScroll.scrollTo(0)
            cloudListState.scrollToItem(0)
            storageScroll.scrollTo(0)
            settingsExpandedCategory = SettingsCategory.MODE
            settingsSearchQuery = ""
            orbitSettingsParent = "settings"
            transferAdvParent = "settings"
        }
    }
    var viewer by remember { mutableStateOf<ViewerState?>(null) }
    var lastViewer by remember { mutableStateOf<ViewerState?>(null) }
    var cloudViewer by remember { mutableStateOf<CloudViewerState?>(null) }
    var lastCloudViewer by remember { mutableStateOf<CloudViewerState?>(null) }
    var aiSearchPrefill by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        WakeLockManager.syncGlobal(ctx, settings)
    }
    LaunchedEffect(settings.keepScreenOnMode, viewer, cloudViewer) {
        WakeLockManager.applyKeepScreenOn(
            activity = ctx as? Activity,
            settings = settings,
            isMediaViewerOpen = viewer != null || cloudViewer != null,
        )
    }
    var hasAccess by remember { mutableStateOf(hasMediaAccess(ctx)) }
    val orbitConfig = settings.cosmicOrbitConfig
    val orbitTheme = cosmicThemeFromTokens(t, orbitConfig.useAppTheme)
    val orbitController = rememberCosmicOrbitController()
    LaunchedEffect(orbitConfig.enabled) {
        if (!orbitConfig.enabled && orbitController.isVisible) orbitController.forceSnapClosed()
    }
    val flags = settings.appFlags
    var galleryPrefs by remember { mutableStateOf(GalleryPrefsStore.loadPrefs(ctx, null)) }
    var selActionOrder by remember { mutableStateOf(GalleryPrefsStore.loadSelectionActionsOrder(ctx)) }
    var selActionEnabled by remember { mutableStateOf(GalleryPrefsStore.loadEnabledSelectionActions(ctx)) }
    var showSelActionDialog by remember { mutableStateOf(false) }
    var infoMediaTarget by remember { mutableStateOf<MediaItem?>(null) }
    var selection by remember { mutableStateOf(setOf<Long>()) }
    var renameMediaTargets by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var localToChannelTargets by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val privateChannels by Graph.privateChannels.channels.collectAsState()
    val localOpsConsentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            ToastEngine.show(title = "Perubahan Lokal Disetujui", message = "Galeri diperbarui.", kind = ToastKind.SUCCESS, ctx = ctx)
            vm.refresh()
            selection = emptySet()
        }
    }
    var pendingTreeItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var pendingTreeDeleteAfter by remember { mutableStateOf(false) }
    var pendingUndoDelete by remember { mutableStateOf<List<MediaItem>?>(null) }
    var openWithTarget by remember { mutableStateOf<Pair<List<MediaItem>, Int>?>(null) }
    var textPreviewTarget by remember { mutableStateOf<MediaItem?>(null) }
    var pdfPreviewTarget by remember { mutableStateOf<MediaItem?>(null) }
    var archivePreviewTarget by remember { mutableStateOf<MediaItem?>(null) }
    var showBeresinDialog by remember { mutableStateOf(false) }
    var triggerQuickUploadPicker by remember { mutableStateOf(false) }

    val savedPhotosScroll = remember {
        if (flags.galleryRememberScrollEnabled) GalleryPrefsStore.loadScrollPosition(ctx, "photos_main") else 0 to 0
    }
    val photosGrid = rememberLazyGridState(
        initialFirstVisibleItemIndex = savedPhotosScroll.first,
        initialFirstVisibleItemScrollOffset = savedPhotosScroll.second,
    )
    if (flags.galleryRememberScrollEnabled) {
        LaunchedEffect(photosGrid) {
            snapshotFlow { photosGrid.firstVisibleItemIndex to photosGrid.firstVisibleItemScrollOffset }
                .distinctUntilChanged()
                .collect { (idx, off) -> GalleryPrefsStore.saveScrollPosition(ctx, "photos_main", idx, off) }
        }
    }
    val scope = rememberCoroutineScope()
    var locked by rememberSaveable { mutableStateOf(settings.bool("app_lock")) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> ToastEngine.isAppInForeground = true
                Lifecycle.Event.ON_PAUSE -> ToastEngine.isAppInForeground = false
                Lifecycle.Event.ON_STOP -> {
                    ToastEngine.isAppInForeground = false
                    if (settings.bool("app_lock")) locked = true
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(route) {
        AppIdentityManager.applyWindowSecurity(ctx as? Activity, settings.bool(SettingsStore.KEY_PRIVACY_FLAG_SECURE, false))
    }
    val pendingShortcut by ShortcutNavigationBus.pendingAction.collectAsState()
    LaunchedEffect(pendingShortcut) {
        when (pendingShortcut) {
            ShortcutNavigationBus.ACTION_SYNC_SCAN -> {
                syncScanParent = ""
                route = "sync_scan"
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_SEARCH -> {
                route = ""
                tab = Tab.SEARCH
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_TRANSFERS -> {
                route = "transfers"
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_BERESIN -> {
                showBeresinDialog = true
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_QUICK_UPLOAD -> {
                triggerQuickUploadPicker = true
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_DEVICE_CHANNELS -> {
                route = "device_channels"
                ShortcutNavigationBus.consume()
            }
        }
    }
    val flipLockActive = settings.bool("app_lock") &&
        settings.bool(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, false) &&
        perf.flipToLockSensor
    DisposableEffect(ctx, lifecycleOwner, flipLockActive) {
        if (!flipLockActive) return@DisposableEffect onDispose { }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var faceDownSince = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || locked) {
                    faceDownSince = 0L
                    return
                }
                val z = event.values.getOrNull(2) ?: return
                if (z < -8.0f) {
                    val now = System.currentTimeMillis()
                    if (faceDownSince == 0L) faceDownSince = now
                    else if (now - faceDownSince >= 650L) {
                        locked = true
                        faceDownSince = 0L
                    }
                } else {
                    faceDownSince = 0L
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (sm != null && accel != null) {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_NORMAL)
        }
        onDispose { sm?.unregisterListener(listener) }
    }
    var pendingSafeDeleteEntries by remember { mutableStateOf<List<SyncedFileEntry>?>(null) }
    var pendingSafeDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var closeViewerOnDelete by remember { mutableStateOf(false) }
    var resolvingSafeDelete by remember { mutableStateOf(false) }

    val deleteOriginals = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.refresh() }
    val deleteSafeLocalLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            vm.removeLocalIds(pendingSafeDeleteIds)
            selection = emptySet()
            if (closeViewerOnDelete) viewer = null
            vm.refresh()
            Toast.makeText(ctx, "${pendingSafeDeleteIds.size} media lokal dihapus permanen", Toast.LENGTH_SHORT).show()
        }
        pendingSafeDeleteIds = emptySet()
        closeViewerOnDelete = false
    }
    val auth by Graph.td.auth.collectAsState()
    val tgAccounts by TelegramAccountStore.accounts.collectAsState()
    val tgActiveAccountId by TelegramAccountStore.activeAccountId.collectAsState()
    var showAccountSwitcher by remember { mutableStateOf(false) }
    var previousTgAccountIdForAdd by rememberSaveable { mutableStateOf("") }
    fun openAddTelegramAccount(parent: String) {
        previousTgAccountIdForAdd = TelegramAccountStore.activeAccount()
            ?.takeIf { it.sessionVerified || it.telegramUserId != 0L }
            ?.accountId.orEmpty()
        telegramParent = parent
        showAccountSwitcher = false
        scope.launch {
            Graph.td.prepareNewAccountLogin()
            route = "login_add"
        }
    }
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val visibleLocalMedia = remember(vm.media, safeEntries, galleryPrefs, flags.gallerySortEnabled, flags.galleryFilterEnabled, pendingUndoDelete) {
        val hidden = Graph.safeRegistry.hiddenLocalIds()
        val undoHidden = pendingUndoDelete?.map { it.id }?.toSet().orEmpty()
        val base = vm.media.filter { it.id !in hidden && it.id !in undoHidden }
        if (flags.gallerySortEnabled || flags.galleryFilterEnabled) {
            applyGalleryTransforms(base, galleryPrefs)
        } else base
    }

    var pendingUploadItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var pendingSafUploads by remember { mutableStateOf<List<PickedSafFile>>(emptyList()) }
    val incomingQuickShare by QuickShareBus.pending.collectAsState()
    val pendingDownloadPrompt by DownloadLocationBus.pending.collectAsState()
    val disguisedAlert by DisguisedArchiveGuard.pending.collectAsState()

    val pickLocalSafFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.mapNotNull { readSafFileMeta(ctx, it) }
            if (picked.isNotEmpty()) {
                pendingSafUploads = picked
            } else {
                Toast.makeText(ctx, "Tidak ada berkas valid terpilih", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(triggerQuickUploadPicker) {
        if (triggerQuickUploadPicker) {
            triggerQuickUploadPicker = false
            pickLocalSafFiles.launch(arrayOf("*/*"))
        }
    }

    val pickPerDownloadTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val req = pendingDownloadPrompt
        if (uri != null && req != null) {
            DownloadStorageManager.persistTreePermission(ctx, uri)
            DownloadLocationBus.dismiss()
            req.onConfirmWithOptions?.invoke(uri.toString(), "Pisahkan 1:1 (Mirroring)", "Lewati duplikat (Skip)", "Nexora Cloud")
                ?: req.onConfirmTreeUri(uri.toString())
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val isValidatingSessions by com.nexoracloud.app.data.cloud.CloudSessionValidator.isChecking.collectAsState()
    LaunchedEffect(Unit) {
        ToastEngine.ensureInit(ctx)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        AutoBackup.apply(ctx, settings)
        AutoOrganizer.apply(ctx, settings)
        TelegramAccountStore.ensureInitialized(ctx, settings)
        TelegramAccountStore.cleanupGhostSessions(ctx)
        val activeTg = TelegramAccountStore.activeAccount()
            ?.takeIf { it.sessionVerified || it.telegramUserId != 0L || (it.accountId == "default" && TelegramAccountStore.hasSubstantialTdBinlog(ctx, "default")) }
        if (activeTg != null) {
            TelegramAccountStore.syncAccountToSettings(settings, activeTg, clearIfNull = false)
        }
        // Lanjutkan sesi Telegram dari filesDir permanen bila akun aktif terverifikasi atau memiliki db/td.binlog valid
        val shouldRestoreTg = (activeTg?.hasValidCreds == true) ||
            (settings.hasTelegramCreds && settings.tgSessionVerified && TelegramAccountStore.hasAnyAccountDbOnDisk(ctx))
        if (shouldRestoreTg) {
            val restoreId = activeTg?.accountId?.ifBlank { "default" } ?: "default"
            val restoreApiId = activeTg?.apiId?.toIntOrNull() ?: settings.apiId.toIntOrNull() ?: 0
            val restoreApiHash = activeTg?.apiHash?.takeIf { it.length == 32 } ?: settings.apiHash
            val restoreProxy = activeTg?.proxyConfig() ?: settings.proxyConfig()
            val restorePhone = activeTg?.phone.orEmpty()
            if (restoreApiId > 0 && restoreApiHash.length == 32) {
                Graph.td.markRestoring(restoreId)
                runCatching {
                    Graph.td.start(
                        apiId = restoreApiId,
                        apiHash = restoreApiHash,
                        proxy = restoreProxy,
                        accountId = restoreId,
                        phone = restorePhone,
                        isPendingNewLogin = false,
                    )
                }
            }
        }
        // Validasi semua sesi cloud tersimpan di latar belakang tanpa false logout saat offline/lambat
        launch {
            com.nexoracloud.app.data.cloud.CloudSessionValidator.validateAllOnStartup(ctx, settings)
        }
    }
    LaunchedEffect(auth.step, auth.error) {
        if (auth.step == "Ready") {
            settings.markTelegramSessionVerified(true)
            previousTgAccountIdForAdd = ""
        }
        com.nexoracloud.app.data.cloud.CloudSessionValidator.syncTelegramAuthStep(settings, auth.step, auth.error)
    }

    fun unlockWithBiometric() {
        val appName = AppIdentityManager.effectiveAppName(settings)
        (ctx as? FragmentActivity)?.let { act ->
            authenticate(act, "Buka $appName") { ok, err ->
                if (ok) locked = false
                else if (err != null && err.contains("belum diatur")) { settings.put("app_lock", false); locked = false }
            }
        }
    }
    LaunchedEffect(locked) { if (locked) unlockWithBiometric() }

    val toVault: (List<MediaItem>) -> Unit = { items ->
        scope.launch {
            var ok = 0
            items.forEach { m ->
                try {
                    Graph.safeRegistry.protectLocalMedia(m)
                    ok++
                } catch (e: Exception) {
                    Toast.makeText(ctx, "${m.name}: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            Graph.log.ok("$ok berkas dipindah ke brankas Aman Lokal")
            Toast.makeText(ctx, "$ok berkas diamankan & disembunyikan dari galeri", Toast.LENGTH_SHORT).show()
            selection = emptySet()
            if (ok > 0 && settings.bool("vault_delete_original") && Build.VERSION.SDK_INT >= 30) {
                runCatching {
                    val sender = MediaStore.createDeleteRequest(ctx.contentResolver, items.map { it.uri }).intentSender
                    deleteOriginals.launch(IntentSenderRequest.Builder(sender).build())
                }
            }
        }
    }

    val upload: (List<MediaItem>) -> Unit = { items ->
        if (items.isNotEmpty()) {
            pendingUploadItems = items
        }
    }

    fun requestLocalSafeDelete(items: List<MediaItem>, closeViewerAfter: Boolean) {
        if (items.isEmpty() || resolvingSafeDelete) return
        resolvingSafeDelete = true
        scope.launch {
            val resolved = runCatching {
                CrossCloudSyncEngine.resolveForLocalItems(ctx, items)
            }.getOrDefault(emptyList())
            resolvingSafeDelete = false
            if (resolved.isNotEmpty()) {
                closeViewerOnDelete = closeViewerAfter
                pendingSafeDeleteEntries = resolved
            }
        }
    }

    var pendingAiRealDelete by remember { mutableStateOf<Pair<List<MediaItem>, Int>?>(null) }
    var aiControllerRef by remember { mutableStateOf<com.nexoracloud.app.ui.ai.NexoraAiLiveController?>(null) }

    val aiRealDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val pending = pendingAiRealDelete
        pendingAiRealDelete = null
        if (pending != null) {
            val (items, protectedCount) = pending
            if (res.resultCode == android.app.Activity.RESULT_OK) {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val keys = items.map { com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(it.id) }
                    runCatching { Graph.indexDb.removeItems(keys) }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        vm.refresh()
                        aiControllerRef?.reportRealDeleteResult(items.size, 0, protectedCount)
                    }
                }
            } else {
                aiControllerRef?.reportRealDeleteResult(0, items.size, protectedCount)
            }
        }
    }

    fun executeAiRealLocalDelete(items: List<MediaItem>, protectedCount: Int, targetStorage: String) {
        if (items.isEmpty()) {
            aiControllerRef?.reportRealDeleteResult(0, 0, protectedCount)
            return
        }
        val canDirectDelete = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && android.os.Environment.isExternalStorageManager())
        if (canDirectDelete) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                var ok = 0
                var fail = 0
                val deletedKeys = ArrayList<String>()
                items.forEach { m ->
                    val removed = runCatching { ctx.contentResolver.delete(m.uri, null, null) > 0 }.getOrDefault(false)
                    if (removed) {
                        ok++
                        deletedKeys += com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(m.id)
                    } else {
                        fail++
                    }
                }
                if (deletedKeys.isNotEmpty()) {
                    runCatching { Graph.indexDb.removeItems(deletedKeys) }
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    vm.refresh()
                    if (fail > 0 && ok == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        runCatching {
                            pendingAiRealDelete = items to protectedCount
                            val sender = MediaStore.createDeleteRequest(ctx.contentResolver, items.map { it.uri }).intentSender
                            aiRealDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        }.onFailure {
                            pendingAiRealDelete = null
                            aiControllerRef?.reportRealDeleteResult(ok, fail, protectedCount)
                        }
                    } else {
                        aiControllerRef?.reportRealDeleteResult(ok, fail, protectedCount)
                    }
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                pendingAiRealDelete = items to protectedCount
                val sender = MediaStore.createDeleteRequest(ctx.contentResolver, items.map { it.uri }).intentSender
                aiRealDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                pendingAiRealDelete = null
                aiControllerRef?.reportRealDeleteResult(0, items.size, protectedCount)
            }
        }
    }

    val aiVoiceEngine = remember(ctx) {
        com.nexoracloud.app.ai.NexoraVoiceEngine(ctx.applicationContext)
    }
    DisposableEffect(aiVoiceEngine) {
        onDispose { aiVoiceEngine.release() }
    }
    val aiLiveController = remember(ctx, settings, aiVoiceEngine) {
        com.nexoracloud.app.ui.ai.NexoraAiLiveController(
            appContext = ctx.applicationContext,
            settings = settings,
            voiceEngine = aiVoiceEngine,
            scope = scope,
            onSearchQuery = { q ->
                aiSearchPrefill = q
                route = ""
                tab = Tab.SEARCH
            },
            onNavigateRoute = { target -> route = target },
            onRequestDeleteItems = { items, _ ->
                if (items.isNotEmpty()) {
                    executeAiRealLocalDelete(items, 0, "local")
                }
            },
            onMediaChanged = { vm.refresh() },
            onRequestRealDeleteItems = { items, protectedCount, targetStorage, _ ->
                executeAiRealLocalDelete(items, protectedCount, targetStorage)
            },
        )
    }
    SideEffect { aiControllerRef = aiLiveController }
    val aiLiveState by aiLiveController.ui.collectAsState()
    val pendingAiDeepLink by ShortcutNavigationBus.pendingAiDeepLink.collectAsState()
    LaunchedEffect(pendingAiDeepLink) {
        val req = pendingAiDeepLink ?: return@LaunchedEffect
        ShortcutNavigationBus.consumeAiDeepLink()
        when (req.openTabOrRoute) {
            "tab:photos" -> { route = ""; tab = Tab.PHOTOS }
            "tab:search" -> { route = ""; tab = Tab.SEARCH }
            "tab:safe" -> { route = ""; tab = Tab.SAFE }
        }
        if (req.openTabOrRoute != null) {
            aiLiveController.openWithDraftOnly(req.commandText, req.sourceLabel)
        } else {
            aiLiveController.openAndRunCommand(req.commandText, req.sourceLabel)
        }
    }

    val pickCopyMoveTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        val items = pendingTreeItems
        val deleteAfter = pendingTreeDeleteAfter
        pendingTreeItems = emptyList()
        pendingTreeDeleteAfter = false
        if (treeUri == null || items.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val (ok, fail) = LocalMediaActions.copyToDocumentTree(ctx, treeUri, items)
            val verb = if (deleteAfter) "dipindah" else "disalin"
            Toast.makeText(
                ctx,
                if (fail == 0) "$ok berkas $verb" else "$ok $verb, $fail gagal",
                Toast.LENGTH_SHORT,
            ).show()
            selection = emptySet()
            if (deleteAfter && ok > 0 && fail == 0) {
                if (flags.selectUndoEnabled) pendingUndoDelete = items
                else requestLocalSafeDelete(items, closeViewerAfter = false)
            }
        }
    }

    val onToggleDateGroup: (List<Long>) -> Unit = { ids ->
        val allSel = ids.isNotEmpty() && ids.all { it in selection }
        selection = if (allSel) selection - ids.toSet() else selection + ids.toSet()
    }
    val onEmptySpaceOrbit: (() -> Unit)? = if (orbitConfig.enabled && flags.orbitEmptySpaceLongPress) {
        { orbitController.open(orbitConfig) }
    } else null

    LaunchedEffect(pendingUndoDelete) {
        val pending = pendingUndoDelete ?: return@LaunchedEffect
        delay(6000L)
        if (pendingUndoDelete === pending) {
            pendingUndoDelete = null
            requestLocalSafeDelete(pending, closeViewerAfter = false)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = hasMediaAccess(ctx)
        if (!hasAccess) Toast.makeText(ctx, "Izin media ditolak", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(hasAccess, perf.autoSmartIndexing) {
        if (hasAccess) {
            vm.refresh()
            if (perf.autoSmartIndexing && settings.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING)) {
                SmartGalleryIndexer.schedule(ctx, settings)
            }
        }
    }
    LaunchedEffect(activeSource, unifiedCloudMode, auth.ready) {
        if (unifiedCloudMode) {
            CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        } else if (activeSource != GallerySource.LOCAL) {
            CloudGalleryStore.load(activeSource, settings)
        }
    }
    LaunchedEffect(viewer) { if (viewer != null) lastViewer = viewer }
    LaunchedEffect(cloudViewer) { if (cloudViewer != null) lastCloudViewer = cloudViewer }

    BackHandler(enabled = route.isEmpty() && tab != Tab.PHOTOS && !orbitController.isVisible) { tab = Tab.PHOTOS }
    BackHandler(enabled = route.isEmpty() && tab == Tab.PHOTOS && (unifiedCloudMode || activeSource != GallerySource.LOCAL) && !orbitController.isVisible) {
        unifiedCloudMode = false
        activeSource = GallerySource.LOCAL
    }
    BackHandler(enabled = route.isNotEmpty() && !orbitController.isVisible) {
        if (providerSettingsFromGallery && route in orbitRoutes) {
            providerSettingsFromGallery = false
            route = ""
        } else {
            val next = parentOf(route, returnToUnified, telegramParent, syncScanParent, orbitSettingsParent, transferAdvParent)
            if (next.isEmpty()) {
                returnToUnified = false
                providerSettingsFromGallery = false
            }
            route = next
        }
    }
    BackHandler(enabled = selection.isNotEmpty() && route.isEmpty() && !orbitController.isVisible) { selection = emptySet() }
    BackHandler(enabled = viewer != null) { viewer = null }
    BackHandler(enabled = cloudViewer != null) { cloudViewer = null }

    val bars = WindowInsets.systemBars.asPaddingValues()
    val extendedSelectionActive = selection.isNotEmpty() && !unifiedCloudMode && activeSource == GallerySource.LOCAL && tab != Tab.SAFE && flags.selectBulkActionsEnabled
    val topExtraPadding by animateDpAsState(
        targetValue = if (extendedSelectionActive) 124.dp else 76.dp,
        label = "top_content_pad",
    )
    val contentPadding = PaddingValues(
        start = 6.dp, end = 6.dp,
        top = bars.calculateTopPadding() + topExtraPadding,
        bottom = bars.calculateBottomPadding() + 104.dp,
    )
    val searchPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 8.dp, bottom = bars.calculateBottomPadding() + 104.dp)
    val subPadding = PaddingValues(bottom = bars.calculateBottomPadding() + 24.dp)
    fun executeOpenWithKind(kind: OpenWithKind, list: List<MediaItem>, idx: Int) {
        val item = list.getOrNull(idx) ?: return
        when (kind) {
            OpenWithKind.IMAGE, OpenWithKind.VIDEO_AUDIO -> viewer = ViewerState(list, idx)
            OpenWithKind.ARCHIVE -> archivePreviewTarget = item
            OpenWithKind.TEXT -> textPreviewTarget = item
            OpenWithKind.PDF -> pdfPreviewTarget = item
            OpenWithKind.INFO_MAGIC -> infoMediaTarget = item
            OpenWithKind.EXTERNAL -> launchExternalViewer(ctx, item.uri, item.mime)
        }
    }
    val open: (List<MediaItem>, Int) -> Unit = { list, i ->
        val item = list.getOrNull(i)
        if (item != null && flags.openWithMenuEnabled && selection.isEmpty()) {
            val cat = OpenWithStore.classify(item.name, item.mime, item.isVideo)
            val def = OpenWithStore.getDefault(ctx, cat)
            if (def != null) executeOpenWithKind(def, list, i)
            else openWithTarget = list to i
        } else {
            viewer = ViewerState(list, i)
        }
    }
    val openCloud: (List<CloudMediaItem>, Int) -> Unit = { list, i -> cloudViewer = CloudViewerState(list, i) }

    val blurDp = if (perf.backgroundBlur && Build.VERSION.SDK_INT >= 31 && orbitController.isVisible && !orbitConfig.reduceMotion) {
        (orbitConfig.backgroundBlur * orbitController.distortProgress.value).coerceAtLeast(0f).dp
    } else {
        0.dp
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)) {
            MeshBackground()

        val key = if (route.isEmpty()) {
            if (unifiedCloudMode) "UNIFIED:${tab.name}" else "${activeSource.name}:${tab.name}"
        } else route
        AnimatedContent(
            targetState = key,
            modifier = Modifier.fillMaxSize(),
            label = "screens",
            transitionSpec = {
                if (off) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val from = depth(initialState)
                    val to = depth(targetState)
                    val ease = tween<androidx.compose.ui.unit.IntOffset>(460, easing = FastOutSlowInEasing)
                    when {
                        to > from -> (slideInHorizontally(ease) { it / 3 } + fadeIn(tween(320))) togetherWith
                            (slideOutHorizontally(ease) { -it / 5 } + fadeOut(tween(220)))
                        to < from -> (slideInHorizontally(ease) { -it / 5 } + fadeIn(tween(320))) togetherWith
                            (slideOutHorizontally(ease) { it / 3 } + fadeOut(tween(220)))
                        else -> (fadeIn(tween(380, delayMillis = 60)) + scaleIn(tween(380, delayMillis = 60), initialScale = 0.94f)) togetherWith
                            (fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 1.03f))
                    }
                }
            },
        ) { k ->
            when (k) {
                "settings" -> SettingsScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "" },
                    onRoute = { r ->
                        if (r == "sync_scan") syncScanParent = "settings"
                        if (r == "orbit_settings") orbitSettingsParent = "settings"
                        if (r == "transfer_advanced") transferAdvParent = "settings"
                        route = r
                    },
                    scrollState = settingsScroll,
                    hoistedSearchQuery = settingsSearchQuery,
                    onHoistedSearchQueryChange = { settingsSearchQuery = it },
                    hoistedExpandedCategory = settingsExpandedCategory,
                    hasHoistedExpandedCategory = true,
                    onHoistedExpandedCategoryChange = { settingsExpandedCategory = it },
                )
                "performance" -> PerformanceModeScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                )
                "appearance" -> AppearanceScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenOrbitSettings = {
                        orbitSettingsParent = "appearance"
                        route = "orbit_settings"
                    },
                    onOpenAppIdentity = { route = "app_identity" },
                    scrollState = appearanceScroll,
                )
                "app_identity" -> AppIdentityScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "appearance" },
                )
                "orbit_settings" -> CosmicOrbitSettingsScreen(settings, subPadding, onBack = { route = orbitSettingsParent })
                "cloud" -> CloudScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onRoute = { telegramParent = "cloud"; route = it },
                    listState = cloudListState,
                    onOpenAccountSwitcher = { showAccountSwitcher = true },
                )
                "login" -> TelegramLoginScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = telegramParent },
                    onDone = {
                        route = telegramParent
                        if (activeSource == GallerySource.TELEGRAM) {
                            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                        }
                    },
                    addAccountMode = false,
                    onStartAddAccount = { openAddTelegramAccount(telegramParent) },
                )
                "login_add" -> TelegramLoginScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = telegramParent },
                    onDone = {
                        previousTgAccountIdForAdd = ""
                        route = telegramParent
                        if (activeSource == GallerySource.TELEGRAM) {
                            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                        }
                    },
                    addAccountMode = true,
                    previousAccountId = previousTgAccountIdForAdd,
                )
                "channels" -> ChannelsScreen(settings, subPadding, onBack = { route = telegramParent })
                "transfers" -> TransfersScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenAdvancedSettings = {
                        transferAdvParent = "transfers"
                        route = "transfer_advanced"
                    },
                    onOpenCloudSource = { srcTarget, _ ->
                        val mapped = when (srcTarget.lowercase()) {
                            "telegram" -> GallerySource.TELEGRAM
                            "gdrive", "google_drive" -> GallerySource.GOOGLE_DRIVE
                            "github" -> GallerySource.GITHUB
                            "webdav" -> GallerySource.WEBDAV
                            "ftp", "sftp", "ftp_sftp" -> GallerySource.FTP_SFTP
                            "s3", "r2" -> GallerySource.S3
                            "dropbox" -> GallerySource.DROPBOX
                            else -> GallerySource.LOCAL
                        }
                        unifiedCloudMode = false
                        activeSource = mapped
                        tab = Tab.PHOTOS
                        route = ""
                    },
                )
                "transfer_advanced" -> AdvancedTransferSettingsScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = transferAdvParent },
                    onOpenTransfers = { route = "transfers" },
                )
                "device_channels" -> DeviceChannelManagerScreen(
                    settings = settings,
                    allLocalMedia = visibleLocalMedia,
                    onBack = { route = "settings" },
                    onRefreshLocalMedia = { vm.refresh() },
                    onOpenCloudItem = openCloud,
                    onOpenLocalItem = open,
                )
                "toast_settings" -> ToastEngineSettingsScreen(subPadding, onBack = { route = "settings" })
                "sources" -> SourcesScreen(settings, subPadding, onBack = { route = "settings" })
                "api_scopes" -> ApiScopesScreen(settings, subPadding, onBack = { route = "settings" })
                "duplicates" -> DuplicatesScreen(settings, subPadding, onBack = { route = "settings" })
                "trash" -> TrashScreen(subPadding, onBack = { route = "settings" })
                "activity" -> ActivityScreen(subPadding, onBack = { route = "settings" })
                "storage" -> StorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenSyncScan = { syncScanParent = "storage"; route = "sync_scan" },
                    scrollState = storageScroll,
                )
                "sync_scan" -> SyncSafeDeleteScreen(
                    settings = settings,
                    localMedia = visibleLocalMedia,
                    onLocalDeleted = { ids ->
                        vm.removeLocalIds(ids)
                        vm.refresh()
                    },
                    padding = subPadding,
                    onBack = { route = syncScanParent },
                    onOpenCrossFolder = { route = "cross_folder" },
                )
                "backup" -> BackupScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenFolderRules = { route = "folder_rules" },
                    onOpenCrossFolder = { route = "cross_folder" },
                )
                "folder_rules" -> FolderRulesScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenCrossFolder = { route = "cross_folder" },
                )
                "cross_folder" -> CrossFolderScannerScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenRules = { route = "folder_rules" },
                )
                "about" -> AboutScreen(settings, subPadding, onBack = { route = "settings" })
                "debug" -> DebugScreen(settings, subPadding, onBack = { route = "settings" })
                "health_logs" -> AppHealthLogScreen(onBack = { route = "settings" })
                "ai_hub" -> AiHubScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onNavigateRoute = { target -> route = target },
                    onSearchQuery = { q ->
                        aiSearchPrefill = q
                        route = ""
                        tab = Tab.SEARCH
                    },
                    onOpenAiLive = { aiLiveController.openFromTopBar() },
                )
                "general", "behavior", "privacy", "memory" -> GeneralScreen(k, settings, subPadding, onBack = { route = "settings" })
                StorageDestination.UnifiedCloud.route -> UnifiedCloudScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        returnToUnified = false
                        providerSettingsFromGallery = false
                        route = ""
                    },
                    onNavigate = { dest ->
                        selection = emptySet()
                        returnToUnified = false
                        providerSettingsFromGallery = false
                        when (dest) {
                            StorageDestination.UnifiedCloud -> {
                                unifiedCloudMode = true
                                route = ""
                            }
                            StorageDestination.Local -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.LOCAL
                                route = ""
                            }
                            StorageDestination.Telegram -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.TELEGRAM
                                route = ""
                            }
                            StorageDestination.GoogleDrive -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.GOOGLE_DRIVE
                                route = ""
                            }
                            StorageDestination.GitHub -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.GITHUB
                                route = ""
                            }
                            StorageDestination.WebDav -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.WEBDAV
                                route = ""
                            }
                            StorageDestination.FtpSftp -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.FTP_SFTP
                                route = ""
                            }
                            StorageDestination.S3 -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.S3
                                route = ""
                            }
                            StorageDestination.Dropbox -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.DROPBOX
                                route = ""
                            }
                            StorageDestination.DataTransfer -> {
                                route = "transfers"
                            }
                            else -> {
                                returnToUnified = true
                                route = dest.route
                            }
                        }
                    },
                )
                StorageDestination.Local.route -> LocalStorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onRequestAccess = { permLauncher.launch(mediaPermissions()) },
                    onOpenLogin = { telegramParent = StorageDestination.Local.route; route = "login" },
                )
                StorageDestination.Telegram.route -> CloudScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onRoute = { telegramParent = StorageDestination.Telegram.route; route = it },
                    onOpenAccountSwitcher = { showAccountSwitcher = true },
                )
                StorageDestination.GoogleDrive.route -> GoogleDriveScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                )
                StorageDestination.GitHub.route -> GitHubStorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                )
                StorageDestination.WebDav.route -> WebDavScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.WEBDAV; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.FtpSftp.route -> FtpSftpScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.FTP_SFTP; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.S3.route -> S3StorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.S3; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.Dropbox.route -> DropboxScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.DROPBOX; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.IndexedDB.route -> IndexedDbScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = if (returnToUnified) StorageDestination.UnifiedCloud.route else "" },
                )
                StorageDestination.Vault.route -> Column(Modifier.fillMaxSize()) {
                    ScreenHeader("Brankas Pribadi", onBack = { route = if (returnToUnified) StorageDestination.UnifiedCloud.route else "" })
                    SafeScreen(settings, subPadding)
                }
                else -> when {
                    unifiedCloudMode -> {
                        val openHub = {
                            providerSettingsFromGallery = true
                            route = StorageDestination.UnifiedCloud.route
                        }
                        when (tab) {
                            Tab.SAFE -> UnifiedSafeView(
                                settings = settings,
                                padding = contentPadding,
                                onOpen = openCloud,
                            )
                            Tab.ALBUMS -> UnifiedAlbumsView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenHubOverview = openHub,
                            )
                            Tab.SEARCH -> UnifiedSearchView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = searchPadding,
                                onOpen = openCloud,
                                onOpenOrbit = { orbitController.open(orbitConfig) },
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenAiLive = { aiLiveController.openFromTopBar() },
                                aiLiveActive = aiLiveState.mode != com.nexoracloud.app.ui.ai.AiLiveDisplayMode.HIDDEN,
                            )
                            Tab.PHOTOS -> UnifiedPhotosView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                gridState = photosGrid,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenHubOverview = openHub,
                            )
                        }
                    }
                    activeSource != GallerySource.LOCAL -> {
                        val openProvider: (GallerySource) -> Unit = { src ->
                            providerSettingsFromGallery = true
                            route = when (src) {
                                GallerySource.WEBDAV -> StorageDestination.WebDav.route
                                GallerySource.FTP_SFTP -> StorageDestination.FtpSftp.route
                                GallerySource.S3 -> StorageDestination.S3.route
                                GallerySource.DROPBOX -> StorageDestination.Dropbox.route
                                GallerySource.GOOGLE_DRIVE -> StorageDestination.GoogleDrive.route
                                GallerySource.GITHUB -> StorageDestination.GitHub.route
                                GallerySource.TELEGRAM -> StorageDestination.Telegram.route
                                GallerySource.LOCAL -> ""
                            }
                        }
                        when (tab) {
                            Tab.SAFE -> OnlineSafeView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                            )
                            Tab.ALBUMS -> OnlineAlbumsView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                            )
                            Tab.SEARCH -> OnlineSearchView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = searchPadding,
                                onOpen = openCloud,
                                onOpenOrbit = { orbitController.open(orbitConfig) },
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                                onOpenAiLive = { aiLiveController.openFromTopBar() },
                                aiLiveActive = aiLiveState.mode != com.nexoracloud.app.ui.ai.AiLiveDisplayMode.HIDDEN,
                            )
                            Tab.PHOTOS -> OnlinePhotosView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                gridState = photosGrid,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                            )
                        }
                    }
                    tab == Tab.SAFE -> SafeScreen(settings, contentPadding)
                    tab == Tab.ALBUMS -> AlbumsScreen(
                        media = visibleLocalMedia,
                        columns = settings.gridColumns,
                        padding = contentPadding,
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        settings = settings,
                        onOpenSyncScan = { syncScanParent = ""; route = "sync_scan" },
                        onColumnsChange = { settings.setGridColumns(it) },
                        onBatchSelect = { selection = it },
                        onPreviewItem = if (flags.selectPreviewKeepSelection) open else null,
                        onLongPressEmptySpace = onEmptySpaceOrbit,
                        onSelectDateGroup = onToggleDateGroup,
                        onMediaMutated = { vm.refresh() },
                    )
                    tab == Tab.SEARCH -> SearchScreen(
                        media = visibleLocalMedia,
                        columns = settings.gridColumns,
                        padding = searchPadding,
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        onOpenOrbit = { orbitController.open(orbitConfig) },
                        settings = settings,
                        onOpenCloud = openCloud,
                        initialQuery = aiSearchPrefill,
                        onInitialQueryConsumed = { aiSearchPrefill = "" },
                        onOpenAiLive = { aiLiveController.openFromTopBar() },
                        aiLiveActive = aiLiveState.mode != com.nexoracloud.app.ui.ai.AiLiveDisplayMode.HIDDEN,
                        onMediaMutated = { vm.refresh() },
                    )
                    else -> PhotosScreen(
                        media = visibleLocalMedia, hasAccess = hasAccess, loading = vm.loading,
                        columns = settings.gridColumns, gridState = photosGrid, padding = contentPadding,
                        onRequestAccess = { permLauncher.launch(mediaPermissions()) },
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        onUploadSafFiles = { pickLocalSafFiles.launch(arrayOf("*/*")) },
                        onOpenLocalVolumes = {
                            providerSettingsFromGallery = true
                            route = StorageDestination.Local.route
                        },
                        galleryPrefs = galleryPrefs,
                        showControlBar = flags.galleryControlsVisible,
                        showGroup = flags.galleryGroupByEnabled,
                        showSort = flags.gallerySortEnabled,
                        showFilter = flags.galleryFilterEnabled,
                        showViewModes = flags.galleryViewModesEnabled,
                        showTimeLabels = flags.showTimeLabels,
                        pinchEnabled = flags.galleryPinchColumnsEnabled,
                        fastScrollerEnabled = flags.galleryFastScrollerEnabled,
                        dragSelectEnabled = flags.selectDragEnabled,
                        hapticEnabled = flags.selectHapticFeedback,
                        onChangePrefs = { next ->
                            galleryPrefs = next
                            GalleryPrefsStore.savePrefs(ctx, next, null)
                        },
                        onColumnsChange = { settings.setGridColumns(it) },
                        onBatchSelect = { selection = it },
                        onPreviewItem = if (flags.selectPreviewKeepSelection) open else null,
                        onLongPressEmptySpace = onEmptySpaceOrbit,
                        onSelectDateGroup = onToggleDateGroup,
                        onOpenBeresin = if (flags.cleanupBeresinEnabled) ({ showBeresinDialog = true }) else null,
                        onQuickShareFav = if (flags.quickShareFavEnabled) {
                            {
                                val fav = settings.str("ab_target", SettingsStore.PROVIDER_TELEGRAM)
                                Toast.makeText(ctx, "Pilih berkas untuk unggah 1-ketuk ke $fav", Toast.LENGTH_SHORT).show()
                                pickLocalSafFiles.launch(arrayOf("*/*"))
                            }
                        } else null,
                        settings = settings,
                        onMediaMutated = { vm.refresh() },
                    )
                }
            }
        }

        // Bar atas ala Google Foto + bilah seleksi batch (Aman / Unggah / Hapus)
        AnimatedVisibility(
            visible = route.isEmpty() && (tab != Tab.SEARCH || selection.isNotEmpty()),
            modifier = Modifier.align(Alignment.TopCenter),
            enter = if (off) EnterTransition.None else fadeIn() + slideInVertically { -it },
            exit = if (off) ExitTransition.None else fadeOut() + slideOutVertically { -it },
        ) {
            if (selection.isNotEmpty() && !unifiedCloudMode && activeSource == GallerySource.LOCAL && tab != Tab.SAFE) {
                val selectedItems = visibleLocalMedia.filter { it.id in selection }
                if (flags.selectBulkActionsEnabled) {
                    SelectionBarExtended(
                        selectedItems = selectedItems,
                        actionOrder = selActionOrder,
                        enabledActions = selActionEnabled,
                        modifier = Modifier
                            .padding(top = bars.calculateTopPadding() + 8.dp)
                            .padding(horizontal = 10.dp),
                        onCancel = { selection = emptySet() },
                        onSelectAll = { selection = visibleLocalMedia.map { it.id }.toSet() },
                        onInvertSelection = {
                            val allIds = visibleLocalMedia.map { it.id }.toSet()
                            selection = allIds - selection
                        },
                        onConfigureActions = {
                            selActionOrder = GalleryPrefsStore.loadSelectionActionsOrder(ctx)
                            selActionEnabled = GalleryPrefsStore.loadEnabledSelectionActions(ctx)
                            showSelActionDialog = true
                        },
                        onAction = { act ->
                            when (act) {
                                SelectionActionId.OPEN_WITH -> {
                                    selectedItems.firstOrNull()?.let { openWithTarget = listOf(it) to 0 }
                                }
                                SelectionActionId.SHARE -> {
                                    LocalMediaActions.shareMediaItems(ctx, selectedItems).onFailure {
                                        Toast.makeText(ctx, "Gagal membagikan: ${it.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                SelectionActionId.UPLOAD -> upload(selectedItems)
                                SelectionActionId.MOVE -> {
                                    pendingTreeItems = selectedItems
                                    pendingTreeDeleteAfter = true
                                    pickCopyMoveTree.launch(null)
                                }
                                SelectionActionId.COPY -> {
                                    pendingTreeItems = selectedItems
                                    pendingTreeDeleteAfter = false
                                    pickCopyMoveTree.launch(null)
                                }
                                SelectionActionId.RENAME -> {
                                    if (selectedItems.isNotEmpty()) renameMediaTargets = selectedItems
                                }
                                SelectionActionId.TO_CHANNEL -> {
                                    if (selectedItems.isNotEmpty()) localToChannelTargets = selectedItems
                                }
                                SelectionActionId.COMPRESS -> {
                                    scope.launch {
                                        Toast.makeText(ctx, "Mengompres ${selectedItems.size} berkas…", Toast.LENGTH_SHORT).show()
                                        LocalMediaActions.compressToZip(ctx, selectedItems)
                                            .onSuccess { path ->
                                                Toast.makeText(ctx, "ZIP tersimpan di $path", Toast.LENGTH_LONG).show()
                                                selection = emptySet()
                                            }
                                            .onFailure {
                                                Toast.makeText(ctx, "Gagal kompres ZIP: ${it.message}", Toast.LENGTH_SHORT).show()
                                            }
                                    }
                                }
                                SelectionActionId.SAFE -> toVault(selectedItems)
                                SelectionActionId.INFO -> {
                                    selectedItems.firstOrNull()?.let { infoMediaTarget = it }
                                }
                                SelectionActionId.DELETE -> {
                                    if (flags.selectUndoEnabled) {
                                        pendingUndoDelete = selectedItems
                                        selection = emptySet()
                                    } else {
                                        requestLocalSafeDelete(selectedItems, closeViewerAfter = false)
                                    }
                                }
                            }
                        },
                    )
                } else {
                    GlassSurface(
                        Modifier.padding(top = bars.calculateTopPadding() + 8.dp).padding(horizontal = 10.dp)
                            .fillMaxWidth().height(58.dp),
                        shape = CircleShape, strong = true,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier.size(44.dp).pressable { selection = emptySet() },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, "Batal", tint = t.palette.text) }
                            Text(
                                "${selection.size}",
                                color = t.palette.text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                Modifier.height(42.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.18f))
                                    .pressable { toVault(selectedItems) }
                                    .testTag("local_batch_safe")
                                    .padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Lock, "Aman", tint = t.accent, modifier = Modifier.size(17.dp))
                                Text("Aman", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                            Row(
                                Modifier.height(42.dp).clip(CircleShape).background(t.accent)
                                    .pressable { upload(selectedItems) }
                                    .testTag("local_batch_upload")
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Upload, "Unggah", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(17.dp))
                                Text("Unggah", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                            Row(
                                Modifier.height(42.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFFEF4444))
                                    .pressable { requestLocalSafeDelete(selectedItems, closeViewerAfter = false) }
                                    .testTag("local_batch_delete")
                                    .padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Delete, "Hapus", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(17.dp))
                                Text("Hapus", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            } else {
                GlassTopBar(
                    onSearch = { tab = Tab.SEARCH },
                    onProfile = { route = "settings" },
                    modifier = Modifier.padding(top = bars.calculateTopPadding() + 8.dp).padding(horizontal = 12.dp),
                    placeholder = when {
                        unifiedCloudMode -> "Cari di semua Cloud"
                        activeSource == GallerySource.LOCAL -> "Cari di ${AppIdentityManager.effectiveAppName(settings)}"
                        else -> activeSource.searchPlaceholder
                    },
                    activeSource = activeSource,
                    sourceIconOverride = if (unifiedCloudMode) Icons.Rounded.Cloud else null,
                    sourceLabelOverride = if (unifiedCloudMode) "Unified Cloud" else null,
                    onOpenOrbit = { orbitController.open(orbitConfig) },
                    showProviderSettings = tab == Tab.PHOTOS && (unifiedCloudMode || activeSource != GallerySource.LOCAL),
                    onOpenAiLive = { aiLiveController.openFromTopBar() },
                    aiLiveActive = aiLiveState.mode != com.nexoracloud.app.ui.ai.AiLiveDisplayMode.HIDDEN,
                    activeTelegramAccount = tgAccounts.firstOrNull { it.accountId == tgActiveAccountId } ?: tgAccounts.firstOrNull(),
                    telegramAccountCount = tgAccounts.size,
                    telegramConnected = auth.ready,
                    onAccountSwitcher = { showAccountSwitcher = true },
                    onProviderSettings = {
                        providerSettingsFromGallery = true
                        route = if (unifiedCloudMode) {
                            StorageDestination.UnifiedCloud.route
                        } else {
                            when (activeSource) {
                                GallerySource.WEBDAV -> StorageDestination.WebDav.route
                                GallerySource.FTP_SFTP -> StorageDestination.FtpSftp.route
                                GallerySource.S3 -> StorageDestination.S3.route
                                GallerySource.DROPBOX -> StorageDestination.Dropbox.route
                                GallerySource.GOOGLE_DRIVE -> StorageDestination.GoogleDrive.route
                                GallerySource.GITHUB -> StorageDestination.GitHub.route
                                GallerySource.TELEGRAM -> StorageDestination.Telegram.route
                                GallerySource.LOCAL -> ""
                            }
                        }
                    },
                )
            }
        }

        // Kapsul navigasi kaca melayang
        AnimatedVisibility(
            visible = route.isEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = if (off) EnterTransition.None else fadeIn() + slideInVertically(spring(dampingRatio = 0.7f, stiffness = 300f)) { it },
            exit = if (off) ExitTransition.None else fadeOut() + slideOutVertically { it },
        ) {
            FloatingNav(
                current = tab,
                showLabels = settings.navLabels,
                onSelect = { tab = it },
                modifier = Modifier.padding(bottom = bars.calculateBottomPadding() + 12.dp).padding(horizontal = 16.dp),
                cosmicOrbitEnabled = orbitConfig.enabled && settings.appFlags.orbitTabLongPressEnabled,
                longPressDurationMs = orbitConfig.longPressDuration,
                hapticEnabled = orbitConfig.hapticEnabled,
                orbitActive = orbitController.isVisible,
                orbitAccent = orbitTheme.secondaryGlow,
                onOpenCosmicOrbit = { orbitController.open(orbitConfig) },
            )
        }
        } // end blurred content wrapper

        // Cosmic Storage Orbit radial overlay (Cincin Ganda + titik status real-time)
        val connectedOrbitProviders = remember(orbitController.isVisible, route, auth.ready, hasAccess) {
            buildSet {
                if (hasAccess) add("local")
                if (auth.ready) add(SettingsStore.PROVIDER_TELEGRAM)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)) add(SettingsStore.PROVIDER_GDRIVE)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB)) add(SettingsStore.PROVIDER_GITHUB)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) add(SettingsStore.PROVIDER_WEBDAV)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) add(SettingsStore.PROVIDER_FTP)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) add(SettingsStore.PROVIDER_S3)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) add(SettingsStore.PROVIDER_DROPBOX)
            }
        }
        CosmicOrbitOverlay(
            controller = orbitController,
            config = orbitConfig,
            theme = orbitTheme,
            connectedProviders = connectedOrbitProviders,
            onNavigate = { dest ->
                returnToUnified = false
                providerSettingsFromGallery = false
                selection = emptySet()
                when (dest) {
                    StorageDestination.UnifiedCloud -> {
                        unifiedCloudMode = true
                        route = ""
                    }
                    StorageDestination.Local -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.LOCAL
                        route = ""
                    }
                    StorageDestination.Telegram -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.TELEGRAM
                        route = ""
                    }
                    StorageDestination.GoogleDrive -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.GOOGLE_DRIVE
                        route = ""
                    }
                    StorageDestination.GitHub -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.GITHUB
                        route = ""
                    }
                    StorageDestination.WebDav -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.WEBDAV
                        route = ""
                    }
                    StorageDestination.FtpSftp -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.FTP_SFTP
                        route = ""
                    }
                    StorageDestination.S3 -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.S3
                        route = ""
                    }
                    StorageDestination.Dropbox -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.DROPBOX
                        route = ""
                    }
                    StorageDestination.DataTransfer -> {
                        route = "transfers"
                    }
                    else -> route = dest.route
                }
            },
        )

        // Penampil media lokal layar penuh (foto & pemutar video ExoPlayer + dock 4 aksi)
        AnimatedVisibility(
            visible = viewer != null,
            enter = if (off) EnterTransition.None else fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 350f), initialScale = 0.9f),
            exit = if (off) ExitTransition.None else fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.95f),
        ) {
            (viewer ?: lastViewer)?.let { v ->
                MediaViewer(
                    items = v.items,
                    startIndex = v.index,
                    onClose = { viewer = null },
                    onUpload = { m -> upload(listOf(m)) },
                    onMoveToVault = { m -> toVault(listOf(m)) },
                    onDelete = { m -> requestLocalSafeDelete(listOf(m), closeViewerAfter = true) },
                    settings = settings,
                )
            }
        }

        // Penampil media cloud layar penuh (Drive / GitHub / Telegram + dock 6 aksi lengkap)
        AnimatedVisibility(
            visible = cloudViewer != null,
            enter = if (off) EnterTransition.None else fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 350f), initialScale = 0.9f),
            exit = if (off) ExitTransition.None else fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.95f),
        ) {
            (cloudViewer ?: lastCloudViewer)?.let { v ->
                CloudMediaViewer(
                    items = v.items,
                    startIndex = v.index,
                    settings = settings,
                    onClose = { cloudViewer = null },
                )
            }
        }

        // Sheet Pilihan Tujuan Unggah Multi-Cloud (Telegram / Google Drive / GitHub / WebDAV / FTP / S3 / Dropbox)
        pendingUploadItems?.let { items ->
            CosmicDestinationSheet(
                title = "Pilih Tujuan Unggahan Cloud",
                itemCount = items.size,
                mode = CosmicTransferMode.UPLOAD,
                settings = settings,
                defaultFolder = items.firstOrNull()?.bucket?.let { "Cadangan/$it" } ?: "Cadangan",
                onRequestTelegramLogin = {
                    pendingUploadItems = null
                    viewer = null
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { pendingUploadItems = null },
                onConfirm = { dest ->
                    pendingUploadItems = null
                    Graph.transfers.enqueueUploads(
                        items.map { m ->
                            val resolved = dest.folder.ifBlank {
                                DeviceTagManager.resolveUploadFolder(ctx, settings, "Cadangan/${m.bucket}")
                            }
                            UploadRequest(
                                uri = m.uri,
                                name = m.name,
                                folder = resolved,
                                chatId = dest.chatId,
                                size = m.size,
                                target = dest.provider,
                                mime = m.mime,
                                folderModeLabel = dest.folderMode.label,
                                conflictPolicyLabel = dest.conflictPolicy.label,
                            )
                        },
                    )
                    Toast.makeText(ctx, "${items.size} berkas masuk antrean unggah", Toast.LENGTH_SHORT).show()
                    selection = emptySet()
                },
            )
        }

        // Sheet Pilihan Tujuan Unggah untuk berkas SAF / SD Card / USB OTG
        if (pendingSafUploads.isNotEmpty()) {
            val batch = pendingSafUploads
            CosmicDestinationSheet(
                title = "Unggah ${batch.size} Berkas (SD Card / USB OTG)",
                itemCount = batch.size,
                mode = CosmicTransferMode.UPLOAD,
                settings = settings,
                defaultFolder = "Dokumen",
                onRequestTelegramLogin = {
                    pendingSafUploads = emptyList()
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { pendingSafUploads = emptyList() },
                onConfirm = { dest ->
                    pendingSafUploads = emptyList()
                    Graph.transfers.enqueueUploads(
                        batch.map { f ->
                            val resolved = dest.folder.ifBlank {
                                DeviceTagManager.resolveUploadFolder(ctx, settings, "Dokumen")
                            }
                            UploadRequest(
                                uri = f.uri,
                                name = f.name,
                                folder = resolved,
                                chatId = dest.chatId,
                                size = f.sizeBytes,
                                target = dest.provider,
                                mime = f.mime,
                                folderModeLabel = dest.folderMode.label,
                                conflictPolicyLabel = dest.conflictPolicy.label,
                            )
                        },
                    )
                    Toast.makeText(ctx, "${batch.size} berkas masuk antrean unggah", Toast.LENGTH_SHORT).show()
                },
            )
        }

        // Bottom Sheet Konfirmasi Wajib Sebelum Download (Internal / SD Card / USB OTG + Struktur Folder + Konflik)
        pendingDownloadPrompt?.let { req ->
            MandatoryDownloadConfirmSheet(
                title = req.title,
                itemCount = req.itemCount,
                savedTreeUri = settings.downloadTreeUri,
                savedLocationLabel = DownloadStorageManager.currentLocationLabel(settings),
                onPickExternalFolder = { pickPerDownloadTree.launch(null) },
                onDismiss = { DownloadLocationBus.dismiss() },
                onConfirm = { treeOverride, folderMode, conflictPolicy, folderName ->
                    DownloadLocationBus.dismiss()
                    req.onConfirmWithOptions?.invoke(treeOverride, folderMode.label, conflictPolicy.label, folderName)
                        ?: req.onConfirmTreeUri(treeOverride)
                },
            )
        }

        // Penjaga Konfirmasi Arsip Tersamar (TIDAK pernah membuka/ekstrak otomatis setelah unduh)
        disguisedAlert?.let { alert ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { DisguisedArchiveGuard.dismiss() }) {
                GlassSurface(
                    strong = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    modifier = Modifier.testTag("disguised_archive_confirm_dialog"),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.WarningAmber, "Arsip tersamar", tint = androidx.compose.ui.graphics.Color(0xFFF59E0B), modifier = Modifier.size(28.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Arsip Tersamar Diunduh", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                Text(alert.detectedLabel, color = androidx.compose.ui.graphics.Color(0xFFF59E0B), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Text(
                            "Berkas \"${alert.fileName}\" (${humanSize(alert.sizeBytes)}) telah disimpan dengan aman dan TIDAK dibuka atau diekstrak secara otomatis. Silakan konfirmasi apakah ingin membukanya di Pengelola Arsip Pintar sekarang.",
                            color = t.palette.muted,
                            fontSize = 13.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Biarkan Tersimpan",
                                onClick = { DisguisedArchiveGuard.dismiss() },
                                tonal = true,
                                modifier = Modifier.weight(1f).testTag("disguised_archive_keep"),
                            )
                            PrimaryButton(
                                text = "Buka Pengelola Arsip",
                                onClick = {
                                    DisguisedArchiveGuard.dismiss()
                                    route = "transfers"
                                },
                                modifier = Modifier.weight(1.2f).testTag("disguised_archive_open_mgr"),
                            )
                        }
                    }
                }
            }
        }

        // Dialog Quick NexoraCloud Share Receiver (Konfirmasi nama, ekstensi, kode txt/xml/html & tujuan)
        incomingQuickShare?.let { payload ->
            QuickShareSheet(
                payload = payload,
                settings = settings,
                onRequestTelegramLogin = {
                    QuickShareBus.dismiss()
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { QuickShareBus.dismiss() },
            )
        }

        // Dialog "Aman Dihapus" interaktif (Preview + Deteksi Lintas Cloud + Multi-target)
        pendingSafeDeleteEntries?.let { entries ->
            SafeDeleteSheet(
                entries = entries,
                settings = settings,
                onDismiss = {
                    pendingSafeDeleteEntries = null
                    closeViewerOnDelete = false
                },
                onExecute = { target ->
                    val snapshot = entries
                    pendingSafeDeleteEntries = null
                    scope.launch {
                        val res = CrossCloudSyncEngine.executeCloudAndPrepareLocal(ctx, settings, snapshot, target)
                        if (res.cloudDeletedCount > 0 || res.cloudFailedCount > 0) {
                            val msg = buildString {
                                if (res.cloudDeletedCount > 0) append("${res.cloudDeletedCount} berkas cloud dihapus")
                                if (res.cloudFailedCount > 0) {
                                    if (isNotEmpty()) append(", ")
                                    append("${res.cloudFailedCount} gagal di cloud")
                                }
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        }
                        if (res.pendingLocalItems.isNotEmpty()) {
                            val ids = res.pendingLocalItems.map { it.id }.toSet()
                            if (Build.VERSION.SDK_INT >= 30) {
                                runCatching {
                                    pendingSafeDeleteIds = ids
                                    val sender = MediaStore.createDeleteRequest(
                                        ctx.contentResolver,
                                        res.pendingLocalItems.map { it.uri },
                                    ).intentSender
                                    deleteSafeLocalLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                }.onFailure {
                                    pendingSafeDeleteIds = emptySet()
                                    closeViewerOnDelete = false
                                    Toast.makeText(ctx, "Gagal meminta izin hapus: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    res.pendingLocalItems.forEach { m -> runCatching { ctx.contentResolver.delete(m.uri, null, null) } }
                                }
                                vm.removeLocalIds(ids)
                                selection = emptySet()
                                if (closeViewerOnDelete) viewer = null
                                closeViewerOnDelete = false
                                vm.refresh()
                                Toast.makeText(ctx, "${ids.size} media lokal dihapus", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            selection = emptySet()
                            closeViewerOnDelete = false
                        }
                    }
                },
            )
        }

        // Stage 3 & 4: Menu Buka dengan, Penampil Teks/PDF/Arsip, & Dialog Ringkasan Beresin
        openWithTarget?.let { (list, idx) ->
            val item = list.getOrNull(idx)
            if (item != null) {
                OpenWithDialog(
                    item = item,
                    flags = flags,
                    onDismiss = { openWithTarget = null },
                    onResetDefaults = {
                        OpenWithStore.clearAll(ctx)
                        Toast.makeText(ctx, "Pilihan 'Selalu pakai ini' direset", Toast.LENGTH_SHORT).show()
                    },
                    onPick = { kind, rememberDefault ->
                        if (rememberDefault) {
                            val cat = OpenWithStore.classify(item.name, item.mime, item.isVideo)
                            OpenWithStore.setDefault(ctx, cat, kind)
                        }
                        openWithTarget = null
                        executeOpenWithKind(kind, list, idx)
                    },
                )
            } else {
                openWithTarget = null
            }
        }
        textPreviewTarget?.let { item ->
            TextPreviewDialog(item = item, onDismiss = { textPreviewTarget = null })
        }
        pdfPreviewTarget?.let { item ->
            PdfPreviewDialog(item = item, onDismiss = { pdfPreviewTarget = null })
        }
        archivePreviewTarget?.let { item ->
            ArchiveInspectorDialog(item = item, onDismiss = { archivePreviewTarget = null })
        }
        if (showBeresinDialog) {
            BeresinDialog(
                settings = settings,
                localMedia = vm.media,
                onDismiss = { showBeresinDialog = false },
                onExecuteMediaDelete = { toDel ->
                    requestLocalSafeDelete(toDel, closeViewerAfter = false)
                },
                onTrashCleaned = { freed ->
                    Toast.makeText(ctx, "Cache dibersihkan (${humanSize(freed)})", Toast.LENGTH_SHORT).show()
                },
            )
        }

        // Stage 2: Dialog kustomisasi aksi Mode Pilih, Info, Ganti Nama, & Banner Urungkan hapus
        if (showSelActionDialog) {
            SelectionActionOrderDialog(
                initialOrder = selActionOrder,
                initialEnabled = selActionEnabled,
                onDismiss = { showSelActionDialog = false },
                onSave = { ord, en ->
                    selActionOrder = ord
                    selActionEnabled = en
                    GalleryPrefsStore.saveSelectionActions(ctx, ord, en)
                    showSelActionDialog = false
                },
            )
        }
        infoMediaTarget?.let { item ->
            MediaInfoDialog(item = item, onDismiss = { infoMediaTarget = null })
        }
        if (renameMediaTargets.isNotEmpty()) {
            val snap = renameMediaTargets
            UnifiedRenameDialog(
                title = if (snap.size > 1) "Ubah Nama ${snap.size} Item Lokal" else "Ubah Nama Item",
                targetNames = snap.map { it.name },
                isFolder = false,
                onDismiss = { renameMediaTargets = emptyList() },
                onConfirm = { pattern ->
                    renameMediaTargets = emptyList()
                    scope.launch {
                        val res = CloudFileManager.renameLocalItems(ctx, snap, pattern)
                        res.consentIntentSender?.let { sender ->
                            localOpsConsentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        } ?: run {
                            ToastEngine.show(
                                title = "Ubah Nama Selesai",
                                message = "${res.succeeded} berhasil, ${res.failed} gagal",
                                kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                                ctx = ctx,
                            )
                            if (res.succeeded > 0) {
                                vm.refresh()
                                selection = emptySet()
                            }
                        }
                    }
                },
            )
        }
        if (localToChannelTargets.isNotEmpty()) {
            val snap = localToChannelTargets
            CrossTargetPickerSheet(
                title = "Kirim ${snap.size} Item ke Channel Pribadi / Folder",
                initialCopy = true,
                settings = settings,
                channels = privateChannels,
                knownDevices = emptyList(),
                initialPreferChannel = true,
                onCreateChannel = { n, d -> Graph.privateChannels.createChannel(n, d) },
                onDismiss = { localToChannelTargets = emptyList() },
                onConfirm = { choice ->
                    localToChannelTargets = emptyList()
                    scope.launch {
                        when (choice) {
                            is CrossTargetChoice.Channel -> {
                                val added = CloudFileManager.addLocalItemsToChannel(ctx, settings, snap, choice.channelId)
                                ToastEngine.show(
                                    title = "Tersimpan ke Channel",
                                    message = "$added item ditambahkan ke \"${choice.channelName}\"",
                                    kind = ToastKind.SUCCESS,
                                    ctx = ctx,
                                )
                                selection = emptySet()
                            }
                            is CrossTargetChoice.DeviceFolder -> {
                                val res = CloudFileManager.moveOrCopyLocalItems(ctx, snap, choice.fullFolderPath, isCopy = choice.isCopy)
                                res.consentIntentSender?.let { sender ->
                                    localOpsConsentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                } ?: run {
                                    ToastEngine.show(
                                        title = "Operasi Lokal Selesai",
                                        message = "${res.succeeded} berhasil, ${res.failed} gagal",
                                        kind = if (res.failed > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                                        ctx = ctx,
                                    )
                                    if (res.succeeded > 0) {
                                        vm.refresh()
                                        selection = emptySet()
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
        pendingUndoDelete?.let { pending ->
            UndoBanner(
                message = "${pending.size} berkas akan dihapus",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bars.calculateBottomPadding() + 88.dp, start = 16.dp, end = 16.dp),
                onUndo = {
                    pendingUndoDelete = null
                    Toast.makeText(ctx, "Penghapusan dibatalkan", Toast.LENGTH_SHORT).show()
                },
                onExecuteNow = {
                    pendingUndoDelete = null
                    requestLocalSafeDelete(pending, closeViewerAfter = false)
                },
            )
        }

        // Mini HUD RAM Melayang opsional (dikendalikan sakelar debug_ram_hud)
        if (settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_HUD)) {
            var hudSnap by remember { mutableStateOf(com.nexoracloud.app.util.RamMonitor.capture(ctx)) }
            LaunchedEffect(Unit) {
                while (true) {
                    hudSnap = com.nexoracloud.app.util.RamMonitor.capture(ctx)
                    kotlinx.coroutines.delay(1500L)
                }
            }
            val pssMb = hudSnap.appPssKb / 1024
            val jvmMb = hudSnap.jvmUsedBytes / (1024 * 1024)
            val ramHudTopOffset = if (route.isEmpty() && settings.appMode == com.nexoracloud.app.data.AppMode.ORI) 72.dp else if (route.isEmpty()) 72.dp else 8.dp
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = bars.calculateTopPadding() + ramHudTopOffset, end = 12.dp)
                    .pressable { route = "debug" }
                    .testTag("mini_ram_hud"),
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (hudSnap.lowMemory) androidx.compose.ui.graphics.Color(0xFFEF4444) else androidx.compose.ui.graphics.Color(0xFF10B981)),
                    )
                    Text(
                        "RAM ${pssMb}M • JVM ${jvmMb}M",
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
            }
        }

        // Tombol Debug Melayang (Draggable) opsional (dikendalikan sakelar floating_debug_button)
        if (settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.FLOATING_DEBUG_BUTTON) && route != "debug") {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val maxW = with(density) { maxWidth.toPx() }
                val maxH = with(density) { maxHeight.toPx() }
                val fabSizePx = with(density) { 52.dp.toPx() }
                var offsetX by remember { mutableFloatStateOf((maxW - fabSizePx - with(density) { 16.dp.toPx() }).coerceAtLeast(0f)) }
                var offsetY by remember { mutableFloatStateOf((maxH * 0.62f).coerceAtLeast(0f)) }

                GlassSurface(
                    modifier = Modifier
                        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                        .defaultMinSize(minWidth = 52.dp, minHeight = 52.dp)
                        .pointerInput(maxW, maxH) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                offsetX = (offsetX + drag.x).coerceIn(0f, (maxW - fabSizePx).coerceAtLeast(0f))
                                offsetY = (offsetY + drag.y).coerceIn(0f, (maxH - fabSizePx).coerceAtLeast(0f))
                            }
                        }
                        .pressable { route = "debug" }
                        .testTag("floating_debug_button"),
                    shape = CircleShape,
                    strong = true,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.BugReport,
                            contentDescription = "Buka Debug Center",
                            tint = t.accent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        // Overlay Nexora AI Live (Mode Ringkas / Medium Gemini Live / Full Superuser)
        com.nexoracloud.app.ui.ai.NexoraAiLiveOverlay(
            controller = aiLiveController,
            settings = settings,
            onOpenSearch = { q ->
                aiSearchPrefill = q
                route = ""
                tab = Tab.SEARCH
            },
            onNavigateRoute = { target -> route = target },
            onOpenFullAiHub = { route = "ai_hub" },
            bottomNavInsetPadding = bars,
            showCompactPill = route.isEmpty() && viewer == null && cloudViewer == null,
        )

        // Indikator singkat & non-blocking saat startup memvalidasi sesi cloud tersimpan
        AnimatedVisibility(
            visible = isValidatingSessions && !locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = bars.calculateTopPadding() + 8.dp)
                .testTag("startup_session_validation_pill"),
        ) {
            GlassSurface(
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = t.accent,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Memeriksa sesi cloud tersimpan…",
                        color = t.palette.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Lapisan Overlay Notifikasi & Toast Engine (gaya AlisaGit: Dynamic Island / Liquid Bar / Classic Notif)
        ToastEngineOverlay(
            bottomNavInset = bars.calculateBottomPadding() + if (route.isEmpty() && viewer == null && cloudViewer == null) 76.dp else 12.dp,
            onNavigateRoute = { target ->
                when (target) {
                    "transfers" -> route = "transfers"
                    "sync_scan" -> {
                        syncScanParent = if (route.isBlank()) "" else route
                        route = "sync_scan"
                    }
                    "search" -> {
                        route = ""
                        tab = Tab.SEARCH
                    }
                    else -> route = target
                }
            },
        )

        if (showAccountSwitcher) {
            TelegramAccountSwitcherSheet(
                settings = settings,
                onDismiss = { showAccountSwitcher = false },
                onAddAccount = {
                    val parent = if (route.isBlank()) "" else route
                    openAddTelegramAccount(parent)
                },
                onSwitched = { acc ->
                    if (activeSource == GallerySource.TELEGRAM && acc.sessionVerified) {
                        CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                    }
                    if (!acc.hasValidCreds || !acc.sessionVerified) {
                        telegramParent = if (route.isBlank()) "" else route
                        route = "login"
                    }
                },
            )
        }

        val decWarning by UnifiedCredentialStore.decryptionWarning.collectAsState()
        val decWarningDismissed by UnifiedCredentialStore.warningDismissed.collectAsState()
        if (!locked && decWarning != null && !decWarningDismissed) {
            decWarning?.let { w ->
                SessionDecryptionWarningDialog(
                    warning = w,
                    onOpenDiagnostics = {
                        UnifiedCredentialStore.dismissWarningForSession()
                        route = "health_logs"
                    },
                    onDismiss = {
                        UnifiedCredentialStore.dismissWarningForSession()
                    },
                )
            }
        }

        // Kunci aplikasi
        AnimatedVisibility(visible = locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                LockBackdrop()
                val appName = AppIdentityManager.effectiveAppName(settings)
                EmptyState(Icons.Rounded.Lock, "$appName terkunci", "Verifikasi dengan sidik jari, wajah, atau kunci layar untuk melanjutkan.", "Buka kunci", onAction = { unlockWithBiometric() })
            }
        }
    }
}
