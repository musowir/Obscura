package com.obscura.gallery.core.keystore

import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.util.LauncherAliasManager
import com.obscura.gallery.util.SilentIntruderCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.Executor

/**
 * Coordinates hardware CryptoObject [BiometricPrompt] enrollment and unlock authentication
 * with break-in detection and attempt limiting.
 */
object BiometricAuthHelper {

    fun launchBiometricEnrollment(
        activity: FragmentActivity,
        vmkBytes: ByteArray,
        onFinished: (Boolean) -> Unit
    ) {
        val app = activity.application as ObscuraApp
        val preferences = app.preferences
        val keystoreManager = app.keystoreManager
        if (VaultSession.isDecoyMode.value) {
            onFinished(false)
            return
        }
        val vmkCopy = vmkBytes.clone()
        val bioManager = BiometricManager.from(activity)
        if (bioManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            SecureMemory.wipe(vmkCopy)
            onFinished(false)
            return
        }

        val cryptoObject = try {
            keystoreManager.getOrCreateBiometricKey()
            keystoreManager.createEncryptCryptoObject()
        } catch (e: Exception) {
            DebugLogger.w("BiometricAuth", "Could not create Keystore biometric key: ${e.message}")
            SecureMemory.wipe(vmkCopy)
            onFinished(false)
            return
        }

        val executor: Executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val cipher = result.cryptoObject?.cipher
                    if (cipher == null) {
                        SecureMemory.wipe(vmkCopy)
                        onFinished(false)
                        return
                    }
                    try {
                        val wrapped = keystoreManager.wrapPrimaryBiometricSecret(cipher, vmkCopy)
                        preferences.wrappedBiometricKey = Base64.encodeToString(wrapped.ciphertext, Base64.NO_WRAP)
                        preferences.biometricIv = Base64.encodeToString(wrapped.iv, Base64.NO_WRAP)
                        preferences.isBiometricsEnabled = true
                        preferences.isBiometricHardwareBound = true
                        onFinished(true)
                    } catch (e: Exception) {
                        DebugLogger.e("BiometricAuth", "Biometric VMK wrapping failed", e)
                        onFinished(false)
                    } finally {
                        SecureMemory.wipe(vmkCopy)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    SecureMemory.wipe(vmkCopy)
                    onFinished(false)
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Enable biometric unlock")
            .setSubtitle("Bind vault key to device biometric hardware")
            .setNegativeButtonText("Skip")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, cryptoObject)
    }

    fun launchBiometricPrompt(
        activity: FragmentActivity,
        onAuthenticated: (ByteArray) -> Unit,
        onCancelled: () -> Unit = {},
        onKeyLost: () -> Unit = {}
    ) {
        val app = activity.application as ObscuraApp
        val preferences = app.preferences
        val keystoreManager = app.keystoreManager
        val wrappedKey = preferences.wrappedBiometricKey
        val bioIv = preferences.biometricIv

        if (wrappedKey == null || bioIv == null || !preferences.isBiometricHardwareBound || app.attemptLimiter.isLockedOut()) {
            onCancelled()
            return
        }

        val ivBytes = Base64.decode(bioIv, Base64.NO_WRAP)
        val cryptoObject = try {
            keystoreManager.createDecryptCryptoObject(ivBytes)
        } catch (e: KeystoreManager.VaultKeyLostException) {
            DebugLogger.w("BiometricAuth", "Keystore hardware key permanently invalidated / lost")
            onKeyLost()
            return
        } catch (e: Exception) {
            DebugLogger.w("BiometricAuth", "Biometric decrypt CryptoObject unavailable: ${e.message}")
            onCancelled()
            return
        }

        val executor: Executor = ContextCompat.getMainExecutor(activity)
        var prompt: BiometricPrompt? = null
        prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val cipher = result.cryptoObject?.cipher
                    if (cipher == null) {
                        onCancelled()
                        return
                    }
                    try {
                        val cipherBytes = Base64.decode(wrappedKey, Base64.NO_WRAP)
                        val rawVmk = keystoreManager.unwrapPrimaryBiometricSecret(cipher, cipherBytes)
                        onAuthenticated(rawVmk)
                    } catch (e: Exception) {
                        DebugLogger.e("BiometricAuth", "Failed unwrapping VMK with biometric cipher", e)
                        onKeyLost()
                    }
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    val lockout = app.attemptLimiter.recordFailedAttempt()
                    val failedCount = app.attemptLimiter.getFailedAttemptCount()
                    if (SilentIntruderCapture.shouldCapture(
                            isEnabled = preferences.isBreakInDetectionEnabled,
                            failedCount = failedCount,
                            threshold = preferences.breakInThreshold
                        )
                    ) {
                        app.appScope.launch(Dispatchers.IO) {
                            SilentIntruderCapture.captureAndSeal(
                                context = activity,
                                sealDir = app.repository.intruderSealDir,
                                eventsDir = app.repository.intruderEventsDir,
                                attemptCount = failedCount
                            )
                        }
                    }
                    if (lockout > 0) {
                        prompt?.cancelAuthentication()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onCancelled()
                }
            }
        )

        val activeAlias = LauncherAliasManager.fromId(preferences.discreetAlias)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activeAlias.unlockTitle)
            .setSubtitle(activeAlias.biometricPromptSubtitle)
            .setNegativeButtonText("Use passcode")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, cryptoObject)
    }
}
