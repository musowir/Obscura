package com.obscura.gallery.core.session

/**
 * Types of external activities exempted from immediate background lock.
 * Strictly restricted to system photo pickers and the camera.
 */
enum class ExemptionType {
    SYSTEM_PICKER,
    CAMERA,
    DEVICE_CREDENTIAL,
    BACKGROUND_IMPORT
}

/**
 * An explicit token granting temporary exemption from background lock when an external
 * system activity (such as the system photo picker or camera capture) takes foreground focus.
 *
 * Tokens expire automatically after [MAX_DURATION_MS] (default 5 minutes) to prevent
 * accidental indefinite unlocking if an external process crashes or never returns.
 */
class ExemptionToken internal constructor(
    val type: ExemptionType,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_MAX_DURATION_MS = 5 * 60 * 1000L // 5 minutes
    }

    @Volatile
    var isReleased: Boolean = false
        private set

    /**
     * Releases this exemption, allowing background lock to engage normally.
     */
    fun release() {
        if (!isReleased) {
            isReleased = true
            VaultSessionManager.releaseExemption(this)
        }
    }

    /**
     * Returns true if this token is active and has not expired.
     */
    fun isValid(maxDurationMs: Long = DEFAULT_MAX_DURATION_MS): Boolean {
        return !isReleased && (System.currentTimeMillis() - createdAtEpochMs < maxDurationMs)
    }
}
