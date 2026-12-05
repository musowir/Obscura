package com.obscura.gallery.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Manages switching launcher appearance between default Obscura and discreet neutral aliases
 * using AndroidManifest <activity-alias> declarations.
 */
object LauncherAliasManager {

    enum class AliasOption(
        val id: String,
        val componentSuffix: String,
        val displayTitle: String,
        val subtitle: String,
        val unlockTitle: String,
        val biometricSubtitle: String,
        val biometricPromptSubtitle: String,
        val passcodeTitle: String,
        val passcodeSubtitle: String,
        val setupTitle: String,
        val confirmSetupTitle: String,
        val setupSubtitle: String,
        val lockedOutTitle: String,
        val keyLostTitle: String,
        val keyLostBody: String,
        val notificationTitle: String,
        val notificationBody: String
    ) {
        DEFAULT(
            id = "DEFAULT",
            componentSuffix = ".AliasDefault",
            displayTitle = "Obscura",
            subtitle = "Standard camera aperture icon",
            unlockTitle = "Unlock Obscura",
            biometricSubtitle = "Confirm biometric credentials to open vault",
            biometricPromptSubtitle = "Confirm biometric credentials",
            passcodeTitle = "Enter passcode",
            passcodeSubtitle = "Photos are encrypted locally and never leave your device",
            setupTitle = "Set passcode",
            confirmSetupTitle = "Confirm passcode",
            setupSubtitle = "At least 6 characters. Sequence repeats are rejected.",
            lockedOutTitle = "Temporarily locked",
            keyLostTitle = "Vault key destroyed",
            keyLostBody = "The device lock screen was modified or removed, which permanently destroyed the hardware encryption key in Keystore. Unlock with your app passcode or restore from a recovery backup.",
            notificationTitle = "Obscura Sync",
            notificationBody = "Processing local items"
        ),
        UTILITY(
            id = "UTILITY",
            componentSuffix = ".AliasUtility",
            displayTitle = "System Tools",
            subtitle = "Neutral utility sliders icon",
            unlockTitle = "System Tools",
            biometricSubtitle = "Verify identity to open configuration",
            biometricPromptSubtitle = "Verify credentials to continue",
            passcodeTitle = "System Tools",
            passcodeSubtitle = "Enter workspace PIN to access tools",
            setupTitle = "Configure System Tools",
            confirmSetupTitle = "Confirm workspace PIN",
            setupSubtitle = "At least 6 characters. Sequence repeats are rejected.",
            lockedOutTitle = "Access paused",
            keyLostTitle = "Security key reset",
            keyLostBody = "Device lock screen changes invalidated stored hardware credentials. Enter your workspace PIN or restore from a recovery archive.",
            notificationTitle = "System Tools",
            notificationBody = "Processing task queue"
        ),
        STORAGE(
            id = "STORAGE",
            componentSuffix = ".AliasStorage",
            displayTitle = "Local Cache",
            subtitle = "Neutral folder icon",
            unlockTitle = "Local Cache",
            biometricSubtitle = "Verify identity to browse cached files",
            biometricPromptSubtitle = "Verify credentials to access storage",
            passcodeTitle = "Local Cache",
            passcodeSubtitle = "Enter access PIN to view cached storage",
            setupTitle = "Configure Local Cache",
            confirmSetupTitle = "Confirm access PIN",
            setupSubtitle = "At least 6 characters. Sequence repeats are rejected.",
            lockedOutTitle = "Access paused",
            keyLostTitle = "Storage key reset",
            keyLostBody = "Device lock screen changes invalidated stored hardware credentials. Enter your access PIN or restore from a recovery archive.",
            notificationTitle = "Local Cache",
            notificationBody = "Updating cached files"
        )
    }

    private const val MANIFEST_NAMESPACE = "com.obscura.gallery"

    internal fun resolveAliasClassName(option: AliasOption): String {
        return MANIFEST_NAMESPACE + option.componentSuffix
    }

    fun applyAlias(context: Context, target: AliasOption) {
        val pm = context.packageManager
        val packageName = context.packageName

        // Enable target first so the launcher always sees at least one active entry.
        // Activity-alias names resolve against the manifest namespace even when applicationIdSuffix is set.
        val targetComponent = ComponentName(packageName, resolveAliasClassName(target))
        pm.setComponentEnabledSetting(
            targetComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        // Disable all other aliases
        for (option in AliasOption.values()) {
            if (option != target) {
                val otherComponent = ComponentName(packageName, resolveAliasClassName(option))
                pm.setComponentEnabledSetting(
                    otherComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    fun fromId(id: String): AliasOption {
        return AliasOption.values().firstOrNull { it.id == id } ?: AliasOption.DEFAULT
    }
}
