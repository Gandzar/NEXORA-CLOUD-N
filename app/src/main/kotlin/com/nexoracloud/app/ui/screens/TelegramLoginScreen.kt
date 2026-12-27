package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.ProxyConfig
import com.nexoracloud.app.data.tdlib.TelegramAccount
import com.nexoracloud.app.data.tdlib.TelegramAccountStore
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.ExpandableAdvancedDrawer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.QrCode
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.pressable
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Info
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun stepOrder(step: String) = when (step) {
    "Restoring", "Initializing" -> 0
    "WaitTdlibParameters" -> 1
    "WaitPhoneNumber" -> 2
    "WaitQr" -> 3
    "WaitCode" -> 3
    "WaitPassword" -> 4
    "WaitRegistration" -> 4
    "Ready" -> 5
    else -> 0
}

private fun stepBadge(step: String) = when (step) {
    "Restoring", "Initializing" -> "Memeriksa Sesi Tersimpan…"
    "WaitPhoneNumber" -> "Verifikasi Nomor Telepon"
    "WaitCode" -> "Verifikasi Kode OTP"
    "WaitQr" -> "Tautkan Perangkat QR"
    "WaitPassword" -> "Kata Sandi 2 Langkah (2FA)"
    "WaitRegistration" -> "Registrasi Akun Baru"
    "WaitTdlibParameters" -> "Menghubungkan ke server Telegram…"
    "LoggingOut" -> "Keluar & membersihkan sesi…"
    "Ready" -> "Terhubung"
    else -> "Masuk dengan Nomor HP / QR"
}

