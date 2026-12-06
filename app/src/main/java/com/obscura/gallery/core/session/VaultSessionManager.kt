package com.obscura.gallery.core.session

import android.app.Activity
import com.obscura.gallery.crypto.SecureMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.SecretKey

/**
 * Singleton managing vault session lifecycle, memory hygiene, background lock,
 * and external activity exemption tokens per Agent Brief §5 (P1-7).
 */
object VaultSessionManager {

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _isDecoyMode = MutableStateFlow(false)
    val isDecoyMode: StateFlow<Boolean> = _isDecoyMode.asStateFlow()

    private val _isPrivacyMaskActive = MutableStateFlow(false)
    val isPrivacyMaskActive: StateFlow<Boolean> = _isPrivacyMaskActive.asStateFlow()

    var keyMaterial: VaultKeyMaterial? = null
        private set

    // Backward-compatibility bridge for code expecting SecretKey
    val activeMasterKey: SecretKey?
        get() = null

    var lastInteractionTime: Long = System.currentTimeMillis()
        private set

    private var sessionJob = SupervisorJob()
    var sessionScope = CoroutineScope(Dispatchers.Default + sessionJob)
        private set

    private val activeExemptions = CopyOnWriteArrayList<ExemptionToken>()
    private val memoryCleaners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * Unlocks the vault session with a managed [VaultKeyMaterial] instance.
     */
    fun unlock(material: VaultKeyMaterial, isDecoy: Boolean = false) {
        if (_isUnlocked.value) {
            lock(force = true)
        }
        this.keyMaterial = material
        this._isDecoyMode.value = isDecoy
        this._isUnlocked.value = true
        this._isPrivacyMaskActive.value = false
        this.lastInteractionTime = System.currentTimeMillis()
    }

    /**
     * Unlocks the vault with raw VMK bytes, wrapping them into [VaultKeyMaterial]
     * and securely zeroizing the provided input array.
     */
    fun unlock(vmkBytes: ByteArray, isDecoy: Boolean = false) {
        try {
            val material = VaultKeyMaterial(vmkBytes)
            unlock(material, isDecoy)
        } finally {
            SecureMemory.wipe(vmkBytes)
        }
    }

    /**
     * Compatibility unlock method for legacy components.
     * Extracts raw bytes into [VaultKeyMaterial] and wipes the temporary copy.
     */
    fun unlock(key: SecretKey, isDecoy: Boolean = false) {
        val raw = key.encoded ?: ByteArray(32)
        try {
            val bytes = if (raw.size == 32) raw.clone() else ByteArray(32).apply {
                System.arraycopy(raw, 0, this, 0, minOf(raw.size, 32))
            }
            unlock(bytes, isDecoy)
        } finally {
            SecureMemory.wipe(raw)
        }
    }

    /**
     * Updates the timestamp of the last user interaction.
     */
    fun updateInteraction() {
        lastInteractionTime = System.currentTimeMillis()
    }

    /**
     * Registers a callback invoked during lock to clear bitmap/thumbnail caches in memory.
     */
    fun registerMemoryCleaner(cleaner: () -> Unit) {
        memoryCleaners.add(cleaner)
    }

    /**
     * Unregisters a memory cleaner callback.
     */
    fun unregisterMemoryCleaner(cleaner: () -> Unit) {
        memoryCleaners.remove(cleaner)
    }

    /**
     * Acquires an explicit exemption token for external system activities (photo picker or camera).
     */
    fun acquireExemption(type: ExemptionType): ExemptionToken {
        val token = ExemptionToken(type)
        activeExemptions.add(token)
        return token
    }

    /**
     * Releases an exemption token.
     */
    fun releaseExemption(token: ExemptionToken) {
        activeExemptions.remove(token)
    }

    /**
     * Checks if there is any active, non-expired exemption token.
     * Purges expired tokens automatically.
     */
    fun hasActiveExemption(): Boolean {
        activeExemptions.removeAll { !it.isValid() }
        return activeExemptions.isNotEmpty()
    }

    /**
     * Clears all active exemptions.
     */
    fun clearExemptions() {
        activeExemptions.clear()
    }

    /**
     * Controls the visibility of the neutral privacy mask (e.g., during app switcher / recents).
     */
    fun setPrivacyMask(active: Boolean) {
        _isPrivacyMaskActive.value = active
    }

    /**
     * Locks the vault immediately, cancelling all background decryption jobs,
     * wiping in-memory caches, and zeroizing the raw key buffers in place.
     *
     * @param force if true, ignores active exemptions and forces an immediate lock.
     */
    fun lock(force: Boolean = false) {
        if (!force && hasActiveExemption()) {
            return
        }

        // 1. Cancel all in-flight decryption coroutines
        sessionJob.cancelChildren()
        sessionJob = SupervisorJob()
        sessionScope = CoroutineScope(Dispatchers.Default + sessionJob)

        // 2. Invoke memory cache purges (bitmaps, thumbnails)
        for (cleaner in memoryCleaners) {
            try {
                cleaner.invoke()
            } catch (ignored: Throwable) {}
        }

        // 3. Zeroize actual key buffers in RAM
        keyMaterial?.zeroize()
        keyMaterial = null

        // 4. Update session states
        if (force) {
            clearExemptions()
        }
        _isUnlocked.value = false
        _isDecoyMode.value = false
    }

    /**
     * Called when an activity stops. Locks immediately unless an explicit exemption is held.
     */
    @Suppress("UNUSED_PARAMETER")
    fun onActivityStopped(activity: Activity?) {
        if (!hasActiveExemption()) {
            lock(force = false)
        }
    }

    /**
     * Coordinates UI-hidden memory trim callbacks with active session state.
     * While unlocked (e.g. during an exempted system document picker or background import),
     * only volatile UI caches such as decoded thumbnails may be evicted; closing the catalog
     * database or wiping key buffers happens strictly on lock or when already locked.
     */
    fun onTrimMemory(
        uiHiddenOrHigher: Boolean,
        evictVolatileUiCaches: () -> Unit,
        purgeLockedCaches: () -> Unit
    ) {
        if (!uiHiddenOrHigher) return
        if (_isUnlocked.value) {
            evictVolatileUiCaches()
        } else {
            purgeLockedCaches()
        }
    }

    /**
     * Returns true if the vault should auto-lock based on idle elapsed time.
     */
    fun shouldAutoLock(timeoutSeconds: Int): Boolean {
        if (!_isUnlocked.value) return false
        if (hasActiveExemption()) return false
        if (timeoutSeconds <= 0) return true
        val elapsed = (System.currentTimeMillis() - lastInteractionTime) / 1000
        return elapsed >= timeoutSeconds
    }
}
