package com.obscura.gallery.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.obscura.gallery.ui.designsystem.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages vault configuration without leaking sensitive state or decoy existence.
 */
class VaultPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("obscura_secure_prefs", Context.MODE_PRIVATE)

    init {
        // Scrub any legacy preference keys that previously hinted at dual-vault state
        if (prefs.contains("decoy_salt") || prefs.contains("decoy_verify_hash") || prefs.contains("is_dual_vault_enabled")) {
            prefs.edit()
                .remove("decoy_salt")
                .remove("decoy_verify_hash")
                .remove("is_dual_vault_enabled")
                .apply()
        }
    }

    companion object {
        private const val KEY_SALT = "vault_salt"
        private const val KEY_VERIFY_HASH = "vault_verify_hash"
        private const val KEY_ANTI_SCREENSHOT = "is_anti_screenshot"
        private const val KEY_AUTOLOCK_SECONDS = "autolock_seconds"
        private const val KEY_BIOMETRICS = "is_biometrics_enabled"
        private const val KEY_MOVE_MODE = "is_move_mode_enabled"
        private const val KEY_EXIF_STRIP_EXPORT = "is_exif_strip_export"
        private const val KEY_WRAPPED_BIO_KEY = "wrapped_bio_key"
        private const val KEY_BIO_IV = "bio_iv"
        private const val KEY_THEME_MODE = "ui_theme_mode"
        private const val KEY_DYNAMIC_COLOR = "ui_dynamic_color"
        private const val KEY_BREAK_IN_ENABLED = "is_break_in_enabled"
        private const val KEY_BREAK_IN_THRESHOLD = "break_in_threshold"
        private const val KEY_DISCREET_ALIAS = "discreet_launcher_alias"
        private const val KEY_GRID_COLUMNS = "grid_columns"
    }

    private val _themeModeFlow = MutableStateFlow(readThemeMode())
    val themeModeFlow: StateFlow<ThemeMode> = _themeModeFlow.asStateFlow()

    private val _dynamicColorFlow = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_COLOR, true))
    val dynamicColorFlow: StateFlow<Boolean> = _dynamicColorFlow.asStateFlow()

    private val _antiScreenshotFlow = MutableStateFlow(prefs.getBoolean(KEY_ANTI_SCREENSHOT, true))
    val antiScreenshotFlow: StateFlow<Boolean> = _antiScreenshotFlow.asStateFlow()

    var wrappedBiometricKey: String?
        get() = prefs.getString(KEY_WRAPPED_BIO_KEY, null)
        set(value) = prefs.edit().putString(KEY_WRAPPED_BIO_KEY, value).apply()

    var biometricIv: String?
        get() = prefs.getString(KEY_BIO_IV, null)
        set(value) = prefs.edit().putString(KEY_BIO_IV, value).apply()

    var vaultSalt: ByteArray?
        get() = prefs.getString(KEY_SALT, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit().putString(KEY_SALT, value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    var verificationHash: ByteArray?
        get() = prefs.getString(KEY_VERIFY_HASH, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit().putString(KEY_VERIFY_HASH, value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    val isVaultInitialized: Boolean
        get() = vaultSalt != null && verificationHash != null

    var isAntiScreenshotEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_SCREENSHOT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ANTI_SCREENSHOT, value).apply()
            _antiScreenshotFlow.value = value
        }

    var autoLockTimeoutSeconds: Int
        get() = prefs.getInt(KEY_AUTOLOCK_SECONDS, 60)
        set(value) = prefs.edit().putInt(KEY_AUTOLOCK_SECONDS, value).apply()

    var isBiometricsEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRICS, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRICS, value).apply()

    var isMoveModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_MOVE_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_MOVE_MODE, value).apply()

    var isExifStripOnExport: Boolean
        get() = prefs.getBoolean(KEY_EXIF_STRIP_EXPORT, true)
        set(value) = prefs.edit().putBoolean(KEY_EXIF_STRIP_EXPORT, value).apply()

    var themeMode: ThemeMode
        get() = _themeModeFlow.value
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value.name).apply()
            _themeModeFlow.value = value
        }

    private fun readThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.TRUE_DARK.name)
        return try {
            ThemeMode.valueOf(raw ?: ThemeMode.TRUE_DARK.name)
        } catch (_: Exception) {
            ThemeMode.TRUE_DARK
        }
    }

    var isDynamicColorEnabled: Boolean
        get() = _dynamicColorFlow.value
        set(value) {
            prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, value).apply()
            _dynamicColorFlow.value = value
        }

    var isBreakInDetectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_BREAK_IN_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_BREAK_IN_ENABLED, value).apply()

    var breakInThreshold: Int
        get() = prefs.getInt(KEY_BREAK_IN_THRESHOLD, 3).coerceIn(2, 10)
        set(value) = prefs.edit().putInt(KEY_BREAK_IN_THRESHOLD, value.coerceIn(2, 10)).apply()

    var discreetAlias: String
        get() = prefs.getString(KEY_DISCREET_ALIAS, "DEFAULT") ?: "DEFAULT"
        set(value) = prefs.edit().putString(KEY_DISCREET_ALIAS, value).apply()

    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLUMNS, 3).coerceIn(2, 6)
        set(value) = prefs.edit().putInt(KEY_GRID_COLUMNS, value.coerceIn(2, 6)).apply()
}
