package com.obscura.gallery.ui.screens.security

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Restore
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.R
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.PasscodePolicy
import com.obscura.gallery.core.crypto.VaultBackupManager
import com.obscura.gallery.core.keystore.BiometricAuthHelper
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.components.ApertureSpinner
import com.obscura.gallery.ui.components.SecurePasscodeInputField
import com.obscura.gallery.ui.components.rememberSecureSecretInputHandle
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.util.QrCodeGenerator
import com.obscura.gallery.util.ScreenSecurityHelper
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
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
    val snackbarHostState = remember { SnackbarHostState() }
    val isUnlocked by VaultSession.isUnlocked.collectAsState()
    ScreenSecurityHelper.EnforceSensitiveWindowContent()

    // Backup export state
    var pendingRecoveryKey by remember { mutableStateOf<String?>(null) }
    var challengeFirstInput by remember { mutableStateOf("") }
    var challengeLastInput by remember { mutableStateOf("") }
    var confirmedKeySaved by remember { mutableStateOf(false) }
    var showDiscardKeyPrompt by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    val challenge = remember { VaultBackupManager.createVerificationChallenge() }
    val challengeVerified = pendingRecoveryKey?.let { key ->
        VaultBackupManager.verifyChallengeResponses(key, challengeFirstInput, challengeLastInput, challenge)
    } ?: false

    fun attemptLeaveScreen() {
        if (pendingRecoveryKey != null && !challengeVerified) {
            showDiscardKeyPrompt = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = pendingRecoveryKey != null && !challengeVerified) {
        showDiscardKeyPrompt = true
    }

    // Restore state
    var selectedRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreKeyInput by remember { mutableStateOf("") }
    val restorePasscodeHandle = rememberSecureSecretInputHandle(maxCapacity = 32)
    var restoreError by remember { mutableStateOf<String?>(null) }
    var isRestoring by remember { mutableStateOf(false) }

    val saveQrImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { destUri ->
        VaultSession.isPickerActive = false
        val key = pendingRecoveryKey
        if (destUri != null && key != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val bmp = QrCodeGenerator.generateBitmap(key, pixelsPerModule = 12, quietZoneModules = 4)
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                        } == true
                    } catch (_: Throwable) {
                        false
                    }
                }
                snackbarHostState.showSnackbar(if (ok) "Recovery QR saved as PNG" else "Could not save QR image")
            }
        }
    }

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
                if (res.isSuccess) {
                    pendingRecoveryKey = null
                    challengeFirstInput = ""
                    challengeLastInput = ""
                    confirmedKeySaved = false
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
                    IconButton(onClick = ::attemptLeaveScreen) {
                        Icon(
                            imageVector = ObscuraIcons.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isRestoreOnly) stringResource(R.string.backup_restore_only_title) else stringResource(R.string.backup_title),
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
            if (!isRestoreOnly && isUnlocked) {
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
                                    challengeFirstInput = ""
                                    challengeLastInput = ""
                                    confirmedKeySaved = false
                                },
                                enabled = !isExporting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Generate one-time recovery key")
                            }
                        } else {
                            val recoveryKey = pendingRecoveryKey!!
                            val qrBitmap = remember(recoveryKey) {
                                QrCodeGenerator.generateBitmap(recoveryKey, pixelsPerModule = 10, quietZoneModules = 4)
                            }
                            Surface(
                                shape = ControlShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Rounded.QrCode2,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Recovery key (shown once)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White)
                                            .padding(8.dp)
                                    ) {
                                        Image(
                                            bitmap = qrBitmap.asImageBitmap(),
                                            contentDescription = "Recovery key QR code",
                                            filterQuality = FilterQuality.None,
                                            modifier = Modifier.size(172.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = recoveryKey,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                printRecoveryKeySheet(context, recoveryKey, qrBitmap)
                                            }
                                        ) {
                                            Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Print / PDF")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                VaultSession.isPickerActive = true
                                                saveQrImageLauncher.launch("obscura_recovery_qr_${System.currentTimeMillis()}.png")
                                            }
                                        ) {
                                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Save QR")
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "Re-enter ${challenge.firstLabel()} and ${challenge.secondLabel()} to confirm your copy before exporting:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = challengeFirstInput,
                                    onValueChange = { if (it.length <= 4) challengeFirstInput = it.uppercase() },
                                    label = { Text(challenge.firstLabel()) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = challengeLastInput,
                                    onValueChange = { if (it.length <= 4) challengeLastInput = it.uppercase() },
                                    label = { Text(challenge.secondLabel()) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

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
                                enabled = confirmedKeySaved && challengeVerified && !isExporting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isExporting) {
                                    ApertureSpinner(
                                        size = 18.dp,
                                        tint = MaterialTheme.colorScheme.onPrimary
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

                    SecurePasscodeInputField(
                        handle = restorePasscodeHandle,
                        label = "New vault passcode (6+ characters)",
                        enabled = !isRestoring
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
                            fun runRestore() {
                                val pinChars = restorePasscodeHandle.extractChars()
                                val policy = PasscodePolicy.validate(pinChars)
                                if (!policy.isValid) {
                                    SecureMemory.wipe(pinChars)
                                    restoreError = policy.reason ?: "Choose a stronger passcode."
                                    return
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
                                        restorePasscodeHandle.clear()
                                        onRestoredAndUnlocked()
                                    } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                                        val act = context as? FragmentActivity
                                        if (act != null) {
                                            BiometricAuthHelper.launchDeviceCredentialPrompt(
                                                activity = act,
                                                onAuthorized = { runRestore() },
                                                onCancelled = {
                                                    restoreError = "Confirm your device screen lock to bind the restored hardware key."
                                                }
                                            )
                                        } else {
                                            restoreError = "Confirm your device screen lock to bind the restored hardware key."
                                        }
                                    } catch (t: Throwable) {
                                        restoreError = t.message ?: "Could not verify backup or recovery key."
                                    } finally {
                                        SecureMemory.wipe(pinChars)
                                        isRestoring = false
                                    }
                                }
                            }
                            runRestore()
                        },
                        enabled = !isRestoring,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isRestoring) {
                            ApertureSpinner(
                                size = 18.dp,
                                tint = MaterialTheme.colorScheme.onPrimary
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

    if (showDiscardKeyPrompt) {
        AlertDialog(
            onDismissRequest = { showDiscardKeyPrompt = false },
            properties = ScreenSecurityHelper.secureDialogProperties,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Discard unverified recovery key?") },
            text = {
                Text("Re-enter ${challenge.firstLabel()} and ${challenge.secondLabel()} to verify your key before leaving, or discard this unused key.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardKeyPrompt = false
                        pendingRecoveryKey = null
                        challengeFirstInput = ""
                        challengeLastInput = ""
                        confirmedKeySaved = false
                        onBack()
                    }
                ) {
                    Text("Discard & leave", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardKeyPrompt = false }) {
                    Text("Stay & verify")
                }
            }
        )
    }
}

private fun printRecoveryKeySheet(
    context: Context,
    recoveryKey: String,
    qrBitmap: Bitmap
) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    val adapter = object : PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("Obscura_Recovery_Key.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(1)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            val pdf = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas

                val titlePaint = Paint().apply {
                    color = android.graphics.Color.BLACK
                    textSize = 20f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bodyPaint = Paint().apply {
                    color = android.graphics.Color.DKGRAY
                    textSize = 12f
                }
                val monoPaint = Paint().apply {
                    color = android.graphics.Color.BLACK
                    textSize = 14f
                    typeface = Typeface.MONOSPACE
                }

                canvas.drawText("Obscura Vault Recovery Sheet", 56f, 80f, titlePaint)
                canvas.drawText("Store this printed key offline. Never share it with anyone.", 56f, 108f, bodyPaint)

                val qrSize = 220
                val qrScaled = Bitmap.createScaledBitmap(qrBitmap, qrSize, qrSize, false)
                canvas.drawBitmap(qrScaled, 56f, 140f, null)
                if (qrScaled !== qrBitmap) qrScaled.recycle()

                var y = 400f
                for (chunk in recoveryKey.chunked(39)) {
                    canvas.drawText(chunk, 56f, y, monoPaint)
                    y += 24f
                }

                pdf.finishPage(page)
                FileOutputStream(destination.fileDescriptor).use { out ->
                    pdf.writeTo(out)
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            } finally {
                pdf.close()
            }
        }
    }
    printManager.print("Obscura Recovery Key", adapter, null)
}
