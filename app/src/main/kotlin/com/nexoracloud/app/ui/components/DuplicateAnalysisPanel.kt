package com.nexoracloud.app.ui.components

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.engines.DupAnalysisResult
import com.nexoracloud.app.data.engines.DupBadge
import com.nexoracloud.app.data.engines.DupGroup
import com.nexoracloud.app.data.engines.DupItemRef
import com.nexoracloud.app.data.engines.DupMember
import com.nexoracloud.app.data.engines.MediaDuplicateAnalyzer
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.ui.screens.CloudThumb
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ToastEngine
import com.nexoracloud.app.util.ToastKind
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val KeepGreen = Color(0xFF16A34A)
private val DeleteRed = Color(0xFFDC2626)
private val WarnAmber = Color(0xFFD97706)

private data class DupDeleteSummary(
    val succeeded: Int,
    val failed: Int,
    val reclaimedBytes: Long,
    val errors: List<String>,
)

@Composable
fun DuplicateAnalysisPanel(
    sourceLabel: String,
    localItems: List<MediaItem> = emptyList(),
    cloudItems: List<CloudMediaItem> = emptyList(),
    isLocal: Boolean,
    settings: SettingsStore?,
    contentPadding: PaddingValues = PaddingValues(),
    headerSlot: (@Composable () -> Unit)? = null,
    onDeletedLocal: () -> Unit = {},
    onDeletedCloud: (Set<String>) -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var scanTick by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var progDone by remember { mutableIntStateOf(0) }
    var progTotal by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf(DupAnalysisResult()) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var showConfirm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<DupDeleteSummary?>(null) }
    var pendingConsentRefs by remember { mutableStateOf<List<DupItemRef.Local>>(emptyList()) }

    val localConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val snap = pendingConsentRefs
        pendingConsentRefs = emptyList()
        if (res.resultCode == Activity.RESULT_OK && snap.isNotEmpty()) {
            val idxKeys = snap.map { NexoraIndexDb.localItemKey(it.item.id) }
            runCatching { Graph.indexDb.removeItems(idxKeys) }
            val reclaimed = snap.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            selectedKeys = selectedKeys - snap.mapTo(HashSet()) { it.key }
            summary = DupDeleteSummary(snap.size, 0, reclaimed, emptyList())
            ToastEngine.show(
                title = "Duplikat dihapus",
                message = "${snap.size} file lokal dihapus (${humanSize(reclaimed)} dihemat)",
                kind = ToastKind.SUCCESS,
            )
            onDeletedLocal()
            scanTick++
        } else if (snap.isNotEmpty()) {
            Toast.makeText(ctx, "Penghapusan lokal dibatalkan pengguna.", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isLocal, localItems.size, cloudItems.size, scanTick, sourceLabel) {
        scanning = true
        progDone = 0
        progTotal = 0
        val analysis = runCatching {
            if (isLocal) {
                MediaDuplicateAnalyzer.analyzeLocal(ctx, localItems) { d, tot ->
                    progDone = d
                    progTotal = tot
                }
            } else {
                MediaDuplicateAnalyzer.analyzeCloud(cloudItems)
            }
        }.getOrElse { err ->
            DupAnalysisResult(errorNote = "Gagal memindai duplikat: ${err.message ?: err.javaClass.simpleName}")
        }
        result = analysis
        // Pertahankan pilihan valid atau kosongkan item yang sudah tidak ada
        val validKeys = analysis.groups.flatMap { g -> g.members.map { it.ref.key } }.toSet()
        selectedKeys = selectedKeys.intersect(validKeys)
        scanning = false
    }

    val allSuggestedDeleteKeys = remember(result) {
        result.groups.flatMapTo(HashSet()) { it.suggestedDeleteKeys }
    }
    val allMembersByKey = remember(result) {
        buildMap<String, DupMember> {
            result.groups.forEach { g ->
                g.members.forEach { put(it.ref.key, it) }
            }
        }
    }
    val selectedMembers = remember(selectedKeys, allMembersByKey) {
        selectedKeys.mapNotNull { allMembersByKey[it] }
    }
    val selectedBytes = remember(selectedMembers) {
        selectedMembers.sumOf { it.ref.sizeBytes.coerceAtLeast(0L) }
    }
    val keptMembersForConfirm = remember(result, selectedKeys) {
        result.groups.flatMap { g -> g.members.filter { it.ref.key !in selectedKeys } }
    }
    val groupsFullyDeleted = remember(result, selectedKeys) {
        result.groups.count { g -> g.members.all { it.ref.key in selectedKeys } }
    }

    fun executeDeleteConfirmed() {
        val snap = selectedMembers.toList()
        if (snap.isEmpty() || deleting) return
        showConfirm = false
        deleting = true
        scope.launch {
            val localRefs = snap.mapNotNull { it.ref as? DupItemRef.Local }
            val cloudRefs = snap.mapNotNull { it.ref as? DupItemRef.Cloud }
            var totalOk = 0
            var totalFail = 0
            var reclaimed = 0L
            val allErrors = mutableListOf<String>()

            if (localRefs.isNotEmpty()) {
                val op = runCatching { CloudFileManager.deleteLocalItems(ctx, localRefs.map { it.item }) }
                    .getOrElse { err ->
                        com.nexoracloud.app.data.BatchOpResult(
                            succeeded = 0,
                            failed = localRefs.size,
                            errors = listOf(err.message ?: "Gagal menghapus file lokal"),
                        )
                    }
                if (op.consentIntentSender != null) {
                    pendingConsentRefs = localRefs
                    deleting = false
                    runCatching {
                        localConsentLauncher.launch(IntentSenderRequest.Builder(op.consentIntentSender).build())
                    }.onFailure { err ->
                        pendingConsentRefs = emptyList()
                        summary = DupDeleteSummary(0, localRefs.size, 0L, listOf("Gagal membuka izin hapus Android: ${err.message}"))
                    }
                    return@launch
                }
                totalOk += op.succeeded
                totalFail += op.failed
                allErrors += op.errors
                if (op.succeeded > 0) {
                    reclaimed += localRefs.take(op.succeeded).sumOf { it.sizeBytes.coerceAtLeast(0L) }
                    val idxKeys = localRefs.map { NexoraIndexDb.localItemKey(it.item.id) }
                    runCatching { Graph.indexDb.removeItems(idxKeys) }
                    onDeletedLocal()
                }
            }

            if (cloudRefs.isNotEmpty() && settings != null) {
                val itemsToDel = cloudRefs.map { it.item }
                val deletedIds = mutableSetOf<String>()
                var cloudOk = 0
                var cloudFail = 0
                for (cItem in itemsToDel) {
                    runCatching {
                        CloudGalleryStore.deleteItem(ctx, settings, cItem)
                    }.onSuccess {
                        cloudOk++
                        reclaimed += cItem.sizeBytes.coerceAtLeast(0L)
                        deletedIds += cItem.id
                    }.onFailure { err ->
                        cloudFail++
                        allErrors += "[${cItem.source.displayName}] ${cItem.name}: ${err.message ?: "akses ditolak / gagal"}"
                    }
                }
                totalOk += cloudOk
                totalFail += cloudFail
                if (deletedIds.isNotEmpty()) {
                    onDeletedCloud(deletedIds)
                }
            } else if (cloudRefs.isNotEmpty()) {
                totalFail += cloudRefs.size
                allErrors += "Pengaturan belum siap untuk menghapus file cloud."
            }

            selectedKeys = emptySet()
            deleting = false
            summary = DupDeleteSummary(totalOk, totalFail, reclaimed, allErrors)
            if (totalOk > 0) {
                ToastEngine.show(
                    title = "Pembersihan duplikat selesai",
                    message = "$totalOk file dihapus (${humanSize(reclaimed)} dihemat)" + if (totalFail > 0) " • $totalFail gagal" else "",
                    kind = if (totalFail > 0) ToastKind.WARNING else ToastKind.SUCCESS,
                )
            }
            scanTick++
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("dup_analysis_list"),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + if (selectedKeys.isNotEmpty()) 96.dp else 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (headerSlot != null) {
                item(key = "dup_header_slot") { headerSlot() }
            }

            // Kartu Ringkasan & Aksi Cepat
            item(key = "dup_summary_card") {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(t.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, tint = t.accent, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Analisis Duplikat • $sourceLabel",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (scanning) {
                                        if (progTotal > 0) "Menghitung SHA-256… $progDone/$progTotal kandidat"
                                        else "Memindai ${if (isLocal) localItems.size else cloudItems.size} file…"
                                    } else {
                                        "${result.groups.size} grup • ${result.totalDuplicateFiles} duplikat • Hemat ${humanSize(result.totalReclaimableBytes)}"
                                    },
                                    color = t.palette.muted,
                                    fontSize = 12.sp,
                                )
                            }
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .pressable(enabled = !scanning && !deleting) { scanTick++ }
                                    .testTag("dup_rescan_btn"),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (scanning) {
                                    CircularProgressIndicator(Modifier.size(20.dp), color = t.accent, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Refresh, "Pindai ulang duplikat", tint = t.accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }

                        if (!isLocal && !scanning) {
                            Text(
                                "Mode hemat kuota: deteksi memakai ID unik/hash cloud atau ukuran + metadata tanpa mengunduh ulang file.",
                                color = t.palette.muted,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                            )
                        }
                        result.errorNote?.let { note ->
                            Text(note, color = WarnAmber, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        }

                        if (!scanning && result.groups.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrimaryButton(
                                    text = "Pilih Semua Saran Hapus (${allSuggestedDeleteKeys.size})",
                                    onClick = { selectedKeys = allSuggestedDeleteKeys },
                                    icon = Icons.Rounded.DeleteSweep,
                                    modifier = Modifier.weight(1f).testTag("dup_select_all_suggested"),
                                )
                                if (selectedKeys.isNotEmpty()) {
                                    Box(
                                        Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .background(t.palette.surface.copy(alpha = 0.85f))
                                            .border(1.dp, t.palette.muted.copy(alpha = 0.25f), CircleShape)
                                            .pressable { selectedKeys = emptySet() }
                                            .padding(horizontal = 14.dp)
                                            .testTag("dup_clear_selection"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("Batal", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            when {
                scanning && result.groups.isEmpty() -> item(key = "dup_scanning_state") {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(color = t.accent, strokeWidth = 3.dp)
                            Text(
                                "Menganalisis file duplikat di $sourceLabel…",
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Text(
                                if (isLocal) "Membandingkan ukuran & hash SHA-256 di latar belakang."
                                else "Membandingkan hash / ID unik & metadata tanpa download ulang.",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                !scanning && result.groups.isEmpty() -> item(key = "dup_empty_state") {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(KeepGreen.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = KeepGreen, modifier = Modifier.size(30.dp))
                            }
                            Text(
                                "Tidak ada duplikat ditemukan",
                                color = t.palette.text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                            )
                            Text(
                                "Sudah memindai ${result.scannedCount} berkas di $sourceLabel. Semua file terlihat unik!",
                                color = t.palette.muted,
                                fontSize = 12.5.sp,
                            )
                            PrimaryButton(
                                text = "Pindai Ulang",
                                onClick = { scanTick++ },
                                tonal = true,
                                icon = Icons.Rounded.Refresh,
                            )
                        }
                    }
                }

                else -> items(result.groups, key = { it.id }) { group ->
                    DuplicateGroupCard(
                        group = group,
                        selectedKeys = selectedKeys,
                        settings = settings,
                        onToggleKey = { key ->
                            selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
                        },
                        onSelectGroupSuggested = {
                            selectedKeys = selectedKeys + group.suggestedDeleteKeys
                        },
                    )
                }
            }
        }

        // Bar Bawah Sticky: Hapus Duplikat Terpilih
        AnimatedVisibility(
            visible = selectedMembers.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                shape = RoundedCornerShape(22.dp),
                strong = true,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressable { selectedKeys = emptySet() }
                            .testTag("dup_bottom_cancel"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Batal pilih duplikat", tint = t.palette.text)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${selectedMembers.size} file dipilih",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                        )
                        Text(
                            "Hemat ${humanSize(selectedBytes)}",
                            color = KeepGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(if (deleting) t.palette.muted.copy(alpha = 0.4f) else DeleteRed)
                            .pressable(enabled = !deleting) { showConfirm = true }
                            .padding(horizontal = 16.dp)
                            .testTag("dup_delete_selected_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (deleting) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.DeleteForever, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            if (deleting) "Menghapus…" else "Hapus Duplikat Terpilih",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showConfirm) {
        DuplicateDeleteConfirmDialog(
            toDelete = selectedMembers,
            kept = keptMembersForConfirm,
            reclaimedBytes = selectedBytes,
            groupsFullyDeleted = groupsFullyDeleted,
            settings = settings,
            onDismiss = { showConfirm = false },
            onConfirm = { executeDeleteConfirmed() },
        )
    }

    summary?.let { s ->
        AlertDialog(
            onDismissRequest = { summary = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (s.failed == 0) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        null,
                        tint = if (s.failed == 0) KeepGreen else WarnAmber,
                    )
                    Text("Ringkasan Hapus Duplikat", fontWeight = FontWeight.ExtraBold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Berhasil dihapus: ${s.succeeded} file\nRuang dihemat: ${humanSize(s.reclaimedBytes)}\nGagal: ${s.failed} file",
                        fontSize = 13.5.sp,
                    )
                    if (s.errors.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Detail kegagalan:", color = DeleteRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Column(
                            Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            s.errors.forEach { e ->
                                Text("• $e", fontSize = 11.5.sp, color = DeleteRed)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { summary = null }) { Text("Selesai", fontWeight = FontWeight.Bold) }
            },
        )
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DupGroup,
    selectedKeys: Set<String>,
    settings: SettingsStore?,
    onToggleKey: (String) -> Unit,
    onSelectGroupSuggested: () -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), strong = true) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = t.accent.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = group.matchMethod,
                        color = t.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                Text(
                    "${group.members.size} file • Hemat ${humanSize(group.reclaimableBytes)}",
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .background(DeleteRed.copy(alpha = 0.12f))
                        .pressable(onClick = onSelectGroupSuggested)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Pilih Saran", color = DeleteRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }

            if (group.fingerprintShort.isNotBlank()) {
                Text(
                    "Sidik jari: ${group.fingerprintShort} • ~${humanSize(group.sizeBytes)}",
                    color = t.palette.muted,
                    fontSize = 11.sp,
                )
            }

            HorizontalDivider(color = t.palette.muted.copy(alpha = 0.15f))

            group.members.forEach { member ->
                DuplicateMemberRow(
                    member = member,
                    checked = member.ref.key in selectedKeys,
                    settings = settings,
                    onToggle = { onToggleKey(member.ref.key) },
                )
            }
        }
    }
}

@Composable
private fun DuplicateMemberRow(
    member: DupMember,
    checked: Boolean,
    settings: SettingsStore?,
    onToggle: () -> Unit,
) {
    val t = Nx.tokens
    val ref = member.ref
    val isKeep = member.badge == DupBadge.KEEP
    val badgeColor = if (isKeep) KeepGreen else DeleteRed
    val fmtDate = remember(ref.dateMs) {
        if (ref.dateMs > 0L) SimpleDateFormat("dd MMM yy", Locale.forLanguageTag("id")).format(Date(ref.dateMs))
        else ""
    }
    val resText = if (ref.width > 0 && ref.height > 0) "${ref.width}×${ref.height}" else ""

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    checked -> DeleteRed.copy(alpha = 0.10f)
                    isKeep -> KeepGreen.copy(alpha = 0.08f)
                    else -> t.palette.surface.copy(alpha = 0.45f)
                },
            )
            .border(
                1.dp,
                when {
                    checked -> DeleteRed.copy(alpha = 0.40f)
                    isKeep -> KeepGreen.copy(alpha = 0.30f)
                    else -> Color.Transparent
                },
                RoundedCornerShape(14.dp),
            )
            .pressable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DupRefThumbnail(ref = ref, settings = settings, sizeDp = 50)

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = badgeColor.copy(alpha = 0.16f)) {
                    Row(
                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            if (isKeep) Icons.Rounded.Shield else Icons.Rounded.DeleteSweep,
                            null,
                            tint = badgeColor,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            if (isKeep) "DIAMANKAN (Simpan)" else "SARAN HAPUS",
                            color = badgeColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
            Text(
                ref.name,
                color = t.palette.text,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val metaParts = listOf(ref.sourceLabel, ref.folder, humanSize(ref.sizeBytes), resText, fmtDate)
                .filter { it.isNotBlank() }
            Text(
                metaParts.joinToString(" • "),
                color = t.palette.muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                member.reason,
                color = badgeColor.copy(alpha = 0.9f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = DeleteRed,
                uncheckedColor = if (isKeep) KeepGreen else t.palette.muted,
            ),
            modifier = Modifier.size(48.dp),
        )
    }
}

@Composable
private fun DupRefThumbnail(ref: DupItemRef, settings: SettingsStore?, sizeDp: Int) {
    val mod = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(10.dp))
    when (ref) {
        is DupItemRef.Local -> MediaThumb(item = ref.item, px = sizeDp * 3, modifier = mod)
        is DupItemRef.Cloud -> {
            if (settings != null) {
                CloudThumb(item = ref.item, settings = settings, px = sizeDp * 3, modifier = mod)
            } else {
                Box(mod.background(Nx.tokens.palette.variant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ContentCopy, null, tint = Nx.tokens.palette.muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun DuplicateDeleteConfirmDialog(
    toDelete: List<DupMember>,
    kept: List<DupMember>,
    reclaimedBytes: Long,
    groupsFullyDeleted: Int,
    settings: SettingsStore?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val t = Nx.tokens
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.WarningAmber, null, tint = DeleteRed)
                Text("Konfirmasi Hapus Duplikat", fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DeleteRed.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Akan menghapus ${toDelete.size} file • Hemat ${humanSize(reclaimedBytes)}",
                            color = DeleteRed,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            "Periksa daftar preview di bawah dengan teliti agar tidak ada file penting yang salah hapus.",
                            color = t.palette.text,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }

                if (groupsFullyDeleted > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WarnAmber.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Perhatian: Pada $groupsFullyDeleted grup, Anda mencentang SEMUA salinan (tidak ada yang disisakan).",
                            color = WarnAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                Text("Akan Dihapus (${toDelete.size})", color = DeleteRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                toDelete.take(30).forEach { m ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DupRefThumbnail(ref = m.ref, settings = settings, sizeDp = 36)
                        Column(Modifier.weight(1f)) {
                            Text(m.ref.name, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${m.ref.sourceLabel} • ${m.ref.folder} • ${humanSize(m.ref.sizeBytes)}", fontSize = 10.sp, color = t.palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (toDelete.size > 30) {
                    Text("+ ${toDelete.size - 30} file lainnya akan dihapus", fontSize = 11.sp, color = DeleteRed)
                }

                if (kept.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 2.dp))
                    Text("Tetap Diamankan (${kept.size})", color = KeepGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    kept.take(15).forEach { m ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DupRefThumbnail(ref = m.ref, settings = settings, sizeDp = 32)
                            Column(Modifier.weight(1f)) {
                                Text(m.ref.name, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${m.ref.sourceLabel} • ${humanSize(m.ref.sizeBytes)}", fontSize = 10.sp, color = KeepGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (kept.size > 15) {
                        Text("+ ${kept.size - 15} file lainnya tetap diamankan", fontSize = 11.sp, color = KeepGreen)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = DeleteRed),
                onClick = onConfirm,
                modifier = Modifier.testTag("dup_confirm_delete_btn"),
            ) {
                Text("Konfirmasi Hapus", fontWeight = FontWeight.ExtraBold)
            }
        },
    )
}
