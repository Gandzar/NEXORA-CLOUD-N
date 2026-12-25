package com.nexoracloud.app.ui.ai

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.core.content.ContextCompat
import com.nexoracloud.app.ai.NexoraEngineBridge
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.engine.ActionPreview
import com.nexoracloud.engine.CloudFileRef
import com.nexoracloud.engine.EngineDiagnostics
import com.nexoracloud.engine.EngineProgress
import com.nexoracloud.engine.FaceCluster
import com.nexoracloud.engine.NexoraVoiceEngine
import com.nexoracloud.engine.VoiceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexoraEnginePanel(settings: SettingsStore) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember(ctx) { NexoraEngineBridge.get(ctx, settings) }

    var commandText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<EngineProgress?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var uiError by remember { mutableStateOf<EngineDiagnostics.UiError?>(null) }
    var lastUndoToken by remember { mutableStateOf<String?>(null) }

    var knownPeople by remember { mutableStateOf(engine.persons.knownPeopleDetailed()) }
    var clusters by remember { mutableStateOf<List<FaceCluster>>(emptyList()) }
    var cloudResults by remember { mutableStateOf<List<CloudFileRef>>(emptyList()) }
    val connectedClouds = engine.cloud.connectedProviders()

    // Preview confirmation gate
    var pendingPreview by remember { mutableStateOf<ActionPreview?>(null) }
    var previewDeferred by remember { mutableStateOf<CompletableDeferred<Set<Long>?>?>(null) }

    // Enroll person & label cluster dialogs
    var enrollNameDraft by remember { mutableStateOf("") }
    var enrollPromptMsg by remember { mutableStateOf<String?>(null) }
    var showEnrollDialog by remember { mutableStateOf(false) }
    var pendingEnrollName by remember { mutableStateOf("") }
    var labelTargetCluster by remember { mutableStateOf<FaceCluster?>(null) }
    var labelNameDraft by remember { mutableStateOf("") }

    // Voice engine state (com.nexoracloud.engine.NexoraVoiceEngine — error codes 1..15)
    var voiceState by remember { mutableStateOf<VoiceState>(VoiceState.Idle) }
    var runCommandRef by remember { mutableStateOf<(String) -> Unit>({}) }

    val voiceEngine = remember(ctx) {
        NexoraVoiceEngine(
            context = ctx,
            onState = { st ->
                voiceState = st
                when (st) {
                    is VoiceState.ERROR -> {
                        uiError = EngineDiagnostics.fromVoiceCode(st.code)
                    }
                    is VoiceState.RESULT -> {
                        commandText = st.text
                        uiError = null
                        runCommandRef(st.text)
                    }
                    else -> Unit
                }
            },
        )
    }
    DisposableEffect(voiceEngine) {
        onDispose { voiceEngine.release() }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            uiError = null
            voiceEngine.start()
        } else {
            uiError = EngineDiagnostics.fromVoiceCode(9)
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val ok = res.resultCode == android.app.Activity.RESULT_OK
        Toast.makeText(
            ctx,
            if (ok) "Persetujuan sistem diberikan. Tindakan selesai." else "Dibatalkan oleh pengguna.",
            Toast.LENGTH_SHORT,
        ).show()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        val name = pendingEnrollName.trim()
        if (uri == null || name.isBlank()) return@rememberLauncherForActivityResult
        busy = true
        uiError = null
        scope.launch {
            try {
                val res = engine.ai.enrollPerson(name, uri)
                res.fold(
                    onSuccess = { msg ->
                        statusMessage = msg
                        knownPeople = engine.persons.knownPeopleDetailed()
                    },
                    onFailure = { err -> uiError = EngineDiagnostics.from(err) },
                )
            } finally {
                busy = false
                pendingEnrollName = ""
            }
        }
    }

    fun executeCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty() || busy) return
        commandText = ""
        busy = true
        uiError = null
        statusMessage = null
        progress = EngineProgress("Merencanakan…", 0, 0, cmd.take(40))
        scope.launch {
            try {
                val result = engine.ai.runCommand(
                    command = cmd,
                    autoConfirm = false,
                    onProgress = { p -> progress = p },
                    onPreview = { prev ->
                        val def = CompletableDeferred<Set<Long>?>()
                        pendingPreview = prev
                        previewDeferred = def
                        val decision = def.await()
                        pendingPreview = null
                        previewDeferred = null
                        decision
                    },
                    onNeedPersonPhoto = { name, msg ->
                        enrollNameDraft = name
                        enrollPromptMsg = msg
                        showEnrollDialog = true
                    },
                )
                result.fold(
                    onSuccess = { outcomes ->
                        val last = outcomes.lastOrNull()
                        if (last != null) {
                            statusMessage = outcomes.joinToString("\n") { it.message }.ifBlank { "Selesai." }
                            last.undoToken?.let { lastUndoToken = it }
                            if (last.unknownFaceClusters.isNotEmpty()) {
                                clusters = last.unknownFaceClusters
                            }
                            if (last.cloudFiles.isNotEmpty()) {
                                cloudResults = last.cloudFiles
                            }
                            last.consent?.let { pi ->
                                consentLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                            }
                            if (last.needPersonPhoto != null && !showEnrollDialog) {
                                enrollNameDraft = last.needPersonPhoto
                                enrollPromptMsg = last.message
                                showEnrollDialog = true
                            }
                        } else {
                            statusMessage = "Dibatalkan pengguna."
                        }
                        knownPeople = engine.persons.knownPeopleDetailed()
                    },
                    onFailure = { err ->
                        uiError = EngineDiagnostics.from(err)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                uiError = EngineDiagnostics.from(t)
            } finally {
                progress = null
                busy = false
            }
        }
    }
    runCommandRef = ::executeCommand

    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent, modifier = Modifier.size(21.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Nexora Engine (Visual, Wajah & Cloud)",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                    )
                    Text(
                        "Multi-langkah • Anti-ERROR_CLIENT suara • Kode diagnostik 1–15 & 100+",
                        color = t.palette.muted,
                        fontSize = 11.sp,
                        maxLines = 2,
                    )
                }
                if (lastUndoToken != null) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) { executeCommand("undo") }
                            .testTag("engine_undo_btn"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, "Undo aksi terakhir", tint = t.accent, modifier = Modifier.size(21.dp))
                    }
                }
            }

            // Connected Cloud Providers strip
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (connectedClouds.isEmpty()) {
                    Text(
                        "Cloud terhubung: belum ada (atur di tab Cloud / Pengaturan)",
                        color = t.palette.muted,
                        fontSize = 11.sp,
                    )
                } else {
                    connectedClouds.forEach { p ->
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Color(0xFF16A34A).copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.CloudDone, null, tint = Color(0xFF16A34A), modifier = Modifier.size(13.dp))
                            Text(p.label, color = Color(0xFF16A34A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Quick chips
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "Scan wajah",
                    "Ringkas galeri",
                    "Cari duplikat",
                    "Foto buram",
                    "List file di drive",
                ).forEach { chip ->
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) { executeCommand(chip) }
                            .padding(vertical = 4.dp)
                            .testTag("engine_chip_${chip.lowercase().replace(' ', '_')}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(chip, color = t.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }

            // Voice status banner
            if (voiceState is VoiceState.LISTENING || voiceState is VoiceState.PROCESSING || voiceState is VoiceState.Partial) {
                val txt = when (val st = voiceState) {
                    VoiceState.LISTENING -> "Mendengarkan… bicara sekarang"
                    VoiceState.PROCESSING -> "Memproses suara…"
                    is VoiceState.Partial -> "Terdengar: ${st.text}"
                    else -> ""
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = t.accent, strokeWidth = 2.dp)
                    Text(txt, color = t.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Progress bar
            progress?.let { p ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${p.phase}${if (p.total > 0) " (${p.current}/${p.total})" else ""} ${p.detail}".trim(),
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (p.total > 0) {
                        LinearProgressIndicator(
                            progress = { p.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = t.accent,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = t.accent)
                    }
                }
            }

            // Structured EngineDiagnostics Error banner
            uiError?.let { err ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.13f))
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "[#${err.code}] ${err.title}",
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                        Text(err.detail, color = t.palette.text, fontSize = 11.5.sp)
                        if (err.hint.isNotBlank()) {
                            Text("Saran: ${err.hint}", color = t.palette.muted, fontSize = 11.sp)
                        }
                    }
                }
            }

            // Status result banner
            statusMessage?.let { msg ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(t.palette.surface.copy(alpha = 0.72f))
                        .padding(10.dp),
                ) {
                    Text(msg, color = t.palette.text, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }

            // Command input + Mic + Send
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    label = "Perintah Engine (mis. hapus semua kecuali Alia)…",
                    modifier = Modifier.weight(1f).testTag("engine_command_input"),
                )
                val isListening = voiceState is VoiceState.LISTENING
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isListening) Color(0xFFDC2626) else t.accent.copy(alpha = 0.16f))
                        .clickable {
                            if (isListening) {
                                voiceEngine.stop()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    ctx, Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    uiError = null
                                    voiceEngine.start()
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        }
                        .testTag("engine_voice_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) "Hentikan suara" else "Perintah suara",
                        tint = if (isListening) Color.White else t.accent,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (commandText.isNotBlank() && !busy) t.accent else t.palette.muted.copy(alpha = 0.25f))
                        .clickable(enabled = commandText.isNotBlank() && !busy) { executeCommand(commandText) }
                        .testTag("engine_command_send"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Jalankan perintah engine", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            // Face Identity & Known People
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Face, null, tint = t.accent, modifier = Modifier.size(18.dp))
                        Text(
                            "Orang Dikenal (${knownPeople.size})",
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) {
                                enrollPromptMsg = "Masukkan nama lalu pilih foto wajah yang jelas."
                                enrollNameDraft = ""
                                showEnrollDialog = true
                            }
                            .padding(horizontal = 10.dp)
                            .testTag("engine_enroll_person_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, null, tint = t.accent, modifier = Modifier.size(16.dp))
                        Text("Daftarkan", color = t.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (knownPeople.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        knownPeople.forEach { (name, refs) ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text("$name ($refs ref)", color = t.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Unknown Face Clusters strip (after scan wajah)
            if (clusters.isNotEmpty()) {
                Text(
                    "Klaster Wajah Belum Bernama (${clusters.size})",
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    clusters.forEach { cl ->
                        FaceClusterCard(
                            cluster = cl,
                            onClick = {
                                labelTargetCluster = cl
                                labelNameDraft = ""
                            },
                        )
                    }
                }
            }

            // Cloud file results preview
            if (cloudResults.isNotEmpty()) {
                Text(
                    "Hasil Cloud (${cloudResults.size} file)",
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    cloudResults.take(8).forEach { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(t.palette.surface.copy(alpha = 0.6f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(f.name, color = t.palette.text, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${f.provider} • ${f.sizeBytes / 1024} KB", color = t.palette.muted, fontSize = 10.5.sp)
                        }
                    }
                }
            }
        }
    }

    // Dialog: Preview confirmation before destructive action
    pendingPreview?.let { prev ->
        AlertDialog(
            onDismissRequest = { previewDeferred?.complete(null) },
            title = { Text("Konfirmasi ${prev.task.type.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${prev.count} file (${prev.bytes / 1_000_000} MB) akan diproses.")
                    if (prev.reason.isNotBlank()) Text("Alasan: ${prev.reason}", fontSize = 12.sp)
                    if (prev.protected.isNotEmpty()) {
                        Text(
                            "Dilindungi: ${prev.protected.size} file (${prev.protected.values.distinct().joinToString()})",
                            color = Color(0xFF16A34A),
                            fontSize = 12.sp,
                        )
                    }
                    if (prev.skipped > 0) {
                        Text("Dilewati: ${prev.skipped} file tidak terbaca/sensitif.", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = "Lanjutkan (${prev.count})",
                    onClick = { previewDeferred?.complete(prev.files.map { it.id }.toSet()) },
                    modifier = Modifier.testTag("engine_preview_confirm"),
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { previewDeferred?.complete(null) },
                    modifier = Modifier.testTag("engine_preview_cancel"),
                ) {
                    Text("Batal")
                }
            },
        )
    }

    // Dialog: Enroll person photo (PickVisualMedia zero-permission)
    if (showEnrollDialog) {
        AlertDialog(
            onDismissRequest = { showEnrollDialog = false },
            title = { Text("Daftarkan Wajah Referensi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        enrollPromptMsg ?: "Masukkan nama lalu pilih foto wajah yang jelas.",
                        fontSize = 12.5.sp,
                    )
                    GlassField(
                        value = enrollNameDraft,
                        onValueChange = { enrollNameDraft = it },
                        label = "Nama orang (mis. Alia)",
                        modifier = Modifier.fillMaxWidth().testTag("engine_enroll_name_input"),
                    )
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = "Pilih Foto",
                    enabled = enrollNameDraft.isNotBlank(),
                    onClick = {
                        pendingEnrollName = enrollNameDraft.trim()
                        showEnrollDialog = false
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    modifier = Modifier.testTag("engine_enroll_pick_btn"),
                )
            },
            dismissButton = {
                TextButton(onClick = { showEnrollDialog = false }) { Text("Batal") }
            },
        )
    }

    // Dialog: Label unknown face cluster
    labelTargetCluster?.let { cl ->
        AlertDialog(
            onDismissRequest = { labelTargetCluster = null },
            title = { Text("Beri Nama Klaster Wajah") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Klaster ${cl.id} (${cl.faceCount} foto).", fontSize = 12.sp)
                    GlassField(
                        value = labelNameDraft,
                        onValueChange = { labelNameDraft = it },
                        label = "Nama (mis. Budi)",
                        modifier = Modifier.fillMaxWidth().testTag("engine_label_cluster_input"),
                    )
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = "Simpan",
                    enabled = labelNameDraft.isNotBlank() && !busy,
                    onClick = {
                        val name = labelNameDraft.trim()
                        labelTargetCluster = null
                        busy = true
                        scope.launch {
                            try {
                                val res = engine.ai.labelFaceCluster(cl.id, name)
                                res.fold(
                                    onSuccess = { msg ->
                                        statusMessage = msg
                                        knownPeople = engine.persons.knownPeopleDetailed()
                                        clusters = clusters.filterNot { it.id == cl.id }
                                    },
                                    onFailure = { err -> uiError = EngineDiagnostics.from(err) },
                                )
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("engine_label_cluster_save"),
                )
            },
            dismissButton = {
                TextButton(onClick = { labelTargetCluster = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun FaceClusterCard(
    cluster: FaceCluster,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    var bmp by remember(cluster.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(cluster.id) {
        val uri = cluster.sampleUris.firstOrNull() ?: return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                val p = uri.path
                if (p != null) BitmapFactory.decodeFile(p) else null
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(t.palette.surface.copy(alpha = 0.75f))
            .border(1.dp, t.accent.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag("engine_cluster_${cluster.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(t.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            val loaded = bmp
            if (loaded != null) {
                Image(
                    bitmap = loaded.asImageBitmap(),
                    contentDescription = "Klaster wajah ${cluster.id}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp),
                )
            } else {
                Icon(Icons.Rounded.Face, null, tint = t.accent, modifier = Modifier.size(28.dp))
            }
        }
        Text("${cluster.faceCount} foto", color = t.palette.text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
        Text("Beri Nama", color = t.accent, fontSize = 10.sp)
    }
}
