package com.obscura.gallery

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.obscura.gallery.core.crypto.AttemptLimiter
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import java.io.File

class ObscuraApp : Application(), Application.ActivityLifecycleCallbacks {

    lateinit var preferences: VaultPreferences
        private set

    lateinit var repository: VaultRepository
        private set

    val containerManager: VaultContainerManager by lazy {
        VaultContainerManager(File(noBackupFilesDir, "vaults"))
    }

    val attemptLimiter: AttemptLimiter by lazy {
        val hmacKey = ByteArray(32) { (it * 7 + 13).toByte() }
        AttemptLimiter(File(noBackupFilesDir, "limiter.state"), hmacKey)
    }

    private var activeActivities = 0

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val crashFile = File(noBackupFilesDir, "debug_last_crash.txt")
                    crashFile.writeText(
                        "Thread: ${thread.name}\n${throwable.stackTraceToString().take(4000)}"
                    )
                } catch (_: Throwable) {}
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        preferences = VaultPreferences(this)
        repository = VaultRepository(this)

        // Register memory cleaner callback with VaultSessionManager
        VaultSessionManager.registerMemoryCleaner {
            repository.purgeMemoryCache()
        }

        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        activeActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        activeActivities--
        if (activeActivities <= 0) {
            // App went into background: lock immediately unless an explicit exemption is held
            VaultSessionManager.onActivityStopped(activity)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            repository.purgeMemoryCache()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {
        VaultSessionManager.updateInteraction()
    }
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
