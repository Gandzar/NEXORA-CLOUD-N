package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GalleryDateRangeFilter
import com.nexoracloud.app.data.GalleryDisplayPrefs
import com.nexoracloud.app.data.GalleryGroupMode
import com.nexoracloud.app.data.GallerySizeFilter
import com.nexoracloud.app.data.GallerySortMode
import com.nexoracloud.app.data.GalleryTypeFilter
import com.nexoracloud.app.data.GalleryViewMode
import com.nexoracloud.app.ui.theme.Nx

@Composable
private fun CompactControlChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (active) t.accent.copy(alpha = 0.2f) else t.palette.surface.copy(alpha = 0.78f))
            .border(1.dp, if (active) t.accent.copy(alpha = 0.55f) else t.palette.muted.copy(alpha = 0.2f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = if (active) t.accent else t.palette.text, modifier = Modifier.size(16.dp))
        Text(label, color = if (active) t.accent else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

/** Bilah ringkas kontrol Galeri (hanya tampil jika sakelar bilah kontrol galeri aktif). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GalleryControlBar(
    prefs: GalleryDisplayPrefs,
    showGroup: Boolean,
    showSort: Boolean,
    showFilter: Boolean,
    showViewModes: Boolean,
    albumScopeLabel: String? = null,
    onlyForThisAlbum: Boolean = false,
    onToggleOnlyForThisAlbum: ((Boolean) -> Unit)? = null,
    onChangePrefs: (GalleryDisplayPrefs) -> Unit,
) {
    val t = Nx.tokens
    var showFilterDialog by remember { mutableStateOf(false) }
    var showViewDialog by remember { mutableStateOf(false) }

    val hasFilter = prefs.typeFilter != GalleryTypeFilter.ALL ||
        prefs.dateFilter != GalleryDateRangeFilter.ALL ||
        prefs.sizeFilter != GallerySizeFilter.ALL

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showGroup) {
            CompactControlChip(
                icon = Icons.Rounded.CalendarMonth,
                label = prefs.groupMode.label,
                active = prefs.groupMode != GalleryGroupMode.DAY,
                tag = "gal_ctrl_group",
            ) {
                val next = GalleryGroupMode.entries[(prefs.groupMode.ordinal + 1) % GalleryGroupMode.entries.size]
                onChangePrefs(prefs.copy(groupMode = next))
            }
        }
        if (showSort) {
            CompactControlChip(
                icon = Icons.AutoMirrored.Rounded.Sort,
                label = prefs.sortMode.label,
                active = prefs.sortMode != GallerySortMode.DATE,
                tag = "gal_ctrl_sort",
            ) {
                val next = GallerySortMode.entries[(prefs.sortMode.ordinal + 1) % GallerySortMode.entries.size]
                onChangePrefs(prefs.copy(sortMode = next))
            }
            CompactControlChip(
                icon = if (prefs.sortReversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                label = if (prefs.sortReversed) "Balik" else "Normal",
                active = prefs.sortReversed,
                tag = "gal_ctrl_rev",
            ) {
                onChangePrefs(prefs.copy(sortReversed = !prefs.sortReversed))
            }
        }
        if (showFilter) {
            CompactControlChip(
                icon = Icons.Rounded.FilterList,
                label = if (hasFilter) "Filter Aktif" else "Saring",
                active = hasFilter,
                tag = "gal_ctrl_filter",
            ) { showFilterDialog = true }
        }
        if (showViewModes) {
            CompactControlChip(
                icon = Icons.Rounded.GridView,
                label = prefs.viewMode.label,
                active = prefs.viewMode != GalleryViewMode.ORI,
                tag = "gal_ctrl_view",
            ) { showViewDialog = true }
        }
    }

    if (showViewDialog) {
        AlertDialog(
            onDismissRequest = { showViewDialog = false },
            title = { Text("Mode Tampilan Galeri", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GalleryViewMode.entries.forEach { vm ->
                            val picked = prefs.viewMode == vm
                            Box(
                                Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) t.accent else t.palette.surface)
                                    .border(1.dp, if (picked) t.accent else t.palette.muted.copy(alpha = 0.25f), CircleShape)
                                    .clickable { onChangePrefs(prefs.copy(viewMode = vm)); showViewDialog = false }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(vm.label, color = if (picked) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                    if (albumScopeLabel != null && onToggleOnlyForThisAlbum != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Hanya untuk album $albumScopeLabel", color = t.palette.text, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            Switch(checked = onlyForThisAlbum, onCheckedChange = onToggleOnlyForThisAlbum)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showViewDialog = false }) { Text("Tutup") } },
        )
    }

    if (showFilterDialog) {
        var typeF by remember(prefs) { mutableStateOf(prefs.typeFilter) }
        var dateF by remember(prefs) { mutableStateOf(prefs.dateFilter) }
        var sizeF by remember(prefs) { mutableStateOf(prefs.sizeFilter) }

        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            title = { Text("Saring Galeri", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Jenis", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GalleryTypeFilter.entries.forEach { o ->
                            val picked = typeF == o
                            Box(
                                Modifier.heightIn(min = 36.dp).clip(CircleShape)
                                    .background(if (picked) t.accent else t.palette.surface)
                                    .clickable { typeF = o }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(o.label, color = if (picked) Color.White else t.palette.text, fontSize = 12.sp) }
                        }
                    }
                    Text("Rentang Tanggal", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GalleryDateRangeFilter.entries.forEach { o ->
                            val picked = dateF == o
                            Box(
                                Modifier.heightIn(min = 36.dp).clip(CircleShape)
                                    .background(if (picked) t.accent else t.palette.surface)
                                    .clickable { dateF = o }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(o.label, color = if (picked) Color.White else t.palette.text, fontSize = 12.sp) }
                        }
                    }
                    Text("Ukuran Berkas", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GallerySizeFilter.entries.forEach { o ->
                            val picked = sizeF == o
                            Box(
                                Modifier.heightIn(min = 36.dp).clip(CircleShape)
                                    .background(if (picked) t.accent else t.palette.surface)
                                    .clickable { sizeF = o }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(o.label, color = if (picked) Color.White else t.palette.text, fontSize = 12.sp) }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    onChangePrefs(prefs.copy(typeFilter = GalleryTypeFilter.ALL, dateFilter = GalleryDateRangeFilter.ALL, sizeFilter = GallerySizeFilter.ALL))
                    showFilterDialog = false
                }) { Text("Reset Filter") }
            },
            confirmButton = {
                TextButton(onClick = {
                    onChangePrefs(prefs.copy(typeFilter = typeF, dateFilter = dateF, sizeFilter = sizeF))
                    showFilterDialog = false
                }) { Text("Terapkan", fontWeight = FontWeight.Bold) }
            },
        )
    }
}
