package com.obscura.gallery.ui.screens.lock

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Warning
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.PasscodePolicy
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.ApertureIrisIndicator
import com.obscura.gallery.ui.components.ApertureState
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.rememberObscuraHaptics
import com.obscura.gallery.ui.screens.security.BackupRestoreScreen
import com.obscura.gallery.util.LauncherAliasManager
import com.obscura.gallery.util.SilentIntruderCapture
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Production lock and setup screen conforming to Agent Brief §5 (P1-10) and §6 UI standard.
 *
 * Implements:
 * 1. Setup mode with PasscodePolicy validation, strength feedback, and hardware key education.
 * 2. Signature 9-blade Aperture Iris animation that tightens on each entered digit.
 * 3. Biometric-first unlock screen: hides number pad unless biometrics is cancelled or user requests passcode.
 * 4. Locked-out state with live countdown timer backed by monotonic AttemptLimiter.
 * 5. Vault-Key-Lost recovery state when hardware Keystore keys are destroyed by lock screen removal.
 */
@Composable
fun LockScreen(
    preferences: VaultPreferences,
    repository: VaultRepository,
    onUnlocked: () -> Unit,
    onBiometricRequest: (onAuthenticated: (ByteArray) -> Unit, onCancelled: () -> Unit, onKeyLost: () -> Unit) -> Unit,
    onBiometricEnroll: (ByteArray, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    onDeviceCredentialRequest: (onAuthorized: () -> Unit, onCancelled: () -> Unit) -> Unit = { _, cancelled -> cancelled() },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as ObscuraApp
    val containerManager = app.containerManager
    val attemptLimiter = app.attemptLimiter

    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val scope = rememberCoroutineScope()
    val haptics = rememberObscuraHaptics()
    val aliasId by preferences.discreetAliasFlow.collectAsState()
    val activeAlias = remember(aliasId) { LauncherAliasManager.fromId(aliasId) }

    var isVaultInitialized by remember { mutableStateOf(containerManager.isInitialized()) }
    val hasBiometrics = isVaultInitialized &&
        preferences.isBiometricsEnabled &&
        preferences.isBiometricHardwareBound &&
        preferences.wrappedBiometricKey != null &&
        preferences.biometricVaultIdentity == VaultContainerManager.VAULT_PRIMARY_DIR

    // Show keypad only if biometric is cancelled, biometrics is not available, or in setup mode
    var showKeypad by remember { mutableStateOf(!hasBiometrics) }
    var usePassphraseKeyboard by remember { mutableStateOf(false) }

    val pinBuffer = remember { CharArray(6) }
    var pinBufferLen by remember { mutableIntStateOf(0) }
    var passphraseInput by remember { mutableStateOf("") }
    var setupFirstChars by remember { mutableStateOf<CharArray?>(null) }
    var pendingCredentialRetryChars by remember { mutableStateOf<CharArray?>(null) }
    var isConfirmingSetup by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            SecureMemory.wipe(pinBuffer)
            setupFirstChars?.let { SecureMemory.wipe(it) }
            setupFirstChars = null
            pendingCredentialRetryChars?.let { SecureMemory.wipe(it) }
            pendingCredentialRetryChars = null
        }
    }
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var isUnlocking by remember { mutableStateOf(false) }
    var isVaultKeyLost by remember { mutableStateOf(false) }
    var isDeviceSecretKeyLost by remember { mutableStateOf(false) }
    var showRestoreBackup by remember { mutableStateOf(false) }

    // Live lockout timer
    var lockoutRemainingSeconds by remember {
        mutableLongStateOf(attemptLimiter.getRemainingLockoutSeconds())
    }

    LaunchedEffect(lockoutRemainingSeconds) {
        while (lockoutRemainingSeconds > 0) {
            delay(1000)
            lockoutRemainingSeconds = attemptLimiter.getRemainingLockoutSeconds()
        }
    }

    val shakeOffset = remember { Animatable(0f) }

    fun triggerBiometricUnlock(rawVmk: ByteArray) {
        if (isUnlocking) {
            SecureMemory.wipe(rawVmk)
            return
        }
        isProcessing = true
        attemptLimiter.recordSuccessfulUnlock()
        haptics.onVaultUnlockSuccess()
        isUnlocking = true
        scope.launch {
            if (!reducedMotion) delay(500L)
            VaultSession.unlock(rawVmk, isDecoy = false)
            withContext(kotlinx.coroutines.NonCancellable) {
                repository.loadCatalog(isDecoy = false)
            }
            onUnlocked()
        }
    }

    // Auto-trigger biometric prompt if enabled and not locked out
    LaunchedEffect(Unit) {
        if (hasBiometrics && lockoutRemainingSeconds <= 0 && !showKeypad) {
            delay(200)
            onBiometricRequest(
                ::triggerBiometricUnlock,
                {
                    lockoutRemainingSeconds = attemptLimiter.getRemainingLockoutSeconds()
                    showKeypad = true
                },
                { isVaultKeyLost = true }
            )
        }
    }

    fun triggerError(msg: String) {
        haptics.onAuthFailure()
        hasError = true
        errorMessage = msg
        scope.launch {
            if (!reducedMotion) {
                shakeOffset.animateTo(0f, tween(durationMillis = 50))
                for (i in 0..2) {
                    shakeOffset.animateTo(16f, tween(40))
                    shakeOffset.animateTo(-16f, tween(40))
                }
                shakeOffset.animateTo(0f, tween(40))
            }
            delay(600)
            hasError = false
            errorMessage = null
            SecureMemory.wipe(pinBuffer)
            pinBufferLen = 0
            passphraseInput = ""
            isProcessing = false
        }
    }

    fun processAttempt(pinChars: CharArray) {
        if (isProcessing) {
            SecureMemory.wipe(pinChars)
            return
        }
        isProcessing = true

        scope.launch {
            if (!isVaultInitialized) {
                // First time setup
                val validation = PasscodePolicy.validate(pinChars)

                if (!validation.isValid) {
                    val error = validation.reason ?: "Passcode does not meet security requirements."
                    SecureMemory.wipe(pinChars)
                    triggerError(error)
                    return@launch
                }

                if (!isConfirmingSetup) {
                    setupFirstChars?.let { SecureMemory.wipe(it) }
                    setupFirstChars = pinChars.clone()
                    SecureMemory.wipe(pinChars)
                    isConfirmingSetup = true
                    SecureMemory.wipe(pinBuffer)
                    pinBufferLen = 0
                    passphraseInput = ""
                    isProcessing = false
                } else {
                    val firstChars = setupFirstChars
                    if (firstChars != null && pinChars.contentEquals(firstChars)) {
                        // Initialize primary and decoy vaults bound to Keystore hardware device secret (S-01 + S-13 + D1)
                        val unlockRes = try {
                            withContext(Dispatchers.IO) {
                                val deviceSecret = app.resolveDeviceSecret()
                                val calibratedParams = app.resolveArgon2Params()
                                val randomBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
                                val decoyPasscode = randomBytes.joinToString("") { "%02x".format(it) }.toCharArray()
                                try {
                                    containerManager.initializeVaults(
                                        primaryPasscode = pinChars,
                                        decoyPasscode = decoyPasscode,
                                        keystoreSecret = deviceSecret,
                                        params = calibratedParams
                                    )
                                    containerManager.unlock(
                                        passcode = pinChars,
                                        keystoreSecret = deviceSecret,
                                        jitterMaxMs = 20
                                    )
                                } finally {
                                    SecureMemory.wipe(decoyPasscode)
                                    SecureMemory.wipe(deviceSecret)
                                }
                            }
                        } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                            pendingCredentialRetryChars?.let { SecureMemory.wipe(it) }
                            val retryCopy = pinChars.clone()
                            pendingCredentialRetryChars = retryCopy
                            SecureMemory.wipe(pinChars)
                            isProcessing = false
                            onDeviceCredentialRequest(
                                {
                                    val saved = pendingCredentialRetryChars
                                    pendingCredentialRetryChars = null
                                    if (saved != null) processAttempt(saved)
                                },
                                {
                                    pendingCredentialRetryChars?.let { SecureMemory.wipe(it) }
                                    pendingCredentialRetryChars = null
                                    triggerError("Device lock confirmation is required to set up hardware protection.")
                                }
                            )
                            return@launch
                        } catch (e: KeystoreManager.DeviceLockScreenNotSetException) {
                            SecureMemory.wipe(firstChars)
                            setupFirstChars = null
                            SecureMemory.wipe(pinChars)
                            triggerError(e.message ?: "Enable an OS screen lock (PIN/pattern/password) in Android Settings.")
                            isConfirmingSetup = false
                            return@launch
                        } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
                            SecureMemory.wipe(firstChars)
                            setupFirstChars = null
                            SecureMemory.wipe(pinChars)
                            triggerError(e.message ?: "Not enough free memory to initialize vault key. Close background apps and retry.")
                            isConfirmingSetup = false
                            return@launch
                        } catch (_: OutOfMemoryError) {
                            SecureMemory.wipe(firstChars)
                            setupFirstChars = null
                            SecureMemory.wipe(pinChars)
                            triggerError("Device memory is low. Close background apps and try again.")
                            isConfirmingSetup = false
                            return@launch
                        } catch (e: KeystoreManager.VaultKeyLostException) {
                            SecureMemory.wipe(firstChars)
                            setupFirstChars = null
                            SecureMemory.wipe(pinChars)
                            isDeviceSecretKeyLost = true
                            isVaultKeyLost = true
                            isProcessing = false
                            return@launch
                        }

                        SecureMemory.wipe(firstChars)
                        setupFirstChars = null
                        SecureMemory.wipe(pinChars)
                        SecureMemory.wipe(pinBuffer)
                        pinBufferLen = 0
                        passphraseInput = ""

                        if (unlockRes is VaultContainerManager.UnlockResult.Success) {
                            val vmkCopyForBio = unlockRes.vmk.clone()
                            isVaultInitialized = true
                            haptics.onVaultUnlockSuccess()
                            isUnlocking = true
                            if (!reducedMotion) delay(500L)
                            VaultSession.unlock(unlockRes.vmk, isDecoy = false)
                            withContext(kotlinx.coroutines.NonCancellable) {
                                repository.loadCatalog(isDecoy = false)
                            }

                            // Prompt hardware CryptoObject biometric binding once; user may skip
                            onBiometricEnroll(vmkCopyForBio) { _ ->
                                SecureMemory.wipe(vmkCopyForBio)
                                onUnlocked()
                            }
                        } else {
                            triggerError("Failed to initialize vault.")
                        }
                    } else {
                        firstChars?.let { SecureMemory.wipe(it) }
                        setupFirstChars = null
                        SecureMemory.wipe(pinChars)
                        triggerError("Passcodes did not match. Please re-enter.")
                        isConfirmingSetup = false
                    }
                }
            } else {
                // Unlock Authentication
                val remaining = attemptLimiter.getRemainingLockoutSeconds()
                if (remaining > 0) {
                    SecureMemory.wipe(pinChars)
                    lockoutRemainingSeconds = remaining
                    isProcessing = false
                    SecureMemory.wipe(pinBuffer)
                    pinBufferLen = 0
                    passphraseInput = ""
                    return@launch
                }

                val result = try {
                    withContext(Dispatchers.IO) {
                        val deviceSecret = app.resolveDeviceSecret()
                        try {
                            containerManager.unlock(
                                passcode = pinChars,
                                keystoreSecret = deviceSecret,
                                jitterMaxMs = 20
                            )
                        } finally {
                            SecureMemory.wipe(deviceSecret)
                        }
                    }
                } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                    pendingCredentialRetryChars?.let { SecureMemory.wipe(it) }
                    val retryCopy = pinChars.clone()
                    pendingCredentialRetryChars = retryCopy
                    SecureMemory.wipe(pinChars)
                    isProcessing = false
                    onDeviceCredentialRequest(
                        {
                            val saved = pendingCredentialRetryChars
                            pendingCredentialRetryChars = null
                            if (saved != null) processAttempt(saved)
                        },
                        {
                            pendingCredentialRetryChars?.let { SecureMemory.wipe(it) }
                            pendingCredentialRetryChars = null
                            triggerError("Confirm your device screen lock to unlock Obscura.")
                        }
                    )
                    return@launch
                } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
                    SecureMemory.wipe(pinChars)
                    SecureMemory.wipe(pinBuffer)
                    pinBufferLen = 0
                    passphraseInput = ""
                    triggerError(e.message ?: "Not enough free memory to unlock right now. Close background apps and try again.")
                    return@launch
                } catch (_: OutOfMemoryError) {
                    SecureMemory.wipe(pinChars)
                    SecureMemory.wipe(pinBuffer)
                    pinBufferLen = 0
                    passphraseInput = ""
                    triggerError("Not enough free memory to unlock right now. Close background apps and try again.")
                    return@launch
                } catch (_: KeystoreManager.VaultKeyLostException) {
                    SecureMemory.wipe(pinChars)
                    SecureMemory.wipe(pinBuffer)
                    pinBufferLen = 0
                    passphraseInput = ""
                    isDeviceSecretKeyLost = true
                    isVaultKeyLost = true
                    isProcessing = false
                    return@launch
                }
                SecureMemory.wipe(pinChars)
                SecureMemory.wipe(pinBuffer)
                pinBufferLen = 0
                passphraseInput = ""

                when (result) {
                    is VaultContainerManager.UnlockResult.Success -> {
                        attemptLimiter.recordSuccessfulUnlock()
                        haptics.onVaultUnlockSuccess()
                        isUnlocking = true
                        if (!reducedMotion) delay(500L)
                        VaultSession.unlock(result.vmk, isDecoy = !result.isPrimary)
                        withContext(kotlinx.coroutines.NonCancellable) {
                            repository.loadCatalog(isDecoy = !result.isPrimary)
                        }
                        onUnlocked()
                    }
                    is VaultContainerManager.UnlockResult.Failure -> {
                        val lockout = attemptLimiter.recordFailedAttempt()
                        val failedCount = attemptLimiter.getFailedAttemptCount()
                        if (SilentIntruderCapture.shouldCapture(
                                isEnabled = preferences.isBreakInDetectionEnabled,
                                failedCount = failedCount,
                                threshold = preferences.breakInThreshold
                            )
                        ) {
                            scope.launch(Dispatchers.IO) {
                                SilentIntruderCapture.captureAndSeal(
                                    context = context,
                                    sealDir = repository.intruderSealDir,
                                    eventsDir = repository.intruderEventsDir,
                                    attemptCount = failedCount
                                )
                            }
                        }
                        if (lockout > 0) {
                            lockoutRemainingSeconds = lockout
                            triggerError("Too many failed attempts. Locked out.")
                        } else {
                            triggerError("Incorrect passcode.")
                        }
                    }
                }
            }
        }
    }

    if (showRestoreBackup) {
        BackupRestoreScreen(
            isRestoreOnly = true,
            onRestoredAndUnlocked = {
                showRestoreBackup = false
                isVaultInitialized = true
                onUnlocked()
            },
            onBack = { showRestoreBackup = false }
        )
        return
    }

    val unlockScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isUnlocking) 1.08f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(420),
        label = "lockExitScale"
    )
    val unlockAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isUnlocking) 0f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(420),
        label = "lockExitAlpha"
    )
    val apertureState = when {
        isUnlocking -> ApertureState.UNLOCKING
        hasError -> ApertureState.ERROR
        else -> ApertureState.IDLE
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .graphicsLayer {
                scaleX = unlockScale
                scaleY = unlockScale
                alpha = unlockAlpha
            },
        contentAlignment = Alignment.Center
    ) {
        if (lockoutRemainingSeconds > 0) {
            // Locked-out state per P1-10
            LockedOutView(
                remainingSeconds = lockoutRemainingSeconds,
                title = activeAlias.lockedOutTitle
            )
        } else if (isVaultKeyLost) {
            // Vault-key-lost state per P1-10 & D1 Option 1
            VaultKeyLostView(
                title = activeAlias.keyLostTitle,
                body = if (isDeviceSecretKeyLost) {
                    "The device lock screen was removed or changed, permanently destroying the hardware device-secret key. Restore from an encrypted backup using your recovery key."
                } else {
                    activeAlias.keyLostBody
                },
                allowPasscodeFallback = !isDeviceSecretKeyLost,
                onEnterPasscode = {
                    isVaultKeyLost = false
                    showKeypad = true
                },
                onRestoreBackup = { showRestoreBackup = true }
            )
        } else if (hasBiometrics && !showKeypad) {
            // Biometric-first view (no number pad shown initially)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                ApertureIrisIndicator(
                    digitsCount = if (isUnlocking) 6 else 0,
                    state = apertureState,
                    aliasOption = activeAlias
                )

                Spacer(modifier = Modifier.height(28.dp))

                Text(
                    text = activeAlias.unlockTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = activeAlias.biometricSubtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(36.dp))

                // Tap icon to re-trigger prompt
                IconButton(
                    onClick = {
                        onBiometricRequest(
                            ::triggerBiometricUnlock,
                            {
                                lockoutRemainingSeconds = attemptLimiter.getRemainingLockoutSeconds()
                                showKeypad = true
                            },
                            { isVaultKeyLost = true }
                        )
                    },
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = "Unlock with biometric credentials",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                TextButton(
                    onClick = { showKeypad = true }
                ) {
                    Text(
                        text = "Use passcode",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else {
            // Keypad entry view (shown when setup, when no biometrics, or when biometric cancelled)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                // Signature Aperture / Disguised Alias Hero Indicator
                ApertureIrisIndicator(
                    digitsCount = if (usePassphraseKeyboard) passphraseInput.length.coerceAtMost(6) else pinBufferLen,
                    state = apertureState,
                    aliasOption = activeAlias
                )

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = when {
                        !isVaultInitialized && !isConfirmingSetup -> activeAlias.setupTitle
                        !isVaultInitialized && isConfirmingSetup -> activeAlias.confirmSetupTitle
                        hasError -> errorMessage ?: "Incorrect passcode"
                        else -> activeAlias.passcodeTitle
                    },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = when {
                        !isVaultInitialized && !isConfirmingSetup -> activeAlias.setupSubtitle
                        !isVaultInitialized && isConfirmingSetup -> "Re-enter the same PIN to confirm"
                        else -> activeAlias.passcodeSubtitle
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    textAlign = TextAlign.Center
                )

                if (!isVaultInitialized && !isConfirmingSetup) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Resetting device lock screen permanently invalidates hardware keys.",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                        ),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                if (usePassphraseKeyboard) {
                    // Alphanumeric Passphrase Field
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        OutlinedTextField(
                            value = passphraseInput,
                            onValueChange = { if (!isProcessing && it.length <= 32) passphraseInput = it },
                            label = { Text("Passphrase (6+ characters)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = ControlShape,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (passphraseInput.length >= 6 && !isProcessing) {
                                        val chars = passphraseInput.toCharArray()
                                        passphraseInput = ""
                                        processAttempt(chars)
                                    }
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = {
                                val chars = passphraseInput.toCharArray()
                                passphraseInput = ""
                                processAttempt(chars)
                            },
                            enabled = passphraseInput.length >= 6 && !isProcessing,
                            shape = ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(if (!isVaultInitialized) "Continue" else "Unlock")
                        }
                    }
                } else {
                    // 6 Pearl Dots Row with shake animation
                    Row(
                        modifier = Modifier
                            .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0 until 6) {
                            val isFilled = i < pinBufferLen
                            val dotColor by animateColorAsState(
                                targetValue = when {
                                    hasError -> MaterialTheme.colorScheme.error
                                    isFilled -> MaterialTheme.colorScheme.onBackground
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                                label = "dotColor"
                            )
                            val dotSize by animateDpAsState(
                                targetValue = if (isFilled) 12.dp else 10.dp,
                                animationSpec = if (reducedMotion) snap() else spring(),
                                label = "dotSize"
                            )

                            Box(
                                modifier = Modifier.size(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(dotSize)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(28.dp))

                    // Modern Keypad using wipeable CharArray buffer (never creates String per digit)
                    KeypadGrid(
                        enteredPinLength = pinBufferLen,
                        onDigit = { d ->
                            if (pinBufferLen < 6 && !isProcessing) {
                                haptics.onKeypadPress()
                                pinBuffer[pinBufferLen] = d
                                pinBufferLen += 1
                                if (pinBufferLen == 6) {
                                    val copy = pinBuffer.copyOf(6)
                                    processAttempt(copy)
                                }
                            }
                        },
                        onDelete = {
                            if (pinBufferLen > 0 && !isProcessing) {
                                haptics.onKeypadPress()
                                pinBufferLen -= 1
                                pinBuffer[pinBufferLen] = '\u0000'
                            }
                        },
                        onBiometric = if (hasBiometrics) {
                            {
                                onBiometricRequest(
                                    ::triggerBiometricUnlock,
                                    {
                                        lockoutRemainingSeconds = attemptLimiter.getRemainingLockoutSeconds()
                                        showKeypad = true
                                    },
                                    { isVaultKeyLost = true }
                                )
                            }
                        } else null
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = {
                        SecureMemory.wipe(pinBuffer)
                        pinBufferLen = 0
                        passphraseInput = ""
                        usePassphraseKeyboard = !usePassphraseKeyboard
                    },
                    enabled = !isProcessing
                ) {
                    Text(
                        text = if (usePassphraseKeyboard) "Use 6-digit keypad" else "Use alphanumeric passphrase",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!isVaultInitialized && !isConfirmingSetup) {
                    TextButton(onClick = { showRestoreBackup = true }) {
                        Text("Restore from backup", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun LockedOutView(
    remainingSeconds: Long,
    title: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = ObscuraIcons.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(52.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Too many failed unlock attempts. Try again in ${remainingSeconds}s.",
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun VaultKeyLostView(
    title: String,
    body: String,
    allowPasscodeFallback: Boolean = true,
    onEnterPasscode: () -> Unit,
    onRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(56.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            ),
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(28.dp))

        if (allowPasscodeFallback) {
            Button(
                onClick = onEnterPasscode,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Enter app passcode", fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        OutlinedButton(
            onClick = onRestoreBackup,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Restore from backup", fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun KeypadGrid(
    enteredPinLength: Int,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onBiometric: (() -> Unit)? = null
) {
    val dialKeys = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('B', '0', '<')
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        for (row in dialKeys) {
            Row(
                modifier = Modifier.fillMaxWidth(0.85f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (digit in row) {
                    when (digit) {
                        'B' -> {
                            if (onBiometric != null) {
                                KeypadIconButton(
                                    icon = Icons.Rounded.Fingerprint,
                                    onClick = onBiometric
                                )
                            } else {
                                Spacer(modifier = Modifier.size(72.dp))
                            }
                        }
                        '<' -> {
                            if (enteredPinLength > 0) {
                                KeypadIconButton(
                                    icon = Icons.AutoMirrored.Rounded.Backspace,
                                    onClick = onDelete
                                )
                            } else {
                                Spacer(modifier = Modifier.size(72.dp))
                            }
                        }
                        else -> {
                            KeypadDigitButton(
                                digit = digit,
                                onClick = { onDigit(digit) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: Char,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = if (isPressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "btnBg"
    )
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = 600f, dampingRatio = 0.7f),
        label = "btnScale"
    )

    Surface(
        modifier = Modifier
            .size(72.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = bgColor
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isPressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
            )
        }
    }
}

@Composable
private fun KeypadIconButton(
    icon: ImageVector,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            shape = CircleShape,
            color = Color.Transparent
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = "Action",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
