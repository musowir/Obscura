package com.obscura.gallery.ui.screens.lock

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.crypto.BiometricKeyManager
import com.obscura.gallery.crypto.KeyDerivation
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.theme.DangerCoral
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted
import com.obscura.gallery.ui.theme.rememberObscuraHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun LockScreen(
    preferences: VaultPreferences,
    repository: VaultRepository,
    onUnlocked: () -> Unit,
    onBiometricRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberObscuraHaptics()
    val isInitialized = preferences.isVaultInitialized

    var enteredPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmingSetup by remember { mutableStateOf(false) }
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    val shakeOffset = remember { Animatable(0f) }

    // Auto-trigger biometric prompt if enabled and vault is already initialized
    LaunchedEffect(Unit) {
        if (isInitialized && preferences.isBiometricsEnabled && preferences.wrappedBiometricKey != null) {
            delay(250)
            onBiometricRequest()
        }
    }

    fun triggerError(msg: String) {
        haptics.onAuthFailure()
        hasError = true
        errorMessage = msg
        scope.launch {
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 50)
            )
            for (i in 0..2) {
                shakeOffset.animateTo(16f, tween(40))
                shakeOffset.animateTo(-16f, tween(40))
            }
            shakeOffset.animateTo(0f, tween(40))
            delay(500)
            hasError = false
            errorMessage = null
            enteredPin = ""
            isProcessing = false
        }
    }

    fun processPinAttempt(pin: String) {
        if (isProcessing) return
        isProcessing = true

        scope.launch {
            if (!isInitialized) {
                // First time setup
                if (!isConfirmingSetup) {
                    confirmPin = pin
                    isConfirmingSetup = true
                    enteredPin = ""
                    isProcessing = false
                } else {
                    if (pin == confirmPin) {
                        val salt = KeyDerivation.generateSalt()
                        val masterKey = KeyDerivation.deriveKey(pin.toCharArray(), salt, 20_000)
                        val verifyHash = KeyDerivation.computeVerificationHash(masterKey, salt)

                        preferences.vaultSalt = salt
                        preferences.verificationHash = verifyHash

                        try {
                            val (wrapped, iv) = BiometricKeyManager.wrapMasterKey(masterKey)
                            preferences.wrappedBiometricKey = wrapped
                            preferences.biometricIv = iv
                        } catch (ignored: Exception) {}

                        haptics.onVaultUnlockSuccess()
                        VaultSession.unlock(masterKey, isDecoy = false)
                        repository.loadCatalog(isDecoy = false)
                        onUnlocked()
                    } else {
                        triggerError("Passcodes did not match. Please re-enter.")
                        isConfirmingSetup = false
                        confirmPin = ""
                    }
                }
            } else {
                // Authentication
                val pinChars = pin.toCharArray()
                val masterSalt = preferences.vaultSalt
                val verifyHash = preferences.verificationHash

                var matched = false
                if (masterSalt != null && verifyHash != null) {
                    val key = KeyDerivation.deriveKey(pinChars, masterSalt, 20_000)
                    val hash = KeyDerivation.computeVerificationHash(key, masterSalt)
                    if (KeyDerivation.constantTimeEquals(hash, verifyHash)) {
                        matched = true
                        try {
                            val (wrapped, iv) = BiometricKeyManager.wrapMasterKey(key)
                            preferences.wrappedBiometricKey = wrapped
                            preferences.biometricIv = iv
                        } catch (ignored: Exception) {}

                        haptics.onVaultUnlockSuccess()
                        VaultSession.unlock(key, isDecoy = false)
                        repository.loadCatalog(isDecoy = false)
                        onUnlocked()
                    }
                }

                // Check Decoy
                if (!matched && preferences.isDecoyInitialized) {
                    val decoySalt = preferences.decoySalt
                    val decoyHash = preferences.decoyVerificationHash
                    if (decoySalt != null && decoyHash != null) {
                        val decoyKey = KeyDerivation.deriveKey(pinChars, decoySalt, 20_000)
                        val hash = KeyDerivation.computeVerificationHash(decoyKey, decoySalt)
                        if (KeyDerivation.constantTimeEquals(hash, decoyHash)) {
                            matched = true
                            haptics.onVaultUnlockSuccess()
                            VaultSession.unlock(decoyKey, isDecoy = true)
                            repository.loadCatalog(isDecoy = true)
                            onUnlocked()
                        }
                    }
                }

                SecureMemory.wipe(pinChars)

                if (!matched) {
                    triggerError("Incorrect Passcode")
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MidnightCanvas),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp)
        ) {
            // Header Lock Badge
            Surface(
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                color = Color(0x14FFFFFF)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Lock",
                        tint = if (hasError) DangerCoral else PearlWhite,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = when {
                    !isInitialized && !isConfirmingSetup -> "Set Your Passcode"
                    !isInitialized && isConfirmingSetup -> "Confirm Passcode"
                    hasError -> errorMessage ?: "Incorrect Passcode"
                    else -> "Enter Passcode"
                },
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (hasError) DangerCoral else PearlWhite
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = when {
                    !isInitialized -> "Choose 6 digits to protect your private vault"
                    else -> "Your media is encrypted and saved locally"
                },
                fontSize = 13.sp,
                color = SlateMuted,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            // PIN Dots Row
            Row(
                modifier = Modifier
                    .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 0 until 6) {
                    val isFilled = i < enteredPin.length
                    val dotColor by animateColorAsState(
                        targetValue = when {
                            hasError -> DangerCoral
                            isFilled -> PearlWhite
                            else -> Color(0x28FFFFFF)
                        },
                        label = "dotColor"
                    )
                    val dotSize by animateDpAsState(
                        targetValue = if (isFilled) 12.dp else 10.dp,
                        animationSpec = spring(),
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

            Spacer(modifier = Modifier.height(32.dp))

            // Dialpad Keypad
            ModernKeypad(
                onDigit = { d ->
                    if (enteredPin.length < 6 && !isProcessing) {
                        haptics.onKeypadPress()
                        val newPin = enteredPin + d
                        enteredPin = newPin
                        if (newPin.length == 6) {
                            processPinAttempt(newPin)
                        }
                    }
                },
                onDelete = {
                    if (enteredPin.isNotEmpty() && !isProcessing) {
                        haptics.onKeypadPress()
                        enteredPin = enteredPin.dropLast(1)
                    }
                },
                onBiometric = if (isInitialized && preferences.isBiometricsEnabled && preferences.wrappedBiometricKey != null) {
                    { onBiometricRequest() }
                } else null
            )
        }
    }
}

@Composable
private fun ModernKeypad(
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onBiometric: (() -> Unit)? = null
) {
    val dialKeys = listOf(
        listOf(DialKey('1', ""), DialKey('2', "ABC"), DialKey('3', "DEF")),
        listOf(DialKey('4', "GHI"), DialKey('5', "JKL"), DialKey('6', "MNO")),
        listOf(DialKey('7', "PQRS"), DialKey('8', "TUV"), DialKey('9', "WXYZ")),
        listOf(DialKey('B', ""), DialKey('0', "+"), DialKey('<', ""))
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
                for (key in row) {
                    when (key.digit) {
                        'B' -> {
                            if (onBiometric != null) {
                                KeypadIconButton(
                                    icon = Icons.Default.Fingerprint,
                                    onClick = onBiometric
                                )
                            } else {
                                Spacer(modifier = Modifier.size(76.dp))
                            }
                        }
                        '<' -> {
                            KeypadIconButton(
                                icon = Icons.AutoMirrored.Filled.Backspace,
                                onClick = onDelete
                            )
                        }
                        else -> {
                            KeypadDigitButton(
                                digit = key.digit,
                                letters = key.letters,
                                onClick = { onDigit(key.digit) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class DialKey(val digit: Char, val letters: String)

@Composable
private fun KeypadDigitButton(
    digit: Char,
    letters: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = if (isPressed) Color(0x33FFFFFF) else Color(0x12FFFFFF),
        label = "btnBg"
    )

    Surface(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = bgColor
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = digit.toString(),
                fontSize = 28.sp,
                fontWeight = FontWeight.Normal,
                color = PearlWhite,
                lineHeight = 30.sp
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = SlateMuted,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
private fun KeypadIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = if (isPressed) Color(0x28FFFFFF) else Color.Transparent,
        label = "iconBtnBg"
    )

    Surface(
        modifier = Modifier
            .size(76.dp)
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
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PearlWhite,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}
