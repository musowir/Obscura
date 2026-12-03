package com.obscura.gallery.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LauncherAliasManagerTest {

    @Test
    fun resolveAliasClassName_usesManifestNamespaceAcrossAllOptions() {
        assertEquals(
            "com.obscura.gallery.AliasDefault",
            LauncherAliasManager.resolveAliasClassName(LauncherAliasManager.AliasOption.DEFAULT)
        )
        assertEquals(
            "com.obscura.gallery.AliasUtility",
            LauncherAliasManager.resolveAliasClassName(LauncherAliasManager.AliasOption.UTILITY)
        )
        assertEquals(
            "com.obscura.gallery.AliasStorage",
            LauncherAliasManager.resolveAliasClassName(LauncherAliasManager.AliasOption.STORAGE)
        )
    }

    @Test
    fun resolveAliasClassName_neverContainsDebugSuffix() {
        LauncherAliasManager.AliasOption.entries.forEach { option ->
            val className = LauncherAliasManager.resolveAliasClassName(option)
            assertFalse("Debug suffix must not be in alias class name: $className", className.contains(".debug."))
        }
    }

    @Test
    fun fromId_fallsBackToDefaultForUnknownId() {
        assertEquals(LauncherAliasManager.AliasOption.UTILITY, LauncherAliasManager.fromId("UTILITY"))
        assertEquals(LauncherAliasManager.AliasOption.DEFAULT, LauncherAliasManager.fromId("NON_EXISTENT"))
    }

    @Test
    fun disguisedAliases_neverExposeObscuraVaultOrPhotoCopyOnUnlockScreen() {
        val sensitiveWords = listOf("obscura", "vault", "photo")
        val disguisedOptions = listOf(
            LauncherAliasManager.AliasOption.UTILITY,
            LauncherAliasManager.AliasOption.STORAGE
        )
        disguisedOptions.forEach { option ->
            val unlockStrings = listOf(
                option.displayTitle,
                option.unlockTitle,
                option.biometricSubtitle,
                option.biometricPromptSubtitle,
                option.passcodeTitle,
                option.passcodeSubtitle,
                option.setupTitle,
                option.confirmSetupTitle,
                option.lockedOutTitle,
                option.keyLostTitle,
                option.keyLostBody
            ).joinToString(" ").lowercase()

            sensitiveWords.forEach { sensitive ->
                assertFalse(
                    "Disguised alias ${option.id} leaked '$sensitive' in unlock copy: $unlockStrings",
                    unlockStrings.contains(sensitive)
                )
            }
        }
    }
}
