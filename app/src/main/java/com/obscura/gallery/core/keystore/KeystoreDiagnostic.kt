package com.obscura.gallery.core.keystore

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import androidx.biometric.BiometricManager
import java.security.KeyFactory
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Hardware security diagnostics utility for evaluating Android Keystore and biometric
 * capabilities per Agent Brief §5 (P1-2).
 *
 * Probes the target device (e.g. owner's iQOO Neo 9 Pro) for StrongBox availability,
 * hardware security level (Software, TEE, or StrongBox), and strong biometric enrollment.
 */
object KeystoreDiagnostic {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PROBE_KEY_ALIAS = "obscura_hardware_security_probe_key"

    enum class SecurityLevel {
        STRONGBOX,
        TRUSTED_ENVIRONMENT,
        SOFTWARE,
        UNKNOWN
    }

    data class DiagnosticResult(
        val deviceModel: String,
        val androidVersion: Int,
        val hasStrongBoxFeature: Boolean,
        val strongBoxProbeSuccess: Boolean,
        val resolvedSecurityLevel: SecurityLevel,
        val biometricStatus: String,
        val biometricStrongEnrolled: Boolean,
        val details: String
    ) {
        fun toMarkdown(): String {
            return """
                # Device Security Diagnostics: $deviceModel
                
                - **Android API Level:** $androidVersion
                - **StrongBox Feature Flag (PackageManager):** ${if (hasStrongBoxFeature) "Supported" else "Not Present"}
                - **StrongBox Key Creation Probe:** ${if (strongBoxProbeSuccess) "SUCCESS" else "FAILED / FALLBACK TO TEE"}
                - **Key Hardware Security Level:** $resolvedSecurityLevel
                - **Biometric Strong Status:** $biometricStatus (Enrolled: $biometricStrongEnrolled)
                
                ### Technical Summary
                $details
            """.trimIndent()
        }
    }

    /**
     * Executes the hardware probe safely on the current device and generates a DiagnosticResult.
     */
    fun runDiagnostic(context: Context): DiagnosticResult {
        val pm = context.packageManager
        val hasStrongBoxFeature = pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        val biometricManager = BiometricManager.from(context)
        val canAuthStrong = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        val (biometricStatusStr, isEnrolled) = when (canAuthStrong) {
            BiometricManager.BIOMETRIC_SUCCESS -> Pair("BIOMETRIC_SUCCESS", true)
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Pair("BIOMETRIC_ERROR_NONE_ENROLLED", false)
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> Pair("BIOMETRIC_ERROR_NO_HARDWARE", false)
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> Pair("BIOMETRIC_ERROR_HW_UNAVAILABLE", false)
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> Pair("BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED", false)
            else -> Pair("UNKNOWN ($canAuthStrong)", false)
        }

        var strongBoxSuccess = false
        var resolvedLevel = SecurityLevel.UNKNOWN
        val detailBuilder = StringBuilder()

        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        // Step 1: Probe StrongBox key creation
        try {
            generateProbeKey(isStrongBox = true)
            strongBoxSuccess = true
            resolvedLevel = inspectKeySecurityLevel(PROBE_KEY_ALIAS)
            detailBuilder.appendLine("Successfully generated AES-256 key inside StrongBox dedicated hardware.")
        } catch (e: Exception) {
            detailBuilder.appendLine("StrongBox generation unavailable: ${e.javaClass.simpleName} - ${e.message}")
            // Step 2: Fallback to standard TEE probe
            try {
                generateProbeKey(isStrongBox = false)
                resolvedLevel = inspectKeySecurityLevel(PROBE_KEY_ALIAS)
                detailBuilder.appendLine("Fallback AES-256 key generated in Trusted Execution Environment (TEE).")
            } catch (fallbackEx: Exception) {
                resolvedLevel = SecurityLevel.SOFTWARE
                detailBuilder.appendLine("Failed to generate hardware key: ${fallbackEx.message}")
            }
        } finally {
            // Clean up probe key
            try {
                if (keyStore.containsAlias(PROBE_KEY_ALIAS)) {
                    keyStore.deleteEntry(PROBE_KEY_ALIAS)
                }
            } catch (_: Exception) {}
        }

        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"

        return DiagnosticResult(
            deviceModel = deviceName,
            androidVersion = Build.VERSION.SDK_INT,
            hasStrongBoxFeature = hasStrongBoxFeature,
            strongBoxProbeSuccess = strongBoxSuccess,
            resolvedSecurityLevel = resolvedLevel,
            biometricStatus = biometricStatusStr,
            biometricStrongEnrolled = isEnrolled,
            details = detailBuilder.toString().trim()
        )
    }

    private fun generateProbeKey(isStrongBox: Boolean) {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val specBuilder = KeyGenParameterSpec.Builder(
            PROBE_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)

        if (isStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            specBuilder.setIsStrongBoxBacked(true)
        }

        keyGenerator.init(specBuilder.build())
        keyGenerator.generateKey()
    }

    @Suppress("DEPRECATION")
    private fun inspectKeySecurityLevel(alias: String): SecurityLevel {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry ?: return SecurityLevel.UNKNOWN
        val secretKey = entry.secretKey

        val factory = KeyFactory.getInstance(secretKey.algorithm, ANDROID_KEYSTORE)
        val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (keyInfo.securityLevel) {
                KeyProperties.SECURITY_LEVEL_STRONGBOX -> SecurityLevel.STRONGBOX
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> SecurityLevel.TRUSTED_ENVIRONMENT
                KeyProperties.SECURITY_LEVEL_SOFTWARE -> SecurityLevel.SOFTWARE
                else -> SecurityLevel.UNKNOWN
            }
        } else {
            if (keyInfo.isInsideSecureHardware) {
                SecurityLevel.TRUSTED_ENVIRONMENT
            } else {
                SecurityLevel.SOFTWARE
            }
        }
    }
}
