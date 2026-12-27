package com.nexoracloud.app

import android.app.Application
import android.content.Context
import android.content.Intent
import com.nexoracloud.app.data.AppHealthLogger
import com.nexoracloud.app.data.CrashStore
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.PrivateChannelStore
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.store.ActivityLog
import com.nexoracloud.app.data.vault.SafeRegistryStore
import com.nexoracloud.app.data.vault.VaultRepository
import com.nexoracloud.app.data.store.TrashStore
import com.nexoracloud.app.data.tdlib.TdRepository
import com.nexoracloud.app.transfer.TransferManager
import com.nexoracloud.app.util.DebugLogger

/** Penyimpan singleton aplikasi (TDLib + antrean transfer) dengan isolasi error per modul (Graceful Degradation). */
object Graph {
    lateinit var appContext: Context
        private set
    lateinit var td: TdRepository
        private set
    lateinit var transfers: TransferManager
        private set
    lateinit var log: ActivityLog
        private set
    lateinit var trash: TrashStore
        private set
    lateinit var vault: VaultRepository
        private set
    lateinit var safeRegistry: SafeRegistryStore
        private set
    lateinit var indexDb: NexoraIndexDb
        private set
    lateinit var privateChannels: PrivateChannelStore
        private set

    @Volatile
    private var graphInitialized = false

    private inline fun safeInit(module: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            runCatching {
                AppHealthLogger.logError(if (::appContext.isInitialized) appContext else null, module, "Init failed", t)
            }
        }
    }

    fun init(app: Application) {
        if (graphInitialized) return
        synchronized(this) {
            if (graphInitialized) return
            appContext = app.applicationContext

            // 1. Logger & storage lokal paling awal agar tidak pernah null saat modul lain init
            safeInit("DebugLogger") { DebugLogger.init(appContext) }
            safeInit("NexoraIndexDb") { indexDb = NexoraIndexDb(app) }
            safeInit("ActivityLog") { log = ActivityLog(app) }
            safeInit("TrashStore") { trash = TrashStore(app) }
            safeInit("VaultRepository") { vault = VaultRepository(app) }
            safeInit("SafeRegistryStore") { safeRegistry = SafeRegistryStore(app) }
            safeInit("PrivateChannelStore") { privateChannels = PrivateChannelStore(app) }

            // 2. SettingsStore setelah context & storage lokal siap
            val settings = try {
                SettingsStore.getCached(appContext)
            } catch (t: Throwable) {
                runCatching { AppHealthLogger.logError(appContext, "SettingsStore", "Init failed", t) }
                null
            }

            if (settings != null) {
                safeInit("FeatureSwitches") { FeatureSwitches.syncFrom(settings) }
                safeInit("TelegramAccountStore") {
                    com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, settings)
                }
                safeInit("TelegramAccountStore.sync") {
                    com.nexoracloud.app.data.tdlib.TelegramAccountStore.activeAccount()
                        ?.takeIf { it.sessionVerified || it.telegramUserId != 0L }
                        ?.let {
                            com.nexoracloud.app.data.tdlib.TelegramAccountStore.syncAccountToSettings(settings, it, clearIfNull = false)
                        }
                }
                safeInit("UnifiedCredentialStore") {
                    com.nexoracloud.app.data.UnifiedCredentialStore.ensureMigratedAndSynced(appContext, settings)
                }
            } else {
                safeInit("TelegramAccountStore") {
                    com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, null)
                }
            }

            // 3. TDLib & TransferManager paling akhir setelah seluruh dependensi & konfigurasi siap
            safeInit("TdRepository") { td = TdRepository(app) }

            val safeLog = if (::log.isInitialized) log else runCatching { ActivityLog(app) }.getOrNull()
            if (::td.isInitialized && safeLog != null) {
                safeInit("TransferManager") { transfers = TransferManager(app, td, safeLog) }
            } else {
                runCatching {
                    AppHealthLogger.logError(
                        appContext,
                        "TransferManager",
                        "Dilewati karena dependensi belum siap (td=${::td.isInitialized}, log=${safeLog != null})",
                    )
                }
            }

            graphInitialized = true
            runCatching {
                DebugLogger.system("INFO", "Nexora Cloud Graph diinisialisasi dengan Isolasi Error (Graceful Degradation)")
            }
        }
    }
}

class NexoraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                CrashStore.saveCrash(applicationContext, throwable)
                val intent = Intent(applicationContext, CrashActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                }
                applicationContext.startActivity(intent)
                android.os.Process.killProcess(android.os.Process.myPid())
                System.exit(10)
            } catch (e: Throwable) {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        try {
            Graph.init(this)
        } catch (t: Throwable) {
            AppHealthLogger.logError(this, "Graph.init", "Fatal error", t)
            CrashStore.saveCrash(this, t)
        }
    }
}
