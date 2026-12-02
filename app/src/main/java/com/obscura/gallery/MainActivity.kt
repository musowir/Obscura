package com.obscura.gallery

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.core.upgrade.LegacyInstallDetector
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.designsystem.FloatingToolbarShape
import com.obscura.gallery.ui.designsystem.ObscuraMotion
import com.obscura.gallery.ui.designsystem.ObscuraTheme
import com.obscura.gallery.ui.designsystem.TrueDarkBackground
import com.obscura.gallery.ui.navigation.Screen
import com.obscura.gallery.ui.screens.albums.AlbumDetailScreen
import com.obscura.gallery.ui.screens.albums.AlbumsScreen
import com.obscura.gallery.ui.screens.camera.PrivateCameraScreen
import com.obscura.gallery.ui.screens.editor.PhotoEditorScreen
import com.obscura.gallery.ui.screens.gallery.GalleryScreen
import com.obscura.gallery.ui.screens.gallery.GalleryViewModel
import com.obscura.gallery.ui.screens.lock.LockScreen
import com.obscura.gallery.ui.screens.search.SearchScreen
import com.obscura.gallery.ui.screens.security.BackupRestoreScreen
import com.obscura.gallery.ui.screens.security.IntruderLogsScreen
import com.obscura.gallery.ui.screens.settings.SettingsScreen
import com.obscura.gallery.ui.screens.upgrade.LegacyUpgradePrompt
import com.obscura.gallery.ui.screens.viewer.MediaViewerScreen
import com.obscura.gallery.util.DebugLogger
import java.util.concurrent.Executor

class MainActivity : FragmentActivity() {

    private val galleryViewModel: GalleryViewModel by viewModels()
    private val keystoreManager: KeystoreManager by lazy { KeystoreManager() }

