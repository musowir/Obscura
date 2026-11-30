package com.obscura.gallery.ui.screens.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.crypto.KeyDerivation
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.theme.CanvasBlack
import com.obscura.gallery.ui.theme.CyberEmerald
import com.obscura.gallery.ui.theme.PhosphorAmber
import com.obscura.gallery.ui.theme.SurfaceContainer
import com.obscura.gallery.ui.theme.SurfaceContainerHigh
import com.obscura.gallery.ui.theme.SurfaceContainerLowest
import com.obscura.gallery.ui.theme.TitaniumMuted
import com.obscura.gallery.ui.theme.TitaniumSmoke
import kotlinx.coroutines.launch

/**
 * Functional calculator disguise screen for stealth plausible deniability.
 * Typing the secret passcode and tapping '=' unlocks the vault.
 */
@Composable
fun CalculatorDisguiseScreen(
    preferences: VaultPreferences,
    repository: VaultRepository,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var display by remember { mutableStateOf("0") }
    var expressionBuffer by remember { mutableStateOf("") }
    var operand1 by remember { mutableStateOf<Double?>(null) }
    var pendingOp by remember { mutableStateOf<Char?>(null) }
    var isNewNumber by remember { mutableStateOf(true) }

    fun tryUnlockWithSecret(code: String) {
        val pinChars = code.toCharArray()
        val masterSalt = preferences.vaultSalt
        val verifyHash = preferences.verificationHash

        if (masterSalt != null && verifyHash != null) {
            val key = KeyDerivation.deriveKey(pinChars, masterSalt, 20_000)
            val hash = KeyDerivation.computeVerificationHash(key, masterSalt)
            if (KeyDerivation.constantTimeEquals(hash, verifyHash)) {
                VaultSession.unlock(key, isDecoy = false)
                scope.launch {
                    repository.loadCatalog(isDecoy = false)
                    onUnlocked()
                }
                SecureMemory.wipe(pinChars)
                return
            }
        }

        // Check decoy
        if (preferences.isDecoyInitialized) {
            val decoySalt = preferences.decoySalt
            val decoyHash = preferences.decoyVerificationHash
            if (decoySalt != null && decoyHash != null) {
                val decoyKey = KeyDerivation.deriveKey(pinChars, decoySalt, 20_000)
                val hash = KeyDerivation.computeVerificationHash(decoyKey, decoySalt)
                if (KeyDerivation.constantTimeEquals(hash, decoyHash)) {
                    VaultSession.unlock(decoyKey, isDecoy = true)
                    scope.launch {
                        repository.loadCatalog(isDecoy = true)
                        onUnlocked()
                    }
                    SecureMemory.wipe(pinChars)
                    return
                }
            }
        }

        SecureMemory.wipe(pinChars)
    }

    fun handleDigit(d: Char) {
        if (isNewNumber) {
            display = d.toString()
            isNewNumber = false
        } else {
            if (display == "0") {
                display = d.toString()
            } else if (display.length < 10) {
                display += d
            }
        }
        expressionBuffer += d
    }

    fun handleOperator(op: Char) {
        operand1 = display.toDoubleOrNull()
        pendingOp = op
        isNewNumber = true
        expressionBuffer = ""
    }

    fun handleEquals() {
        // First check if the expression buffer matches the secret vault PIN
        if (expressionBuffer.length in 4..10) {
            tryUnlockWithSecret(expressionBuffer)
        }

        // Otherwise perform real calculation
        val op1 = operand1
        val op2 = display.toDoubleOrNull()
        val op = pendingOp

        if (op1 != null && op2 != null && op != null) {
            val result = when (op) {
                '+' -> op1 + op2
                '-' -> op1 - op2
                '×' -> op1 * op2
                '÷' -> if (op2 != 0.0) op1 / op2 else Double.NaN
                else -> op2
            }
            display = if (result.isNaN()) "Error" else {
                if (result == result.toLong().toDouble()) result.toLong().toString() else result.toString()
            }
            operand1 = null
            pendingOp = null
            isNewNumber = true
        }
    }

    fun handleClear() {
        display = "0"
        expressionBuffer = ""
        operand1 = null
        pendingOp = null
        isNewNumber = true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasBlack)
            .padding(16.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        // Display area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(bottom = 24.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            Text(
                text = display,
                fontSize = 54.sp,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                color = TitaniumSmoke,
                textAlign = TextAlign.End,
                maxLines = 1
            )
        }

        // Keypad grid
        val buttons = listOf(
            listOf("C", "±", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"),
            listOf("0", ".", "=")
        )

        for (row in buttons) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (btn in row) {
                    val isZero = btn == "0"
                    val isOp = btn in listOf("÷", "×", "-", "+", "=")
                    val isTopSpecial = btn in listOf("C", "±", "%")

                    val btnColor = when {
                        isOp -> PhosphorAmber
                        isTopSpecial -> SurfaceContainerHigh
                        else -> SurfaceContainer
                    }
                    val textColor = when {
                        isOp -> CanvasBlack
                        isTopSpecial -> TitaniumSmoke
                        else -> TitaniumSmoke
                    }

                    Box(
                        modifier = Modifier
                            .weight(if (isZero) 2.1f else 1f)
                            .height(72.dp)
                            .clip(CircleShape)
                            .background(btnColor)
                            .clickable {
                                when (btn) {
                                    "C" -> handleClear()
                                    "÷", "×", "-", "+" -> handleOperator(btn[0])
                                    "=" -> handleEquals()
                                    "±" -> {
                                        if (display != "0") {
                                            display = if (display.startsWith("-")) display.substring(1) else "-$display"
                                        }
                                    }
                                    "." -> {
                                        if (!display.contains(".")) {
                                            display += "."
                                            isNewNumber = false
                                        }
                                    }
                                    else -> handleDigit(btn[0])
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = btn,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Medium,
                            color = textColor
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
