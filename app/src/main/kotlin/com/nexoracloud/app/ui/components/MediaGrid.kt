@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.components

import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GalleryGroupMode
import com.nexoracloud.app.data.GalleryViewMode
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicResult
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.data.formatGroupHeaderLabel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val idLocale = Locale("id")
private val timeHmsFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
private val dayDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", idLocale)
private val timeLabelCache = LruCache<Long, String>(2048)

fun formatDayLabel(ms: Long): String {
    if (ms <= 0L) return "Tanggal tidak diketahui"
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (d) {
        today -> "Hari ini"
        today.minusDays(1) -> "Kemarin"
        else -> d.format(dayDateFormatter)
    }
}

fun formatTimeHms(ms: Long): String {
    if (ms <= 0L) return "--:--:--"
    val secKey = ms / 1000L
    timeLabelCache.get(secKey)?.let { return it }
    val formatted = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(timeHmsFormatter)
    timeLabelCache.put(secKey, formatted)
    return formatted
}

private sealed interface GridRow {
    val key: String
    data class Header(val label: String, val timeRange: String, val itemIds: List<Long>) : GridRow {
        override val key = "h:$label"
    }
    data class Cell(val item: MediaItem, val index: Int, val timeLabel: String, val mosaicSlot: Int) : GridRow {
        override val key = "m:${item.id}"
    }
}

/**
 * Grid media ala Google Foto: header per hari/bulan/tahun + presisi HH:mm:ss, validasi magic bytes,
 * durasi video, 6 mode tampilan, pinch kolom, fast scroller, drag-select & tekan lama area kosong.
 * Parameter baru opsional agar pemanggil lama tetap kompatibel dengan tampilan Ori.
 */
