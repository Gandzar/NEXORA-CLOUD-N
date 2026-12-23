package com.nexoracloud.app.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiMediaAnalysis
import com.nexoracloud.app.ai.AiResult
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
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var streamHint by remember { mutableStateOf("Menyiapkan analisis AI…") }
    var result by remember { mutableStateOf<AiMediaAnalysis?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    fun runAnalysis(forceLocal: Boolean = false, bypassSensitive: Boolean = false) {
        loading = true
        errorMsg = null
        notice = null
        streamHint = if (forceLocal) "Membaca indeks lokal…" else "Menganalisis dengan AI…"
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
                onStreamProgress = { raw -> streamHint = "Menerima data (${raw.length} karakter)…" },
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
                Text("Analisis AI", fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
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
                    PrimaryButton(
                        text = "Lanjut dengan AI Lokal (ML Kit)",
                        tonal = true,
                        modifier = Modifier.fillMaxWidth().testTag("ai_sheet_fallback_local"),
                        onClick = { runAnalysis(forceLocal = true) },
                    )
                } else {
                    result?.let { a ->
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(a.sourceEngine, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        notice?.let { n ->
                            Text(n, color = Color(0xFFD97706), fontSize = 11.5.sp)
                        }
                        Text(a.summary, color = t.palette.text, fontSize = 13.sp, lineHeight = 18.sp)

                        if (a.identityType.isNotBlank() && a.identityType != "none") {
                            InfoLine("Identitas / Dokumen", a.identityType.uppercase() + if (a.isSensitiveDocument) " (Sensitif)" else "")
                        }
                        if (a.identityHighlights.isNotBlank()) {
                            InfoLine("Sorotan", a.identityHighlights)
                        }
                        if (a.peopleHint.isNotBlank()) {
                            InfoLine("Wajah / Orang", a.peopleHint)
                        }
                        InfoLine("Saran Nama File", a.suggestedFilename)
                        if (a.suggestedFolder.isNotBlank()) {
                            InfoLine("Saran Folder", a.suggestedFolder)
                        }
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
private fun InfoLine(label: String, value: String) {
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, color = t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(value, color = t.palette.text, fontSize = 12.5.sp)
    }
}
