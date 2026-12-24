package com.nexoracloud.app.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.SmartDeletePartition

enum class AiErrorActionType {
    PERMISSION,
    API_KEY,
    LOCAL_MODE,
}

/**
 * Kartu konfirmasi penghapusan massal 2 daftar (Smart Exclusion):
 * - Akan Dihapus (jumlah + pratinjau singkat)
 * - Dilindungi / Dikecualikan (jumlah + alasan OCR/identitas + tombol Pindahkan ke Aman)
 */
@Composable
internal fun AiSmartDeleteConfirmCard(
    partition: SmartDeletePartition,
    busy: Boolean,
    onConfirmDelete: () -> Unit,
    onMoveProtectedToVault: () -> Unit,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_smart_delete_card"),
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.2.dp, cs.error.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = "Konfirmasi penghapusan aman",
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Konfirmasi Penghapusan Cerdas",
                        color = cs.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val note = buildString {
                        append("Target: ${partition.targetStorage.uppercase()}")
                        if (partition.excludeQuery.isNotBlank()) append(" • Kecuali: ${partition.excludeQuery}")
                        if (partition.scannedOcrCount > 0) append(" • ${partition.scannedOcrCount} dipindai OCR")
                    }
                    Text(
                        text = note,
                        color = cs.onSurfaceVariant,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Daftar 1: Akan Dihapus
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = cs.errorContainer.copy(alpha = 0.45f),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Akan Dihapus (${partition.toDelete.size})",
                            color = cs.onErrorContainer,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                    if (partition.toDelete.isEmpty()) {
                        Text(
                            text = "Tidak ada berkas yang akan dihapus.",
                            color = cs.onSurfaceVariant,
                            fontSize = 11.5.sp,
                        )
                    } else {
                        val preview = partition.toDelete.take(4).joinToString(" • ") { it.name }
                        val extra = (partition.toDelete.size - 4).coerceAtLeast(0)
                        Text(
                            text = if (extra > 0) "$preview (+$extra lainnya)" else preview,
                            color = cs.onSurface,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Daftar 2: Dilindungi / Dikecualikan
            if (partition.protected.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = cs.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, null, tint = cs.primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Dilindungi / Dikecualikan (${partition.protected.size})",
                                color = cs.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                            )
                        }
                        partition.protected.take(3).forEach { entry ->
                            Text(
                                text = "• ${entry.item.name} — ${entry.reason}",
                                color = cs.onSurface,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (partition.protected.size > 3) {
                            Text(
                                text = "+${partition.protected.size - 3} file sensitif lain tetap aman",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                OutlinedButton(
                    enabled = !busy,
                    onClick = onMoveProtectedToVault,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_move_protected_vault_btn"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.primary),
                ) {
                    Icon(Icons.Rounded.FolderSpecial, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pindahkan Dilindungi ke Aman", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_smart_delete_cancel_btn"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Close, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("BATAL", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirmDelete,
                    enabled = !busy && partition.toDelete.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_smart_delete_yes_btn"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                ) {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("YA (${partition.toDelete.size})", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

/**
 * Kartu kesalahan transparan dengan tombol tindakan langsung:
 * - Berikan Izin Penyimpanan
 * - Perbaiki API Key
 * - Gunakan Mode Lokal
 */
@Composable
internal fun AiErrorActionCard(
    errorType: AiErrorActionType,
    message: String,
    onGrantStoragePermission: () -> Unit,
    onFixApiKey: () -> Unit,
    onSwitchLocalMode: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_error_action_card"),
        shape = RoundedCornerShape(16.dp),
        color = cs.errorContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = cs.error, modifier = Modifier.size(20.dp))
                Text(
                    text = message,
                    color = cs.onErrorContainer,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (errorType) {
                    AiErrorActionType.PERMISSION -> {
                        Button(
                            onClick = onGrantStoragePermission,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("ai_err_grant_storage_btn"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Berikan Izin Penyimpanan", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    AiErrorActionType.API_KEY -> {
                        Button(
                            onClick = onFixApiKey,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("ai_err_fix_apikey_btn"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Key, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Perbaiki API Key", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    AiErrorActionType.LOCAL_MODE -> Unit
                }
                OutlinedButton(
                    onClick = onSwitchLocalMode,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai_err_local_mode_btn"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.OfflineBolt, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Gunakan Mode Lokal", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Tutup", fontSize = 12.sp)
                }
            }
        }
    }
}
