package com.nexoracloud.app

import android.app.Application
import android.content.Context
import android.content.Intent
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

/** Penyimpan singleton aplikasi (TDLib + antrean transfer). */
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

    fun init(app: Application) {
        if (::td.isInitialized) return
        appContext = app.applicationContext
        runCatching { DebugLogger.init(appContext) }
            .onFailure { CrashStore.recordInitError("DebugLogger.init: ${it.message}") }

        val settings = runCatching { SettingsStore.getCached(appContext) }.getOrElse {
            runCatching { SettingsStore(appContext) }.onFailure {
                CrashStore.recordInitError("SettingsStore init: ${it.message}")
            }.getOrNull()
        }

        if (settings != null) {
            runCatching { FeatureSwitches.syncFrom(settings) }
                .onFailure { CrashStore.recordInitError("FeatureSwitches.syncFrom: ${it.message}") }
            runCatching { com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, settings) }
                .onFailure { CrashStore.recordInitError("TelegramAccountStore.ensureInitialized: ${it.message}") }
            runCatching {
                com.nexoracloud.app.data.tdlib.TelegramAccountStore.activeAccount()?.let {
                    com.nexoracloud.app.data.tdlib.TelegramAccountStore.syncAccountToSettings(settings, it)
                }
            }.onFailure { CrashStore.recordInitError("TelegramAccountStore sync: ${it.message}") }
        } else {
            runCatching { com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, null) }
                .onFailure { CrashStore.recordInitError("TelegramAccountStore.ensureInitialized (no settings): ${it.message}") }
        }

        runCatching { indexDb = NexoraIndexDb(app) }
            .onFailure { CrashStore.recordInitError("NexoraIndexDb init: ${it.message}") }
        runCatching { log = ActivityLog(app) }
            .onFailure { CrashStore.recordInitError("ActivityLog init: ${it.message}") }
        runCatching { trash = TrashStore(app) }
            .onFailure { CrashStore.recordInitError("TrashStore init: ${it.message}") }
        runCatching { vault = VaultRepository(app) }
            .onFailure { CrashStore.recordInitError("VaultRepository init: ${it.message}") }
        runCatching { safeRegistry = SafeRegistryStore(app) }
            .onFailure { CrashStore.recordInitError("SafeRegistryStore init: ${it.message}") }
        runCatching { privateChannels = PrivateChannelStore(app) }
            .onFailure { CrashStore.recordInitError("PrivateChannelStore init: ${it.message}") }

        td = runCatching { TdRepository(app) }.getOrElse {
            CrashStore.recordInitError("TdRepository init failed: ${it.message}")
            TdRepository(app)
        }
        transfers = runCatching { TransferManager(app, td, log) }.getOrElse {
            CrashStore.recordInitError("TransferManager init failed: ${it.message}")
            TransferManager(app, td, ActivityLog(app))
        }
        DebugLogger.system("INFO", "Nexora Cloud Graph diinisialisasi secara aman (dengan pencatatan init error)")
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
            CrashStore.recordInitError("Graph.init fatal: ${t.message}")
            CrashStore.saveCrash(this, t)
        }
    }
}
