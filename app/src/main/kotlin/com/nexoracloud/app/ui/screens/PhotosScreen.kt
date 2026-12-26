package com.nexoracloud.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GalleryDisplayPrefs
import com.nexoracloud.app.data.GalleryGroupMode
import com.nexoracloud.app.data.GalleryViewMode
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.DuplicateAnalysisPanel
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GalleryControlBar
import com.nexoracloud.app.ui.components.MediaGrid
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx

@Composable
fun PhotosScreen(
    media: List<MediaItem>,
    hasAccess: Boolean,
    loading: Boolean,
    columns: Int,
    gridState: LazyGridState,
    padding: PaddingValues,
    onRequestAccess: () -> Unit,
    onOpen: (List<MediaItem>, Int) -> Unit,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    onUploadSafFiles: (() -> Unit)? = null,
    onOpenLocalVolumes: (() -> Unit)? = null,
    // --- Stage 2 optional customizations (all clean/off in Ori) ---
    galleryPrefs: GalleryDisplayPrefs = GalleryDisplayPrefs(),
    showControlBar: Boolean = false,
    showGroup: Boolean = false,
    showSort: Boolean = false,
    showFilter: Boolean = false,
    showViewModes: Boolean = false,
    showTimeLabels: Boolean = true,
    pinchEnabled: Boolean = false,
    fastScrollerEnabled: Boolean = false,
    dragSelectEnabled: Boolean = false,
    hapticEnabled: Boolean = true,
    onChangePrefs: ((GalleryDisplayPrefs) -> Unit)? = null,
    onColumnsChange: ((Int) -> Unit)? = null,
    onBatchSelect: ((Set<Long>) -> Unit)? = null,
    onPreviewItem: ((List<MediaItem>, Int) -> Unit)? = null,
    onLongPressEmptySpace: (() -> Unit)? = null,
    onSelectDateGroup: ((List<Long>) -> Unit)? = null,
    onOpenBeresin: (() -> Unit)? = null,
    onQuickShareFav: (() -> Unit)? = null,
    settings: SettingsStore? = null,
    onMediaMutated: () -> Unit = {},
) {
    val t = Nx.tokens
    var showDuplicates by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showDuplicates) { showDuplicates = false }

    val quickActionRow: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (showDuplicates) t.accent else t.palette.surface.copy(alpha = 0.72f))
                    .pressable { showDuplicates = !showDuplicates }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("photos_duplicates_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.ContentCopy,
                    "Analisis Duplikat",
                    tint = if (showDuplicates) Color.White else t.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    if (showDuplicates) "Kembali ke Galeri" else "Duplikat",
                    color = if (showDuplicates) Color.White else t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                )
            }
            if (onUploadSafFiles != null) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f))
                        .pressable(onClick = onUploadSafFiles)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("local_quick_saf_upload"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.CloudUpload, "Unggah berkas SD/OTG", tint = t.accent, modifier = Modifier.size(16.dp))
                    Text("Unggah Berkas / SD / OTG", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
            if (onOpenLocalVolumes != null) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.palette.surface.copy(alpha = 0.72f))
                        .pressable(onClick = onOpenLocalVolumes)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("local_open_volumes"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.SdStorage, "Memori & SD/OTG", tint = t.palette.text, modifier = Modifier.size(16.dp))
                    Text("Penyimpanan & SD/OTG", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
            if (onOpenBeresin != null) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .pressable(onClick = onOpenBeresin)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("photos_quick_beresin"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.CleaningServices, "Beresin", tint = t.accent, modifier = Modifier.size(16.dp))
                    Text("Beresin", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
            if (onQuickShareFav != null) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .pressable(onClick = onQuickShareFav)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("photos_quick_share_fav"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Bolt, "Unggah cepat ke favorit", tint = t.accent, modifier = Modifier.size(16.dp))
                    Text("Kirim Favorit", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }

    when {
        !hasAccess -> EmptyState(
            Icons.Rounded.PhotoLibrary, "Izinkan akses media",
            "Nexora butuh izin membaca foto & video perangkat untuk menampilkan galeri dan mencadangkannya ke cloud.",
            "Izinkan akses", onRequestAccess,
        )
        media.isEmpty() && !loading -> EmptyState(
            Icons.Rounded.PhotoLibrary, "Belum ada foto", "Foto, video, atau berkas SD Card / USB OTG siap dicadangkan.",
            actionLabel = if (onUploadSafFiles != null) "Unggah Berkas (SD/OTG)" else null,
            onAction = onUploadSafFiles,
        )
        showDuplicates -> DuplicateAnalysisPanel(
            sourceLabel = "Lokal",
            localItems = media,
            isLocal = true,
            settings = settings,
            contentPadding = padding,
            headerSlot = quickActionRow,
            onDeletedLocal = onMediaMutated,
        )
        else -> MediaGrid(
            items = media,
            columns = columns,
            contentPadding = padding,
            state = gridState,
            modifier = Modifier,
            onOpen = { onOpen(media, it) },
            selected = selected,
            onLongPress = onLongPress,
            onToggle = onToggle,
            groupMode = if (showGroup) galleryPrefs.groupMode else GalleryGroupMode.DAY,
            viewMode = if (showViewModes) galleryPrefs.viewMode else GalleryViewMode.ORI,
            showTimeLabels = showTimeLabels,
            pinchEnabled = pinchEnabled,
            onColumnsChange = onColumnsChange,
            fastScrollerEnabled = fastScrollerEnabled,
            dragSelectEnabled = dragSelectEnabled,
            onBatchSelect = onBatchSelect,
            onPreviewItem = if (onPreviewItem != null) { idx -> onPreviewItem(media, idx) } else null,
            onLongPressEmptySpace = onLongPressEmptySpace,
            hapticEnabled = hapticEnabled,
            onSelectDateGroup = onSelectDateGroup,
            headerContent = {
                item(span = { GridItemSpan(maxLineSpan) }) { quickActionRow() }
                if (showControlBar && onChangePrefs != null && (showGroup || showSort || showFilter || showViewModes)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        GalleryControlBar(
                            prefs = galleryPrefs,
                            showGroup = showGroup,
                            showSort = showSort,
                            showFilter = showFilter,
                            showViewModes = showViewModes,
                            onChangePrefs = onChangePrefs,
                        )
                    }
                }
            },
        )
    }
}
