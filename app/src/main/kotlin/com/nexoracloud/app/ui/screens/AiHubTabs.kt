package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiCommandAction
import com.nexoracloud.app.ai.FirebaseConfigStatus
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.IndexStats
import com.nexoracloud.app.data.index.SmartIndexProgress
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx

internal enum class AiHubTab(val id: String, val label: String) {
    ASSISTANT(SettingsStore.AI_HUB_TAB_ASSISTANT, "Asisten"),
    SWITCHES(SettingsStore.AI_HUB_TAB_SWITCHES, "Sakelar"),
    STATS(SettingsStore.AI_HUB_TAB_STATS, "Statistik"),
    POWER(SettingsStore.AI_HUB_TAB_POWER, "Daya"),
    ;

    companion object {
        fun fromId(id: String, showPowerTab: Boolean): AiHubTab {
            val match = entries.firstOrNull { it.id == id } ?: ASSISTANT
            return if (match == POWER && !showPowerTab) ASSISTANT else match
        }
    }
}

internal data class AiChatEntry(
    val isUser: Boolean,
    val text: String,
    val model: String = "",
    val actions: List<AiCommandAction> = emptyList(),
    val executedResults: Map<Int, String> = emptyMap(),
    val isError: Boolean = false,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiHubAssistantTab(
    settings: SettingsStore,
    fbStatus: FirebaseConfigStatus,
    history: List<AiChatEntry>,
    commandInput: String,
    commandBusy: Boolean,
    streamingPreview: String,
    onCommandInputChange: (String) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRunAction: (Int, Int, AiCommandAction) -> Unit,
    onOpenAiLive: (() -> Unit)?,
) {
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Kartu ringkasan + pintasan ke Nexora AI Live
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent, modifier = Modifier.size(22.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Asisten Perintah AI",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.5.sp,
                        )
                        Text(
                            text = if (settings.aiCloudAllowed && !fbStatus.isPlaceholder) {
                                "Siap mengeksekusi perintah lokal & Gemini Cloud."
                            } else {
                                "Berjalan cepat dengan mesin lokal ML Kit (offline)."
                            },
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                        )
                    }
                    if (history.isNotEmpty()) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onClearHistory() }
                                .testTag("ai_hub_clear_history"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, "Bersihkan riwayat", tint = t.palette.muted, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                if (onOpenAiLive != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(t.accent.copy(alpha = 0.14f))
                            .border(1.dp, t.accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .clickable { onOpenAiLive() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("ai_hub_open_live"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = t.accent, modifier = Modifier.size(20.dp))
                        Text(
                            "Buka Nexora AI Live (Suara & Lampiran Multimodal)",
                            color = t.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (settings.aiHubShowChips) {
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
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable { onSubmitCommand(hint) }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.12f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        hint,
                                        color = t.accent,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.takeLast(8).forEachIndexed { offset, entry ->
                            val realIndex = (history.size - 8).coerceAtLeast(0) + offset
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
                                    .padding(11.dp),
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
                                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF16A34A), modifier = Modifier.size(14.dp))
                                                        Text(act.label, color = Color(0xFF16A34A), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                } else if (act.type != "ANSWER_ONLY") {
                                                    Row(
                                                        Modifier
                                                            .heightIn(min = 48.dp)
                                                            .clip(CircleShape)
                                                            .background(t.accent)
                                                            .clickable { onRunAction(realIndex, actIdx, act) }
                                                            .padding(horizontal = 14.dp, vertical = 8.dp),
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
                } else {
                    Text(
                        "Ketik perintah seperti \"Cari foto KTP\", \"Cek statistik indeks\", atau \"Rapikan Downloads\".",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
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
                        onValueChange = onCommandInputChange,
                        label = "Tulis perintah apa saja…",
                        modifier = Modifier.weight(1f).testTag("ai_command_input"),
                    )
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (commandInput.isNotBlank() && !commandBusy) t.accent else t.palette.muted.copy(alpha = 0.25f))
                            .clickable(enabled = commandInput.isNotBlank() && !commandBusy) { onSubmitCommand(commandInput) }
                            .testTag("ai_command_send"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Kirim perintah", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        com.nexoracloud.app.ui.ai.NexoraEnginePanel(settings = settings)
    }
}

@Composable
internal fun AiHubSwitchesTab(
    settings: SettingsStore,
    fbStatus: FirebaseConfigStatus,
    expandedMedia: Boolean,
    expandedBehavior: Boolean,
    expandedAuthority: Boolean,
    onToggleMedia: () -> Unit,
    onToggleBehavior: () -> Unit,
    onToggleAuthority: () -> Unit,
    onOpenStatsTab: () -> Unit,
) {
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Pemilih Mesin AI
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mesin AI", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Text(
                    "Lokal (ML Kit offline), Hibrida (lokal + Gemini), atau Cloud (Gemini via Firebase AI Logic tanpa API key).",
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
                if (settings.aiCloudAllowed && fbStatus.isPlaceholder) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                            .clickable { onOpenStatsTab() }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
                        Text(
                            "APK ini memakai config Firebase placeholder CI. Ketuk untuk lihat diagnostik.",
                            color = t.palette.text,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Grup 1: Pengenalan & Pengaturan Media
        val mediaActive = listOf(
            settings.aiFaceEnabled,
            settings.aiFaceCloudAssist && settings.aiCloudAllowed,
            settings.aiFilenameSuggest,
            settings.aiIdentityEnabled,
            settings.aiIdentityAllowCloud && settings.aiCloudAllowed && settings.aiIdentityEnabled,
            settings.aiFolderSuggest,
        ).count { it }
        CollapsibleSwitchCard(
            icon = Icons.Rounded.SmartToy,
            title = "Pengenalan & Media",
            subtitle = "Wajah, dokumen, saran nama file & folder",
            badgeText = "$mediaActive/6 aktif",
            expanded = expandedMedia,
            tag = "ai_group_media",
            onToggle = onToggleMedia,
        ) {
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
        }

        // Grup 2: Perilaku Asisten & Jaringan
        val behaviorActive = listOf(
            settings.aiAssistantEnabled,
            settings.aiCommandAutoSafe,
            settings.aiWifiOnly,
        ).count { it }
        CollapsibleSwitchCard(
            icon = Icons.Rounded.Tune,
            title = "Asisten & Jaringan",
            subtitle = "Tanya jawab, eksekusi aman & hemat kuota",
            badgeText = "$behaviorActive/3 aktif",
            expanded = expandedBehavior,
            tag = "ai_group_behavior",
            onToggle = onToggleBehavior,
        ) {
            CategorySwitchRow("Asisten Tanya Jawab Berkas", "Aktifkan tombol 'Tanya AI' di layar Pencarian", settings.aiAssistantEnabled, "switch_ai_assistant") {
                settings.put(SettingsStore.KEY_AI_ASSISTANT_ENABLED, it)
            }
            CategorySwitchRow("Eksekusi Otomatis Perintah Aman", "Langsung jalankan cari, navigasi, indeks & WakeLock tanpa popup", settings.aiCommandAutoSafe, "switch_ai_auto_safe") {
                settings.put(SettingsStore.KEY_AI_COMMAND_AUTO_SAFE, it)
            }
            CategorySwitchRow("Cloud AI Hanya saat WiFi", "Hemat kuota seluler untuk analisis Gemini", settings.aiWifiOnly, "switch_ai_wifi_only") {
                settings.put(SettingsStore.KEY_AI_WIFI_ONLY, it)
            }
        }

        // Grup 3: Otoritas Superuser AI Live
        val authActive = listOf(
            settings.aiVoiceTts,
            settings.aiConfirmSensitive,
            settings.aiBypassDirect,
            settings.aiAuthAppSettings,
            settings.aiAuthMediaFs,
        ).count { it }
        CollapsibleSwitchCard(
            icon = Icons.Rounded.Security,
            title = "Otoritas AI Live (Superuser)",
            subtitle = "Suara TTS, konfirmasi hapus & kendali setelan",
            badgeText = "$authActive/5 aktif",
            expanded = expandedAuthority,
            tag = "ai_group_authority",
            onToggle = onToggleAuthority,
        ) {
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
}

@Composable
internal fun AiHubStatsTab(
    settings: SettingsStore,
    fbStatus: FirebaseConfigStatus,
    stats: IndexStats,
    indexProgress: SmartIndexProgress,
    testingConnection: Boolean,
    testStatus: String?,
    testError: Boolean,
    onRunLocalIndex: () -> Unit,
    onTestGemini: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    var showApiKeyDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Kartu Kesehatan Konfigurasi Firebase
        val healthColor = when {
            fbStatus.isPlaceholder -> Color(0xFFD97706)
            fbStatus.isReady -> Color(0xFF16A34A)
            else -> Color(0xFFDC2626)
        }
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (fbStatus.isPlaceholder) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                        null,
                        tint = healthColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Status Firebase & Gemini",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                        )
                        Text(
                            "Proyek: ${fbStatus.projectId}",
                            color = t.palette.muted,
                            fontSize = 11.sp,
                        )
                    }
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(healthColor.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            when {
                                fbStatus.usingManualKey -> "API Key Manual"
                                fbStatus.isPlaceholder -> "Placeholder CI"
                                else -> "Aktif"
                            },
                            color = healthColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                        )
                    }
                }
                Text(
                    fbStatus.summaryMessage,
                    color = t.palette.muted,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                )
                if (fbStatus.isPlaceholder && settings.aiEngineMode != SettingsStore.AI_MODE_LOCAL) {
                    PrimaryButton(
                        text = "Gunakan Mode Lokal (ML Kit)",
                        icon = Icons.Rounded.SmartToy,
                        modifier = Modifier.fillMaxWidth().testTag("ai_switch_local_from_health"),
                        onClick = {
                            settings.setAiEngineMode(SettingsStore.AI_MODE_LOCAL)
                            Toast.makeText(ctx, "Beralih ke Mode Lokal (ML Kit offline)", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }

        // Grid 3x2 Statistik Indeks Lokal simetris
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Statistik Indeks Lokal", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatGridTile("Berkas", stats.totalIndexed.toString(), Modifier.weight(1f))
                    StatGridTile("Terindeks AI", stats.aiIndexedCount.toString(), Modifier.weight(1f))
                    StatGridTile("Wajah", stats.faceClusterCount.toString(), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatGridTile("Identitas", stats.identityCount.toString(), Modifier.weight(1f))
                    StatGridTile("Lokasi", stats.locationCount.toString(), Modifier.weight(1f))
                    StatGridTile("Tag", stats.tagCount.toString(), Modifier.weight(1f))
                }

                if (indexProgress.running) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val frac = if (indexProgress.total > 0) {
                            (indexProgress.processed.toFloat() / indexProgress.total.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().clip(CircleShape),
                            color = t.accent,
                            trackColor = t.accent.copy(alpha = 0.16f),
                        )
                        Text(
                            "Mengindeks: ${indexProgress.processed}/${indexProgress.total} • ${indexProgress.currentLabel}",
                            color = t.accent,
                            fontSize = 11.5.sp,
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Indeks Lokal",
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.weight(1f).testTag("ai_run_local_index"),
                        onClick = onRunLocalIndex,
                    )
                    PrimaryButton(
                        text = if (testingConnection) "Menguji…" else "Tes Gemini",
                        tonal = true,
                        icon = Icons.Rounded.AutoAwesome,
                        modifier = Modifier.weight(1f).testTag("ai_test_gemini"),
                        onClick = onTestGemini,
                    )
                }

                PrimaryButton(
                    text = if (settings.aiCustomGeminiApiKey.isNotBlank()) "Kelola API Key Manual" else "Perbaiki / Atur API Key Gemini",
                    tonal = true,
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.fillMaxWidth().testTag("ai_hub_fix_apikey_btn"),
                    onClick = { showApiKeyDialog = true },
                )

                testStatus?.let { msg ->
                    val statusTint = when {
                        testError && fbStatus.isPlaceholder -> Color(0xFFD97706)
                        testError -> Color(0xFFDC2626)
                        else -> Color(0xFF16A34A)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(statusTint.copy(alpha = 0.14f))
                            .padding(11.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            when {
                                testError && fbStatus.isPlaceholder -> Icons.Rounded.WarningAmber
                                testError -> Icons.Rounded.ErrorOutline
                                else -> Icons.Rounded.CheckCircle
                            },
                            null,
                            tint = statusTint,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            msg,
                            color = if (testError) statusTint else t.palette.text,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
    }

    if (showApiKeyDialog) {
        com.nexoracloud.app.ui.ai.NexoraApiKeyDialog(
            settings = settings,
            onDismiss = { showApiKeyDialog = false },
            onSaved = { msg ->
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            },
        )
    }
}

@Composable
internal fun AiHubPowerTab(settings: SettingsStore) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
        WakeLockSettingsSection(
            settings = settings,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
private fun CollapsibleSwitchCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = Nx.tokens
    val arrowRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "accordion_arrow")
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .clickable { onToggle() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = t.accent, modifier = Modifier.size(19.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text(subtitle, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(badgeText, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup bagian" else "Buka bagian",
                    tint = t.palette.muted,
                    modifier = Modifier.size(22.dp).rotate(arrowRotation),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun StatGridTile(label: String, value: String, modifier: Modifier = Modifier) {
    val t = Nx.tokens
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(t.accent.copy(alpha = 0.09f))
            .border(1.dp, t.accent.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(value, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1)
        Text(label, color = t.palette.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
