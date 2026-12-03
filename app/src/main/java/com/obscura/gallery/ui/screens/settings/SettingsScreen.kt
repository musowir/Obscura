package com.obscura.gallery.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.PasscodePolicy
import com.obscura.gallery.core.keystore.KeystoreDiagnostic
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.designsystem.AlbumTileShape
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.ThemeMode
import com.obscura.gallery.util.LauncherAliasManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    preferences: VaultPreferences,
    onBack: () -> Unit,
    onLockRequested: () -> Unit,
    onOpenIntruderLogs: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
    onBiometricEnroll: (ByteArray, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    onBiometricDisable: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as ObscuraApp
    val isDecoy by VaultSession.isDecoyMode.collectAsState()

    var isAntiScreenshot by remember { mutableStateOf(preferences.isAntiScreenshotEnabled) }
    var isBiometrics by remember { mutableStateOf(preferences.isBiometricsEnabled) }
    var isPanicShake by remember { mutableStateOf(preferences.isPanicShakeEnabled) }
    var autoLockSecs by remember { mutableIntStateOf(preferences.autoLockTimeoutSeconds) }
    var isMoveMode by remember { mutableStateOf(preferences.isMoveModeEnabled) }
    var isExifStrip by remember { mutableStateOf(preferences.isExifStripOnExport) }
    var isBreakInEnabled by remember { mutableStateOf(preferences.isBreakInDetectionEnabled) }
    var breakInThreshold by remember { mutableIntStateOf(preferences.breakInThreshold) }
    var currentAlias by remember { mutableStateOf(LauncherAliasManager.fromId(preferences.discreetAlias)) }

    val themeMode by preferences.themeModeFlow.collectAsState()
    val dynamicColor by preferences.dynamicColorFlow.collectAsState()

    var securityLevelSummary by remember { mutableStateOf("Hardware-backed key store") }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val diag = KeystoreDiagnostic.runDiagnostic(context)
            securityLevelSummary = when (diag.resolvedSecurityLevel) {
                KeystoreDiagnostic.SecurityLevel.STRONGBOX -> "StrongBox hardware security module"
                KeystoreDiagnostic.SecurityLevel.TRUSTED_ENVIRONMENT -> "Trusted Execution Environment (TEE)"
                KeystoreDiagnostic.SecurityLevel.SOFTWARE -> "Software keystore"
                KeystoreDiagnostic.SecurityLevel.UNKNOWN -> "Device keystore"
            }
        }
    }

    var showChangePasscodeDialog by remember { mutableStateOf(false) }
    var showBiometricCoercionWarning by remember { mutableStateOf(false) }
    var showDecoyDialog by remember { mutableStateOf(false) }
    var showAliasDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showDebugLogsDialog by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isBreakInEnabled = true
            preferences.isBreakInDetectionEnabled = true
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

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
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Plain-language security status header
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
                                text = "Protected vault active",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Locked when you leave the app. $securityLevelSummary in use. No network access.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Security Group (M3 Inset Grouped List)
                SettingsGroupHeader("Security")
                SettingsGroupContainer {
                    SettingsActionRow(
                        icon = Icons.Rounded.Password,
                        title = "Change vault passcode",
                        description = "Re-wraps the key slot without re-encrypting stored media.",
                        onClick = { showChangePasscodeDialog = true }
                    )
                    GroupDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Fingerprint,
                        title = "Biometric unlock",
                        description = if (isDecoy) {
                            "Biometric settings are locked while this secondary workspace is active."
                        } else {
                            "Always opens your primary vault. Disable if you rely on plausible deniability under coercion."
                        },
                        checked = if (isDecoy) false else isBiometrics,
                        onCheckedChange = { enabled ->
                            if (isDecoy) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Biometric unlock cannot be modified here")
                                }
                            } else if (enabled) {
                                showBiometricCoercionWarning = true
                            } else {
                                onBiometricDisable()
                                isBiometrics = false
                            }
                        }
                    )
                    GroupDivider()
                    SettingsToggleRow(
                        icon = ObscuraIcons.Lock,
                        title = "Panic shake-to-lock",
                        description = "Firmly shaking the phone while unlocked immediately locks and zeroizes keys.",
                        checked = isPanicShake,
                        onCheckedChange = { enabled ->
                            isPanicShake = enabled
                            preferences.isPanicShakeEnabled = enabled
                        }
                    )
                    GroupDivider()
                    SettingsTimeoutSelector(
                        selectedSeconds = autoLockSecs,
                        onSelectSeconds = {
                            autoLockSecs = it
                            preferences.autoLockTimeoutSeconds = it
                        }
                    )

                    if (!isDecoy) {
                        GroupDivider()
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
                            description = "Captures an encrypted front-camera frame after $breakInThreshold failed attempts (Android shows the camera indicator dot during capture).",
                            checked = isBreakInEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                        PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        isBreakInEnabled = true
                                        preferences.isBreakInDetectionEnabled = true
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                } else {
                                    isBreakInEnabled = false
                                    preferences.isBreakInDetectionEnabled = false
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
                                    onSelect = {
                                        breakInThreshold = it
                                        preferences.breakInThreshold = it
                                    }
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
                    } else {
                        GroupDivider()
                        SettingsActionRow(
                            icon = ObscuraIcons.Photos,
                            title = "Populate sample notes",
                            description = "Adds harmless encrypted placeholder notes/cards to this workspace.",
                            onClick = {
                                scope.launch {
                                    val count = app.repository.seedNeutralDecoySamples()
                                    snackbarHostState.showSnackbar("Added $count sample items")
                                }
                            }
                        )
                    }
                }

                // Privacy Group
                SettingsGroupHeader("Privacy")
                SettingsGroupContainer {
                    SettingsToggleRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "Screen privacy",
                        description = "Hides content in recent apps and blocks system screenshots.",
                        checked = isAntiScreenshot,
                        onCheckedChange = {
                            isAntiScreenshot = it
                            preferences.isAntiScreenshotEnabled = it
                        }
                    )
                    GroupDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = "Move on import",
                        description = "Ask system to remove original gallery items after verified encryption.",
                        checked = isMoveMode,
                        onCheckedChange = {
                            isMoveMode = it
                            preferences.isMoveModeEnabled = it
                        }
                    )
                    GroupDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.PhotoFilter,
                        title = "Strip metadata on export",
                        description = "Removes EXIF location, camera model, and comments when exporting.",
                        checked = isExifStrip,
                        onCheckedChange = {
                            isExifStrip = it
                            preferences.isExifStripOnExport = it
                        }
                    )
                }

                // Storage & Backup Group
                SettingsGroupHeader("Storage")
                SettingsGroupContainer {
                    SettingsActionRow(
                        icon = Icons.Rounded.Backup,
                        title = "Encrypted backup & recovery",
                        description = "Export an authenticated archive with a one-time recovery key or restore.",
                        onClick = onOpenBackupRestore
                    )
                }

                // Appearance Group
                SettingsGroupHeader("Appearance")
                SettingsGroupContainer {
                    SettingsActionRow(
                        icon = Icons.Rounded.Contrast,
                        title = "Theme",
                        description = when (themeMode) {
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                            ThemeMode.TRUE_DARK -> "True black (OLED)"
                        },
                        onClick = { showThemeDialog = true }
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        GroupDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.ColorLens,
                            title = "Dynamic color",
                            description = "Adapts palette to your wallpaper colors.",
                            checked = dynamicColor,
                            onCheckedChange = {
                                preferences.isDynamicColorEnabled = it
                            }
                        )
                    }

                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Apps,
                        title = "App launcher icon",
                        description = "${currentAlias.displayTitle} — ${currentAlias.subtitle}. Note: Android System Settings > Apps still shows the installed app entry.",
                        onClick = { showAliasDialog = true }
                    )
                }

                // About / Diagnostics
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
                            text = "Offline encrypted media vault. AES-256-GCM segmented containers, Argon2id key slots, SQLCipher catalog.",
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

                // Lock Action
                Surface(
                    shape = AlbumTileShape,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AlbumTileShape)
                        .clickable {
                            VaultSession.lock(force = true)
                            onLockRequested()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = ObscuraIcons.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Lock vault",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Zeroizes keys and clears memory cache immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp)
        )

        // Change Primary/Active Vault Passcode Dialog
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
                                    isBiometrics = success
                                    if (!success) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Biometric enrollment not completed")
                                        }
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
                    scope.launch {
                        val oldChars = oldPin.toCharArray()
                        val newChars = newPin.toCharArray()
                        val ok = withContext(Dispatchers.IO) {
                            val deviceSecret = app.resolveDeviceSecret()
                            val params = app.resolveArgon2Params()
                            try {
                                app.containerManager.changePasscode(
                                    isPrimary = !isDecoy,
                                    oldPasscode = oldChars,
                                    newPasscode = newChars,
                                    keystoreSecret = deviceSecret,
                                    params = params
                                )
                            } finally {
                                SecureMemory.wipe(deviceSecret)
                            }
                        }
                        SecureMemory.wipe(oldChars)
                        SecureMemory.wipe(newChars)
                        showChangePasscodeDialog = false
                        snackbarHostState.showSnackbar(
                            if (ok) "Passcode updated" else "Current passcode did not match"
                        )
                    }
                }
            )
        }

        // Configure Decoy Passcode Dialog (Argon2id via VaultContainerManager, ZERO prefs hint)
        if (showDecoyDialog) {
            ConfigureDecoyDialog(
                onDismiss = { showDecoyDialog = false },
                onConfirm = { decoyPin ->
                    scope.launch {
                        val decoyChars = decoyPin.toCharArray()
                        val deviceSecret = withContext(Dispatchers.IO) { app.resolveDeviceSecret() }
                        try {
                            val collidesPrimary = withContext(Dispatchers.IO) {
                                val res = app.containerManager.unlock(decoyChars, keystoreSecret = deviceSecret)
                                res is com.obscura.gallery.core.crypto.VaultContainerManager.UnlockResult.Success && res.isPrimary
                            }
                            if (collidesPrimary) {
                                snackbarHostState.showSnackbar("Decoy passcode must differ from your primary passcode")
                                return@launch
                            }
                            withContext(Dispatchers.IO) {
                                val params = app.resolveArgon2Params()
                                app.containerManager.configureDecoyPasscode(
                                    newDecoyPasscode = decoyChars,
                                    keystoreSecret = deviceSecret,
                                    params = params
                                )
                            }
                            showDecoyDialog = false
                            snackbarHostState.showSnackbar("Decoy passcode updated")
                        } finally {
                            SecureMemory.wipe(decoyChars)
                            SecureMemory.wipe(deviceSecret)
                        }
                    }
                }
            )
        }

        // Theme Mode Dialog
        if (showThemeDialog) {
            AlertDialog(
                onDismissRequest = { showThemeDialog = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                title = { Text("Theme") },
                text = {
                    Column {
                        listOf(
                            ThemeMode.TRUE_DARK to "True black (OLED)",
                            ThemeMode.DARK to "Dark",
                            ThemeMode.LIGHT to "Light"
                        ).forEach { (mode, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        preferences.themeMode = mode
                                        showThemeDialog = false
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = themeMode == mode, onClick = {
                                    preferences.themeMode = mode
                                    showThemeDialog = false
                                })
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showThemeDialog = false }) { Text("Close") }
                }
            )
        }

        // Discreet App Launcher Alias Dialog
        if (showAliasDialog) {
            AlertDialog(
                onDismissRequest = { showAliasDialog = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                title = { Text("App launcher icon") },
                text = {
                    Column {
                        Text(
                            "Switch between the standard Obscura icon and a neutral utility icon.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LauncherAliasManager.AliasOption.values().forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        LauncherAliasManager.applyAlias(context, option)
                                        preferences.discreetAlias = option.id
                                        currentAlias = option
                                        showAliasDialog = false
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Launcher icon updated to ${option.displayTitle}")
                                        }
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = currentAlias == option,
                                    onClick = {
                                        LauncherAliasManager.applyAlias(context, option)
                                        preferences.discreetAlias = option.id
                                        currentAlias = option
                                        showAliasDialog = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(option.displayTitle, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        option.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAliasDialog = false }) { Text("Close") }
                }
            )
        }

        if (showDebugLogsDialog) {
            DebugLogsDialog(
                onDismiss = { showDebugLogsDialog = false },
                onShowMessage = { msg ->
                    scope.launch {
                        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                    }
                }
            )
        }
    }
}

@Composable
private fun ChangePasscodeDialog(
    onDismiss: () -> Unit,
    onConfirm: (oldPin: String, newPin: String) -> Unit
) {
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Change vault passcode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = oldPin,
                    onValueChange = { if (it.length <= 16) oldPin = it },
                    label = { Text("Current passcode") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 16) newPin = it },
                    label = { Text("New passcode (6+ chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 16) confirmPin = it },
                    label = { Text("Confirm new passcode") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val validation = PasscodePolicy.validate(newPin.toCharArray())
                if (oldPin.isEmpty()) {
                    error = "Enter your current passcode."
                } else if (!validation.isValid) {
                    error = validation.reason ?: "Choose a stronger passcode."
                } else if (newPin != confirmPin) {
                    error = "Passcodes do not match."
                } else {
                    onConfirm(oldPin, newPin)
                }
            }) {
                Text("Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ConfigureDecoyDialog(
    onDismiss: () -> Unit,
    onConfirm: (decoyPin: String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Decoy vault passcode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Entering this passcode on the lock screen opens a completely separate vault container.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 16) pin = it },
                    label = { Text("Decoy passcode (6+ chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 16) confirmPin = it },
                    label = { Text("Confirm decoy passcode") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val pinChars = pin.toCharArray()
                val validation = PasscodePolicy.validate(pinChars)
                SecureMemory.wipe(pinChars)
                if (!validation.isValid) {
                    error = validation.reason ?: "Choose a stronger passcode."
                } else if (pin != confirmPin) {
                    error = "Passcodes do not match."
                } else {
                    onConfirm(pin)
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun SettingsGroupContainer(content: @Composable () -> Unit) {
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
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 52.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
}

@Composable
private fun SettingsActionRow(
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
private fun SettingsToggleRow(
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
private fun SettingsTimeoutSelector(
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
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = TabularFigures
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsThresholdSelector(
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