    private var pendingImportAlbumId: String = EncryptedMedia.DEFAULT_ALBUM_ID

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100)
    ) { uris ->
        DebugLogger.i("MainActivity", "pickMediaLauncher callback: received ${uris.size} URIs")
        val targetAlbumId = pendingImportAlbumId
        pendingImportAlbumId = EncryptedMedia.DEFAULT_ALBUM_ID
        if (uris.isNotEmpty()) {
            galleryViewModel.importUris(this, uris, targetAlbumId)
        } else {
            VaultSession.isPickerActive = false
            galleryViewModel.showPickerCancelledMessage()
        }
    }

    private val pickDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        DebugLogger.i("MainActivity", "pickDocLauncher callback: received ${uris.size} URIs")
        val targetAlbumId = pendingImportAlbumId
        pendingImportAlbumId = EncryptedMedia.DEFAULT_ALBUM_ID
        if (uris.isNotEmpty()) {
            galleryViewModel.importUris(this, uris, targetAlbumId)
        } else {
            VaultSession.isPickerActive = false
            galleryViewModel.showPickerCancelledMessage()
        }
    }

    private val deleteOriginalsLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        VaultSession.isPickerActive = false
        galleryViewModel.clearUrisPendingDeletion()
        if (result.resultCode == Activity.RESULT_OK) {
            DebugLogger.i("MainActivity", "Original media removed from system gallery after verified import")
        } else {
            DebugLogger.d("MainActivity", "Original deletion skipped/cancelled: resultCode=${result.resultCode}")
        }
    }

    private fun launchPhotoPicker(albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID) {
        DebugLogger.i("MainActivity", "launchPhotoPicker called: ImageAndVideo, albumId=$albumId")
        pendingImportAlbumId = albumId
        VaultSession.isPickerActive = true
        pickMediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        )
    }

    private fun launchDocumentPicker(albumId: String = EncryptedMedia.DEFAULT_ALBUM_ID) {
        DebugLogger.i("MainActivity", "launchDocumentPicker called: image/* + video/*, albumId=$albumId")
        pendingImportAlbumId = albumId
        VaultSession.isPickerActive = true
        pickDocLauncher.launch(arrayOf("image/*", "video/*"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as ObscuraApp
        val preferences = app.preferences
        val repository = app.repository

        // Enforce FLAG_SECURE & recent-apps screenshot protection
        updateScreenSecurity(preferences.isAntiScreenshotEnabled)

        setContent {
            val themeMode by preferences.themeModeFlow.collectAsState()
            val dynamicColor by preferences.dynamicColorFlow.collectAsState()
            val isAntiScreenshot by preferences.antiScreenshotFlow.collectAsState()

            LaunchedEffect(isAntiScreenshot) {
                updateScreenSecurity(isAntiScreenshot)
            }

            ObscuraTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor
            ) {
                val isUnlocked by VaultSession.isUnlocked.collectAsState()
                val isPrivacyMaskActive by VaultSessionManager.isPrivacyMaskActive.collectAsState()
                val recoveryRequiredMsg by repository.recoveryRequired.collectAsState()
                val pendingDeletionUris by galleryViewModel.urisPendingDeletion.collectAsState()

                var currentScreen by remember { mutableStateOf<Screen>(Screen.Gallery) }
                var hasLegacyInstall by remember {
                    mutableStateOf(LegacyInstallDetector.isLegacyV1Detected(this@MainActivity))
                }

                // Trigger OS Move / Delete confirmation dialog after verified encrypted import
                LaunchedEffect(pendingDeletionUris) {
                    val uris = pendingDeletionUris ?: return@LaunchedEffect
                    if (uris.isEmpty()) {
                        galleryViewModel.clearUrisPendingDeletion()
                        return@LaunchedEffect
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val mediaStoreUris = mutableListOf<android.net.Uri>()
                        for (uri in uris) {
                            try {
                                MediaStore.createDeleteRequest(contentResolver, listOf(uri))
                                mediaStoreUris.add(uri)
                            } catch (_: Exception) {
                                // Try SAF document delete if it was picked via OpenMultipleDocuments
                                try {
                                    if (DocumentsContract.isDocumentUri(this@MainActivity, uri)) {
                                        DocumentsContract.deleteDocument(contentResolver, uri)
                                    }
                                } catch (_: Exception) {}
                            }
                        }

                        if (mediaStoreUris.isNotEmpty()) {
                            try {
                                VaultSession.isPickerActive = true
                                val pendingIntent = MediaStore.createDeleteRequest(contentResolver, mediaStoreUris)
                                deleteOriginalsLauncher.launch(
                                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                )
                            } catch (e: Exception) {
                                VaultSession.isPickerActive = false
                                galleryViewModel.clearUrisPendingDeletion()
                                DebugLogger.w("MainActivity", "Could not launch delete request: ${e.message}")
                            }
                        } else {
                            galleryViewModel.clearUrisPendingDeletion()
                        }
                    } else {
                        lifecycleScope.launch(Dispatchers.IO) {
                            for (uri in uris) {
                                try {
                                    contentResolver.delete(uri, null, null)
                                } catch (_: Exception) {}
                            }
                            galleryViewModel.clearUrisPendingDeletion()
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (hasLegacyInstall) {
                        LegacyUpgradePrompt(
                            onEraseConfirmed = {
                                LegacyInstallDetector.eraseLegacyV1Data(this@MainActivity)
                                hasLegacyInstall = false
                            }
                        )
                    } else {
                        Crossfade(
                            targetState = isUnlocked,
                            animationSpec = tween(durationMillis = 280),
                            label = "VaultUnlockTransition"
                        ) { unlocked ->
                            if (!unlocked) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.background)
                                ) {
                                    LockScreen(
                                        preferences = preferences,
                                        repository = repository,
                                        onUnlocked = { currentScreen = Screen.Gallery },
                                        onBiometricRequest = { onCancelled, onKeyLost ->
                                            launchBiometricPrompt(onCancelled, onKeyLost)
                                        },
                                        onBiometricEnroll = { vmkCopy, onDone ->
                                            launchBiometricEnrollment(vmkCopy, onDone)
                                        }
                                    )
                                }
                            } else {
                        val isSelectionMode by galleryViewModel.isSelectionMode.collectAsState()
                        var viewerReturnScreen by remember { mutableStateOf<Screen>(Screen.Gallery) }
                        var viewerSourceList by remember { mutableStateOf<List<EncryptedMedia>>(emptyList()) }
                        var showQuickAddMenu by remember { mutableStateOf(false) }

                        val showFloatingToolbar = (currentScreen is Screen.Gallery ||
                            currentScreen is Screen.Albums ||
                            currentScreen is Screen.Search ||
                            currentScreen is Screen.Settings) && !isSelectionMode

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            val reducedMotion = remember {
                                try {
                                    Settings.Global.getFloat(
                                        contentResolver,
                                        Settings.Global.ANIMATOR_DURATION_SCALE,
                                        1f
                                    ) == 0f
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            Crossfade(
                                targetState = currentScreen,
                                animationSpec = tween(if (reducedMotion) 0 else ObscuraMotion.DurationMedium),
                                label = "ScreenTransition"
                            ) { screen ->
                                when (screen) {
                                    is Screen.Gallery -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media, list ->
                                                viewerReturnScreen = Screen.Gallery
                                                viewerSourceList = list
                                                currentScreen = Screen.Viewer(media, list)
                                            },
                                            onLockRequested = { currentScreen = Screen.Gallery },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() },
                                            onLaunchCamera = { currentScreen = Screen.Camera }
                                        )
                                    }
                                    is Screen.Albums -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        AlbumsScreen(
                                            repository = repository,
                                            onAlbumClick = { album -> currentScreen = Screen.AlbumDetail(album) }
                                        )
                                    }
                                    is Screen.AlbumDetail -> {
                                        BackHandler { currentScreen = Screen.Albums }
                                        AlbumDetailScreen(
                                            album = screen.album,
                                            repository = repository,
                                            onPhotoClick = { media, list ->
                                                viewerReturnScreen = Screen.AlbumDetail(screen.album)
                                                viewerSourceList = list
                                                currentScreen = Screen.Viewer(media, list)
                                            },
                                            onBack = { currentScreen = Screen.Albums },
                                            onImportToAlbum = { targetAlbumId ->
                                                launchPhotoPicker(targetAlbumId)
                                            }
                                        )
                                    }
                                    is Screen.Search -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        SearchScreen(
                                            repository = repository,
                                            onPhotoClick = { media, list ->
                                                viewerReturnScreen = Screen.Search
                                                viewerSourceList = list
                                                currentScreen = Screen.Viewer(media, list)
                                            }
                                        )
                                    }
                                    is Screen.Viewer -> {
                                        BackHandler { currentScreen = viewerReturnScreen }
                                        MediaViewerScreen(
                                            media = screen.media,
                                            mediaList = screen.sourceList,
                                            repository = repository,
                                            onBack = { currentScreen = viewerReturnScreen },
                                            onEdit = { media -> currentScreen = Screen.Editor(media) }
                                        )
                                    }
                                    is Screen.Editor -> {
                                        val activeContext = viewerSourceList.ifEmpty { repository.mediaList.value }
                                        BackHandler {
                                            currentScreen = Screen.Viewer(screen.media, activeContext)
                                        }
                                        PhotoEditorScreen(
                                            media = screen.media,
                                            vaultRepository = repository,
                                            onBack = {
                                                currentScreen = Screen.Viewer(screen.media, activeContext)
                                            },
                                            onSaved = { saved ->
                                                val updatedList = if (activeContext.any { it.id == saved.id }) {
                                                    activeContext.map { if (it.id == saved.id) saved else it }
                                                } else {
                                                    listOf(saved) + activeContext
                                                }
                                                viewerSourceList = updatedList
                                                currentScreen = Screen.Viewer(saved, updatedList)
                                            }
                                        )
                                    }
                                    is Screen.Camera -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        val vaultMedia by galleryViewModel.mediaList.collectAsState()
                                        PrivateCameraScreen(
                                            cameraTempDir = repository.cameraTempDir,
                                            onPhotoCaptured = { bytes ->
                                                galleryViewModel.importCapturedPhoto(bytes)
                                            },
                                            onVideoCaptured = { file ->
                                                galleryViewModel.importCapturedVideo(file)
                                            },
                                            onClose = { currentScreen = Screen.Gallery },
                                            latestMedia = vaultMedia.firstOrNull(),
                                            repository = repository,
                                            onOpenMedia = { media ->
                                                viewerReturnScreen = Screen.Camera
                                                viewerSourceList = vaultMedia
                                                currentScreen = Screen.Viewer(media, vaultMedia)
                                            }
                                        )
                                    }
                                    is Screen.Settings -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        SettingsScreen(
                                            preferences = preferences,
                                            onBack = { currentScreen = Screen.Gallery },
                                            onLockRequested = { currentScreen = Screen.Gallery },
                                            onOpenIntruderLogs = { currentScreen = Screen.IntruderLogs },
                                            onOpenBackupRestore = { currentScreen = Screen.BackupRestore },
                                            onBiometricEnroll = { vmkCopy, onDone ->
                                                launchBiometricEnrollment(vmkCopy, onDone)
                                            },
                                            onBiometricDisable = {
                                                preferences.isBiometricsEnabled = false
                                                preferences.isBiometricHardwareBound = false
                                                preferences.wrappedBiometricKey = null
                                                preferences.biometricIv = null
                                                try {
                                                    keystoreManager.deleteKey()
                                                } catch (_: Exception) {}
                                            }
                                        )
                                    }
                                    is Screen.IntruderLogs -> {
                                        BackHandler { currentScreen = Screen.Settings }
                                        IntruderLogsScreen(
                                            repository = repository,
                                            onBack = { currentScreen = Screen.Settings }
                                        )
                                    }
                                    is Screen.BackupRestore -> {
                                        BackHandler { currentScreen = Screen.Settings }
                                        BackupRestoreScreen(
                                            isRestoreOnly = false,
                                            onRestoredAndUnlocked = { currentScreen = Screen.Gallery },
                                            onBack = { currentScreen = Screen.Settings }
                                        )
                                    }
                                    else -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media, list ->
                                                viewerReturnScreen = Screen.Gallery
                                                currentScreen = Screen.Viewer(media, list)
                                            },
                                            onLockRequested = { currentScreen = Screen.Gallery },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() },
                                            onLaunchCamera = { currentScreen = Screen.Camera }
                                        )
                                    }
                                }
                            }

                            // Floating Translucent M3 Expressive Bottom Toolbar + Detached Circular Action FAB
                            AnimatedVisibility(
                                visible = showFloatingToolbar,
                                enter = fadeIn() + slideInVertically { it },
                                exit = fadeOut() + slideOutVertically { it },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val activeTabIndex = when (currentScreen) {
                                        is Screen.Gallery -> 0
                                        is Screen.Albums, is Screen.AlbumDetail -> 1
                                        is Screen.Search -> 2
                                        is Screen.Settings -> 3
                                        else -> 0
                                    }

                                    LiquidFloatingNavBar(
                                        selectedIndex = activeTabIndex,
                                        onSelect = { idx ->
                                            currentScreen = when (idx) {
                                                0 -> Screen.Gallery
                                                1 -> Screen.Albums
                                                2 -> Screen.Search
                                                else -> Screen.Settings
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )

                                    // Detached Circular Quick Add / Camera Button
                                    Box {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            shadowElevation = 10.dp,
                                            modifier = Modifier
                                                .size(54.dp)
                                                .clip(CircleShape)
                                                .clickable { showQuickAddMenu = true }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.Add,
                                                    contentDescription = "Add or capture",
                                                    modifier = Modifier.size(26.dp)
                                                )
                                            }
                                        }

                                        DropdownMenu(
                                            expanded = showQuickAddMenu,
                                            onDismissRequest = { showQuickAddMenu = false },
                                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Take photo or video") },
                                                leadingIcon = {
                                                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                },
                                                onClick = {
                                                    showQuickAddMenu = false
                                                    currentScreen = Screen.Camera
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Import from gallery") },
                                                leadingIcon = {
                                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                },
                                                onClick = {
                                                    showQuickAddMenu = false
                                                    launchPhotoPicker()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Choose from files") },
                                                leadingIcon = {
                                                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                },
                                                onClick = {
                                                    showQuickAddMenu = false
                                                    launchDocumentPicker()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }

                        if (recoveryRequiredMsg != null) {
                            AlertDialog(
                                onDismissRequest = {},
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                title = { Text("Catalog recovery needed") },
                                text = {
                                    Text(
                                        "The primary encrypted database could not pass integrity verification ($recoveryRequiredMsg). Restored items remain safe in fallback storage or can be restored from your backup."
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = { currentScreen = Screen.BackupRestore }) {
                                        Text("Open recovery")
                                    }
                                }
                            )
                        }
                        }
                    }

                    // Blank neutral privacy mask in recent-apps switcher
                    if (isPrivacyMaskActive && !VaultSession.isPickerActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(TrueDarkBackground)
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        VaultSessionManager.setPrivacyMask(true)
    }

    override fun onResume() {
        super.onResume()
        VaultSessionManager.setPrivacyMask(false)
        val app = application as ObscuraApp
        if (VaultSession.isUnlocked.value && VaultSession.shouldAutoLock(app.preferences.autoLockTimeoutSeconds)) {
            VaultSession.lock()
        } else {
            VaultSession.updateInteraction()
        }
    }

    override fun onStop() {
        super.onStop()
        VaultSessionManager.onActivityStopped(this)
    }

    private fun updateScreenSecurity(enable: Boolean) {
        if (enable) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setRecentsScreenshotEnabled(false)
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setRecentsScreenshotEnabled(true)
            }
        }
    }

    private fun launchBiometricEnrollment(
        vmkBytes: ByteArray,
        onFinished: (Boolean) -> Unit
    ) {
        val preferences = (application as ObscuraApp).preferences
        val vmkCopy = vmkBytes.clone()
        val bioManager = BiometricManager.from(this)
        if (bioManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            SecureMemory.wipe(vmkCopy)
            onFinished(false)
            return
        }

        val cryptoObject = try {
            keystoreManager.getOrCreateBiometricKey()
            keystoreManager.createEncryptCryptoObject()
        } catch (e: Exception) {
            DebugLogger.w("MainActivity", "Could not create Keystore biometric key: ${e.message}")
            SecureMemory.wipe(vmkCopy)
            onFinished(false)
            return
        }

        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val cipher = result.cryptoObject?.cipher
                    if (cipher == null) {
                        SecureMemory.wipe(vmkCopy)
                        onFinished(false)
                        return
                    }
                    try {
                        val wrapped = keystoreManager.wrapSecret(cipher, vmkCopy)
                        preferences.wrappedBiometricKey = Base64.encodeToString(wrapped.ciphertext, Base64.NO_WRAP)
                        preferences.biometricIv = Base64.encodeToString(wrapped.iv, Base64.NO_WRAP)
                        preferences.isBiometricHardwareBound = true
                        preferences.isBiometricsEnabled = true
                        onFinished(true)
                    } catch (e: Exception) {
                        DebugLogger.e("MainActivity", "Failed wrapping VMK with Keystore CryptoObject", e)
                        onFinished(false)
                    } finally {
                        SecureMemory.wipe(vmkCopy)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    SecureMemory.wipe(vmkCopy)
                    onFinished(false)
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Enable biometric unlock")
            .setSubtitle("Bind vault key to device biometric hardware")
            .setNegativeButtonText("Skip")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, cryptoObject)
    }

    private fun launchBiometricPrompt(
        onCancelled: () -> Unit = {},
        onKeyLost: () -> Unit = {}
    ) {
        val app = application as ObscuraApp
        val preferences = app.preferences
        val repository = app.repository
        val wrappedKey = preferences.wrappedBiometricKey
        val bioIv = preferences.biometricIv

        if (wrappedKey == null || bioIv == null || !preferences.isBiometricHardwareBound) {
            onCancelled()
            return
        }

        val ivBytes = Base64.decode(bioIv, Base64.NO_WRAP)
        val cryptoObject = try {
            keystoreManager.createDecryptCryptoObject(ivBytes)
        } catch (e: KeystoreManager.VaultKeyLostException) {
            DebugLogger.w("MainActivity", "Keystore hardware key permanently invalidated / lost")
            onKeyLost()
            return
        } catch (e: Exception) {
            DebugLogger.w("MainActivity", "Biometric decrypt CryptoObject unavailable: ${e.message}")
            onCancelled()
            return
        }

        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val cipher = result.cryptoObject?.cipher
                    if (cipher == null) {
                        onCancelled()
                        return
                    }
                    try {
                        val cipherBytes = Base64.decode(wrappedKey, Base64.NO_WRAP)
                        val rawVmk = keystoreManager.unwrapSecret(cipher, cipherBytes)
                        VaultSession.unlock(rawVmk, isDecoy = false)
                        lifecycleScope.launch {
                            repository.loadCatalog(isDecoy = false)
                        }
                    } catch (e: Exception) {
                        DebugLogger.e("MainActivity", "Failed unwrapping VMK with biometric cipher", e)
                        onKeyLost()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onCancelled()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Obscura")
            .setSubtitle("Confirm biometric credentials")
            .setNegativeButtonText("Use passcode")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, cryptoObject)
    }
}

