package com.nexoracloud.app.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.data.tdlib.TelegramChatDeleteAction
import com.nexoracloud.app.data.tdlib.TelegramFolderFilter
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Daftar aksi hapus chat sesuai tipe chat dan hak akses user (Saved Messages dilindungi). */
fun availableDeleteActionsFor(chat: CloudChat): List<TelegramChatDeleteAction> {
    if (chat.isSavedMessages) return emptyList()
    return buildList {
        add(TelegramChatDeleteAction.REMOVE_FROM_NEXORA)
        add(TelegramChatDeleteAction.CLEAR_HISTORY)
        val isGroupOrChannel = chat.type == "channel" || chat.type == "supergroup" || chat.type == "forum"
        if (isGroupOrChannel) {
            if (chat.isCreator) {
                add(TelegramChatDeleteAction.DELETE_CHAT)
            } else {
                add(TelegramChatDeleteAction.LEAVE_CHAT)
            }
        } else {
            add(TelegramChatDeleteAction.DELETE_CHAT)
        }
    }
}

private fun deleteActionImpactText(chat: CloudChat, action: TelegramChatDeleteAction): String = when (action) {
    TelegramChatDeleteAction.REMOVE_FROM_NEXORA ->
        "Chat \"${chat.title}\" akan disembunyikan dari daftar sumber Nexora Cloud. Data dan riwayat di akun Telegram Anda tetap aman dan bisa dipulihkan kapan saja."
    TelegramChatDeleteAction.CLEAR_HISTORY ->
        "Riwayat pesan di chat \"${chat.title}\" akan dihapus untuk akun Anda sendiri (tidak memengaruhi anggota/lawan bicara lain)."
    TelegramChatDeleteAction.LEAVE_CHAT ->
        "Anda akan keluar dari \"${chat.title}\" melalui TDLib dan menghapusnya dari daftar sumber galeri Nexora Cloud."
    TelegramChatDeleteAction.DELETE_CHAT ->
        if (chat.type == "channel" || chat.type == "supergroup" || chat.type == "forum") {
            "Sebagai pemilik (creator), Anda akan MENGHAPUS PERMANEN \"${chat.title}\" beserta seluruh media di dalamnya dari Telegram untuk semua anggota. Tindakan ini tidak dapat dibatalkan."
        } else {
            "Chat \"${chat.title}\" beserta riwayatnya akan dihapus dari daftar chat akun Anda sendiri."
        }
}

/**
 * Eksekusi aksi hapus/keluar/sembunyikan chat Telegram ke TDLib & pembersihan state lokal.
 * Kegagalan dicatat ke log TDLib (`DebugLogger.td("ERROR", ...)`) dan chat TIDAK dihapus dari daftar.
 */
suspend fun executeTelegramChatAction(
    settings: SettingsStore,
    chat: CloudChat,
    action: TelegramChatDeleteAction,
    selfId: Long,
): Result<String> {
    val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfId)
    if (chat.isSavedMessages) {
        val msg = "Saved Messages dilindungi dan tidak dapat dihapus."
        DebugLogger.td("WARN", "Percobaan hapus Saved Messages ditolak")
        return Result.failure(IllegalStateException(msg))
    }
    return try {
        when (action) {
            TelegramChatDeleteAction.REMOVE_FROM_NEXORA -> {
                settings.hideReadChat(canonId, selfId)
            }
            TelegramChatDeleteAction.CLEAR_HISTORY -> {
                Graph.td.clearChatHistory(chat.realChatId)
            }
            TelegramChatDeleteAction.LEAVE_CHAT -> {
                Graph.td.leaveChat(chat.realChatId)
            }
            TelegramChatDeleteAction.DELETE_CHAT -> {
                Graph.td.deleteChatPermanently(chat)
            }
        }
        // Bersihkan dari filter baca & indeks lokal bila aksi berhasil.
        val currentMap = TelegramFolderFilter.canonicalizeFolderMap(settings.readChatFolders, selfId)
        if (canonId in currentMap) {
            val nextMap = LinkedHashMap(currentMap)
            nextMap.remove(canonId)
            settings.setReadChatFolders(nextMap, selfId)
        }
        withContext(Dispatchers.IO) {
            runCatching { Graph.indexDb.removeItemsForChat(canonId, selfId) }
        }
        invalidateTelegramProbeCache(canonId)
        CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
        val okMsg = when (action) {
            TelegramChatDeleteAction.REMOVE_FROM_NEXORA -> "\"${chat.title}\" disembunyikan dari Nexora"
            TelegramChatDeleteAction.CLEAR_HISTORY -> "Riwayat \"${chat.title}\" dihapus"
            TelegramChatDeleteAction.LEAVE_CHAT -> "Berhasil keluar dari \"${chat.title}\""
            TelegramChatDeleteAction.DELETE_CHAT -> "\"${chat.title}\" berhasil dihapus"
        }
        DebugLogger.td("INFO", okMsg, "chatId=${chat.realChatId}, action=${action.name}")
        Result.success(okMsg)
    } catch (e: Throwable) {
        val reason = e.message?.takeIf { it.isNotBlank() }
            ?: "Operasi ditolak oleh Telegram (kemungkinan channel baca-saja atau izin tidak mencukupi)."
        DebugLogger.td(
            "ERROR",
            "Gagal ${action.label} untuk \"${chat.title}\"",
            "chatId=${chat.realChatId} • $reason",
        )
        Result.failure(Exception(reason, e))
    }
}

