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
        val stateFile = File(noBackupFilesDir, "limiter.state")
        val initialKey = loadOrCreateInitialLimiterKey()
        val legacyFallback = if (!preferences.isLimiterHkdfMigrated && stateFile.exists()) {
            AttemptLimiter.legacyPreMigrationKey()
        } else {
            null
        }
        try {
            AttemptLimiter(
                stateFile = stateFile,
                hmacKey = initialKey,
                allowLegacyV1FallbackKey = legacyFallback
            )
        } finally {
            java.util.Arrays.fill(initialKey, 0.toByte())
            legacyFallback?.let { java.util.Arrays.fill(it, 0.toByte()) }
        }
    }

    private fun loadOrCreateInitialLimiterKey(): ByteArray {
        val wrapped = preferences.wrappedLimiterKey?.let { Base64.decode(it, Base64.NO_WRAP) }
        val iv = preferences.limiterKeyIv?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (wrapped != null && iv != null) {
            keystoreManager.unwrapLimiterHmacKey(wrapped, iv)?.let { return it }
        }
        val randomBootstrap = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        return try {
            val sealed = keystoreManager.wrapLimiterHmacKey(randomBootstrap)
            preferences.wrappedLimiterKey = Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP)
            preferences.limiterKeyIv = Base64.encodeToString(sealed.iv, Base64.NO_WRAP)
            randomBootstrap.clone()
        } finally {
            java.util.Arrays.fill(randomBootstrap, 0.toByte())
        }
    }

    private fun ensureLimiterBoundToDeviceSecret(deviceSecret: ByteArray) {
        if (preferences.isLimiterHkdfMigrated && preferences.wrappedLimiterKey != null && preferences.limiterKeyIv != null) {
            return
        }
        val derivedKey = AttemptLimiter.deriveDeviceBoundHmacKey(deviceSecret)
        val legacyKey = if (!preferences.isLimiterHkdfMigrated) AttemptLimiter.legacyPreMigrationKey() else null
        try {
            attemptLimiter.migrateToDeviceBoundKey(derivedKey, legacyKey)
            val sealed = keystoreManager.wrapLimiterHmacKey(derivedKey)
            preferences.wrappedLimiterKey = Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP)
            preferences.limiterKeyIv = Base64.encodeToString(sealed.iv, Base64.NO_WRAP)
            preferences.isLimiterHkdfMigrated = true
        } finally {
            java.util.Arrays.fill(derivedKey, 0.toByte())
            legacyKey?.let { java.util.Arrays.fill(it, 0.toByte()) }
        }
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
        ensureLimiterBoundToDeviceSecret(secret)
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
        VaultSessionManager.onTrimMemory(
            uiHiddenOrHigher = level >= TRIM_MEMORY_UI_HIDDEN,
            evictVolatileUiCaches = { repository.evictThumbnailCache() },
            purgeLockedCaches = { repository.purgeMemoryCache() }
        )
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {
        VaultSessionManager.updateInteraction()
    }
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
