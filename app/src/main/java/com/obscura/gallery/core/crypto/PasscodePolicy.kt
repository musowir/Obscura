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

    private val commonPins = setOf(
        "000000", "111111", "123123", "123456", "654321", "112233", "121212",
        "696969", "420420", "085200", "258000", "147258", "258369", "159357",
        "741852", "987654", "012345", "102030", "111222", "999888", "777888"
    )

    /**
     * Validates a passcode against policy rules without leaking it in exceptions or logs (S-12).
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

        // Check for repetitive patterns (e.g., 121212, 112233, 123123)
        if (isRepetitivePattern(passcode)) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Repetitive patterns are not allowed"
            )
        }

        // Enforce minimum character diversity & blocklist without allocating retained String keys
        val distinctCount = passcode.toSet().size
        if (distinctCount < 3) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Use at least 3 distinct characters"
            )
        }

        if (passcode.size == 6 && matchesCommonPin(passcode)) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Common passcode patterns are not allowed. Choose a stronger PIN or passphrase."
            )
        }

        // Reject trivial 6-digit birth-year patterns (e.g. MMDDYY / DDMMYY trailing 19xx/20xx or 19xxMM)
        if (passcode.size == 6 && passcode.all { it.isDigit() } && isLikelyYearPattern(passcode)) {
            return ValidationResult(
                isValid = false,
                strength = Strength.REJECTED,
                reason = "Avoid year-based numeric codes; use 8+ characters or passphrase for stronger protection."
            )
        }

        // Calculate strength (encourage longer passcodes/passphrases)
        val hasLetters = passcode.any { it.isLetter() }
        val hasDigits = passcode.any { it.isDigit() }
        val hasSymbols = passcode.any { !it.isLetterOrDigit() }

        val strength = when {
            passcode.size >= 12 && ((hasLetters && hasDigits) || hasSymbols) -> Strength.VERY_STRONG
            passcode.size >= 8 && (hasLetters || distinctCount >= 5) -> Strength.STRONG
            else -> Strength.FAIR
        }

        return ValidationResult(
            isValid = true,
            strength = strength,
            reason = null
        )
    }

    private fun matchesCommonPin(chars: CharArray): Boolean {
        for (pin in commonPins) {
            if (chars.size == pin.length) {
                var same = true
                for (i in chars.indices) {
                    if (chars[i] != pin[i]) {
                        same = false
                        break
                    }
                }
                if (same) return true
            }
        }
        return false
    }

    private fun isLikelyYearPattern(chars: CharArray): Boolean {
        val first4 = (chars[0] - '0') * 1000 + (chars[1] - '0') * 100 + (chars[2] - '0') * 10 + (chars[3] - '0')
        if (first4 in 1940..2029) return true
        val last4 = (chars[2] - '0') * 1000 + (chars[3] - '0') * 100 + (chars[4] - '0') * 10 + (chars[5] - '0')
        return last4 in 1940..2029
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
