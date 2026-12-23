package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.nexoracloud.app.Graph
import com.nexoracloud.app.ai.AiCommandAction
import com.nexoracloud.app.ai.AiCommandExecutor
import com.nexoracloud.app.ai.AiCommandPlan
import com.nexoracloud.app.ai.GeminiAiService
import com.nexoracloud.app.ai.HybridAiCoordinator
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.IndexStats
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class AiChatEntry(
    val isUser: Boolean,
    val text: String,
    val model: String = "",
    val actions: List<AiCommandAction> = emptyList(),
    val executedResults: Map<Int, String> = emptyMap(),
    val isError: Boolean = false,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiHubScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onSearchQuery: (String) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val indexProgress by SmartGalleryIndexer.progress.collectAsState()
    val stats = remember(indexTick) { runCatching { Graph.indexDb.stats() }.getOrDefault(IndexStats()) }

    var commandInput by remember { mutableStateOf("") }
    var commandBusy by remember { mutableStateOf(false) }
    var streamingPreview by remember { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testError by remember { mutableStateOf(false) }
    var testingConnection by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<AiChatEntry>() }

    suspend fun runAction(entryIndex: Int, actionIndex: Int, action: AiCommandAction) {
        val outcome = AiCommandExecutor.execute(ctx, settings, action)
        if (entryIndex in history.indices) {
            val cur = history[entryIndex]
            val updated = cur.executedResults + (actionIndex to outcome.message)
            history[entryIndex] = cur.copy(executedResults = updated)
        }
        Toast.makeText(ctx, outcome.message, Toast.LENGTH_SHORT).show()
        outcome.navigateRoute?.let { onNavigateRoute(it) }
        outcome.searchQuery?.let { onSearchQuery(it) }
    }

    fun submitCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty() || commandBusy) return
        commandInput = ""
        history += AiChatEntry(isUser = true, text = cmd)
        commandBusy = true
        streamingPreview = ""
        scope.launch {
            try {
                val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(ctx, settings)
                val plan: AiCommandPlan = if (!cloudOk) {
                    if (settings.aiEngineMode == SettingsStore.AI_MODE_CLOUD) {
                        history += AiChatEntry(
                            isUser = false,
                            text = reason ?: "Cloud AI tidak tersedia.",
                            isError = true,
                        )
                        return@launch
                    }
                    AiCommandExecutor.planLocalCommand(cmd, ctx)
                } else {
                    val contextSummary = HybridAiCoordinator.buildContextSummary(ctx, settings)
                    GeminiAiService.planCommand(
                        userCommand = cmd,
                        appContextSummary = contextSummary,
                        onStreamText = { streamingPreview = "Merencanakan aksi… (${it.length} karakter)" },
                    )
                }

                val entryIdx = history.size
                history += AiChatEntry(
                    isUser = false,
                    text = plan.reply.ifBlank { "Perintah dipahami." },
                    model = plan.modelUsed,
                    actions = plan.actions,
                )

                // Jalankan otomatis aksi aman bila sakelar aktif
                if (settings.aiCommandAutoSafe) {
                    plan.actions.forEachIndexed { actIdx, act ->
                        if (!act.requiresConfirmation && act.type != "ANSWER_ONLY") {
                            runAction(entryIdx, actIdx, act)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                history += AiChatEntry(
                    isUser = false,
                    text = "Gagal menjalankan AI Cloud: ${e.localizedMessage ?: "Kesalahan tidak diketahui."}",
                    isError = true,
                )
            } finally {
                streamingPreview = ""
                commandBusy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(bottom = padding.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader("Pusat AI & Perintah", onBack = onBack)

        // --- 1. Asisten Perintah AI Eksekusi Nyata ---
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(22.dp), strong = true) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Asisten Perintah AI", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                        Text("Beri perintah bebas — AI langsung mengeksekusi aksi di Nexora", color = t.palette.muted, fontSize = 11.5.sp)
                    }
                }

                // Chip contoh cepat
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Cek statistik indeks",
                        "Aktifkan WakeLock 60 menit",
                        "Jalankan indeks wajah",
                        "Cari foto KTP",
                        "Rapikan Downloads",
                    ).forEach { hint ->
                        Box(
                            Modifier
                                .heightIn(min = 38.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.12f))
                                .clickable { submitCommand(hint) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(hint, color = t.accent, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.takeLast(6).forEachIndexed { offset, entry ->
                            val realIndex = (history.size - 6).coerceAtLeast(0) + offset
                            val bubbleColor = when {
                                entry.isUser -> t.accent.copy(alpha = 0.18f)
                                entry.isError -> Color(0xFFEF4444).copy(alpha = 0.14f)
                                else -> t.palette.surface.copy(alpha = 0.72f)
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bubbleColor)
                                    .padding(10.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = if (entry.isUser) "Anda: ${entry.text}" else entry.text,
                                        color = if (entry.isError) Color(0xFFDC2626) else t.palette.text,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        fontWeight = if (entry.isUser) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    if (entry.model.isNotBlank()) {
                                        Text(entry.model, color = t.palette.muted, fontSize = 10.sp)
                                    }
                                    if (entry.actions.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            entry.actions.forEachIndexed { actIdx, act ->
                                                val doneMsg = entry.executedResults[actIdx]
                                                if (doneMsg != null) {
                                                    Row(
                                                        Modifier
                                                            .clip(CircleShape)
                                                            .background(Color(0xFF16A34A).copy(alpha = 0.15f))
                                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF16A34A), modifier = Modifier.size(14.dp))
                                                        Text(act.label, color = Color(0xFF16A34A), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                } else if (act.type != "ANSWER_ONLY") {
                                                    Row(
                                                        Modifier
                                                            .heightIn(min = 40.dp)
                                                            .clip(CircleShape)
                                                            .background(t.accent)
                                                            .clickable { scope.launch { runAction(realIndex, actIdx, act) } }
                                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                                        Text(act.label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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

                if (commandBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = t.accent, strokeWidth = 2.dp)
                        Text(streamingPreview.ifBlank { "Memproses perintah…" }, color = t.palette.muted, fontSize = 12.sp)
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlassField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        label = "Tulis perintah apa saja…",
                        modifier = Modifier.weight(1f).testTag("ai_command_input"),
                    )
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (commandInput.isNotBlank() && !commandBusy) t.accent else t.palette.muted.copy(alpha = 0.25f))
                            .clickable(enabled = commandInput.isNotBlank() && !commandBusy) { submitCommand(commandInput) }
                            .testTag("ai_command_send"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Kirim perintah", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // --- 2. Pilihan Mesin AI & Sakelar Modular ---
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mesin AI", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Text(
                    "Lokal (ML Kit offline), Hibrida (lokal + Gemini), atau Cloud (Gemini penuh via Firebase AI Logic tanpa API key).",
                    color = t.palette.muted,
                    fontSize = 11.5.sp,
                )
                SegmentedChoiceRow(
                    options = listOf(
                        SettingsStore.AI_MODE_LOCAL to "Lokal",
                        SettingsStore.AI_MODE_HYBRID to "Hibrida",
                        SettingsStore.AI_MODE_CLOUD to "Cloud AI",
                    ),
                    selected = settings.aiEngineMode,
                    tagPrefix = "ai_engine_",
                    onSelect = { settings.setAiEngineMode(it) },
                )

                HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

                CategorySwitchRow("Deteksi & Kelompok Wajah", "Pengelompokan wajah lokal (ML Kit) yang bisa diberi nama", settings.aiFaceEnabled, "switch_ai_face") {
                    settings.put(SettingsStore.KEY_AI_FACE_ENABLED, it)
                }
                CategorySwitchRow("Bantuan Cloud untuk Wajah", "Kirim deskripsi kontekstual ke Gemini saat analisis foto", settings.aiFaceCloudAssist, "switch_ai_face_cloud", enabled = settings.aiCloudAllowed) {
                    settings.put(SettingsStore.KEY_AI_FACE_CLOUD_ASSIST, it)
                }
                CategorySwitchRow("Saran Nama File Cerdas", "Ubah nama file acak jadi rapi & deskriptif", settings.aiFilenameSuggest, "switch_ai_filename") {
                    settings.put(SettingsStore.KEY_AI_FILENAME_SUGGEST, it)
                }
                CategorySwitchRow("Identitas & Dokumen", "Kenali KTP, SIM, Paspor, struk, tiket & sertifikat", settings.aiIdentityEnabled, "switch_ai_identity") {
                    settings.put(SettingsStore.KEY_AI_IDENTITY_ENABLED, it)
                }
                CategorySwitchRow("Izinkan Dokumen Sensitif ke Cloud", "Bawaan mati demi privasi sebelum gambar KTP/SIM dikirim ke Gemini", settings.aiIdentityAllowCloud, "switch_ai_identity_cloud", enabled = settings.aiCloudAllowed && settings.aiIdentityEnabled) {
                    settings.put(SettingsStore.KEY_AI_IDENTITY_ALLOW_CLOUD, it)
                }
                CategorySwitchRow("Saran Folder & Tag Otomatis", "Rekomendasi folder/album & tag dwibahasa", settings.aiFolderSuggest, "switch_ai_folder") {
                    settings.put(SettingsStore.KEY_AI_FOLDER_SUGGEST, it)
                }
                CategorySwitchRow("Asisten Tanya Jawab Berkas", "Aktifkan tombol 'Tanya AI' di layar Pencarian", settings.aiAssistantEnabled, "switch_ai_assistant") {
                    settings.put(SettingsStore.KEY_AI_ASSISTANT_ENABLED, it)
                }
                CategorySwitchRow("Eksekusi Otomatis Perintah Aman", "Langsung jalankan cari, navigasi, indeks & WakeLock tanpa popup", settings.aiCommandAutoSafe, "switch_ai_auto_safe") {
                    settings.put(SettingsStore.KEY_AI_COMMAND_AUTO_SAFE, it)
                }
                CategorySwitchRow("Cloud AI Hanya saat WiFi", "Hemat kuota seluler untuk analisis Gemini", settings.aiWifiOnly, "switch_ai_wifi_only") {
                    settings.put(SettingsStore.KEY_AI_WIFI_ONLY, it)
                }

                HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))
                Text("Otoritas Nexora AI Live (Superuser)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)

                CategorySwitchRow("Suara Balasan AI Live (TTS)", "Bacakan jawaban AI dengan suara saat mode Live atau VN", settings.aiVoiceTts, "switch_ai_voice_tts") {
                    settings.put(SettingsStore.KEY_AI_VOICE_TTS, it)
                }
                CategorySwitchRow("Konfirmasi Hapus & Edit", "Selalu minta konfirmasi [YA] / [BATAL] sebelum menghapus atau mengubah media", settings.aiConfirmSensitive, "switch_ai_confirm_sensitive") {
                    settings.put(SettingsStore.KEY_AI_CONFIRM_SENSITIVE, it)
                }
                CategorySwitchRow("Bypass Perintah Langsung", "Eksekusi perintah hapus/ubah langsung saat diperintah eksplisit (tetap dukung Undo)", settings.aiBypassDirect, "switch_ai_bypass_direct") {
                    settings.put(SettingsStore.KEY_AI_BYPASS_DIRECT, it)
                }
                CategorySwitchRow("Otoritas Setelan Aplikasi", "Izinkan AI mengubah tema, mode, dan WakeLock via suara/teks", settings.aiAuthAppSettings, "switch_ai_auth_settings") {
                    settings.put(SettingsStore.KEY_AI_AUTH_APP_SETTINGS, it)
                }
                CategorySwitchRow("Kendali Media & File Sistem", "Izinkan AI mengelola berkas, duplikat, brankas, dan folder", settings.aiAuthMediaFs, "switch_ai_auth_media") {
                    settings.put(SettingsStore.KEY_AI_AUTH_MEDIA_FS, it)
                }
            }
        }

        // --- 3. Statistik Indeks & Diagnostik Koneksi ---
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Statistik Indeks Lokal", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatPill("Berkas", stats.totalIndexed.toString())
                    StatPill("Terindeks AI", stats.aiIndexedCount.toString())
                    StatPill("Wajah", stats.faceClusterCount.toString())
                    StatPill("Identitas", stats.identityCount.toString())
                    StatPill("Lokasi", stats.locationCount.toString())
                    StatPill("Tag", stats.tagCount.toString())
                }
                if (indexProgress.running) {
                    Text("Mengindeks: ${indexProgress.processed}/${indexProgress.total} • ${indexProgress.currentLabel}", color = t.accent, fontSize = 11.5.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Indeks Lokal",
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.weight(1f).testTag("ai_run_local_index"),
                        onClick = {
                            settings.put("smart_gallery_ai_indexing", true)
                            com.nexoracloud.app.data.FeatureSwitches.syncFrom(settings)
                            SmartGalleryIndexer.schedule(ctx, settings, immediate = true)
                            Toast.makeText(ctx, "Indeks AI lokal dimulai", Toast.LENGTH_SHORT).show()
                        },
                    )
                    PrimaryButton(
                        text = if (testingConnection) "Menguji…" else "Tes Gemini",
                        tonal = true,
                        icon = Icons.Rounded.AutoAwesome,
                        modifier = Modifier.weight(1f).testTag("ai_test_gemini"),
                        onClick = {
                            if (testingConnection) return@PrimaryButton
                            testingConnection = true
                            testStatus = null
                            testError = false
                            scope.launch {
                                try {
                                    val msg = GeminiAiService.testConnection()
                                    testStatus = msg
                                    testError = false
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    testStatus = e.localizedMessage ?: "Gagal terhubung ke Gemini."
                                    testError = true
                                } finally {
                                    testingConnection = false
                                }
                            }
                        },
                    )
                }
                testStatus?.let { msg ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background((if (testError) Color(0xFFEF4444) else Color(0xFF16A34A)).copy(alpha = 0.14f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            if (testError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            null,
                            tint = if (testError) Color(0xFFDC2626) else Color(0xFF16A34A),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            msg,
                            color = if (testError) Color(0xFFDC2626) else t.palette.text,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }

        // --- 4. Wake Lock 3-Mode Terpadu ---
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(22.dp)) {
            WakeLockSettingsSection(settings = settings, modifier = Modifier.padding(14.dp))
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    val t = Nx.tokens
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(t.accent.copy(alpha = 0.1f))
            .border(1.dp, t.accent.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(value, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        Text(label, color = t.palette.muted, fontSize = 10.5.sp)
    }
}