@Composable
private fun LiquidFloatingNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val navItems = remember {
        listOf(
            Icons.Default.PhotoLibrary to "Photos",
            Icons.Default.Folder to "Albums",
            Icons.Default.Search to "Search",
            Icons.Default.Settings to "Settings"
        )
    }
    var previousIndex by remember { mutableStateOf(selectedIndex) }
    val movingRight = selectedIndex >= previousIndex
    LaunchedEffect(selectedIndex) {
        previousIndex = selectedIndex
    }

    Box(modifier = modifier) {
        // Soft blurred halo border ring around the floating pill bar
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(FloatingToolbarShape)
                .blur(12.dp)
                .border(
                    width = 2.5.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        )
                    ),
                    shape = FloatingToolbarShape
                )
        )

        Surface(
            shape = FloatingToolbarShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
            shadowElevation = 12.dp,
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                    )
                )
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .height(48.dp)
            ) {
                val tabWidth = maxWidth / navItems.size
                val targetStart = tabWidth * selectedIndex
                val targetEnd = targetStart + tabWidth

                // Staggered stiffness creates an elastic liquid-droplet stretch during transitions
                val animatedStart by animateDpAsState(
                    targetValue = targetStart,
                    animationSpec = spring(
                        dampingRatio = 0.76f,
                        stiffness = if (movingRight) 290f else 620f
                    ),
                    label = "liquidStart"
                )
                val animatedEnd by animateDpAsState(
                    targetValue = targetEnd,
                    animationSpec = spring(
                        dampingRatio = 0.76f,
                        stiffness = if (movingRight) 620f else 290f
                    ),
                    label = "liquidEnd"
                )
                val pillWidth = (animatedEnd - animatedStart).coerceAtLeast(tabWidth * 0.75f)

                // Soft blurred outer rim glow under the active liquid capsule
                Box(
                    modifier = Modifier
                        .offset(x = animatedStart)
                        .width(pillWidth)
                        .fillMaxHeight()
                        .padding(2.dp)
                        .clip(FloatingToolbarShape)
                        .blur(6.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                )

                // Crisp liquid glass capsule
                Box(
                    modifier = Modifier
                        .offset(x = animatedStart)
                        .width(pillWidth)
                        .fillMaxHeight()
                        .padding(2.dp)
                        .clip(FloatingToolbarShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                        .border(
                            width = 0.75.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            shape = FloatingToolbarShape
                        )
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navItems.forEachIndexed { index, (icon, label) ->
                        val isSelected = index == selectedIndex
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = tween(durationMillis = 180),
                            label = "navItemColor"
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(FloatingToolbarShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onSelect(index) }
                                )
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                color = contentColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
