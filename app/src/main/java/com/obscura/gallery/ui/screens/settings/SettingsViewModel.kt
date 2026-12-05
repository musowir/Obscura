package com.obscura.gallery.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.DuplicateDetector
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.keystore.KeystoreDiagnostic
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.data.repository.VaultPreferences
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.designsystem.ThemeMode
import com.obscura.gallery.util.LauncherAliasManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reactive state holder for grouped Settings home & sub-pages, driven by live hardware diagnostics
 * and encrypted storage telemetry.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ObscuraApp
    val preferences: VaultPreferences = app.preferences
    val repository: VaultRepository = app.repository

    val isDecoy: StateFlow<Boolean> = VaultSession.isDecoyMode
    val mediaList: StateFlow<List<EncryptedMedia>> = repository.mediaList
    val deletedList: StateFlow<List<EncryptedMedia>> = repository.recentlyDeletedList
    val themeModeFlow: StateFlow<ThemeMode> = preferences.themeModeFlow
    val dynamicColorFlow: StateFlow<Boolean> = preferences.dynamicColorFlow
    val discreetAliasFlow: StateFlow<String> = preferences.discreetAliasFlow
    val panicShakeFlow: StateFlow<Boolean> = preferences.panicShakeFlow

    private val _isAntiScreenshot = MutableStateFlow(preferences.isAntiScreenshotEnabled)
    val isAntiScreenshot: StateFlow<Boolean> = _isAntiScreenshot.asStateFlow()

    private val _isBiometrics = MutableStateFlow(preferences.isBiometricsEnabled)
    val isBiometrics: StateFlow<Boolean> = _isBiometrics.asStateFlow()

    private val _hasConfiguredDecoy = MutableStateFlow(readConfiguredDecoyState())
    val hasConfiguredDecoy: StateFlow<Boolean> = _hasConfiguredDecoy.asStateFlow()

    private val _autoLockSeconds = MutableStateFlow(preferences.autoLockTimeoutSeconds)
    val autoLockSeconds: StateFlow<Int> = _autoLockSeconds.asStateFlow()

    private val _isMoveMode = MutableStateFlow(preferences.isMoveModeEnabled)
    val isMoveMode: StateFlow<Boolean> = _isMoveMode.asStateFlow()

    private val _isExifStrip = MutableStateFlow(preferences.isExifStripOnExport)
    val isExifStrip: StateFlow<Boolean> = _isExifStrip.asStateFlow()

    private val _isBreakInEnabled = MutableStateFlow(preferences.isBreakInDetectionEnabled)
    val isBreakInEnabled: StateFlow<Boolean> = _isBreakInEnabled.asStateFlow()

    private val _breakInThreshold = MutableStateFlow(preferences.breakInThreshold)
    val breakInThreshold: StateFlow<Int> = _breakInThreshold.asStateFlow()

    private val _diagnostic = MutableStateFlow<KeystoreDiagnostic.DiagnosticResult?>(null)
    val diagnostic: StateFlow<KeystoreDiagnostic.DiagnosticResult?> = _diagnostic.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _duplicateGroups = MutableStateFlow<List<DuplicateDetector.DuplicateGroup>>(emptyList())
    val duplicateGroups: StateFlow<List<DuplicateDetector.DuplicateGroup>> = _duplicateGroups.asStateFlow()

    private val _isScanningDuplicates = MutableStateFlow(false)
    val isScanningDuplicates: StateFlow<Boolean> = _isScanningDuplicates.asStateFlow()

    private val _hasScannedDuplicates = MutableStateFlow(false)
    val hasScannedDuplicates: StateFlow<Boolean> = _hasScannedDuplicates.asStateFlow()

    init {
        refreshDiagnostics()
    }

    fun refreshDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            _diagnostic.value = KeystoreDiagnostic.runDiagnostic(app)
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun emitStatusMessage(msg: String) {
        _statusMessage.value = msg
    }

    fun setAntiScreenshot(enabled: Boolean) {
        _isAntiScreenshot.value = enabled
        preferences.isAntiScreenshotEnabled = enabled
    }

    private fun readConfiguredDecoyState(): Boolean {
        if (VaultSession.isDecoyMode.value) return false
        return VaultSession.keyMaterial?.withVmk { vmk ->
            app.containerManager.isUserDecoyConfigured(vmk)
        } ?: false
    }

    fun setBiometricsEnabled(enabled: Boolean) {
        if (enabled && (VaultSession.isDecoyMode.value || readConfiguredDecoyState())) {
            app.disableAndWipeBiometrics()
            _isBiometrics.value = false
            _hasConfiguredDecoy.value = readConfiguredDecoyState()
            _statusMessage.value = "Biometric unlock cannot be enabled while a decoy passcode is set"
            return
        }
        _isBiometrics.value = enabled
    }

    fun canEnrollBiometrics(): Boolean {
        val decoyActive = VaultSession.isDecoyMode.value || readConfiguredDecoyState()
        _hasConfiguredDecoy.value = decoyActive
        return !decoyActive
    }

    fun setPanicShake(enabled: Boolean) {
        preferences.isPanicShakeEnabled = enabled
    }

    fun setAutoLockSeconds(seconds: Int) {
        _autoLockSeconds.value = seconds
        preferences.autoLockTimeoutSeconds = seconds
    }

    fun setMoveMode(enabled: Boolean) {
        _isMoveMode.value = enabled
        preferences.isMoveModeEnabled = enabled
    }

    fun setExifStrip(enabled: Boolean) {
        _isExifStrip.value = enabled
        preferences.isExifStripOnExport = enabled
    }

    fun setBreakInEnabled(enabled: Boolean) {
        _isBreakInEnabled.value = enabled
        preferences.isBreakInDetectionEnabled = enabled
    }

    fun setBreakInThreshold(threshold: Int) {
        _breakInThreshold.value = threshold
        preferences.breakInThreshold = threshold
    }

    fun setThemeMode(mode: ThemeMode) {
        preferences.themeMode = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        preferences.isDynamicColorEnabled = enabled
    }

    fun applyLauncherAlias(option: LauncherAliasManager.AliasOption) {
        LauncherAliasManager.applyAlias(app, option)
        preferences.discreetAlias = option.id
        _statusMessage.value = "Launcher icon updated to ${option.displayTitle}"
    }

    fun changePasscode(
        oldPinChars: CharArray,
        newPinChars: CharArray,
        isDecoySession: Boolean,
        onCredentialRequired: (() -> Unit)? = null,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val oldChars = oldPinChars.clone()
            val newChars = newPinChars.clone()
            try {
                val ok = withContext(Dispatchers.IO) {
                    val deviceSecret = app.resolveDeviceSecret()
                    val params = app.resolveArgon2Params()
                    try {
                        app.containerManager.changePasscode(
                            isPrimary = !isDecoySession,
                            oldPasscode = oldChars,
                            newPasscode = newChars,
                            keystoreSecret = deviceSecret,
                            params = params
                        )
                    } finally {
                        SecureMemory.wipe(deviceSecret)
                    }
                }
                _statusMessage.value = if (ok) "Passcode updated" else "Current passcode did not match"
                onComplete(ok)
            } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                if (onCredentialRequired != null) {
                    onCredentialRequired()
                } else {
                    _statusMessage.value = "Confirm device screen lock and retry"
                    onComplete(false)
                }
            } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
                _statusMessage.value = e.message ?: "Not enough free memory to update passcode"
                onComplete(false)
            } catch (e: KeystoreManager.VaultKeyLostException) {
                _statusMessage.value = e.message ?: "Hardware key invalidated"
                onComplete(false)
            } finally {
                SecureMemory.wipe(oldChars)
                SecureMemory.wipe(newChars)
            }
        }
    }

    fun configureDecoyPasscode(
        decoyPinChars: CharArray,
        onCredentialRequired: (() -> Unit)? = null,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val decoyChars = decoyPinChars.clone()
            var deviceSecret: ByteArray? = null
            try {
                val secret = withContext(Dispatchers.IO) { app.resolveDeviceSecret() }
                deviceSecret = secret
                val collidesPrimary = withContext(Dispatchers.IO) {
                    val res = app.containerManager.unlock(decoyChars, keystoreSecret = secret)
                    res is VaultContainerManager.UnlockResult.Success && res.isPrimary
                }
                if (collidesPrimary) {
                    _statusMessage.value = "Decoy passcode must differ from your primary passcode"
                    onComplete(false)
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    val params = app.resolveArgon2Params()
                    val primaryVmk = VaultSession.keyMaterial?.withVmk { it.clone() }
                    try {
                        app.containerManager.configureDecoyPasscode(
                            newDecoyPasscode = decoyChars,
                            keystoreSecret = secret,
                            params = params,
                            primaryVmk = primaryVmk
                        )
                    } finally {
                        primaryVmk?.let { SecureMemory.wipe(it) }
                    }
                }
                val bioWasEnabled = preferences.isBiometricsEnabled || preferences.wrappedBiometricKey != null
                app.disableAndWipeBiometrics()
                _isBiometrics.value = false
                _hasConfiguredDecoy.value = true
                _statusMessage.value = if (bioWasEnabled) {
                    "Decoy passcode set. Biometric unlock was disabled and cleared."
                } else {
                    "Decoy passcode updated"
                }
                onComplete(true)
            } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                if (onCredentialRequired != null) {
                    onCredentialRequired()
                } else {
                    _statusMessage.value = "Confirm device screen lock and retry"
                    onComplete(false)
                }
            } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
                _statusMessage.value = e.message ?: "Not enough free memory to update passcode"
                onComplete(false)
            } catch (e: KeystoreManager.VaultKeyLostException) {
                _statusMessage.value = e.message ?: "Hardware key invalidated"
                onComplete(false)
            } finally {
                SecureMemory.wipe(decoyChars)
                deviceSecret?.let { SecureMemory.wipe(it) }
            }
        }
    }

    fun removeDecoyPasscode(
        onCredentialRequired: (() -> Unit)? = null,
        onComplete: (Boolean) -> Unit
    ) {
        if (VaultSession.isDecoyMode.value) {
            onComplete(false)
            return
        }
        viewModelScope.launch {
            var deviceSecret: ByteArray? = null
            val primaryVmk = VaultSession.keyMaterial?.withVmk { it.clone() }
            if (primaryVmk == null) {
                _statusMessage.value = "Vault key unavailable"
                onComplete(false)
                return@launch
            }
            try {
                val secret = withContext(Dispatchers.IO) { app.resolveDeviceSecret() }
                deviceSecret = secret
                withContext(Dispatchers.IO) {
                    val params = app.resolveArgon2Params()
                    app.containerManager.removeDecoyPasscode(
                        primaryVmk = primaryVmk,
                        keystoreSecret = secret,
                        params = params
                    )
                }
                _hasConfiguredDecoy.value = false
                _statusMessage.value = "Decoy passcode removed. Biometric unlock can now be re-enabled."
                onComplete(true)
            } catch (_: KeystoreManager.DeviceCredentialRequiredException) {
                if (onCredentialRequired != null) {
                    onCredentialRequired()
                } else {
                    _statusMessage.value = "Confirm device screen lock and retry"
                    onComplete(false)
                }
            } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
                _statusMessage.value = e.message ?: "Not enough free memory to update passcode"
                onComplete(false)
            } catch (e: KeystoreManager.VaultKeyLostException) {
                _statusMessage.value = e.message ?: "Hardware key invalidated"
                onComplete(false)
            } finally {
                SecureMemory.wipe(primaryVmk)
                deviceSecret?.let { SecureMemory.wipe(it) }
            }
        }
    }

    fun seedSampleNotes() {
        viewModelScope.launch {
            val count = repository.seedNeutralDecoySamples()
            _statusMessage.value = "Added $count sample items"
        }
    }

    fun scanDuplicates() {
        if (_isScanningDuplicates.value) return
        viewModelScope.launch {
            _isScanningDuplicates.value = true
            try {
                val found = repository.findDuplicates()
                _duplicateGroups.value = found
                _hasScannedDuplicates.value = true
                if (found.isEmpty()) {
                    _statusMessage.value = "No duplicate files found"
                }
            } finally {
                _isScanningDuplicates.value = false
            }
        }
    }

    fun deleteAllDuplicateCopies() {
        val groups = _duplicateGroups.value
        if (groups.isEmpty()) return
        viewModelScope.launch {
            val removed = repository.removeDuplicateCopies(groups)
            _duplicateGroups.value = emptyList()
            _statusMessage.value = "Erased $removed duplicate cop${if (removed == 1) "y" else "ies"}"
        }
    }

    fun clearDuplicateResults() {
        _duplicateGroups.value = emptyList()
        _hasScannedDuplicates.value = false
    }

    fun argon2Summary(): String {
        val iters = preferences.calibratedArgon2Iterations.coerceAtLeast(1)
        val memMiB = (preferences.calibratedArgon2MemoryKiB / 1024).coerceAtLeast(1)
        return "${memMiB} MiB · $iters pass${if (iters == 1) "" else "es"}"
    }
}
