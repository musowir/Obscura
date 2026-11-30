package com.obscura.gallery.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64

/**
 * Manages configuration and cryptographic salts/verification hashes.
 */
class VaultPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("obscura_secure_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_SALT = "vault_salt"
        private const val KEY_VERIFY_HASH = "vault_verify_hash"
        private const val KEY_DECOY_SALT = "decoy_salt"
        private const val KEY_DECOY_VERIFY_HASH = "decoy_verify_hash"
        private const val KEY_CAMOUFLAGE = "is_camouflage_enabled"
        private const val KEY_ANTI_SCREENSHOT = "is_anti_screenshot"
        private const val KEY_AUTOLOCK_SECONDS = "autolock_seconds"
        private const val KEY_BIOMETRICS = "is_biometrics_enabled"
        private const val KEY_DUAL_VAULT_ENABLED = "is_dual_vault_enabled"
        private const val KEY_WRAPPED_BIO_KEY = "wrapped_bio_key"
        private const val KEY_BIO_IV = "bio_iv"
    }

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

    var decoySalt: ByteArray?
        get() = prefs.getString(KEY_DECOY_SALT, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit().putString(KEY_DECOY_SALT, value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    var decoyVerificationHash: ByteArray?
        get() = prefs.getString(KEY_DECOY_VERIFY_HASH, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit().putString(KEY_DECOY_VERIFY_HASH, value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    val isVaultInitialized: Boolean
        get() = vaultSalt != null && verificationHash != null

    val isDecoyInitialized: Boolean
        get() = decoySalt != null && decoyVerificationHash != null

    var isCamouflageEnabled: Boolean
        get() = prefs.getBoolean(KEY_CAMOUFLAGE, false)
        set(value) = prefs.edit().putBoolean(KEY_CAMOUFLAGE, value).apply()

    var isAntiScreenshotEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_SCREENSHOT, true)
        set(value) = prefs.edit().putBoolean(KEY_ANTI_SCREENSHOT, value).apply()

    var autoLockTimeoutSeconds: Int
        get() = prefs.getInt(KEY_AUTOLOCK_SECONDS, 60) // default 1 minute
        set(value) = prefs.edit().putInt(KEY_AUTOLOCK_SECONDS, value).apply()

    var isBiometricsEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRICS, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRICS, value).apply()

    var isDualVaultEnabled: Boolean
        get() = prefs.getBoolean(KEY_DUAL_VAULT_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_DUAL_VAULT_ENABLED, value).apply()
}
