package com.obscura.gallery.core.crypto

/**
 * Enforces vault passcode complexity and security policies per Agent Brief §5 (P1-1).
 *
 * Rejects trivially guessable patterns (repeated characters, arithmetic sequences)
 * and assesses entropy level for user feedback.
 */
object PasscodePolicy {

    const val MIN_LENGTH = 6

    enum class Strength {
        REJECTED,
        FAIR,
        STRONG,
        VERY_STRONG
    }

    data class ValidationResult(
        val isValid: Boolean,
        val strength: Strength,
        val reason: String? = null
    )

    /**
     * Validates a passcode against policy rules without leaking it in exceptions or logs.
     */
    fun validate(passcode: CharArray): ValidationResult {
        if (passcode.size < MIN_LENGTH) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Passcode must be at least $MIN_LENGTH characters"
            )
        }

        // Check for all identical characters (e.g., 000000, 111111, aaaaaa)
        var allSame = true
        for (i in 1 until passcode.size) {
            if (passcode[i] != passcode[0]) {
                allSame = false
                break
            }
        }
        if (allSame) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Repeated characters are not allowed"
            )
        }

        // Check for monotonic ascending sequences (e.g., 123456, 012345, abcdef)
        var isAscending = true
        for (i in 1 until passcode.size) {
            if (passcode[i].code != passcode[i - 1].code + 1) {
                isAscending = false
                break
            }
        }
        if (isAscending) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Sequential characters are not allowed"
            )
        }

        // Check for monotonic descending sequences (e.g., 654321, 987654, fedcba)
        var isDescending = true
        for (i in 1 until passcode.size) {
            if (passcode[i].code != passcode[i - 1].code - 1) {
                isDescending = false
                break
            }
        }
        if (isDescending) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Sequential characters are not allowed"
            )
        }

        // Check for repetitive 2-digit pairs (e.g., 121212, 112233)
        if (isRepetitivePattern(passcode)) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Repetitive patterns are not allowed"
            )
        }

        // Calculate strength
        val isNumericOnly = passcode.all { it.isDigit() }
        val hasLetters = passcode.any { it.isLetter() }
        val hasDigits = passcode.any { it.isDigit() }
        val hasSymbols = passcode.any { !it.isLetterOrDigit() }

        val strength = when {
            passcode.size >= 12 && hasLetters && hasDigits && hasSymbols -> Strength.VERY_STRONG
            passcode.size >= 8 && hasLetters && hasDigits -> Strength.STRONG
            passcode.size >= 6 && (hasLetters || isNumericOnly) -> Strength.FAIR
            else -> Strength.FAIR
        }

        return ValidationResult(
            isValid = true,
            strength = strength,
            reason = null
        )
    }

    private fun isRepetitivePattern(chars: CharArray): Boolean {
        if (chars.size == 6) {
            // Pattern: ABABAB (e.g. 121212)
            if (chars[0] == chars[2] && chars[2] == chars[4] &&
                chars[1] == chars[3] && chars[3] == chars[5]
            ) {
                return true
            }
            // Pattern: AABBCC (e.g. 112233)
            if (chars[0] == chars[1] && chars[2] == chars[3] && chars[4] == chars[5]) {
                return true
            }
            // Pattern: ABCABC (e.g. 123123)
            if (chars[0] == chars[3] && chars[1] == chars[4] && chars[2] == chars[5]) {
                return true
            }
        }
        return false
    }
}
