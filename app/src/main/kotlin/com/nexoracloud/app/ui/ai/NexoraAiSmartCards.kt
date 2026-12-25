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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.AiGalleryDiagnostics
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
    val isMove = partition.isMoveOperation
    val delBytes = partition.toDelete.sumOf { it.size.coerceAtLeast(0L) }
    val protBytes = partition.protected.sumOf { it.item.size.coerceAtLeast(0L) }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_smart_delete_card"),
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.2.dp, (if (isMove) cs.primary else cs.error).copy(alpha = 0.55f)),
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
                    imageVector = if (isMove) Icons.Rounded.DriveFileMove else Icons.Rounded.Shield,
                    contentDescription = if (isMove) "Konfirmasi pemindahan aman" else "Konfirmasi penghapusan aman",
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isMove) "Konfirmasi Penghapusan Cerdas (Pindah)" else "Konfirmasi Penghapusan Cerdas",
                        color = cs.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val note = buildString {
                        if (isMove) append("Tujuan: ${partition.moveTargetFolder}")
                        else append("Target: ${partition.targetStorage.uppercase()}")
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

            // Daftar 1: Akan Dihapus / Akan Dipindahkan
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = (if (isMove) cs.secondaryContainer else cs.errorContainer).copy(alpha = 0.45f),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            if (isMove) Icons.Rounded.DriveFileMove else Icons.Rounded.DeleteOutline,
                            null,
                            tint = if (isMove) cs.secondary else cs.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (isMove) {
                                "Akan Dipindahkan (${partition.toDelete.size} • ${AiGalleryDiagnostics.formatBytesMb(delBytes)})"
                            } else {
                                "Akan Dihapus (${partition.toDelete.size} • ${AiGalleryDiagnostics.formatBytesMb(delBytes)})"
                            },
                            color = if (isMove) cs.onSecondaryContainer else cs.onErrorContainer,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                    if (partition.toDelete.isEmpty()) {
                        Text(
                            text = if (isMove) "Tidak ada berkas yang akan dipindahkan." else "Tidak ada berkas yang akan dihapus.",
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
                                text = "Dilindungi / Dikecualikan (${partition.protected.size} • ${AiGalleryDiagnostics.formatBytesMb(protBytes)})",
                                color = cs.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                            )
                        }
                        partition.protected.take(4).forEach { entry ->
                            Text(
                                text = "• ${entry.item.name} — ${entry.reason}",
                                color = cs.onSurface,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (partition.protected.size > 4) {
                            Text(
                                text = "+${partition.protected.size - 4} file sensitif lain tetap aman",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                if (!isMove) {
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
            }

            // Rincian error akses / pemrosesan bila ada file gagal dibaca
            if (partition.accessErrors.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = cs.tertiaryContainer.copy(alpha = 0.55f),
                ) {
                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Kendala Akses File (${partition.accessErrors.size})",
                            color = cs.onTertiaryContainer,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                        )
                        partition.accessErrors.take(3).forEach { err ->
                            Text(
                                text = "• $err",
                                color = cs.onTertiaryContainer,
                                fontSize = 10.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMove) cs.primary else cs.error,
                        contentColor = if (isMove) cs.onPrimary else cs.onError,
                    ),
                ) {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isMove) "PINDAH (${partition.toDelete.size})" else "YA (${partition.toDelete.size})",
                        fontWeight = FontWeight.ExtraBold,
                    )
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

private data class NexoraQuickChipSpec(
    val id: String,
    val label: String,
    val command: String,
    val icon: ImageVector,
)

private val quickChipRow1 = listOf(
    NexoraQuickChipSpec(
        id = "clean_ss",
        label = "Bersihkan Screenshot Aman",
        command = "Hapus semua screenshot kecuali kata sandi, PIN, OTP, kode, rekening, KTP, dan bukti transfer",
        icon = Icons.Rounded.DeleteSweep,
    ),
    NexoraQuickChipSpec(
        id = "blur_dup",
        label = "Hapus Foto Buram & Duplikat",
        command = "Hapus foto buram dan duplikat kecuali dokumen penting",
        icon = Icons.Rounded.BlurOff,
    ),
    NexoraQuickChipSpec(
        id = "audit_all",
        label = "Audit Indeks & Cloud",
        command = "Audit seluruh penyimpanan lokal dan cloud sekarang",
        icon = Icons.Rounded.AutoGraph,
    ),
    NexoraQuickChipSpec(
        id = "face_alia",
        label = "Cari Wajah Alia",
        command = "Cari wajah Alia",
        icon = Icons.Rounded.Face,
    ),
    NexoraQuickChipSpec(
        id = "ocr_docs",
        label = "Cari Dokumen & Struk (OCR)",
        command = "Cari dokumen dan struk menggunakan OCR",
        icon = Icons.Rounded.Description,
    ),
)

private val quickChipRow2 = listOf(
    NexoraQuickChipSpec(
        id = "move_ss",
        label = "Pindahkan Screenshot Hari Ini",
        command = "Pindahkan screenshot hari ini ke folder Screenshots2",
        icon = Icons.Rounded.DriveFileMove,
    ),
    NexoraQuickChipSpec(
        id = "group_qr",
        label = "Kelompokkan Objek & QR",
        command = "Kelompokkan foto berdasarkan objek dan QR code",
        icon = Icons.Rounded.QrCodeScanner,
    ),
    NexoraQuickChipSpec(
        id = "backup_check",
        label = "Cek Belum Backup Cloud",
        command = "Cek media lokal yang belum dicadangkan ke cloud",
        icon = Icons.Rounded.CloudOff,
    ),
    NexoraQuickChipSpec(
        id = "clean_corrupt",
        label = "Bersihkan File Korup",
        command = "Bersihkan file video dan media korup dengan magic bytes tidak valid",
        icon = Icons.Rounded.BrokenImage,
    ),
    NexoraQuickChipSpec(
        id = "top_videos",
        label = "Cek 20 Video Terbesar",
        command = "Cek 20 video terbesar",
        icon = Icons.Rounded.VideoFile,
    ),
)

/**
 * 2 baris horizontal scrollable chip perintah cepat bergaya Glass / Material 3
 * di atas kolom input Nexora AI Live.
 */
@Composable
internal fun NexoraQuickCommandChips(
    enabled: Boolean,
    tagPrefix: String = "ai_quick_chip",
    onSelect: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(quickChipRow1, quickChipRow2).forEach { rowChips ->
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(rowChips, key = { it.id }) { chip ->
                    SuggestionChip(
                        onClick = { onSelect(chip.command) },
                        enabled = enabled,
                        label = {
                            Text(
                                text = chip.label,
                                maxLines = 1,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = chip.icon,
                                contentDescription = chip.label,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = cs.surfaceContainerHigh.copy(alpha = 0.88f),
                            labelColor = cs.onSurface,
                            iconContentColor = cs.primary,
                        ),
                        border = BorderStroke(0.8.dp, cs.primary.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("${tagPrefix}_${chip.id}"),
                    )
                }
            }
        }
    }
}