@Composable
fun CreateCustomFolderDialog(
    chatTitle: String,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    val t = Nx.tokens
    var input by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("create_custom_folder_dialog"),
            strong = true,
            shape = RoundedCornerShape(26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            tint = t.accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Buat Folder Custom",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.5.sp,
                        )
                        Text(
                            text = chatTitle,
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = "Gunakan tanda \"/\" untuk sub-folder bertingkat (contoh: Cadangan/Kerja). Folder langsung bisa dipakai untuk filter galeri dan tujuan unggah.",
                    color = t.palette.muted,
                    fontSize = 12.sp,
                )
                GlassField(
                    value = input,
                    onValueChange = {
                        input = it
                        errorText = null
                    },
                    label = "Nama folder (mis. Arsip/2026)",
                )
                errorText?.let {
                    Text(it, color = Color(0xFFDC2626), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "Simpan",
                        onClick = {
                            val clean = TelegramFolderFilter.normalizeFolderPath(input)
                            if (clean.isEmpty()) {
                                errorText = "Nama folder tidak boleh kosong."
                                return@PrimaryButton
                            }
                            onCreate(clean)
                        },
                        modifier = Modifier.weight(1.2f).testTag("create_custom_folder_save"),
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmDeleteCustomFolderDialog(
    chatTitle: String,
    folderPath: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val t = Nx.tokens
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("confirm_delete_custom_folder_dialog"),
            strong = true,
            shape = RoundedCornerShape(26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Hapus Folder Custom?",
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.5.sp,
                )
                Text(
                    text = "Folder \"$folderPath\" akan dihapus dari daftar folder custom di \"$chatTitle\". Media yang sudah ada di Telegram tidak akan terhapus.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .testTag("confirm_delete_custom_folder_btn"),
                    ) {
                        Text("Hapus", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Konfirmasi Ganda (Dialog 1 -> Dialog 2) untuk menghapus / keluar / membersihkan riwayat chat.
 * Dialog 2 mewajibkan centang "Saya yakin ingin menghapus chat ini" sebelum tombol merah aktif.
 */
@Composable
fun TelegramChatDeleteDoubleConfirmDialog(
    chat: CloudChat,
    action: TelegramChatDeleteAction,
    busy: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onExecute: () -> Unit,
) {
    val t = Nx.tokens
    val dangerRed = Color(0xFFDC2626)
    var step by remember(chat.chatId, action) { mutableStateOf(1) }
    var confirmedCheck by remember(chat.chatId, action) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("chat_delete_confirm_step_$step"),
            strong = true,
            shape = RoundedCornerShape(26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(dangerRed.copy(alpha = if (step == 2) 0.18f else 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (step == 2) Icons.Rounded.DeleteForever else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = dangerRed,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (step == 1) "Konfirmasi Aksi Chat (1/2)" else "Konfirmasi Final (2/2)",
                            color = if (step == 2) dangerRed else t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                        )
                        Text(
                            text = action.label,
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (step == 1) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(t.palette.variant.copy(alpha = 0.7f))
                            .padding(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = chat.title,
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                            )
                            Text(
                                text = deleteActionImpactText(chat, action),
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                        Button(
                            onClick = { step = 2 },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = dangerRed,
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .heightIn(min = 48.dp)
                                .testTag("chat_delete_step1_next"),
                        ) {
                            Text("Lanjutkan", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(dangerRed.copy(alpha = 0.09f))
                            .border(1.dp, dangerRed.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = if (action.isDestructiveTdlib) {
                                "Peringatan: Aksi \"${action.label}\" pada \"${chat.title}\" akan langsung dikirim ke Telegram (TDLib) dan tidak bisa dibatalkan."
                            } else {
                                "Chat \"${chat.title}\" akan dihapus dari daftar sumber Nexora Cloud. Anda dapat memulihkannya lewat tombol \"Tampilkan chat tersembunyi\"."
                            },
                            color = dangerRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.palette.variant.copy(alpha = 0.5f))
                            .clickable(enabled = !busy) { confirmedCheck = !confirmedCheck }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .testTag("chat_delete_final_checkbox_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = confirmedCheck,
                            onCheckedChange = { if (!busy) confirmedCheck = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = dangerRed,
                                uncheckedColor = t.palette.muted,
                                checkmarkColor = Color.White,
                            ),
                            modifier = Modifier
                                .testTag("chat_delete_final_checkbox")
                                .semantics { contentDescription = "Saya yakin ingin menghapus chat ini" },
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Saya yakin ingin menghapus chat ini",
                            color = t.palette.text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                        )
                    }

                    if (!errorText.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(dangerRed.copy(alpha = 0.14f))
                                .padding(10.dp)
                                .testTag("chat_delete_error_banner"),
                        ) {
                            Text(
                                text = "Gagal: $errorText\n(Chat tidak dihapus dari daftar. Detail dicatat di log TDLib.)",
                                color = dangerRed,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(
                            text = "Batal",
                            onClick = { if (!busy) onDismiss() },
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            tonal = true,
                        )
                        Button(
                            onClick = onExecute,
                            enabled = confirmedCheck && !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = dangerRed,
                                contentColor = Color.White,
                                disabledContainerColor = dangerRed.copy(alpha = 0.35f),
                                disabledContentColor = Color.White.copy(alpha = 0.7f),
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("chat_delete_final_execute"),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text("Hapus Sekarang", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RestoreHiddenChatsDialog(
    hiddenChats: List<CloudChat>,
    onDismiss: () -> Unit,
    onRestoreOne: (CloudChat) -> Unit,
    onRestoreAll: () -> Unit,
) {
    val t = Nx.tokens
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("restore_hidden_chats_dialog"),
            strong = true,
            shape = RoundedCornerShape(26.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        tint = t.accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Chat Tersembunyi (${hiddenChats.size})",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "Chat berikut disembunyikan dari daftar sumber Nexora Cloud dan dapat ditampilkan kembali kapan saja.",
                    color = t.palette.muted,
                    fontSize = 12.sp,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(hiddenChats, key = { it.chatId }) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(t.palette.variant.copy(alpha = 0.6f))
                                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = c.title,
                                    color = t.palette.text,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = c.type,
                                    color = t.palette.muted,
                                    fontSize = 11.sp,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(t.accent.copy(alpha = 0.14f))
                                    .clickable { onRestoreOne(c) }
                                    .padding(horizontal = 12.dp)
                                    .testTag("restore_chat_${c.chatId}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Pulihkan",
                                    color = t.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Tutup", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "Pulihkan Semua",
                        onClick = onRestoreAll,
                        modifier = Modifier.weight(1.2f).testTag("restore_all_hidden_chats"),
                        enabled = hiddenChats.isNotEmpty(),
                    )
                }
            }
        }
    }
}

private fun Modifier.minimumInteractiveComponentSizeSafe(): Modifier =
    this.heightIn(min = 48.dp)
