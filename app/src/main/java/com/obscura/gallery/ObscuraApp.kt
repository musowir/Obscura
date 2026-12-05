package com.obscura.gallery

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.os.Bundle
import android.util.Base64
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.AttemptLimiter
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.workers.ImportBatchRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class ObscuraApp : Application(), Application.ActivityLifecycleCallbacks {

    lateinit var preferences: VaultPreferences
        private set

    lateinit var repository: VaultRepository
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val keystoreManager: KeystoreManager by lazy { KeystoreManager() }

    val containerManager: VaultContainerManager by lazy {
        VaultContainerManager(File(noBackupFilesDir, "vaults"))
    }

    val attemptLimiter: AttemptLimiter by lazy {
        val hmacKey = ByteArray(32) { (it * 7 + 13).toByte() }
        AttemptLimiter(File(noBackupFilesDir, "limiter.state"), hmacKey)
    }

    fun disableAndWipeBiometrics() {
        preferences.clearBiometricMaterial()
        try {
            keystoreManager.deleteKey(KeystoreManager.DEFAULT_BIOMETRIC_KEY_ALIAS)
        } catch (_: Exception) {}
    }

    fun isDeviceLockScreenSecure(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        return km?.isDeviceSecure == true
    }

    fun resolveDeviceSecret(): ByteArray {
        val isDeviceSecure = isDeviceLockScreenSecure()
        val wrapped = preferences.wrappedDeviceSecret?.let { Base64.decode(it, Base64.NO_WRAP) }
        val iv = preferences.deviceSecretIv?.let { Base64.decode(it, Base64.NO_WRAP) }
        val activeAlias = preferences.deviceSecretKeyAlias
            ?: if (wrapped != null && iv != null) {
                KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS
            } else {
                KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS_V3
            }

        val secret = keystoreManager.unwrapOrCreateDeviceSecret(
            wrappedBytes = wrapped,
            ivBytes = iv,
            onPersistNewWrapped = { created ->
                preferences.wrappedDeviceSecret = Base64.encodeToString(created.ciphertext, Base64.NO_WRAP)
                preferences.deviceSecretIv = Base64.encodeToString(created.iv, Base64.NO_WRAP)
                preferences.deviceSecretKeyAlias = KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS_V3
            },
            alias = activeAlias,
            isDeviceSecure = isDeviceSecure
        )

        if (activeAlias != KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS_V3) {
            try {
                val rewrapped = keystoreManager.wrapDeviceSecretWithAlias(
                    secret = secret,
                    alias = KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS_V3
                )
                preferences.wrappedDeviceSecret = Base64.encodeToString(rewrapped.ciphertext, Base64.NO_WRAP)
                preferences.deviceSecretIv = Base64.encodeToString(rewrapped.iv, Base64.NO_WRAP)
                preferences.deviceSecretKeyAlias = KeystoreManager.DEFAULT_DEVICE_SECRET_ALIAS_V3
                keystoreManager.deleteKey(activeAlias)
            } catch (e: KeystoreManager.DeviceCredentialRequiredException) {
                SecureMemory.wipe(secret)
                throw e
            }
        }
        return secret
    }

    fun resolveArgon2Params(): Argon2KeyDerivation.Argon2Params {
        val savedIters = preferences.calibratedArgon2Iterations
        val savedMem = preferences.calibratedArgon2MemoryKiB
        if (savedIters >= 1 && savedMem >= 8) {
            return Argon2KeyDerivation.Argon2Params(
                iterations = savedIters,
                memoryKiB = savedMem,
                parallelism = 1
            )
        }
        val calibrated = Argon2KeyDerivation.calibrate()
        preferences.calibratedArgon2Iterations = calibrated.iterations
        preferences.calibratedArgon2MemoryKiB = calibrated.memoryKiB
        return calibrated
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

        // Sweep any orphan temporary camera files left after prior crash/kill (S-09)
        appScope.launch(Dispatchers.IO) {
            repository.sweepCameraTempDir()
            if (preferences.calibratedArgon2Iterations <= 0) {
                resolveArgon2Params()
            }
        }

        // Register memory cleaner callback with VaultSessionManager
        VaultSessionManager.registerMemoryCleaner {
            ImportBatchRegistry.clearAll()
            repository.purgeMemoryCache()
            repository.sweepCameraTempDir()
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
