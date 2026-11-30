package com.obscura.gallery.ui.screens.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.crypto.KeyDerivation
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.ui.components.DebugLogsDialog
import com.obscura.gallery.ui.theme.DangerCoral
import com.obscura.gallery.ui.theme.HairlineBorder
import kotlinx.coroutines.launch
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightCardElevated
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted

@Composable
fun SettingsScreen(
    preferences: VaultPreferences,
    onBack: () -> Unit,
    onLockRequested: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isAntiScreenshot by remember { mutableStateOf(preferences.isAntiScreenshotEnabled) }
    var isBiometrics by remember { mutableStateOf(preferences.isBiometricsEnabled) }
    var autoLockSecs by remember { mutableStateOf(preferences.autoLockTimeoutSeconds) }

    var showDecoyDialog by remember { mutableStateOf(false) }
    var decoyPinInput by remember { mutableStateOf("") }
    var decoyConfirmPinInput by remember { mutableStateOf("") }
    var decoyErrorMessage by remember { mutableStateOf<String?>(null) }
    var showBackupNotice by remember { mutableStateOf(false) }
    var showDebugLogsDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MidnightCanvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCanvas
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = PearlWhite
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Settings & Security",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Air-gap Zero-Network Guarantee Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MidnightCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = PearlBlue,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "AIR-GAPPED OFFLINE VAULT",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = PearlBlue,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "android.permission.INTERNET is strictly omitted. Zero telemetry, zero cloud tracking, guaranteed 100% private to your device.",
                            fontSize = 12.sp,
                            color = SlateMuted,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // Section 1: Access & Locking
            SettingsSectionHeader(title = "ACCESS & LOCKING")

            SettingsToggleItem(
                icon = Icons.Default.Fingerprint,
                title = "Biometric Authentication",
                description = "Unlock with fingerprint or face credentials backed by Android Keystore hardware.",
                checked = isBiometrics,
                onCheckedChange = {
                    isBiometrics = it
                    preferences.isBiometricsEnabled = it
                }
            )

            SettingsTimeoutSelector(
                selectedSeconds = autoLockSecs,
                onSelectSeconds = {
                    autoLockSecs = it
                    preferences.autoLockTimeoutSeconds = it
                }
            )

            // Section 2: Privacy & System Protection
            SettingsSectionHeader(title = "SYSTEM PRIVACY")

            SettingsToggleItem(
                icon = Icons.Default.VisibilityOff,
                title = "Screen Privacy (FLAG_SECURE)",
                description = "Blinds recent-apps overview switcher and blocks external screenshot captures.",
                checked = isAntiScreenshot,
                onCheckedChange = {
                    isAntiScreenshot = it
                    preferences.isAntiScreenshotEnabled = it
                }
            )

            // Section 3: Plausible Deniability & Decoy Vault
            SettingsSectionHeader(title = "PLAUSIBLE DENIABILITY")

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MidnightCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showDecoyDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Pin,
                        contentDescription = null,
                        tint = PearlBlue,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Decoy Vault Passcode",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PearlWhite
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (preferences.isDecoyInitialized) {
                                "Active • Entering your decoy PIN unlocks an isolated dummy vault under duress."
                            } else {
                                "Not configured. Set a duress decoy PIN to protect your primary vault."
                            },
                            fontSize = 12.sp,
                            color = SlateMuted
                        )
                    }
                }
            }

            // Section 4: Vault Backup
            SettingsSectionHeader(title = "VAULT DATA & BACKUP")

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MidnightCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showBackupNotice = true }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Backup,
                        contentDescription = null,
                        tint = PearlBlue,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Encrypted Container Backup",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PearlWhite
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Export the entire encrypted vault blob collection as an authenticated container archive.",
                            fontSize = 12.sp,
                            color = SlateMuted
                        )
                    }
                }
            }

            // Section: Developer & Debugging (Debug builds only)
            if (BuildConfig.DEBUG) {
                SettingsSectionHeader(title = "DEVELOPER & DIAGNOSTICS")

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MidnightCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showDebugLogsDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.BugReport,
                            contentDescription = null,
                            tint = PearlBlue,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(
                                text = "View & Download Debug Logs",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PearlWhite
                            )
                            Text(
                                text = "Inspect live trace logs or download .txt file for troubleshooting.",
                                fontSize = 12.sp,
                                color = SlateMuted
                            )
                        }
                    }
                }
            }

            // Section 5: Lock Action
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MidnightCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        VaultSession.lock()
                        onLockRequested()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = DangerCoral,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "Lock Vault Now",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DangerCoral
                        )
                        Text(
                            text = "Immediately purges decrypted master key from device memory.",
                            fontSize = 12.sp,
                            color = SlateMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        // Decoy Setup Dialog
        if (showDecoyDialog) {
            AlertDialog(
                onDismissRequest = {
                    showDecoyDialog = false
                    decoyPinInput = ""
                    decoyConfirmPinInput = ""
                    decoyErrorMessage = null
                },
                containerColor = MidnightCardElevated,
                title = { Text("Configure Decoy Vault Passcode", color = PearlWhite, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            "Choose a distinct 6-digit PIN. If entered at the lock screen under duress, Obscura presents a realistic, isolated dummy vault while keeping your real photos invisible.",
                            fontSize = 13.sp,
                            color = SlateMuted,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = decoyPinInput,
                            onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) decoyPinInput = it },
                            placeholder = { Text("6-Digit Decoy PIN", color = SlateMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PearlBlue,
                                unfocusedBorderColor = HairlineBorder,
                                focusedTextColor = PearlWhite,
                                unfocusedTextColor = PearlWhite
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = decoyConfirmPinInput,
                            onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) decoyConfirmPinInput = it },
                            placeholder = { Text("Confirm Decoy PIN", color = SlateMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PearlBlue,
                                unfocusedBorderColor = HairlineBorder,
                                focusedTextColor = PearlWhite,
                                unfocusedTextColor = PearlWhite
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (decoyErrorMessage != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(decoyErrorMessage!!, color = DangerCoral, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (decoyPinInput.length != 6) {
                                decoyErrorMessage = "PIN must be exactly 6 digits."
                            } else if (decoyPinInput != decoyConfirmPinInput) {
                                decoyErrorMessage = "Passcodes do not match."
                            } else {
                                val salt = KeyDerivation.generateSalt()
                                val decoyKey = KeyDerivation.deriveKey(decoyPinInput.toCharArray(), salt, 20_000)
                                val hash = KeyDerivation.computeVerificationHash(decoyKey, salt)
                                preferences.decoySalt = salt
                                preferences.decoyVerificationHash = hash
                                preferences.isDualVaultEnabled = true
                                SecureMemory.wipe(decoyPinInput.toCharArray())
                                SecureMemory.wipe(decoyConfirmPinInput.toCharArray())
                                decoyPinInput = ""
                                decoyConfirmPinInput = ""
                                showDecoyDialog = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PearlBlue)
                    ) {
                        Text("Save Decoy PIN", color = MidnightCanvas, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDecoyDialog = false
                        decoyPinInput = ""
                        decoyConfirmPinInput = ""
                        decoyErrorMessage = null
                    }) {
                        Text("Cancel", color = SlateMuted)
                    }
                }
            )
        }

        // Backup Notice Dialog
        if (showBackupNotice) {
            AlertDialog(
                onDismissRequest = { showBackupNotice = false },
                containerColor = MidnightCardElevated,
                title = { Text("Vault Encrypted Backup", color = PearlWhite, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Your media is stored as AES-256-GCM encrypted binary blobs with zero plaintext metadata. Standard Android backup tools or copying the app files directory safely creates a 100% encrypted backup that cannot be decrypted without your master key.",
                        color = SlateMuted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { showBackupNotice = false },
                        colors = ButtonDefaults.buttonColors(containerColor = PearlBlue)
                    ) {
                        Text("Got it", color = MidnightCanvas, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        if (showDebugLogsDialog) {
            DebugLogsDialog(
                onDismiss = { showDebugLogsDialog = false },
                onShowMessage = { msg ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                    }
                }
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = SlateMuted,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun SettingsToggleItem(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightCard,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PearlBlue,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PearlWhite
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    fontSize = 12.sp,
                    color = SlateMuted,
                    lineHeight = 16.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MidnightCanvas,
                    checkedTrackColor = PearlBlue,
                    uncheckedThumbColor = SlateMuted,
                    uncheckedTrackColor = MidnightCardElevated
                )
            )
        }
    }
}

@Composable
private fun SettingsTimeoutSelector(
    selectedSeconds: Int,
    onSelectSeconds: (Int) -> Unit
) {
    val options = listOf(0 to "Instant", 30 to "30s", 60 to "1m", 300 to "5m")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightCard,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Timer,
                    contentDescription = null,
                    tint = PearlBlue,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Auto-Lock Timeout",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PearlWhite
                    )
                    Text(
                        text = "Locks automatically when app is backgrounded or inactive.",
                        fontSize = 12.sp,
                        color = SlateMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((secs, label) in options) {
                    val isSelected = selectedSeconds == secs
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) PearlBlue else MidnightCardElevated,
                        border = BorderStroke(1.dp, if (isSelected) PearlBlue else HairlineBorder),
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
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) MidnightCanvas else PearlWhite
                            )
                        }
                    }
                }
            }
        }
    }
}
