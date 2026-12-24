package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiHubCustomizeSheet(
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onLayoutChanged: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = t.palette.surface,
        contentColor = t.palette.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Tune, null, tint = t.accent, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Kustomisasi Pusat AI",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                    )
                    Text(
                        "Atur tab awal dan bagian yang ingin ditampilkan agar layar tetap ringkas.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Tab awal saat membuka Pusat AI",
                    color = t.palette.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                val tabOptions = buildList {
                    add(SettingsStore.AI_HUB_TAB_ASSISTANT to "Asisten")
                    add(SettingsStore.AI_HUB_TAB_SWITCHES to "Sakelar")
                    add(SettingsStore.AI_HUB_TAB_STATS to "Statistik")
                    if (settings.aiHubShowPowerTab) {
                        add(SettingsStore.AI_HUB_TAB_POWER to "Daya")
                    }
                }
                SegmentedChoiceRow(
                    options = tabOptions,
                    selected = if (!settings.aiHubShowPowerTab && settings.aiHubDefaultTab == SettingsStore.AI_HUB_TAB_POWER) {
                        SettingsStore.AI_HUB_TAB_ASSISTANT
                    } else {
                        settings.aiHubDefaultTab
                    },
                    tagPrefix = "ai_hub_def_tab_",
                    onSelect = { settings.setAiHubDefaultTab(it) },
                )
            }

            HorizontalDivider(color = t.palette.muted.copy(alpha = 0.14f))

            CategorySwitchRow(
                title = "Lencana Status di Header",
                subtitle = "Tampilkan status mesin aktif & koneksi Firebase di bawah judul",
                checked = settings.aiHubShowStatusPill,
                tag = "switch_ai_hub_status_pill",
            ) { settings.put(SettingsStore.KEY_AI_HUB_SHOW_STATUS_PILL, it) }

            CategorySwitchRow(
                title = "Chip Saran Perintah Cepat",
                subtitle = "Sembunyikan bila ingin ruang percakapan Asisten lebih lega",
                checked = settings.aiHubShowChips,
                tag = "switch_ai_hub_chips",
            ) { settings.put(SettingsStore.KEY_AI_HUB_SHOW_CHIPS, it) }

            CategorySwitchRow(
                title = "Buka Semua Grup Sakelar",
                subtitle = "Jika nonaktif, hanya grup pertama yang terbuka agar tidak sesak",
                checked = settings.aiHubExpandAllGroups,
                tag = "switch_ai_hub_expand_all",
            ) {
                settings.put(SettingsStore.KEY_AI_HUB_EXPAND_ALL_GROUPS, it)
                onLayoutChanged()
            }

            CategorySwitchRow(
                title = "Tampilkan Tab Daya (Wake Lock)",
                subtitle = "Sembunyikan tab Wake Lock & Layar jika jarang diubah dari Pusat AI",
                checked = settings.aiHubShowPowerTab,
                tag = "switch_ai_hub_power_tab",
            ) {
                settings.put(SettingsStore.KEY_AI_HUB_SHOW_POWER_TAB, it)
                if (!it && settings.aiHubDefaultTab == SettingsStore.AI_HUB_TAB_POWER) {
                    settings.setAiHubDefaultTab(SettingsStore.AI_HUB_TAB_ASSISTANT)
                }
                onLayoutChanged()
            }

            Spacer(Modifier.height(2.dp))
            PrimaryButton(
                text = "Reset Tata Letak Pusat AI",
                icon = Icons.Rounded.RestartAlt,
                tonal = true,
                modifier = Modifier.fillMaxWidth().testTag("ai_hub_reset_layout"),
                onClick = {
                    settings.resetAiHubLayout()
                    onLayoutChanged()
                    Toast.makeText(ctx, "Tata letak Pusat AI dikembalikan ke bawaan", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}
