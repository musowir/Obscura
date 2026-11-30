package com.obscura.gallery

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository

class ObscuraApp : Application(), Application.ActivityLifecycleCallbacks {

    lateinit var preferences: VaultPreferences
        private set

    lateinit var repository: VaultRepository
        private set

    private var activeActivities = 0

    override fun onCreate() {
        super.onCreate()
        preferences = VaultPreferences(this)
        repository = VaultRepository(this)

        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        activeActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        activeActivities--
        if (activeActivities <= 0) {
            // App went into background: lock only if not in middle of external picker
            if (preferences.autoLockTimeoutSeconds == 0 && !VaultSession.isPickerActive) {
                VaultSession.lock()
                repository.purgeMemoryCache()
            }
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
        VaultSession.updateInteraction()
    }
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
