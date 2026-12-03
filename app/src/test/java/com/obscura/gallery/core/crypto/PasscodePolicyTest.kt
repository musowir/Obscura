package com.obscura.gallery.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasscodePolicyTest {

    @Test
    fun testShortPasscodeRejected() {
        val result = PasscodePolicy.validate("12345".toCharArray())
        assertFalse("Passcodes under 6 characters must be rejected", result.isValid)
        assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
    }

    @Test
    fun testAllIdenticalDigitsRejected() {
        val badPasscodes = listOf("000000", "111111", "999999", "aaaaaa")
        for (pass in badPasscodes) {
            val result = PasscodePolicy.validate(pass.toCharArray())
            assertFalse("All-identical passcode '$pass' must be rejected", result.isValid)
            assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
        }
    }

    @Test
    fun testAscendingSequenceRejected() {
        val badPasscodes = listOf("123456", "012345", "234567", "abcdef")
        for (pass in badPasscodes) {
            val result = PasscodePolicy.validate(pass.toCharArray())
            assertFalse("Ascending sequence '$pass' must be rejected", result.isValid)
            assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
        }
    }

    @Test
    fun testDescendingSequenceRejected() {
        val badPasscodes = listOf("654321", "987654", "543210", "fedcba")
        for (pass in badPasscodes) {
            val result = PasscodePolicy.validate(pass.toCharArray())
            assertFalse("Descending sequence '$pass' must be rejected", result.isValid)
            assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
        }
    }

    @Test
    fun testRepetitivePatternsRejected() {
        val badPasscodes = listOf("121212", "112233", "123123")
        for (pass in badPasscodes) {
            val result = PasscodePolicy.validate(pass.toCharArray())
            assertFalse("Repetitive pattern '$pass' must be rejected", result.isValid)
            assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
        }
    }

    @Test
    fun testValidPasscodesAccepted() {
        val fairNumeric = PasscodePolicy.validate("739104".toCharArray())
        assertTrue("Random 6-digit PIN should be valid", fairNumeric.isValid)
        assertEquals(PasscodePolicy.Strength.FAIR, fairNumeric.strength)

        val strongAlphaNumeric = PasscodePolicy.validate("Pass9812".toCharArray())
        assertTrue("8+ alphanumeric passphrase should be strong", strongAlphaNumeric.isValid)
        assertEquals(PasscodePolicy.Strength.STRONG, strongAlphaNumeric.strength)

        val veryStrong = PasscodePolicy.validate("X8!kP#9qL$2v".toCharArray())
        assertTrue("12+ mixed symbols should be very strong", veryStrong.isValid)
        assertEquals(PasscodePolicy.Strength.VERY_STRONG, veryStrong.strength)
    }

    @Test
    fun testCommonPinsAndYearPatternsRejected() {
        val weakNumeric = listOf("696969", "147258", "258369", "199805", "241995", "111222")
        for (pin in weakNumeric) {
            val result = PasscodePolicy.validate(pin.toCharArray())
            assertFalse("Weak or year-pattern PIN '$pin' must be rejected", result.isValid)
            assertEquals(PasscodePolicy.Strength.REJECTED, result.strength)
        }
    }
}
