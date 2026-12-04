package com.obscura.gallery.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.ThemeMode
import com.obscura.gallery.util.LauncherAliasManager

/**
 * Grouped Settings detail pages replacing stacked modal dialogs (Audit Sprint D).
 */
@Composable
fun SettingsSectionScreen(
    sectionId: String,
    onBack: () -> Unit,
    onOpenIntruderLogs: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onBiometricEnroll: (ByteArray, (Boolean) -> Unit) -> Unit,
    onBiometricDisable: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val page = remember(sectionId) { SettingsPageId.fromId(sectionId) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val statusMsg by viewModel.statusMessage.collectAsState()
    LaunchedEffect(statusMsg) {
        val msg = statusMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        viewModel.clearStatusMessage()
    }

    val isDecoy by viewModel.isDecoy.collectAsState()
    val isBiometrics by viewModel.isBiometrics.collectAsState()
    val isPanicShake by viewModel.panicShakeFlow.collectAsState()
    val autoLockSecs by viewModel.autoLockSeconds.collectAsState()
    val isBreakInEnabled by viewModel.isBreakInEnabled.collectAsState()
    val breakInThreshold by viewModel.breakInThreshold.collectAsState()
    val isAntiScreenshot by viewModel.isAntiScreenshot.collectAsState()
    val isMoveMode by viewModel.isMoveMode.collectAsState()
    val isExifStrip by viewModel.isExifStrip.collectAsState()
    val aliasId by viewModel.discreetAliasFlow.collectAsState()
    val currentAlias = remember(aliasId) { LauncherAliasManager.fromId(aliasId) }
    val themeMode by viewModel.themeModeFlow.collectAsState()
    val dynamicColor by viewModel.dynamicColorFlow.collectAsState()
    val diagnostic by viewModel.diagnostic.collectAsState()
    val mediaList by viewModel.mediaList.collectAsState()
    val deletedList by viewModel.deletedList.collectAsState()

    var showChangePasscodeDialog by remember { mutableStateOf(false) }
    var showBiometricCoercionWarning by remember { mutableStateOf(false) }
    var showDecoyDialog by remember { mutableStateOf(false) }
    var showDebugLogsDialog by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setBreakInEnabled(true)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = ObscuraIcons.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (page) {
                    SettingsPageId.SECURITY -> {
                        SettingsGroupHeader("Authentication")
                        SettingsGroupContainer {
                            SettingsActionRow(
                                icon = Icons.Rounded.Password,
                                title = "Change vault passcode",
                                description = "Re-wraps the active key slot without re-encrypting stored media.",
                                onClick = { showChangePasscodeDialog = true }
                            )
                            GroupDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.Fingerprint,
                                title = "Biometric unlock",
                                description = if (isDecoy) {
                                    "Biometric settings are locked while this secondary workspace is active."
                                } else {
                                    "Always opens your primary vault. Disable if coercion deniability matters."
                                },
                                checked = if (isDecoy) false else isBiometrics,
                                onCheckedChange = { enabled ->
                                    if (isDecoy) {
                                        viewModel.emitStatusMessage("Biometric unlock cannot be modified here")
                                    } else if (enabled) {
                                        showBiometricCoercionWarning = true
                                    } else {
                                        onBiometricDisable()
                                        viewModel.setBiometricsEnabled(false)
                                    }
                                }
                            )
                            GroupDivider()
                            SettingsToggleRow(
                                icon = ObscuraIcons.Lock,
                                title = "Panic shake-to-lock",
                                description = "Firmly shaking the phone while unlocked immediately locks and zeroizes keys.",
                                checked = isPanicShake,
                                onCheckedChange = viewModel::setPanicShake
                            )
                            GroupDivider()
                            SettingsTimeoutSelector(
                                selectedSeconds = autoLockSecs,
                                onSelectSeconds = viewModel::setAutoLockSeconds
                            )
                        }

                        if (!isDecoy) {
                            SettingsGroupHeader("Intrusion & duress")
                            SettingsGroupContainer {
                                SettingsActionRow(
                                    icon = Icons.Rounded.Pin,
                                    title = "Decoy vault passcode",
                                    description = "Configure a separate passcode that opens an isolated secondary vault.",
                                    onClick = { showDecoyDialog = true }
                                )
                                GroupDivider()
                                SettingsToggleRow(
                                    icon = Icons.Rounded.CameraFront,
                                    title = "Break-in detection",
                                    description = "Captures an encrypted front-camera frame after $breakInThreshold failed attempts (Android shows the camera dot during capture).",
                                    checked = isBreakInEnabled,
                                    onCheckedChange = { enabled ->
                                        if (enabled) {
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                viewModel.setBreakInEnabled(true)
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        } else {
                                            viewModel.setBreakInEnabled(false)
                                        }
                                    }
                                )
                                AnimatedVisibility(
                                    visible = isBreakInEnabled,
                                    enter = fadeIn() + expandVertically(),
                                    exit = fadeOut() + shrinkVertically()
                                ) {
                                    Column {
                                        GroupDivider()
                                        SettingsThresholdSelector(
                                            threshold = breakInThreshold,
                                            onSelect = viewModel::setBreakInThreshold
                                        )
                                    }
                                }
                                GroupDivider()
                                SettingsActionRow(
                                    icon = Icons.Rounded.Key,
                                    title = "Break-in log",
                                    description = "Inspect sealed break-in captures encrypted under your primary key.",
                                    onClick = onOpenIntruderLogs
                                )
                            }
                        } else {
                            SettingsGroupHeader("Workspace")
                            SettingsGroupContainer {
                                SettingsActionRow(
                                    icon = ObscuraIcons.Photos,
                                    title = "Populate sample notes",
                                    description = "Adds harmless encrypted placeholder notes/cards to this workspace.",
                                    onClick = viewModel::seedSampleNotes
                                )
                            }
                        }
                    }

                    SettingsPageId.PRIVACY -> {
                        SettingsGroupHeader("Exposure controls")
                        SettingsGroupContainer {
                            SettingsToggleRow(
                                icon = Icons.Rounded.VisibilityOff,
                                title = "Screen privacy",
                                description = "Hides content in recent apps and blocks system screenshots.",
                                checked = isAntiScreenshot,
                                onCheckedChange = viewModel::setAntiScreenshot
                            )
                            GroupDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.DeleteSweep,
                                title = "Move on import",
                                description = "Ask system to remove original gallery items after verified encryption.",
                                checked = isMoveMode,
                                onCheckedChange = viewModel::setMoveMode
                            )
                            GroupDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.PhotoFilter,
                                title = "Strip metadata on export",
                                description = "Removes EXIF location, camera model, and comments when exporting.",
                                checked = isExifStrip,
                                onCheckedChange = viewModel::setExifStrip
                            )
                        }

                        SettingsGroupHeader("App launcher disguise")
                        SettingsGroupContainer {
                            LauncherAliasManager.AliasOption.entries.forEachIndexed { idx, option ->
                                if (idx > 0) GroupDivider()
                                SettingsRadioOptionRow(
                                    title = option.displayTitle,
                                    subtitle = option.subtitle,
                                    selected = currentAlias == option,
                                    onClick = { viewModel.applyLauncherAlias(option) }
                                )
                            }
                            GroupDivider()
                            Text(
                                text = "Note: Android System Settings > Apps still lists the installed package entry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    SettingsPageId.STORAGE -> {
                        val activeBytes = mediaList.sumOf { it.sizeBytes }
                        val trashBytes = deletedList.sumOf { it.sizeBytes }
                        val formattedTotal = Formatter.formatShortFileSize(context, activeBytes + trashBytes)
                        val formattedTrash = Formatter.formatShortFileSize(context, trashBytes)

                        SettingsGroupHeader("Encrypted storage")
                        SettingsGroupContainer {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "$formattedTotal total encrypted data",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${mediaList.size} active items · ${deletedList.size} in Recently deleted ($formattedTrash)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        SettingsGroupHeader("Backup & recovery")
                        SettingsGroupContainer {
                            SettingsActionRow(
                                icon = Icons.Rounded.Backup,
                                title = "Encrypted backup & recovery",
                                description = "Export an authenticated archive with QR / printed key or restore.",
                                onClick = onOpenBackupRestore
                            )
                        }
                    }

                    SettingsPageId.APPEARANCE -> {
                        SettingsGroupHeader("Theme")
                        SettingsGroupContainer {
                            listOf(
                                ThemeMode.TRUE_DARK to "True black (OLED)",
                                ThemeMode.DARK to "Dark",
                                ThemeMode.LIGHT to "Light"
                            ).forEachIndexed { idx, (mode, label) ->
                                if (idx > 0) GroupDivider()
                                SettingsRadioOptionRow(
                                    title = label,
                                    selected = themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) }
                                )
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SettingsGroupHeader("Color")
                            SettingsGroupContainer {
                                SettingsToggleRow(
                                    icon = Icons.Rounded.ColorLens,
                                    title = "Dynamic color",
                                    description = "Adapts palette to your wallpaper colors.",
                                    checked = dynamicColor,
                                    onCheckedChange = viewModel::setDynamicColor
                                )
                            }
                        }
                    }

                    SettingsPageId.DIAGNOSTICS -> {
                        SettingsGroupHeader("Hardware security checks")
                        SettingsGroupContainer {
                            val d = diagnostic
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = d?.deviceModel ?: "Probing hardware...",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (d != null) {
                                        "API ${d.androidVersion} · Level: ${d.resolvedSecurityLevel} · Biometrics: ${d.biometricStatus}\nStrongBox feature: ${d.hasStrongBoxFeature} · KDF: ${viewModel.argon2Summary()}"
                                    } else {
                                        "Running live Keystore & BiometricManager probes..."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        SettingsGroupHeader("About")
                        SettingsGroupContainer {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Obscura ${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Offline encrypted media vault. AES-256-GCM segmented containers, Argon2id key slots, SQLCipher catalog with secure delete.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (BuildConfig.DEBUG) {
                                GroupDivider()
                                SettingsActionRow(
                                    icon = Icons.Rounded.BugReport,
                                    title = "Debug logs",
                                    description = "Inspect runtime trace logs or save to file.",
                                    onClick = { showDebugLogsDialog = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )

        if (showBiometricCoercionWarning) {
            AlertDialog(
                onDismissRequest = { showBiometricCoercionWarning = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                title = { Text("Enable biometric unlock?") },
                text = {
                    Text(
                        "Biometrics always unlocks your primary vault, even when a secondary passcode exists. Disable biometrics if someone could compel biometric unlock.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showBiometricCoercionWarning = false
                            val vmk = VaultSessionManager.keyMaterial?.withVmk { it.clone() }
                            if (vmk != null) {
                                onBiometricEnroll(vmk) { success ->
                                    SecureMemory.wipe(vmk)
                                    viewModel.setBiometricsEnabled(success)
                                    if (!success) {
                                        viewModel.emitStatusMessage("Biometric enrollment not completed")
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Enable biometrics")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showBiometricCoercionWarning = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showChangePasscodeDialog) {
            ChangePasscodeDialog(
                onDismiss = { showChangePasscodeDialog = false },
                onConfirm = { oldPin, newPin ->
                    viewModel.changePasscode(oldPin, newPin, isDecoy) {
                        showChangePasscodeDialog = false
                    }
                }
            )
        }

        if (showDecoyDialog) {
            ConfigureDecoyDialog(
                onDismiss = { showDecoyDialog = false },
                onConfirm = { decoyPin ->
                    viewModel.configureDecoyPasscode(decoyPin) { ok ->
                        if (ok) showDecoyDialog = false
                    }
                }
            )
        }

        if (showDebugLogsDialog) {
            DebugLogsDialog(
                onDismiss = { showDebugLogsDialog = false },
                onShowMessage = { msg -> viewModel.emitStatusMessage(msg) }
            )
        }
    }
}
