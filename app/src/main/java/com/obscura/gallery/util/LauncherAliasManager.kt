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
        val subtitle: String
    ) {
        DEFAULT(
            id = "DEFAULT",
            componentSuffix = ".AliasDefault",
            displayTitle = "Obscura",
            subtitle = "Standard camera aperture icon"
        ),
        UTILITY(
            id = "UTILITY",
            componentSuffix = ".AliasUtility",
            displayTitle = "System Tools",
            subtitle = "Neutral utility sliders icon"
        ),
        STORAGE(
            id = "STORAGE",
            componentSuffix = ".AliasStorage",
            displayTitle = "Local Cache",
            subtitle = "Neutral folder icon"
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
