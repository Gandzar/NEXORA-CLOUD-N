package com.nexoracloud.app.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.nexoracloud.app.ai.AiMediaAnalysis
import com.nexoracloud.app.ai.AiResult
import com.nexoracloud.app.ai.AiVideoScene
import com.nexoracloud.app.ai.HybridAiCoordinator
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAnalysisSheetDialog(
    settings: SettingsStore,
    itemKey: String,
    fileName: String,
    folder: String,
    mime: String,
    uri: Uri? = null,
    localFile: File? = null,
    onApplyRename: (suspend (String) -> Result<Unit>)? = null,
    onSeekToTimestamp: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var streamHint by remember { mutableStateOf("Menyiapkan analisis multimodal…") }
    var result by remember { mutableStateOf<AiMediaAnalysis?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Ringkasan, 1 = Linimasa Video, 2 = Teknis

    fun runAnalysis(forceLocal: Boolean = false, bypassSensitive: Boolean = false) {
        loading = true
        errorMsg = null
        notice = null
        streamHint = if (forceLocal) "Membaca indeks lokal…" else "Menganalisis multimodal dengan AI…"
        scope.launch {
            when (val res = HybridAiCoordinator.analyzeMedia(
                ctx = ctx,
                settings = settings,
                itemKey = itemKey,
                originalName = fileName,
                folder = folder,
                mime = mime,
                uri = uri,
                localFile = localFile,
                forceLocal = forceLocal,
                bypassSensitivePrompt = bypassSensitive,
                onStreamProgress = { raw -> streamHint = "Menerima wawasan (${raw.length} karakter)…" },
            )) {
                is AiResult.Success -> {
                    result = res.data
                    notice = res.notice
                    errorMsg = null
                }
                is AiResult.Error -> {
                    result = null
                    errorMsg = res.message
                }
            }
            loading = false
        }
    }

    LaunchedEffect(itemKey) { runAnalysis() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent)
                Text("Analisis Multimodal AI", fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                        Text(streamHint, color = t.palette.muted, fontSize = 13.sp)
                    }
                } else if (errorMsg != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                        Text(errorMsg.orEmpty(), color = Color(0xFFDC2626), fontSize = 12.5.sp, lineHeight = 17.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Coba Lagi",
                            modifier = Modifier.weight(0.9f).testTag("ai_sheet_retry_cloud"),
                            onClick = { runAnalysis(forceLocal = false) },
                        )
                        PrimaryButton(
                            text = "AI Lokal (ML Kit)",
                            tonal = true,
                            modifier = Modifier.weight(1.1f).testTag("ai_sheet_fallback_local"),
                            onClick = { runAnalysis(forceLocal = true) },
                        )
                    }
                } else {
                    result?.let { a ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(a.sourceEngine, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                            if (a.sceneTimeline.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Color(0xFF0EA5E9).copy(alpha = 0.16f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                ) {
                                    Text("${a.sceneTimeline.size} Adegan", color = Color(0xFF0EA5E9), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                }
                            }
                        }

                        notice?.let { n ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("ai_sheet_notice_banner"),
                            ) {
                                Text(n, color = Color(0xFFD97706), fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                            }
                        }

                        // Tab Switcher: Ringkasan | Linimasa (jika video/adegan ada) | Teknis & Teks
                        val tabs = buildList {
                            add(0 to "Ringkasan")
                            if (a.sceneTimeline.isNotEmpty()) add(1 to "Linimasa (${a.sceneTimeline.size})")
                            add(2 to "Teknis")
                        }
                        if (activeTab !in tabs.map { it.first }) activeTab = 0

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tabs.forEach { (tabId, label) ->
                                val selected = activeTab == tabId
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { activeTab = tabId }
                                        .testTag("ai_sheet_tab_$tabId"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) t.accent.copy(alpha = 0.2f) else t.palette.muted.copy(alpha = 0.08f),
                                    border = BorderStroke(1.dp, if (selected) t.accent else t.palette.muted.copy(alpha = 0.2f)),
                                ) {
                                    Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            color = if (selected) t.accent else t.palette.text,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        when (activeTab) {
                            0 -> {
                                Text(a.summary, color = t.palette.text, fontSize = 13.sp, lineHeight = 18.sp)
                                if (a.themeAndMood.isNotBlank()) InfoLine("Tema & Nuansa (Abstrak)", a.themeAndMood)
                                if (a.intentAndContext.isNotBlank()) InfoLine("Konteks & Tujuan", a.intentAndContext)
                                if (a.identityType.isNotBlank() && a.identityType != "none") {
                                    InfoLine("Identitas / Dokumen", a.identityType.uppercase() + if (a.isSensitiveDocument) " (Sensitif)" else "")
                                }
                                if (a.identityHighlights.isNotBlank()) InfoLine("Sorotan", a.identityHighlights)
                                if (a.peopleHint.isNotBlank()) InfoLine("Subjek / Orang", a.peopleHint)
                                InfoLine("Saran Nama File", a.suggestedFilename)
                                if (a.suggestedFolder.isNotBlank()) InfoLine("Saran Folder", a.suggestedFolder)
                                if (a.tags.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        a.tags.forEach { tag ->
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(t.palette.muted.copy(alpha = 0.14f))
                                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                            ) {
                                                Text("#$tag", color = t.palette.text, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            1 -> {
                                Text(
                                    text = if (onSeekToTimestamp != null) {
                                        "Ketuk stempel waktu untuk langsung melompat ke adegan video:"
                                    } else {
                                        "Urutan adegan video secara kronologis:"
                                    },
                                    color = t.palette.muted,
                                    fontSize = 11.5.sp,
                                )
                                a.sceneTimeline.forEachIndexed { idx, scene ->
                                    SceneTimelineCard(
                                        scene = scene,
                                        index = idx,
                                        canSeek = onSeekToTimestamp != null,
                                        onSeek = {
                                            onSeekToTimestamp?.invoke(scene.timestampMs)
                                            onDismiss()
                                        },
                                    )
                                }
                            }
                            2 -> {
                                InfoLine("Spesifikasi Teknis", a.technicalSpecs.ifBlank { "Tidak ada detail teknis tambahan." })
                                if (a.audioAndTranscript.isNotBlank()) InfoLine("Audio & Transkrip", a.audioAndTranscript)
                                if (a.visibleTextAndMetadata.isNotBlank()) InfoLine("Teks / Metadata Terbaca", a.visibleTextAndMetadata)
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = if (saved) "Tersimpan" else "Simpan Indeks",
                                icon = Icons.Rounded.Save,
                                tonal = saved,
                                modifier = Modifier.weight(1f).testTag("ai_sheet_save_index"),
                                onClick = {
                                    HybridAiCoordinator.saveAnalysisToIndex(itemKey, a)
                                    saved = true
                                    Toast.makeText(ctx, "Hasil AI disimpan ke indeks lokal", Toast.LENGTH_SHORT).show()
                                },
                            )
                            if (onApplyRename != null && a.suggestedFilename.isNotBlank() && a.suggestedFilename != fileName) {
                                PrimaryButton(
                                    text = "Ganti Nama",
                                    icon = Icons.Rounded.DriveFileRenameOutline,
                                    tonal = true,
                                    modifier = Modifier.weight(1f).testTag("ai_sheet_apply_rename"),
                                    onClick = {
                                        scope.launch {
                                            val res = onApplyRename(a.suggestedFilename)
                                            res.onSuccess {
                                                Toast.makeText(ctx, "Diganti ke ${a.suggestedFilename}", Toast.LENGTH_SHORT).show()
                                            }.onFailure { e ->
                                                Toast.makeText(ctx, e.message ?: "Gagal ganti nama", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        },
    )
}

@Composable
private fun SceneTimelineCard(
    scene: AiVideoScene,
    index: Int,
    canSeek: Boolean,
    onSeek: () -> Unit,
) {
    val t = Nx.tokens
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_scene_card_$index"),
        shape = RoundedCornerShape(14.dp),
        color = t.palette.muted.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, t.accent.copy(alpha = 0.25f)),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .then(if (canSeek) Modifier.clickable(onClick = onSeek) else Modifier)
                        .testTag("ai_scene_seek_$index"),
                    shape = RoundedCornerShape(12.dp),
                    color = t.accent.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, t.accent.copy(alpha = 0.55f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (canSeek) {
                            Icon(Icons.Rounded.PlayArrow, "Lompat ke ${scene.timestampLabel}", tint = t.accent, modifier = Modifier.size(16.dp))
                        }
                        Text(scene.timestampLabel, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                }
                Text(
                    text = scene.sceneTitle,
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            if (scene.visualAction.isNotBlank()) {
                Text(scene.visualAction, color = t.palette.text, fontSize = 12.sp, lineHeight = 16.5.sp)
            }
            if (scene.audioCue.isNotBlank()) {
                Text("Audio: ${scene.audioCue}", color = t.palette.muted, fontSize = 11.5.sp)
            }
            if (scene.objectsAndText.isNotBlank()) {
                Text("Objek/Teks: ${scene.objectsAndText}", color = t.palette.muted, fontSize = 11.5.sp)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, color = t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(value, color = t.palette.text, fontSize = 12.5.sp)
    }
}