@Composable
fun MediaGrid(
    items: List<MediaItem>,
    columns: Int,
    contentPadding: PaddingValues,
    onOpen: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    groupByDay: Boolean = true,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    headerContent: (LazyGridScope.() -> Unit)? = null,
    // --- Stage 2 optional upgrades (Ori defaults preserve original look) ---
    groupMode: GalleryGroupMode = GalleryGroupMode.DAY,
    viewMode: GalleryViewMode = GalleryViewMode.ORI,
    showTimeLabels: Boolean = true,
    pinchEnabled: Boolean = false,
    onColumnsChange: ((Int) -> Unit)? = null,
    fastScrollerEnabled: Boolean = false,
    dragSelectEnabled: Boolean = false,
    onBatchSelect: ((Set<Long>) -> Unit)? = null,
    onPreviewItem: ((Int) -> Unit)? = null,
    onLongPressEmptySpace: (() -> Unit)? = null,
    hapticEnabled: Boolean = true,
    onSelectDateGroup: ((List<Long>) -> Unit)? = null,
) {
    val effectiveCols = when (viewMode) {
        GalleryViewMode.LIST -> 1
        GalleryViewMode.SEMI -> 2
        GalleryViewMode.COMPACT -> (columns + 1).coerceIn(3, 5)
        GalleryViewMode.ORI, GalleryViewMode.GRID, GalleryViewMode.MOSAIC -> columns.coerceIn(2, 5)
    }

    val rows = remember(items, groupByDay, groupMode) {
        val list = ArrayList<GridRow>(items.size + 16)
        if (!groupByDay) {
            items.forEachIndexed { i, m -> list += GridRow.Cell(m, i, formatTimeHms(m.dateMs), i) }
        } else {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val yesterday = today.minusDays(1)
            val grouped = LinkedHashMap<String, MutableList<GridRow.Cell>>()
            val labelCache = HashMap<Long, String>(64)
            items.forEachIndexed { i, m ->
                val bucketKey = if (m.dateMs <= 0L) -1L else when (groupMode) {
                    GalleryGroupMode.DAY -> m.dateMs / 86_400_000L
                    GalleryGroupMode.MONTH -> {
                        val d = Instant.ofEpochMilli(m.dateMs).atZone(zone).toLocalDate()
                        d.year * 12L + d.monthValue
                    }
                    GalleryGroupMode.YEAR -> Instant.ofEpochMilli(m.dateMs).atZone(zone).year.toLong()
                }
                val label = labelCache.getOrPut(bucketKey) {
                    formatGroupHeaderLabel(m.dateMs, groupMode, today, yesterday)
                }
                val slot = grouped[label]?.size ?: 0
                grouped.getOrPut(label) { ArrayList() }.add(GridRow.Cell(m, i, formatTimeHms(m.dateMs), slot))
            }
            grouped.forEach { (label, entries) ->
                var minMs = Long.MAX_VALUE
                var maxMs = Long.MIN_VALUE
                val ids = ArrayList<Long>(entries.size)
                for (e in entries) {
                    val d = e.item.dateMs
                    if (d < minMs) minMs = d
                    if (d > maxMs) maxMs = d
                    ids += e.item.id
                }
                val newest = formatTimeHms(maxMs)
                val oldest = formatTimeHms(minMs)
                val range = when {
                    groupMode != GalleryGroupMode.DAY -> "${entries.size} berkas"
                    entries.size == 1 || newest == oldest -> newest
                    else -> "$oldest – $newest"
                }
                list += GridRow.Header(label, range, ids)
                list.addAll(entries)
            }
        }
        list
    }

    val t = Nx.tokens
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val thumbPx = remember(effectiveCols, t.perf.highResGridThumbs) { t.perf.gridThumbMaxPx(effectiveCols) }
    val filterQuality = if (t.perf.highFilterQuality) FilterQuality.High else FilterQuality.Medium
    val autoMagic = t.perf.autoMagicBytesOnScroll
    val useSpring = t.perf.springInteractions
    val gap = when (viewMode) {
        GalleryViewMode.COMPACT -> 1.5.dp
        GalleryViewMode.LIST -> 6.dp
        GalleryViewMode.SEMI -> 6.dp
        GalleryViewMode.GRID -> 4.dp
        GalleryViewMode.MOSAIC -> 3.dp
        GalleryViewMode.ORI -> 3.dp
    }
    val shape = remember(effectiveCols, viewMode) {
        when (viewMode) {
            GalleryViewMode.COMPACT -> RoundedCornerShape(3.dp)
            GalleryViewMode.LIST, GalleryViewMode.SEMI -> RoundedCornerShape(14.dp)
            else -> RoundedCornerShape(if (effectiveCols >= 4) 6.dp else 12.dp)
        }
    }
    val inSelectionMode = selected.isNotEmpty()
    val currentCols by rememberUpdatedState(columns)
    val currentSelected by rememberUpdatedState(selected)
    val currentBatchSelect by rememberUpdatedState(onBatchSelect)

    // Bounds cache for drag-select sweep (only populated when dragSelectEnabled && inSelectionMode)
    val cellBounds = remember { HashMap<Long, Rect>() }
    var gridHeightPx by remember { mutableFloatStateOf(0f) }

    val pinchMod = if (pinchEnabled && onColumnsChange != null && viewMode != GalleryViewMode.LIST && viewMode != GalleryViewMode.SEMI) {
        Modifier.pointerInput(viewMode) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var cumulative = 1f
                var stepped = false
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.size >= 2) {
                        val zoom = event.calculateZoom()
                        if (zoom != 1f) {
                            cumulative *= zoom
                            if (!stepped && cumulative > 1.24f) {
                                val next = (currentCols - 1).coerceIn(2, 5)
                                if (next != currentCols) onColumnsChange(next)
                                stepped = true
                                cumulative = 1f
                            } else if (!stepped && cumulative < 0.78f) {
                                val next = (currentCols + 1).coerceIn(2, 5)
                                if (next != currentCols) onColumnsChange(next)
                                stepped = true
                                cumulative = 1f
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } else {
                        stepped = false
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    } else Modifier

    val emptySpaceLongPressMod = if (onLongPressEmptySpace != null) {
        Modifier.pointerInput(onLongPressEmptySpace, hapticEnabled) {
            detectTapGestures(
                onLongPress = {
                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPressEmptySpace()
                },
            )
        }
    } else Modifier

    val dragSelectMod = if (dragSelectEnabled && inSelectionMode && onBatchSelect != null) {
        Modifier.pointerInput(inSelectionMode, hapticEnabled) {
            var draggedIds = LinkedHashSet<Long>()
            detectDragGestures(
                onDragStart = { offset ->
                    draggedIds = LinkedHashSet()
                    cellBounds.entries.firstOrNull { it.value.contains(offset) }?.key?.let { hit ->
                        draggedIds.add(hit)
                        currentBatchSelect?.invoke(currentSelected + hit)
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onDrag = { change, _ ->
                    val pos = change.position
                    val hit = cellBounds.entries.firstOrNull { it.value.contains(pos) }?.key
                    if (hit != null && draggedIds.add(hit)) {
                        currentBatchSelect?.invoke(currentSelected + draggedIds)
                    }
                },
                onDragEnd = { draggedIds.clear() },
                onDragCancel = { draggedIds.clear() },
            )
        }
    } else Modifier

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { gridHeightPx = it.height.toFloat() }
            .then(emptySpaceLongPressMod)
            .then(pinchMod)
            .then(dragSelectMod),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(effectiveCols),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            headerContent?.invoke(this)
            items(
                items = rows,
                key = { it.key },
                span = { row ->
                    when (row) {
                        is GridRow.Header -> GridItemSpan(maxLineSpan)
                        is GridRow.Cell -> {
                            if (viewMode == GalleryViewMode.MOSAIC && effectiveCols >= 3 && row.mosaicSlot % 5 == 0) {
                                GridItemSpan(2)
                            } else GridItemSpan(1)
                        }
                    }
                },
                contentType = { if (it is GridRow.Header) 0 else if (viewMode == GalleryViewMode.LIST || viewMode == GalleryViewMode.SEMI) 2 else 1 },
            ) { row ->
                when (row) {
                    is GridRow.Header -> {
                        val allGroupSelected = inSelectionMode && row.itemIds.isNotEmpty() && row.itemIds.all { it in selected }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { m ->
                                    if (inSelectionMode && onSelectDateGroup != null) {
                                        m.clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelectDateGroup(row.itemIds)
                                            }
                                            .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 6.dp)
                                    } else {
                                        m.padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp)
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (inSelectionMode && onSelectDateGroup != null) {
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (allGroupSelected) t.accent else Color.Transparent)
                                            .border(1.5.dp, if (allGroupSelected) t.accent else t.palette.muted, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (allGroupSelected) Icon(Icons.Rounded.Check, "Pilih grup", tint = Color.White, modifier = Modifier.size(13.dp))
                                    }
                                }
                                Text(
                                    row.label,
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                )
                            }
                            Text(
                                if (inSelectionMode && onSelectDateGroup != null) {
                                    if (allGroupSelected) "Batal grup" else "Pilih grup"
                                } else row.timeRange,
                                color = if (inSelectionMode && onSelectDateGroup != null) t.accent else t.palette.muted,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp,
                            )
                        }
                    }

                    is GridRow.Cell -> {
                        val isSel = row.item.id in selected
                        val scMod = if (useSpring && inSelectionMode) {
                            val sc by animateFloatAsState(if (isSel) 0.88f else 1f, remember { spring(dampingRatio = 0.55f, stiffness = 420f) }, label = "sel")
                            Modifier.graphicsLayer { scaleX = sc; scaleY = sc }
                        } else if (isSel) {
                            Modifier.graphicsLayer { scaleX = 0.90f; scaleY = 0.90f }
                        } else {
                            Modifier
                        }

                        var magic by remember(row.item.id) {
                            mutableStateOf(
                                MagicBytesInspector.getCachedLocal(row.item.id, row.item.size)
                                    ?: MagicBytesInspector.quickFilenameCheck(row.item.name)
                                    ?: MagicResult(MagicStatus.PENDING),
                            )
                        }
                        if (autoMagic && magic.status == MagicStatus.PENDING) {
                            LaunchedEffect(row.item.id) {
                                magic = MagicBytesInspector.inspectLocalCached(
                                    ctx, row.item.id, row.item.size, row.item.uri, row.item.name, row.item.mime,
                                )
                            }
                        }
                        val disguised = magic.status == MagicStatus.DISGUISED_FILE
                        val isArchive = MagicBytesInspector.isArchiveNameOrLabel(row.item.name, magic)
                        val isRealVideo = row.item.isVideo && !disguised && !isArchive
                        val durLabel = remember(row.item.durationMs) { formatDurationMs(row.item.durationMs) }

                        val boundsMod = if (dragSelectEnabled && inSelectionMode) {
                            Modifier.onGloballyPositioned { coords ->
                                val r = coords.boundsInParent()
                                // Track relative to root offset via positionInRoot for consistent drag coordinates
                                val pos = coords.positionInRoot()
                                cellBounds[row.item.id] = Rect(pos.x, pos.y, pos.x + r.width, pos.y + r.height)
                            }
                        } else Modifier

                        if (viewMode == GalleryViewMode.LIST || viewMode == GalleryViewMode.SEMI) {
                            val thumbSize = if (viewMode == GalleryViewMode.LIST) 58.dp else 52.dp
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = if (viewMode == GalleryViewMode.LIST) 68.dp else 64.dp)
                                    .then(boundsMod)
                                    .then(scMod)
                                    .clip(shape)
                                    .background(if (isSel) t.accent.copy(alpha = 0.14f) else t.palette.surface.copy(alpha = 0.72f))
                                    .border(
                                        if (isSel) 2.dp else 1.dp,
                                        when {
                                            isSel -> t.accent
                                            disguised -> Color(0xFFF59E0B)
                                            else -> t.palette.muted.copy(alpha = 0.16f)
                                        },
                                        shape,
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (inSelectionMode && onToggle != null) onToggle(row.item) else onOpen(row.index)
                                        },
                                        onLongClick = {
                                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onLongPress?.invoke(row.item)
                                        },
                                    )
                                    .padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(thumbSize).clip(RoundedCornerShape(10.dp))) {
                                    if (isArchive) {
                                        Box(Modifier.fillMaxSize().background(t.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.FolderZip, "Arsip", tint = t.accent, modifier = Modifier.size(24.dp))
                                        }
                                    } else {
                                        MediaThumb(row.item, thumbPx.coerceAtMost(240), Modifier.fillMaxSize(), filterQuality = filterQuality)
                                    }
                                    if (inSelectionMode) {
                                        Box(
                                            Modifier.align(Alignment.TopStart).padding(3.dp).size(20.dp).clip(CircleShape)
                                                .background(if (isSel) t.accent else Color.Black.copy(alpha = 0.45f))
                                                .border(1.5.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSel) Icon(Icons.Rounded.Check, "Dipilih", tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        row.item.name,
                                        color = t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = if (viewMode == GalleryViewMode.LIST) 13.sp else 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        buildString {
                                            append(humanSize(row.item.size))
                                            if (showTimeLabels) {
                                                append(" • ")
                                                append(row.timeLabel)
                                            }
                                            if (isRealVideo && durLabel.isNotEmpty()) {
                                                append(" • ")
                                                append(durLabel)
                                            }
                                        },
                                        color = t.palette.muted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (inSelectionMode && onPreviewItem != null) {
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable { onPreviewItem(row.index) }
                                            .testTag("sel_preview_${row.item.id}"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Visibility, "Pratinjau", tint = t.accent, modifier = Modifier.size(20.dp))
                                    }
                                } else if (disguised) {
                                    Icon(Icons.Rounded.WarningAmber, "File samaran", tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
                                }
                            }
                        } else {
                            val cellAspect = if (viewMode == GalleryViewMode.MOSAIC && effectiveCols >= 3 && row.mosaicSlot % 5 == 0) 2.02f else 1f
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(cellAspect)
                                    .then(boundsMod)
                                    .staggerIn(row.index % 18)
                                    .then(scMod)
                                    .clip(shape)
                                    .then(
                                        when {
                                            isSel -> Modifier.border(3.dp, t.accent, shape)
                                            disguised -> Modifier.border(2.dp, Color(0xFFF59E0B), shape)
                                            else -> Modifier
                                        },
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (inSelectionMode && onToggle != null) onToggle(row.item) else onOpen(row.index)
                                        },
                                        onLongClick = {
                                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onLongPress?.invoke(row.item)
                                        },
                                    ),
                            ) {
                                if (isArchive) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(t.accent.copy(alpha = 0.14f))
                                            .padding(8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.Rounded.FolderZip, "Arsip", tint = t.accent, modifier = Modifier.size(30.dp))
                                            Text(
                                                magic.detectedLabel.ifEmpty { "Arsip ZIP" },
                                                color = t.accent,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                            )
                                            Text(
                                                row.item.name,
                                                color = t.palette.text.copy(alpha = 0.85f),
                                                fontSize = 9.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                } else {
                                    MediaThumb(
                                        item = row.item,
                                        px = thumbPx,
                                        modifier = Modifier.fillMaxSize(),
                                        filterQuality = filterQuality,
                                    )
                                }
                                if (isRealVideo) {
                                    Row(
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(4.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.64f))
                                            .padding(horizontal = if (durLabel.isNotEmpty()) 6.dp else 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(13.dp))
                                        if (durLabel.isNotEmpty()) {
                                            Text(
                                                durLabel,
                                                color = Color.White,
                                                fontSize = if (effectiveCols >= 4) 8.5.sp else 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                if (disguised) {
                                    val disguisedAlign = if (inSelectionMode && onPreviewItem != null) Alignment.TopCenter else Alignment.TopEnd
                                    Row(
                                        Modifier.align(disguisedAlign).padding(4.dp).clip(CircleShape)
                                            .background(Color(0xFFD97706).copy(alpha = 0.92f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, "File samaran", tint = Color.White, modifier = Modifier.size(11.dp))
                                        if (effectiveCols <= 3) {
                                            Text("Samaran", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                if (showTimeLabels && viewMode != GalleryViewMode.COMPACT) {
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.56f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = row.timeLabel,
                                            color = Color.White.copy(alpha = 0.94f),
                                            fontSize = if (effectiveCols >= 4) 8.5.sp else 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                if (inSelectionMode) {
                                    Box(
                                        Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                                            .background(if (isSel) t.accent else Color.Black.copy(alpha = 0.35f))
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSel) Icon(Icons.Rounded.Check, "Dipilih", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                    if (onPreviewItem != null) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .size(48.dp)
                                                .clickable { onPreviewItem(row.index) }
                                                .testTag("sel_preview_${row.item.id}"),
                                            contentAlignment = Alignment.TopEnd,
                                        ) {
                                            Box(
                                                Modifier
                                                    .padding(6.dp)
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.58f))
                                                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(Icons.Rounded.Visibility, "Pratinjau", tint = Color.White, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fast scroller kanan (hanya aktif saat sakelar fastScrollerEnabled ON dan item cukup banyak)
        if (fastScrollerEnabled && rows.size > effectiveCols * 6 && gridHeightPx > 120f) {
            val density = LocalDensity.current
            val topPadPx = with(density) { contentPadding.calculateTopPadding().toPx() }
            val botPadPx = with(density) { contentPadding.calculateBottomPadding().toPx() }
            val thumbH = 44.dp
            val thumbHPx = with(density) { thumbH.toPx() }
            val usableH = (gridHeightPx - topPadPx - botPadPx - thumbHPx).coerceAtLeast(1f)
            val progress by remember(rows.size) {
                derivedStateOf {
                    val last = (rows.size - 1).coerceAtLeast(1)
                    (state.firstVisibleItemIndex.toFloat() / last.toFloat()).coerceIn(0f, 1f)
                }
            }
            var dragging by remember { mutableStateOf(false) }
            var dragY by remember { mutableFloatStateOf(0f) }
            val thumbY = if (dragging) dragY else topPadPx + progress * usableH

            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbY.roundToInt()) }
                    .width(48.dp)
                    .height(thumbH)
                    .pointerInput(rows.size, usableH, topPadPx) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragging = true
                                dragY = (topPadPx + progress * usableH).coerceIn(topPadPx, topPadPx + usableH)
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                dragY = (dragY + amount).coerceIn(topPadPx, topPadPx + usableH)
                                val frac = ((dragY - topPadPx) / usableH).coerceIn(0f, 1f)
                                val target = (frac * (rows.size - 1)).roundToInt().coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                                scope.launch { state.scrollToItem(target) }
                            },
                        )
                    }
                    .testTag("gallery_fast_scroller"),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier
                        .padding(end = 3.dp)
                        .width(if (dragging) 8.dp else 5.dp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(if (dragging) t.accent else t.accent.copy(alpha = 0.65f)),
                )
            }
        }
    }
}
