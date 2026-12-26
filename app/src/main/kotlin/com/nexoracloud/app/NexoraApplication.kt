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

    fun init(app: Application) {
        if (::td.isInitialized) return
        appContext = app.applicationContext

        try {
            DebugLogger.init(appContext)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "DebugLogger", "Init failed", t)
        }

        val settings = try {
            SettingsStore.getCached(appContext)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "SettingsStore", "Init failed", t)
            null
        }

        if (settings != null) {
            try {
                FeatureSwitches.syncFrom(settings)
            } catch (t: Throwable) {
                AppHealthLogger.logError(appContext, "FeatureSwitches", "Sync failed", t)
            }
            try {
                com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, settings)
            } catch (t: Throwable) {
                AppHealthLogger.logError(appContext, "TelegramAccountStore", "Ensure initialized failed", t)
            }
            try {
                com.nexoracloud.app.data.tdlib.TelegramAccountStore.activeAccount()?.let {
                    com.nexoracloud.app.data.tdlib.TelegramAccountStore.syncAccountToSettings(settings, it)
                }
            } catch (t: Throwable) {
                AppHealthLogger.logError(appContext, "TelegramAccountStore", "Sync active account failed", t)
            }
        } else {
            try {
                com.nexoracloud.app.data.tdlib.TelegramAccountStore.ensureInitialized(appContext, null)
            } catch (t: Throwable) {
                AppHealthLogger.logError(appContext, "TelegramAccountStore", "Ensure initialized fallback failed", t)
            }
        }

        try {
            indexDb = NexoraIndexDb(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "NexoraIndexDb", "Init failed", t)
        }

        try {
            log = ActivityLog(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "ActivityLog", "Init failed", t)
        }

        try {
            trash = TrashStore(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "TrashStore", "Init failed", t)
        }

        try {
            vault = VaultRepository(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "VaultRepository", "Init failed", t)
        }

        try {
            safeRegistry = SafeRegistryStore(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "SafeRegistryStore", "Init failed", t)
        }

        try {
            privateChannels = PrivateChannelStore(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "PrivateChannelStore", "Init failed", t)
        }

        try {
            td = TdRepository(app)
        } catch (t: Throwable) {
            AppHealthLogger.logError(appContext, "TdRepository", "Init failed", t)
        }

        val safeLog = if (::log.isInitialized) log else runCatching { ActivityLog(app) }.getOrNull()
        if (::td.isInitialized && safeLog != null) {
            try {
                transfers = TransferManager(app, td, safeLog)
            } catch (t: Throwable) {
                AppHealthLogger.logError(appContext, "TransferManager", "Init failed", t)
            }
        } else {
            AppHealthLogger.logError(
                appContext,
                "TransferManager",
                "Dilewati karena dependensi belum siap (td=${::td.isInitialized}, log=${safeLog != null})",
            )
        }

        DebugLogger.system("INFO", "Nexora Cloud Graph diinisialisasi dengan Isolasi Error (Graceful Degradation)")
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
