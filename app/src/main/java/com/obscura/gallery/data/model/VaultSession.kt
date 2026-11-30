package com.obscura.gallery.data.model

import com.obscura.gallery.crypto.SecureMemory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.crypto.SecretKey

/**
 * Singleton managing the active authenticated in-memory vault session.
 * Master keys are zeroized upon lock.
 */
object VaultSession {

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _isDecoyMode = MutableStateFlow(false)
    val isDecoyMode: StateFlow<Boolean> = _isDecoyMode.asStateFlow()

    var activeMasterKey: SecretKey? = null
        private set

    var lastInteractionTime: Long = System.currentTimeMillis()
        private set

    /**
     * Set to true when an external picker (Photo Picker, SAF, Camera) is in flight.
     * Prevents onStop/onResume from prematurely locking the vault.
     */
    var isPickerActive: Boolean = false

    fun unlock(key: SecretKey, isDecoy: Boolean = false) {
        this.activeMasterKey = key
        this._isDecoyMode.value = isDecoy
        this._isUnlocked.value = true
        this.lastInteractionTime = System.currentTimeMillis()
        this.isPickerActive = false
    }

    fun updateInteraction() {
        lastInteractionTime = System.currentTimeMillis()
    }

    fun lock(force: Boolean = false) {
        if (isPickerActive && !force) return
        activeMasterKey?.encoded?.let { rawBytes ->
            SecureMemory.wipe(rawBytes)
        }
        activeMasterKey = null
        _isUnlocked.value = false
        _isDecoyMode.value = false
        isPickerActive = false
    }

    fun shouldAutoLock(timeoutSeconds: Int): Boolean {
        if (!_isUnlocked.value) return false
        if (isPickerActive) return false
        if (timeoutSeconds <= 0) return true
        val elapsed = (System.currentTimeMillis() - lastInteractionTime) / 1000
        return elapsed >= timeoutSeconds
    }
}
