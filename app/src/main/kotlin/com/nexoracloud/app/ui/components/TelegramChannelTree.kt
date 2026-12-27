package com.nexoracloud.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.data.tdlib.TelegramFolderFilter
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hasil pemuatan malas metadata sub-folder virtual per channel dari indeks SQLite lokal.
 * Tidak memanggil API TDLib sehingga modal terbuka instan.
 */
data class TelegramSubfoldersCacheState(
    val byChat: Map<Long, List<String>> = emptyMap(),
    val loading: Boolean = false,
)

@Composable
fun rememberTelegramSubfoldersCache(
    chats: List<CloudChat>,
    selfChatId: Long,
): TelegramSubfoldersCacheState {
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    var state by remember { mutableStateOf(TelegramSubfoldersCacheState(loading = true)) }

    LaunchedEffect(chats, selfChatId, indexTick) {
        state = state.copy(loading = true)
        val titlesByCanon = chats.associate {
            TelegramFolderFilter.canonicalChatId(it.chatId, selfChatId) to it.title
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                Graph.indexDb.getTelegramSubfoldersByChat(
                    selfChatId = selfChatId,
                    chatTitlesById = titlesByCanon,
                )
            }.getOrDefault(emptyMap())
        }
        state = TelegramSubfoldersCacheState(byChat = loaded, loading = false)
    }
    return state
}

private fun channelTypeIcon(type: String): ImageVector = when (type) {
    "saved" -> Icons.Rounded.Bookmark
    "forum" -> Icons.Rounded.Forum
    "supergroup" -> Icons.Rounded.Group
    else -> Icons.Rounded.Campaign
}

/**
 * Baris channel Telegram expandable dengan `TriStateCheckbox` induk dan daftar sub-folder virtual
 * bercentang menjorok ke dalam (mis. `↳ Cadangan`, `↳ Cadangan/Camera`, `↳ Cadangan/WhatsApp Images`).
 */
@Composable
fun TelegramChannelTreeRow(
    chat: CloudChat,
    selfChatId: Long,
    selectionMap: Map<Long, Set<String>>,
    subfolders: List<String>,
    expanded: Boolean,
    showLeadingIcon: Boolean,
    subtitleText: String,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleSubfolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val canonId = TelegramFolderFilter.canonicalChatId(chat.chatId, selfChatId)
    val selectedSet = selectionMap[canonId]
    val checkState = TelegramFolderFilter.parentCheckState(selectedSet, subfolders)
    val isActive = checkState != ToggleableState.Off
    val hasSubfolders = subfolders.isNotEmpty()
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = tween(durationMillis = 200),
        label = "channel_expand_rotation",
    )

    val containerBg = when (checkState) {
        ToggleableState.On -> t.accent.copy(alpha = 0.14f)
        ToggleableState.Indeterminate -> t.accent.copy(alpha = 0.09f)
        ToggleableState.Off -> t.palette.variant.copy(alpha = 0.62f)
    }

    val statusSuffix = when {
        checkState == ToggleableState.Indeterminate && selectedSet != null ->
            " • ${selectedSet.size} sub-folder aktif"
        hasSubfolders -> " • ${subfolders.size} sub-folder"
        else -> ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(containerBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable { onToggleParent() }
                .padding(start = 4.dp, end = if (hasSubfolders) 2.dp else 12.dp, top = 4.dp, bottom = 4.dp)
                .testTag("channel_row_$canonId"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TriStateCheckbox(
                state = checkState,
                onClick = onToggleParent,
                colors = CheckboxDefaults.colors(
                    checkedColor = t.accent,
                    uncheckedColor = t.palette.muted,
                    checkmarkColor = Color.White,
                ),
                modifier = Modifier
                    .testTag("channel_checkbox_$canonId")
                    .semantics {
                        contentDescription = when (checkState) {
                            ToggleableState.On -> "Pilih ${chat.title}, semua isi aktif"
                            ToggleableState.Indeterminate -> "Pilih ${chat.title}, sebagian sub-folder aktif"
                            ToggleableState.Off -> "Pilih ${chat.title}, tidak aktif"
                        }
                    },
            )
            if (showLeadingIcon) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accent.copy(alpha = if (isActive) 0.18f else 0.11f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = channelTypeIcon(chat.type),
                        contentDescription = null,
                        tint = t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(
                    text = chat.title,
                    color = t.palette.text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$subtitleText$statusSuffix",
                    color = if (checkState == ToggleableState.Indeterminate) t.accent else t.palette.muted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasSubfolders) {
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("channel_expand_$canonId"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) {
                            "Tutup sub-folder ${chat.title}"
                        } else {
                            "Tampilkan sub-folder ${chat.title}"
                        },
                        tint = t.palette.text,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(arrowRotation),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = hasSubfolders && expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 10.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .padding(start = 8.dp, end = 8.dp)
                        .background(t.palette.muted.copy(alpha = 0.16f)),
                )
                Spacer(Modifier.height(2.dp))
                subfolders.forEach { path ->
                    val depth = TelegramFolderFilter.folderDepth(path).coerceAtMost(4)
                    val sfState = TelegramFolderFilter.subfolderCheckState(selectedSet, path, subfolders)
                    val sfTagSuffix = path.hashCode().toUInt().toString(16)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (sfState != ToggleableState.Off) t.accent.copy(alpha = 0.08f)
                                else Color.Transparent,
                            )
                            .clickable { onToggleSubfolder(path) }
                            .padding(start = (6 + depth * 12).dp, end = 8.dp)
                            .testTag("subfolder_row_${canonId}_$sfTagSuffix"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "↳",
                            color = t.palette.muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        TriStateCheckbox(
                            state = sfState,
                            onClick = { onToggleSubfolder(path) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = t.accent,
                                uncheckedColor = t.palette.muted,
                                checkmarkColor = Color.White,
                            ),
                            modifier = Modifier
                                .testTag("subfolder_checkbox_${canonId}_$sfTagSuffix")
                                .semantics {
                                    contentDescription = when (sfState) {
                                        ToggleableState.On -> "Sub-folder $path dipilih"
                                        ToggleableState.Indeterminate -> "Sub-folder $path sebagian dipilih"
                                        ToggleableState.Off -> "Sub-folder $path tidak dipilih"
                                    }
                                },
                        )
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = if (sfState != ToggleableState.Off) t.accent else t.palette.muted,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = path,
                            color = t.palette.text,
                            fontWeight = if (sfState != ToggleableState.Off) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
