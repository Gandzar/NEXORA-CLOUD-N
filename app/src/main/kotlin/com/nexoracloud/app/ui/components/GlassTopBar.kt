package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.ui.theme.Nx

import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.SwapHoriz
import com.nexoracloud.app.data.tdlib.TelegramAccount
import com.nexoracloud.app.ui.ai.NexoraAiSparkleLogo
import com.nexoracloud.app.ui.ai.NexoraNeonCyan
import com.nexoracloud.app.ui.ai.NexoraNeonLavender

/** Bar atas ala Google Foto: tombol AI Sparkle di paling kiri + kolom cari + ikon sumber + pengaturan server + Ganti Akun Telegram + avatar profil N. */
@Composable
fun GlassTopBar(
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Cari di Nexora Cloud",
    activeSource: GallerySource = GallerySource.LOCAL,
    sourceIconOverride: ImageVector? = null,
    sourceLabelOverride: String? = null,
    onOpenOrbit: (() -> Unit)? = null,
    showProviderSettings: Boolean = false,
    onProviderSettings: (() -> Unit)? = null,
    onOpenAiLive: (() -> Unit)? = null,
    aiLiveActive: Boolean = false,
    activeTelegramAccount: TelegramAccount? = null,
    telegramAccountCount: Int = 0,
    telegramConnected: Boolean = false,
    onAccountSwitcher: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val effectiveIcon = sourceIconOverride ?: activeSource.icon
    val effectiveLabel = sourceLabelOverride ?: activeSource.displayName
    GlassSurface(
        modifier = modifier.fillMaxWidth().height(56.dp).testTag("top_search_bar"),
        shape = CircleShape,
        strong = true,
        onClick = onSearch,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = if (onOpenAiLive != null) 6.dp else 18.dp, end = 6.dp)
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (onOpenAiLive != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    NexoraNeonLavender.copy(alpha = if (aiLiveActive) 0.34f else 0.16f),
                                    NexoraNeonCyan.copy(alpha = if (aiLiveActive) 0.28f else 0.14f),
                                ),
                            ),
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    NexoraNeonCyan.copy(alpha = if (aiLiveActive) 0.85f else 0.42f),
                                    NexoraNeonLavender.copy(alpha = if (aiLiveActive) 0.85f else 0.45f),
                                ),
                            ),
                            shape = CircleShape,
                        )
                        .pressable(onClick = onOpenAiLive)
                        .testTag("top_bar_ai_trigger"),
                    contentAlignment = Alignment.Center,
                ) {
                    NexoraAiSparkleLogo(active = aiLiveActive, size = 24.dp)
                }
            }
            Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted, modifier = Modifier.size(20.dp))
            Text(
                placeholder,
                color = t.palette.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
            if (showProviderSettings && onProviderSettings != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = onProviderSettings)
                        .testTag("top_bar_provider_settings"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Pengaturan $effectiveLabel",
                        tint = t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onOpenOrbit != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = onOpenOrbit)
                        .testTag("top_bar_source_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = effectiveIcon,
                        contentDescription = "Ganti sumber: $effectiveLabel",
                        tint = if (sourceIconOverride == null && activeSource == GallerySource.LOCAL) t.palette.muted else t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onAccountSwitcher != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(
                            if (activeTelegramAccount != null) {
                                Brush.linearGradient(listOf(Color(0xFF0EA5E9).copy(alpha = 0.25f), t.accent.copy(alpha = 0.22f)))
                            } else {
                                Brush.linearGradient(listOf(t.palette.variant.copy(alpha = 0.7f), t.palette.variant.copy(alpha = 0.7f)))
                            },
                        )
                        .border(
                            width = 1.dp,
                            color = if (telegramConnected) Color(0xFF10B981).copy(alpha = 0.75f)
                            else if (activeTelegramAccount != null) Color(0xFF0EA5E9).copy(alpha = 0.55f)
                            else t.palette.muted.copy(alpha = 0.35f),
                            shape = CircleShape,
                        )
                        .pressable(onClick = onAccountSwitcher)
                        .testTag("top_bar_account_switcher"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (activeTelegramAccount != null) {
                        Text(
                            text = activeTelegramAccount.initial(),
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "Ganti Akun Telegram",
                            tint = t.palette.muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (telegramAccountCount > 1 || telegramConnected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(2.dp)
                                .size(if (telegramAccountCount > 1) 14.dp else 9.dp)
                                .clip(CircleShape)
                                .background(if (telegramConnected) Color(0xFF10B981) else Color(0xFF0EA5E9)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (telegramAccountCount > 1) {
                                Text(
                                    text = telegramAccountCount.coerceAtMost(9).toString(),
                                    color = Color.White,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(t.accent, t.accent.copy(alpha = 0.55f))))
                    .pressable(onClick = onProfile)
                    .testTag("profile_button"),
                contentAlignment = Alignment.Center,
            ) {
                Text("N", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
    }
}
