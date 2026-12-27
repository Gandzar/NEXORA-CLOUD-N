package com.nexoracloud.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.TelegramAccount
import com.nexoracloud.app.data.tdlib.TelegramAccountStore
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

/**
 * Bottom sheet Ganti Akun (Account Switcher) untuk multi-akun Telegram terisolasi:
 * - Menampilkan daftar akun tersimpan + indikator akun aktif & status TDLib
 * - Perpindahan akun 1-ketuk tanpa menghapus folder sesi akun lain
 * - Tombol Keluar/Hapus per item dengan dialog konfirmasi wajib
 * - Tombol `+ Tambah Akun` untuk login akun baru di direktori terpisah
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegramAccountSwitcherSheet(
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onAddAccount: () -> Unit,
    onSwitched: (TelegramAccount) -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by TelegramAccountStore.accounts.collectAsState()
    val activeAccountId by TelegramAccountStore.activeAccountId.collectAsState()
    val keystoreLocked by TelegramAccountStore.keystoreLocked.collectAsState()
    val auth by Graph.td.auth.collectAsState()

    var switchingId by remember { mutableStateOf<String?>(null) }
    var deletingId by remember { mutableStateOf<String?>(null) }
    var confirmLogoutTarget by remember { mutableStateOf<TelegramAccount?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        val protected = setOfNotNull(Graph.td.pendingLoginAccountIdOrNull())
        TelegramAccountStore.cleanupGhostSessions(ctx, protected)
    }

    val visibleAccounts = remember(accounts) {
        accounts.filter {
            it.sessionVerified ||
                it.telegramUserId != 0L ||
                (it.accountId == "default" && it.hasValidCreds && TelegramAccountStore.hasSubstantialTdBinlog(ctx, "default"))
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (switchingId == null && deletingId == null) onDismiss() },
        sheetState = sheetState,
        containerColor = t.palette.surface,
        contentColor = t.palette.text,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Akun Telegram",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                    )
                    Text(
                        text = if (visibleAccounts.isEmpty()) "Belum ada akun tersimpan"
                        else "${visibleAccounts.size} akun tersimpan di folder terpisah",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                    )
                }
                IconButton(
                    onClick = { if (switchingId == null && deletingId == null) onDismiss() },
                    modifier = Modifier.testTag("tg_switcher_close"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = t.palette.muted)
                }
            }

            if (keystoreLocked) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Text(
                        text = "Kunci perangkat (Keystore) sedang terkunci sementara; daftar akun tersimpan tetap aman dan tidak dihapus.",
                        color = Color(0xFFF59E0B),
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (visibleAccounts.isEmpty()) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = t.accent)
                        }
                        Text(
                            text = "Belum ada akun Telegram terhubung",
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                        Text(
                            text = "Tambahkan satu atau beberapa akun Telegram; setiap sesi disimpan terpisah dan permanen.",
                            color = t.palette.muted,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visibleAccounts, key = { it.accountId }) { acc ->
                        val isActive = acc.accountId == activeAccountId
                        val isSwitchingThis = switchingId == acc.accountId
                        val isDeletingThis = deletingId == acc.accountId
                        val isBusy = switchingId != null || deletingId != null
                        val statusColor = when {
                            isActive && auth.ready -> Color(0xFF10B981)
                            isActive && auth.step in setOf("Restoring", "WaitTdlibParameters", "Initializing") -> t.accent
                            acc.sessionVerified -> Color(0xFF38BDF8)
                            else -> Color(0xFFF59E0B)
                        }
                        val statusLabel = when {
                            isActive && auth.ready -> "Aktif • Terhubung"
                            isActive && auth.step in setOf("Restoring", "WaitTdlibParameters", "Initializing") -> "Memulihkan sesi…"
                            isActive -> "Aktif • ${auth.step}"
                            acc.sessionVerified -> "Tersimpan • Ketuk untuk pindah"
                            else -> "Perlu verifikasi"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (isActive) t.accent.copy(alpha = 0.14f)
                                    else t.palette.variant.copy(alpha = 0.65f),
                                )
                                .border(
                                    width = if (isActive) 1.5.dp else 1.dp,
                                    color = if (isActive) t.accent.copy(alpha = 0.7f) else t.palette.muted.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .clickable(enabled = !isBusy) {
                                    if (isActive && auth.ready) {
                                        onDismiss()
                                        return@clickable
                                    }
                                    switchingId = acc.accountId
                                    scope.launch {
                                        val ok = runCatching { Graph.td.switchAccount(acc.accountId, settings) }
                                            .getOrDefault(false)
                                        switchingId = null
                                        if (ok) {
                                            Toast.makeText(ctx, "Beralih ke ${acc.label()}", Toast.LENGTH_SHORT).show()
                                            onSwitched(acc)
                                            onDismiss()
                                        } else {
                                            Toast.makeText(ctx, "Kredensial akun belum lengkap — silakan lengkapi login.", Toast.LENGTH_SHORT).show()
                                            onSwitched(acc)
                                            onDismiss()
                                        }
                                    }
                                }
                                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)
                                .testTag("tg_account_item_${acc.accountId}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isActive) Brush.linearGradient(listOf(Color(0xFF0EA5E9), t.accent))
                                        else Brush.linearGradient(listOf(t.accent.copy(alpha = 0.25f), t.accent.copy(alpha = 0.14f))),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSwitchingThis || isDeletingThis) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text(
                                        text = acc.initial(),
                                        color = if (isActive) Color.White else t.palette.text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp,
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = acc.label(),
                                        color = t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Akun aktif",
                                            tint = Color(0xFF10B981),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = acc.subtitle(),
                                    color = t.palette.muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = statusLabel,
                                    color = statusColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            IconButton(
                                enabled = !isBusy,
                                onClick = { confirmLogoutTarget = acc },
                                modifier = Modifier.testTag("tg_account_logout_${acc.accountId}"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = "Keluar & hapus sesi ${acc.label()}",
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            PrimaryButton(
                text = "+ Tambah Akun",
                onClick = {
                    if (switchingId == null && deletingId == null) {
                        onAddAccount()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("tg_switcher_add_account"),
                icon = Icons.Rounded.Add,
                enabled = switchingId == null && deletingId == null,
            )
        }
    }

    confirmLogoutTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (deletingId == null) confirmLogoutTarget = null },
            title = { Text("Keluar Akun ${target.label()}") },
            text = { Text("Yakin ingin keluar dan menghapus sesi akun ini?") },
            confirmButton = {
                TextButton(
                    enabled = deletingId == null,
                    onClick = {
                        confirmLogoutTarget = null
                        deletingId = target.accountId
                        scope.launch {
                            runCatching {
                                Graph.td.logoutAndRemoveAccount(target.accountId, settings)
                            }.onSuccess {
                                Toast.makeText(ctx, "Sesi ${target.label()} dihapus permanen", Toast.LENGTH_SHORT).show()
                            }.onFailure { e ->
                                Toast.makeText(ctx, e.message ?: "Gagal menghapus akun", Toast.LENGTH_LONG).show()
                            }
                            deletingId = null
                        }
                    },
                    modifier = Modifier.testTag("tg_account_logout_confirm"),
                ) {
                    Text("Keluar & Hapus", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = deletingId == null,
                    onClick = { confirmLogoutTarget = null },
                ) {
                    Text("Batal")
                }
            },
        )
    }
}