@Composable
fun TelegramLoginScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onDone: () -> Unit,
    addAccountMode: Boolean = false,
    previousAccountId: String = "",
    onStartAddAccount: () -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val auth by Graph.td.auth.collectAsState()
    val accounts by TelegramAccountStore.accounts.collectAsState()
    val activeAccountId by TelegramAccountStore.activeAccountId.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var savingConfig by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val verifiedAccounts = remember(accounts) {
        accounts.filter { it.sessionVerified || it.telegramUserId != 0L }
    }
    val fallbackAcc = remember(verifiedAccounts, activeAccountId) {
        verifiedAccounts.firstOrNull { it.accountId == activeAccountId } ?: verifiedAccounts.firstOrNull()
    }
    var tempLoginId by remember(addAccountMode) {
        mutableStateOf(
            if (addAccountMode) {
                auth.accountId.takeIf { it.isNotBlank() && it != previousAccountId && TelegramAccountStore.accountById(it) == null }
                    ?: TelegramAccountStore.newAccountId()
            } else {
                auth.accountId.takeIf { it.isNotBlank() && TelegramAccountStore.accountById(it)?.sessionVerified == true }
                    ?: TelegramAccountStore.newAccountId()
            },
        )
    }
    var apiId by remember(addAccountMode) {
        mutableStateOf(
            settings.apiId.ifBlank { fallbackAcc?.apiId.orEmpty() },
        )
    }
    var apiHash by remember(addAccountMode) {
        mutableStateOf(
            settings.apiHash.ifBlank { fallbackAcc?.apiHash.orEmpty() },
        )
    }
    var phone by remember(addAccountMode) {
        mutableStateOf(if (addAccountMode) "" else auth.phone)
    }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM)) }
    var pendingPhoneStart by remember { mutableStateOf(false) }
    var pendingQrStart by remember { mutableStateOf(false) }
    var localHint by remember { mutableStateOf<String?>(null) }

    var pxType by remember(addAccountMode) { mutableStateOf(settings.proxyType) }
    var pxHost by remember(addAccountMode) { mutableStateOf(settings.proxyHost) }
    var pxPort by remember(addAccountMode) { mutableStateOf(settings.proxyPort) }
    var pxUser by remember(addAccountMode) { mutableStateOf(settings.proxyUser) }
    var pxPass by remember(addAccountMode) { mutableStateOf(settings.proxyPass) }
    var pxSecret by remember(addAccountMode) { mutableStateOf(settings.proxySecret) }

    val isTdInitializing = auth.step in setOf("Restoring", "Initializing", "WaitTdlibParameters", "LoggingOut")

    fun buildProxyOrNull(): ProxyConfig? =
        if (pxType == "none" || pxHost.isBlank()) null
        else ProxyConfig(pxType, pxHost.trim(), pxPort.toIntOrNull() ?: 1080, pxUser, pxPass, pxSecret)

    fun resolveTargetAccountId(): String {
        if (addAccountMode) {
            if (tempLoginId.isBlank() || tempLoginId == previousAccountId ||
                TelegramAccountStore.accountById(tempLoginId)?.sessionVerified == true
            ) {
                tempLoginId = TelegramAccountStore.newAccountId()
            }
            return tempLoginId
        }
        val existingVerified = TelegramAccountStore.accountById(auth.accountId)
            ?.takeIf { it.sessionVerified || it.telegramUserId != 0L }
            ?: TelegramAccountStore.activeAccount()?.takeIf { it.sessionVerified || it.telegramUserId != 0L }
        return existingVerified?.accountId ?: tempLoginId.ifBlank {
            TelegramAccountStore.newAccountId().also { tempLoginId = it }
        }
    }

    fun handleBackAbortAddIfNeeded() {
        val hasPendingAttempt = busy || savingConfig || pendingPhoneStart || pendingQrStart ||
            Graph.td.pendingLoginAccountIdOrNull() != null ||
            (addAccountMode && !auth.ready)
        if (hasPendingAttempt && !auth.ready) {
            activeJob?.cancel()
            activeJob = null
            pendingPhoneStart = false
            pendingQrStart = false
            busy = false
            savingConfig = false
            Graph.td.cancelPendingLoginAsync(previousAccountId, settings)
        }
        onBack()
    }

    BackHandler { handleBackAbortAddIfNeeded() }

    LaunchedEffect(auth.step) {
        if (auth.step == "Ready") {
            pendingPhoneStart = false
            pendingQrStart = false
            busy = false
            savingConfig = false
            settings.markTelegramSessionVerified(true)
            onDone()
        } else if (auth.step == "WaitPhoneNumber") {
            savingConfig = false
            if (pendingQrStart) {
                pendingQrStart = false
                runCatching { Graph.td.requestQr() }
                    .onFailure { Toast.makeText(ctx, it.message ?: "Gagal meminta QR", Toast.LENGTH_LONG).show() }
                busy = false
            } else if (pendingPhoneStart && phone.isNotBlank()) {
                pendingPhoneStart = false
                runCatching { Graph.td.submitPhone(phone) }
                    .onFailure { Toast.makeText(ctx, it.message ?: "Gagal mengirim OTP", Toast.LENGTH_LONG).show() }
                busy = false
            }
        } else if (auth.step == "Error" || auth.step == "MissingCredentials" || auth.step == "NativeUnavailable") {
            pendingPhoneStart = false
            pendingQrStart = false
            busy = false
            savingConfig = false
        }
    }

    fun run(block: suspend () -> Unit) {
        activeJob?.cancel()
        activeJob = scope.launch {
            busy = true
            localHint = null
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Terjadi kesalahan", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    /**
     * Menyimpan API ID, API Hash, dan Proxy ke preferensi lokal sementara (TANPA membuat ghost account slot)
     * lalu me-reinitialize instance TDLib secara sinkron agar `setTdlibParameters` memuat konfigurasi terbaru
     * sebelum tombol "Kirim kode OTP" ditekan.
     */
    fun saveConfigWithoutReset() {
        val cleanId = apiId.trim()
        val cleanHash = apiHash.trim()
        val idNum = cleanId.toIntOrNull() ?: 0
        if (idNum <= 0 || cleanHash.length != 32) {
            Toast.makeText(ctx, "API ID & API Hash (32 karakter) harus valid.", Toast.LENGTH_SHORT).show()
            return
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            savingConfig = true
            localHint = null
            try {
                // Simpan kredensial & proxy ke preferensi persisten sebagai konfigurasi lokal
                settings.setTelegramCreds(cleanId, cleanHash)
                settings.setProxy(pxType, pxHost, pxPort, pxUser, pxPass, pxSecret)

                val targetId = resolveTargetAccountId()
                val existingVerified = TelegramAccountStore.accountById(targetId)
                    ?.takeIf { it.sessionVerified || it.telegramUserId != 0L }

                // Hanya perbarui Account Store bila akun memang sudah terverifikasi sebelumnya.
                // JANGAN membuat slot akun baru sebelum AuthorizationStateReady!
                if (existingVerified != null && !addAccountMode) {
                    TelegramAccountStore.updateAccount(ctx, existingVerified.accountId) { acc ->
                        acc.copy(
                            apiId = cleanId,
                            apiHash = cleanHash,
                            proxyType = pxType,
                            proxyHost = pxHost,
                            proxyPort = pxPort,
                            proxyUser = pxUser,
                            proxyPass = pxPass,
                            proxySecret = pxSecret,
                        )
                    }
                }

                val ok = Graph.td.reinitialize(
                    apiId = idNum,
                    apiHash = cleanHash,
                    proxy = buildProxyOrNull(),
                    accountId = targetId,
                    phone = phone.trim(),
                    isPendingNewLogin = (existingVerified == null || addAccountMode),
                )
                if (ok) {
                    Toast.makeText(ctx, "Konfigurasi disimpan & TDLib siap menerima OTP", Toast.LENGTH_SHORT).show()
                } else {
                    localHint = "Konfigurasi tersimpan. TDLib sedang menghubungkan ulang; tunggu sebentar lalu tekan Kirim kode OTP."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Gagal menerapkan konfigurasi TDLib", Toast.LENGTH_LONG).show()
            } finally {
                savingConfig = false
            }
        }
    }

    fun startWithPhoneOrQr(useQr: Boolean) {
        if (busy || savingConfig || isTdInitializing) return
        val cleanId = apiId.trim()
        val cleanHash = apiHash.trim()
        val idNum = cleanId.toIntOrNull() ?: 0
        if (idNum <= 0 || cleanHash.length != 32) {
            showAdvanced = true
            localHint = "Masukkan API ID & API Hash Telegram Anda (32 karakter) dari my.telegram.org di panel Kustomisasi di bawah agar sesi terenkripsi dapat dimulai."
            return
        }
        if (!useQr && phone.isBlank()) {
            localHint = "Masukkan nomor telepon Telegram lengkap dengan kode negara (contoh: +62812xxxx)."
            return
        }
        val proxyCfg = buildProxyOrNull()
        val targetId = resolveTargetAccountId()
        val existingVerified = TelegramAccountStore.accountById(targetId)
            ?.takeIf { it.sessionVerified || it.telegramUserId != 0L }

        localHint = null
        settings.setTelegramCreds(cleanId, cleanHash)
        settings.setProxy(pxType, pxHost, pxPort, pxUser, pxPass, pxSecret)

        // Jika TDLib sudah terinisialisasi dengan kredensial & proxy terbaru pada tahap WaitPhoneNumber, kirim langsung tanpa restart.
        if (auth.step == "WaitPhoneNumber" && Graph.td.isCurrentConfigMatching(targetId, idNum, cleanHash, proxyCfg)) {
            if (useQr) run { Graph.td.requestQr() } else run { Graph.td.submitPhone(phone) }
            return
        }

        pendingQrStart = useQr
        pendingPhoneStart = !useQr
        activeJob?.cancel()
        activeJob = scope.launch {
            busy = true
            try {
                // JANGAN mendaftarkan slot akun baru ke TelegramAccountStore sebelum AuthorizationStateReady!
                val ready = Graph.td.reinitialize(
                    apiId = idNum,
                    apiHash = cleanHash,
                    proxy = proxyCfg,
                    accountId = targetId,
                    phone = if (useQr) "" else phone.trim(),
                    isPendingNewLogin = (existingVerified == null || addAccountMode),
                )
                if (!ready && !auth.ready) {
                    pendingQrStart = false
                    pendingPhoneStart = false
                    busy = false
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                pendingQrStart = false
                pendingPhoneStart = false
                busy = false
                throw e
            } catch (e: Exception) {
                busy = false
                pendingQrStart = false
                pendingPhoneStart = false
                Toast.makeText(ctx, e.message ?: "Gagal memulai TDLib", Toast.LENGTH_LONG).show()
            }
        }
    }

    val scrollState = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        PinnedScreenHeader(
            if (addAccountMode) "Tambah Akun Telegram" else "Masuk Telegram",
            onBack = { handleBackAbortAddIfNeeded() },
            scrolled = scrollState.value > 6,
        )
        Column(
            Modifier
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stepBadge(auth.step), color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                CloudStatusPill(connected = auth.ready, label = auth.accountSummary())
            }

            if (addAccountMode && previousAccountId.isNotBlank()) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Text(
                        text = "Mode Akun Baru: sesi akun sebelumnya tetap disimpan di folder terpisah dan tidak akan tertimpa.",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            AnimatedContent(
                targetState = auth.step,
                label = "loginStep",
                transitionSpec = {
                    if (t.motion == MotionLevel.OFF) fadeIn() togetherWith fadeOut()
                    else {
                        val fwd = stepOrder(targetState) >= stepOrder(initialState)
                        (slideInHorizontally { if (fwd) it / 3 else -it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { if (fwd) -it / 3 else it / 3 } + fadeOut())
                    }
                },
            ) { step ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (step) {
                        "Restoring", "Initializing", "WaitTdlibParameters", "LoggingOut" -> {
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                                Row(
                                    Modifier.padding(22.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    CircularProgressIndicator(Modifier.size(26.dp), color = t.accent, strokeWidth = 2.5.dp)
                                    Text(
                                        when (step) {
                                            "LoggingOut" -> "Mengakhiri sesi dan menghapus data lokal akun…"
                                            "Restoring", "Initializing" -> "Memeriksa sesi Telegram tersimpan dari perangkat…"
                                            else -> "Menyiapkan verifikasi nomor telepon…"
                                        },
                                        color = t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        "WaitPhoneNumber" -> {
                            Intro("Nomor telepon", "Masukkan nomor Telegram Anda dengan kode negara, mis. +62812xxxx.")
                            GlassField(phone, { phone = it }, "Nomor telepon (+62...)", keyboardType = KeyboardType.Phone)
                            PrimaryButton(
                                text = "Kirim kode OTP",
                                onClick = { startWithPhoneOrQr(useQr = false) },
                                modifier = Modifier.testTag("tg_submit_phone"),
                                loading = busy || savingConfig,
                                enabled = phone.isNotBlank() && !busy && !savingConfig && !isTdInitializing,
                            )
                            TelegramRetryTipBanner()
                            PrimaryButton(
                                text = "Masuk dengan kode QR",
                                onClick = { startWithPhoneOrQr(useQr = true) },
                                tonal = true,
                                enabled = !busy && !savingConfig && !isTdInitializing,
                            )
                        }
                        "WaitCode" -> {
                            Intro("Kode verifikasi OTP", "Kode OTP dikirim ke aplikasi Telegram atau SMS untuk ${auth.phone}.")
                            GlassField(code, { code = it }, "Kode OTP", keyboardType = KeyboardType.NumberPassword)
                            PrimaryButton(
                                text = "Verifikasi",
                                onClick = { run { Graph.td.submitCode(code) } },
                                modifier = Modifier.testTag("tg_submit_code"),
                                loading = busy,
                                enabled = code.isNotBlank() && !busy,
                            )
                        }
                        "WaitQr" -> {
                            Intro("Pindai dengan HP lain", "Di Telegram HP lain: Pengaturan → Perangkat → Hubungkan perangkat, lalu pindai kode ini.")
                            if (auth.qrLink.isNotEmpty()) {
                                QrCode(auth.qrLink, Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally))
                            }
                            PrimaryButton("Mulai ulang", {
                                Graph.td.resetSession()
                            }, tonal = true)
                        }
                        "WaitPassword" -> {
                            Intro("Verifikasi 2 langkah", if (auth.passwordHint.isNotEmpty()) "Petunjuk: ${auth.passwordHint}" else "Masukkan kata sandi 2FA akun Telegram Anda.")
                            GlassField(password, { password = it }, "Kata sandi 2FA", password = true)
                            PrimaryButton(
                                text = "Masuk",
                                onClick = { run { Graph.td.submitPassword(password) } },
                                modifier = Modifier.testTag("tg_submit_password"),
                                loading = busy,
                                enabled = password.isNotEmpty() && !busy,
                            )
                        }
                        "WaitRegistration" -> {
                            Intro("Akun baru", "Nomor ini belum terdaftar. Lengkapi nama untuk membuat akun.")
                            GlassField(first, { first = it }, "Nama depan")
                            GlassField(last, { last = it }, "Nama belakang (opsional)")
                            PrimaryButton("Daftar", { run { Graph.td.registerUser(first, last) } }, loading = busy, enabled = first.isNotBlank())
                        }
                        "Ready" -> Intro("Terhubung", "Sesi terverifikasi. Mengalihkan ke Nexora Cloud…")
                        else -> {
                            Intro(
                                if (addAccountMode) "Tambah Akun Telegram Baru" else "Masuk dengan Nomor Telegram",
                                "Masukkan nomor telepon (+62…) untuk menerima kode OTP atau pindai QR. Parameter teknis berada di panel lipat di bawah.",
                            )
                            GlassField(phone, { phone = it }, "Nomor telepon (+62...)", keyboardType = KeyboardType.Phone)
                            PrimaryButton(
                                text = "Kirim kode OTP",
                                onClick = { startWithPhoneOrQr(useQr = false) },
                                modifier = Modifier.testTag("tg_connect_button"),
                                loading = busy || savingConfig,
                                enabled = phone.isNotBlank() && !busy && !savingConfig && !isTdInitializing,
                            )
                            TelegramRetryTipBanner()
                            PrimaryButton(
                                text = "Masuk dengan kode QR",
                                onClick = { startWithPhoneOrQr(useQr = true) },
                                tonal = true,
                                enabled = !busy && !savingConfig && !isTdInitializing,
                            )
                        }
                    }

                    if (!addAccountMode && verifiedAccounts.isNotEmpty() && step !in setOf("WaitCode", "WaitPassword", "WaitRegistration", "LoggingOut")) {
                        PrimaryButton(
                            text = "+ Tambah Akun",
                            onClick = onStartAddAccount,
                            modifier = Modifier.fillMaxWidth().testTag("tg_login_add_account_button"),
                            icon = Icons.Rounded.Add,
                            tonal = true,
                            enabled = !busy,
                        )
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Telegram",
                        subtitle = if (saveSession) "Aktif — sesi TDLib terenkripsi sehingga tidak perlu OTP ulang."
                        else "Nonaktif — RAM/sesi sementara; bersih total saat aplikasi ditutup.",
                        checked = saveSession,
                        testTag = "tg_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM, it)
                        },
                    )

                    if (step !in setOf("WaitCode", "WaitPassword", "WaitRegistration", "Ready", "LoggingOut")) {
                        ExpandableAdvancedDrawer(
                            title = "Kustomisasi API ID / API Hash / Proxy",
                            expanded = showAdvanced,
                            testTag = "tg_advanced_drawer",
                            onToggle = { showAdvanced = !showAdvanced },
                        ) {
                            Text(
                                "Dapatkan API ID & API Hash pribadi gratis dari my.telegram.org → API development tools.",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                            GlassField(apiId, { apiId = it.filter(Char::isDigit) }, "API ID", keyboardType = KeyboardType.Number)
                            GlassField(apiHash, { apiHash = it.trim() }, "API Hash (32 karakter)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("none" to "Tanpa Proxy", "socks5" to "SOCKS5", "mtproto" to "MTProto").forEach { (id, label) ->
                                    val sel = pxType == id
                                    Box(
                                        Modifier.weight(1f).height(48.dp).clip(CircleShape)
                                            .background(if (sel) t.accent else t.accent.copy(alpha = 0.12f))
                                            .pressable { pxType = id },
                                        contentAlignment = Alignment.Center,
                                    ) { Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                }
                            }
                            if (pxType != "none") {
                                GlassField(pxHost, { pxHost = it }, "Host / IP server")
                                GlassField(pxPort, { pxPort = it.filter(Char::isDigit) }, "Port", keyboardType = KeyboardType.Number)
                                if (pxType == "socks5") {
                                    GlassField(pxUser, { pxUser = it }, "Username (opsional)")
                                    GlassField(pxPass, { pxPass = it }, "Password (opsional)", password = true)
                                } else {
                                    GlassField(pxSecret, { pxSecret = it }, "Secret MTProto")
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrimaryButton(
                                    text = if (savingConfig) "Menyiapkan TDLib…" else "Simpan Konfigurasi",
                                    onClick = { saveConfigWithoutReset() },
                                    modifier = Modifier.fillMaxWidth().testTag("tg_save_config_button"),
                                    icon = Icons.Rounded.Save,
                                    tonal = true,
                                    loading = savingConfig,
                                    enabled = apiId.isNotBlank() && apiHash.length == 32 && !savingConfig && !busy,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFDC2626).copy(alpha = 0.14f))
                                        .pressable { showResetConfirm = true }
                                        .testTag("tg_reset_session_button"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        androidx.compose.material3.Icon(
                                            imageVector = Icons.Rounded.DeleteForever,
                                            contentDescription = "Reset Sesi",
                                            tint = Color(0xFFDC2626),
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Reset Sesi",
                                            color = Color(0xFFDC2626),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    localHint?.let { hint ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Text(hint, color = Color(0xFFF59E0B), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                    if (auth.error.isNotEmpty()) {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Text(auth.error, color = Color(0xFFDC2626), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Konfirmasi Reset Sesi") },
            text = {
                Text("Yakin ingin mereset sesi TDLib akun ini? Data sesi lokal untuk akun ini akan dihapus tanpa mengganggu akun Telegram tersimpan lainnya.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        Graph.td.resetSession()
                        Toast.makeText(ctx, "Sesi akun Telegram direset", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("tg_reset_session_confirm"),
                ) {
                    Text("Ya, Reset Sesi", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun TelegramRetryTipBanner() {
    val t = Nx.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(t.accent.copy(alpha = 0.10f))
            .border(1.dp, t.accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("tg_retry_tip_banner"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.material3.Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = "Petunjuk login Telegram",
            tint = t.accent,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
        )
        Text(
            text = "Setelah masukan nomor loadingnya tekan kembali keberanda dan coba buat akun lagi dengan nomor yang sama",
            color = t.palette.text,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Intro(title: String, body: String) {
    val t = Nx.tokens
    Column(Modifier.padding(vertical = 6.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
        Text(body, color = t.palette.muted, fontSize = 14.sp)
    }
}
