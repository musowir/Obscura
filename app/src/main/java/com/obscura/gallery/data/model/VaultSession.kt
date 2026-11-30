package com.obscura.gallery.data.model

import com.obscura.gallery.core.session.ExemptionToken
import com.obscura.gallery.core.session.ExemptionType
import com.obscura.gallery.core.session.VaultKeyMaterial
import com.obscura.gallery.core.session.VaultSessionManager
import kotlinx.coroutines.flow.StateFlow
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Facade for vault session management, delegating to [VaultSessionManager]
 * to enforce memory hygiene, buffer zeroing, and external activity exemption tokens.
 */
object VaultSession {

    val isUnlocked: StateFlow<Boolean>
        get() = VaultSessionManager.isUnlocked

    val isDecoyMode: StateFlow<Boolean>
        get() = VaultSessionManager.isDecoyMode

    val keyMaterial: VaultKeyMaterial?
        get() = VaultSessionManager.keyMaterial

    /**
     * Legacy compatibility property.
     * Note: Prefer using [VaultSessionManager.keyMaterial] with raw buffer zeroing guarantees.
     */
    val activeMasterKey: SecretKey?
        get() = VaultSessionManager.keyMaterial?.withVmk { SecretKeySpec(it, "AES") }

    val lastInteractionTime: Long
        get() = VaultSessionManager.lastInteractionTime

    private var activePickerExemption: ExemptionToken? = null

    /**
     * Legacy compatibility flag. Setting to true acquires an [ExemptionToken]
     * for system pickers; setting to false releases it.
     */
    var isPickerActive: Boolean
        get() = VaultSessionManager.hasActiveExemption()
        set(value) {
            if (value) {
                if (activePickerExemption == null || !activePickerExemption!!.isValid()) {
                    activePickerExemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)
                }
            } else {
                activePickerExemption?.release()
                activePickerExemption = null
            }
        }

    fun unlock(key: SecretKey, isDecoy: Boolean = false) {
        VaultSessionManager.unlock(key, isDecoy)
    }

    fun unlock(vmkBytes: ByteArray, isDecoy: Boolean = false) {
        VaultSessionManager.unlock(vmkBytes, isDecoy)
    }

    fun unlock(material: VaultKeyMaterial, isDecoy: Boolean = false) {
        VaultSessionManager.unlock(material, isDecoy)
    }

    fun updateInteraction() {
        VaultSessionManager.updateInteraction()
    }

    fun lock(force: Boolean = false) {
        activePickerExemption?.release()
        activePickerExemption = null
        VaultSessionManager.lock(force)
    }

    fun shouldAutoLock(timeoutSeconds: Int): Boolean {
        return VaultSessionManager.shouldAutoLock(timeoutSeconds)
    }

    fun acquireExemption(type: ExemptionType): ExemptionToken {
        return VaultSessionManager.acquireExemption(type)
    }
}
