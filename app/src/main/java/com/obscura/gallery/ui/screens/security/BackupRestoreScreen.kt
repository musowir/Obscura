package com.obscura.gallery.ui.screens.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Restore
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.PasscodePolicy
import com.obscura.gallery.core.crypto.VaultBackupManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.designsystem.ControlShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom

/**
 * Recovery-key encrypted vault backup & restore screen per Agent Brief §2 & §9 (Phase 4).
 *
 * - Backup export generates a fresh one-time 256-bit recovery key shown once and never stored on disk.
 * - Restore decrypts an encrypted backup file and restores the primary vault with a new passcode.
 */
@Composable
fun BackupRestoreScreen(
    isRestoreOnly: Boolean = false,
    onRestoredAndUnlocked: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as ObscuraApp
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Backup export state
    var pendingRecoveryKey by remember { mutableStateOf<String?>(null) }
    var confirmedKeySaved by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    // Restore state
    var selectedRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreKeyInput by remember { mutableStateOf("") }
    var restoreNewPasscode by remember { mutableStateOf("") }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var isRestoring by remember { mutableStateOf(false) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destUri ->
        VaultSession.isPickerActive = false
        val key = pendingRecoveryKey
        if (destUri != null && key != null) {
            scope.launch {
                isExporting = true
                val res = app.repository.exportEncryptedBackupToUri(destUri, key)
                isExporting = false
                pendingRecoveryKey = null
                confirmedKeySaved = false
                if (res.isSuccess) {
                    snackbarHostState.showSnackbar("Backup saved with ${res.getOrNull()} encrypted items")
                } else {
                    snackbarHostState.showSnackbar("Backup failed: ${res.exceptionOrNull()?.message ?: "unknown error"}")
                }
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        VaultSession.isPickerActive = false
        if (uri != null) {
            selectedRestoreUri = uri
            restoreError = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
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
                        text = if (isRestoreOnly) "Restore vault backup" else "Backup & recovery",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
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
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (!isRestoreOnly && VaultSession.isUnlocked.value) {
                // Export Encrypted Backup Section
                Surface(
                    shape = ControlShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Export encrypted backup",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Creates an authenticated archive protected by a one-time recovery key shown once and never stored.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        if (pendingRecoveryKey == null) {
                            Button(
                                onClick = {
                                    pendingRecoveryKey = VaultBackupManager.generateRecoveryKeyDisplay()
                                    confirmedKeySaved = false
                                },
                                enabled = !isExporting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Generate one-time recovery key")
                            }
                        } else {
                            Surface(
                                shape = ControlShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "Recovery key (shown once)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = pendingRecoveryKey!!,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clip = ClipData.newPlainText("Recovery key", pendingRecoveryKey!!)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                clip.description.extras = PersistableBundle().apply {
                                                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                                }
                                            }
                                            if (cm != null) {
                                                cm.setPrimaryClip(clip)
                                            } else {
                                                clipboard.setText(AnnotatedString(pendingRecoveryKey!!))
                                            }
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Copied as sensitive clipboard item (clears in 45s)")
                                                delay(45_000L)
                                                if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                                    cm.clearPrimaryClip()
                                                } else {
                                                    clipboard.setText(AnnotatedString(""))
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Copy key")
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = confirmedKeySaved,
                                    onCheckedChange = { confirmedKeySaved = it }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "I have saved this recovery key offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = {
                                    VaultSession.isPickerActive = true
                                    exportBackupLauncher.launch("obscura_backup_${System.currentTimeMillis()}.obs")
                                },
                                enabled = confirmedKeySaved && !isExporting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Encrypting backup...")
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Save backup file")
                                }
                            }
                        }
                    }
                }
            }

            // Restore From Backup Section
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Restore from backup",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Restores an encrypted Obscura backup file using your recovery key and sets a new passcode.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedButton(
                        onClick = {
                            VaultSession.isPickerActive = true
                            openBackupLauncher.launch(arrayOf("*/*"))
                        },
                        enabled = !isRestoring,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (selectedRestoreUri != null) "Backup file selected (tap to change)" else "Choose backup file")
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = restoreKeyInput,
                        onValueChange = { restoreKeyInput = it },
                        label = { Text("Recovery key") },
                        placeholder = { Text("XXXX-XXXX-...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = restoreNewPasscode,
                        onValueChange = { if (it.length <= 16) restoreNewPasscode = it },
                        label = { Text("New vault passcode (6+ characters)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (restoreError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = restoreError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            val uri = selectedRestoreUri
                            if (uri == null) {
                                restoreError = "Select a backup file first."
                                return@Button
                            }
                            val pinChars = restoreNewPasscode.toCharArray()
                            val policy = PasscodePolicy.validate(pinChars)
                            if (!policy.isValid) {
                                SecureMemory.wipe(pinChars)
                                restoreError = policy.reason ?: "Choose a stronger passcode."
                                return@Button
                            }

                            scope.launch {
                                isRestoring = true
                                restoreError = null
                                try {
                                    val restoredVmk = withContext(Dispatchers.IO) {
                                        val primaryDir = app.containerManager.getVaultDir(isPrimary = true)
                                        val inputStream = context.contentResolver.openInputStream(uri)
                                            ?: throw IllegalStateException("Cannot read selected backup file")
                                        val deviceSecret = app.resolveDeviceSecret()
                                        val calibratedParams = app.resolveArgon2Params()
                                        try {
                                            val vmk = inputStream.use { ins ->
                                                VaultBackupManager.restoreEncryptedBackup(
                                                    backupIn = ins,
                                                    recoveryKeyFormatted = restoreKeyInput,
                                                    targetVaultDir = primaryDir,
                                                    newPasscode = pinChars,
                                                    keystoreSecret = deviceSecret,
                                                    params = calibratedParams
                                                )
                                            }
                                            // Ensure decoy container exists too so disk layout stays indistinguishable
                                            if (!app.containerManager.isInitialized()) {
                                                val randomDecoy = ByteArray(16).apply { SecureRandom().nextBytes(this) }
                                                    .joinToString("") { "%02x".format(it) }.toCharArray()
                                                try {
                                                    app.containerManager.configureDecoyPasscode(
                                                        newDecoyPasscode = randomDecoy,
                                                        keystoreSecret = deviceSecret,
                                                        params = calibratedParams
                                                    )
                                                } finally {
                                                    SecureMemory.wipe(randomDecoy)
                                                }
                                            }
                                            vmk
                                        } finally {
                                            SecureMemory.wipe(deviceSecret)
                                        }
                                    }
                                    VaultSession.unlock(restoredVmk, isDecoy = false)
                                    app.repository.loadCatalog(isDecoy = false)
                                    restoreKeyInput = ""
                                    restoreNewPasscode = ""
                                    onRestoredAndUnlocked()
                                } catch (t: Throwable) {
                                    restoreError = t.message ?: "Could not verify backup or recovery key."
                                } finally {
                                    SecureMemory.wipe(pinChars)
                                    isRestoring = false
                                }
                            }
                        },
                        enabled = !isRestoring,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isRestoring) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Restoring vault...")
                        } else {
                            Text("Decrypt and restore")
                        }
                    }
                }
            }
        }
    }
}
