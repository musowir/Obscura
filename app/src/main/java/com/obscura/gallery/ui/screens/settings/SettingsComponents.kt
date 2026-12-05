package com.obscura.gallery.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.obscura.gallery.R
import com.obscura.gallery.core.crypto.PasscodePolicy
import com.obscura.gallery.core.keystore.KeystoreDiagnostic
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.ui.components.SecurePasscodeInputField
import com.obscura.gallery.ui.components.rememberSecureSecretInputHandle
import com.obscura.gallery.ui.designsystem.AlbumTileShape
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.util.ScreenSecurityHelper

enum class SettingsPageId(val id: String, val title: String) {
    SECURITY("security", "Security & access"),
    PRIVACY("privacy", "Privacy & disguise"),
    STORAGE("storage", "Storage & backups"),
    APPEARANCE("appearance", "Appearance"),
    DIAGNOSTICS("diagnostics", "Diagnostics & about");

    companion object {
        fun fromId(id: String): SettingsPageId =
            entries.firstOrNull { it.id == id } ?: SECURITY
    }
}

@Composable
fun SecurityStatusCard(
    diagnostic: KeystoreDiagnostic.DiagnosticResult?,
    itemCount: Int
) {
    val context = LocalContext.current
    val hasInternetPermission = remember(context) {
        try {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.GET_PERMISSIONS
            )
            info.requestedPermissions?.contains(android.Manifest.permission.INTERNET) == true
        } catch (_: Exception) {
            false
        }
    }
    val hasDeviceLock = remember(context) {
        try {
            val km = context.getSystemService(android.app.KeyguardManager::class.java)
            km?.isDeviceSecure == true
        } catch (_: Exception) {
            false
        }
    }
    val securityLevelSummary = when (diagnostic?.resolvedSecurityLevel) {
        KeystoreDiagnostic.SecurityLevel.STRONGBOX -> "StrongBox HSM"
        KeystoreDiagnostic.SecurityLevel.TRUSTED_ENVIRONMENT -> "Hardware TEE"
        KeystoreDiagnostic.SecurityLevel.SOFTWARE -> "Software keystore"
        else -> "Checking keystore..."
    }
    val networkStatus = if (hasInternetPermission) "INTERNET declared" else "No INTERNET permission"
    val lockStatus = if (hasDeviceLock) "OS lock active" else "No OS lock"
    Surface(
        shape = AlbumTileShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = ObscuraIcons.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(R.string.settings_vault_active_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$securityLevelSummary · $lockStatus · $itemCount encrypted item${if (itemCount == 1) "" else "s"} · $networkStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
fun SettingsGroupContainer(content: @Composable () -> Unit) {
    Surface(
        shape = AlbumTileShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 52.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
}

@Composable
fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun SettingsRadioOptionRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SettingsTimeoutSelector(
    selectedSeconds: Int,
    onSelectSeconds: (Int) -> Unit
) {
    val options = listOf(0 to "Instant", 30 to "30s", 60 to "1m", 300 to "5m")

    Column(modifier = Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = "Auto-lock timeout",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Locks when backgrounded or after inactivity.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for ((secs, label) in options) {
                val isSelected = selectedSeconds == secs
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectSeconds(secs) }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TabularFigures),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsThresholdSelector(
    threshold: Int,
    onSelect: (Int) -> Unit
) {
    val options = listOf(2, 3, 5, 7)

    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = "Break-in capture threshold",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { count ->
                val selected = threshold == count
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(count) }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$count tries",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TabularFigures),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ChangePasscodeDialog(
    onDismiss: () -> Unit,
    onConfirm: (oldPinChars: CharArray, newPinChars: CharArray) -> Unit
) {
    val oldHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    val newHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    val confirmHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = {
            oldHandle.clear()
            newHandle.clear()
            confirmHandle.clear()
            onDismiss()
        },
        properties = ScreenSecurityHelper.secureDialogProperties,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            ScreenSecurityHelper.EnforceSensitiveWindowContent()
            Text(stringResource(R.string.settings_passcode_change_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SecurePasscodeInputField(
                    handle = oldHandle,
                    label = "Current passcode"
                )
                SecurePasscodeInputField(
                    handle = newHandle,
                    label = "New passcode (6+ chars)"
                )
                SecurePasscodeInputField(
                    handle = confirmHandle,
                    label = "Confirm new passcode"
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val oldChars = oldHandle.extractChars()
                val newChars = newHandle.extractChars()
                val validation = PasscodePolicy.validate(newChars)
                if (oldChars.isEmpty()) {
                    SecureMemory.wipe(oldChars)
                    SecureMemory.wipe(newChars)
                    error = "Enter your current passcode."
                } else if (!validation.isValid) {
                    SecureMemory.wipe(oldChars)
                    SecureMemory.wipe(newChars)
                    error = validation.reason ?: "Choose a stronger passcode."
                } else if (!newHandle.contentEquals(confirmHandle)) {
                    SecureMemory.wipe(oldChars)
                    SecureMemory.wipe(newChars)
                    error = "Passcodes do not match."
                } else {
                    oldHandle.clear()
                    newHandle.clear()
                    confirmHandle.clear()
                    onConfirm(oldChars, newChars)
                }
            }) {
                Text(stringResource(R.string.action_update))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                oldHandle.clear()
                newHandle.clear()
                confirmHandle.clear()
                onDismiss()
            }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
fun ConfigureDecoyDialog(
    biometricsEnabled: Boolean = false,
    hasConfiguredDecoy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (decoyPinChars: CharArray) -> Unit,
    onRemove: (() -> Unit)? = null
) {
    val pinHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    val confirmHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = {
            pinHandle.clear()
            confirmHandle.clear()
            onDismiss()
        },
        properties = ScreenSecurityHelper.secureDialogProperties,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            ScreenSecurityHelper.EnforceSensitiveWindowContent()
            Text(stringResource(R.string.settings_decoy_passcode_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Entering this passcode on the lock screen opens a completely separate vault container.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (biometricsEnabled) {
                    Text(
                        "Warning: Setting a decoy passcode will disable and wipe biometric unlock so biometrics cannot bypass decoy protection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                SecurePasscodeInputField(
                    handle = pinHandle,
                    label = "Decoy passcode (6+ chars)"
                )
                SecurePasscodeInputField(
                    handle = confirmHandle,
                    label = "Confirm decoy passcode"
                )
                if (hasConfiguredDecoy && onRemove != null) {
                    TextButton(
                        onClick = onRemove,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Remove decoy passcode",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val pinChars = pinHandle.extractChars()
                val validation = PasscodePolicy.validate(pinChars)
                if (!validation.isValid) {
                    SecureMemory.wipe(pinChars)
                    error = validation.reason ?: "Choose a stronger passcode."
                } else if (!pinHandle.contentEquals(confirmHandle)) {
                    SecureMemory.wipe(pinChars)
                    error = "Passcodes do not match."
                } else {
                    pinHandle.clear()
                    confirmHandle.clear()
                    onConfirm(pinChars)
                }
            }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                pinHandle.clear()
                confirmHandle.clear()
                onDismiss()
            }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
