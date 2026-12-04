package com.obscura.gallery

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.obscura.gallery.ui.designsystem.LocalAnimatedVisibilityScope
import com.obscura.gallery.ui.designsystem.LocalSharedTransitionScope
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.ObscuraMotion
import com.obscura.gallery.ui.designsystem.ObscuraTheme
import com.obscura.gallery.ui.designsystem.TrueDarkBackground
import com.obscura.gallery.ui.navigation.Screen
import com.obscura.gallery.ui.navigation.VaultBackStack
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
import com.obscura.gallery.util.LauncherAliasManager
import com.obscura.gallery.util.SilentIntruderCapture
import java.util.concurrent.Executor
import kotlin.coroutines.cancellation.CancellationException

class MainActivity : FragmentActivity() {

    private val galleryViewModel: GalleryViewModel by viewModels()
    private val keystoreManager: KeystoreManager
        get() = (application as ObscuraApp).keystoreManager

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

    @OptIn(ExperimentalSharedTransitionApi::class)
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
            val discreetAliasId by preferences.discreetAliasFlow.collectAsState()
            val isPanicShakeEnabled by preferences.panicShakeFlow.collectAsState()
            val activeAlias = remember(discreetAliasId) { LauncherAliasManager.fromId(discreetAliasId) }

            LaunchedEffect(isAntiScreenshot) {
                updateScreenSecurity(isAntiScreenshot)
            }
            LaunchedEffect(activeAlias) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setTaskDescription(
                        android.app.ActivityManager.TaskDescription.Builder()
                            .setLabel(activeAlias.displayTitle)
                            .build()
                    )
                }
            }

            ObscuraTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor
            ) {
                val isUnlocked by VaultSession.isUnlocked.collectAsState()
                val isPrivacyMaskActive by VaultSessionManager.isPrivacyMaskActive.collectAsState()

                // Panic Lock Shake Gesture (Sprint E): immediately zeroes VMK & locks vault on sharp shake
                DisposableEffect(isPanicShakeEnabled, isUnlocked) {
                    if (!isPanicShakeEnabled || !isUnlocked) {
                        onDispose {}
                    } else {
                        val sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                        var lastTriggerMs = 0L
                        val listener = object : SensorEventListener {
                            override fun onSensorChanged(event: SensorEvent) {
                                val ax = event.values[0]
                                val ay = event.values[1]
                                val az = event.values[2]
                                val mag = kotlin.math.sqrt(ax * ax + ay * ay + az * az)
                                val now = System.currentTimeMillis()
                                if (mag > 24f && now - lastTriggerMs > 1200L) {
                                    lastTriggerMs = now
                                    VaultSession.lock(force = true)
                                }
                            }
                            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                        }
                        if (accel != null) {
                            sensorManager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
                        }
                        onDispose {
                            sensorManager?.unregisterListener(listener)
                        }
                    }
                }
                val recoveryRequiredMsg by repository.recoveryRequired.collectAsState()
                val pendingDeletionUris by galleryViewModel.urisPendingDeletion.collectAsState()

                val backStack = remember { VaultBackStack(Screen.Gallery) }
                val currentScreen = backStack.current
                var hasLegacyInstall by remember {
                    mutableStateOf(LegacyInstallDetector.isLegacyV1Detected(this@MainActivity))
                }
                var debugCrashTrace by remember {
                    mutableStateOf(
                        if (BuildConfig.DEBUG) {
                            try {
                                val f = java.io.File(noBackupFilesDir, "debug_last_crash.txt")
                                if (f.exists()) f.readText().also { f.delete() } else null
                            } catch (_: Exception) {
                                null
                            }
                        } else null
                    )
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
                        AnimatedContent(
                            targetState = isUnlocked,
                            transitionSpec = {
                                (fadeIn(tween(260, easing = ObscuraMotion.DecelerateEasing)) +
                                    scaleIn(
                                        initialScale = 0.96f,
                                        animationSpec = tween(260, easing = ObscuraMotion.DecelerateEasing)
                                    )) togetherWith fadeOut(tween(180))
                            },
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
                                        onUnlocked = { backStack.reset(Screen.Gallery) },
                                        onBiometricRequest = { onAuthenticated, onCancelled, onKeyLost ->
                                            launchBiometricPrompt(onAuthenticated, onCancelled, onKeyLost)
                                        },
                                        onBiometricEnroll = { vmkCopy, onDone ->
                                            launchBiometricEnrollment(vmkCopy, onDone)
                                        }
                                    )
                                }
                            } else {
                        val isSelectionMode by galleryViewModel.isSelectionMode.collectAsState()
                        var showQuickAddMenu by remember { mutableStateOf(false) }
                        var predictiveBackProgress by remember { mutableFloatStateOf(0f) }

                        PredictiveBackHandler(enabled = backStack.canPop) { progress ->
                            try {
                                progress.collect { backEvent ->
                                    predictiveBackProgress = backEvent.progress
                                }
                                predictiveBackProgress = 0f
                                backStack.pop()
                            } catch (_: CancellationException) {
                                predictiveBackProgress = 0f
                            }
                        }

                        val showFloatingToolbar = (currentScreen is Screen.Gallery ||
                            currentScreen is Screen.Albums ||
                            currentScreen is Screen.Search ||
                            currentScreen is Screen.Settings) && !isSelectionMode

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .graphicsLayer {
                                    val s = 1f - 0.06f * predictiveBackProgress
                                    scaleX = s
                                    scaleY = s
                                    alpha = 1f - 0.10f * predictiveBackProgress
                                }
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
                            SharedTransitionLayout {
                                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                            AnimatedContent(
                                targetState = currentScreen,
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                    } else {
                                        val duration = ObscuraMotion.DurationMedium
                                        val isModalEnter = targetState is Screen.Viewer ||
                                            targetState is Screen.Camera ||
                                            targetState is Screen.Editor
                                        val isModalExit = initialState is Screen.Viewer ||
                                            initialState is Screen.Camera ||
                                            initialState is Screen.Editor

                                        when {
                                            initialState is Screen.Viewer && targetState is Screen.Editor -> {
                                                (slideInHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) { it / 4 } +
                                                    fadeIn(tween(duration))) togetherWith
                                                    (slideOutHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) { -it / 5 } +
                                                        fadeOut(tween(duration / 2)))
                                            }
                                            initialState is Screen.Editor && targetState is Screen.Viewer -> {
                                                (slideInHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) { -it / 4 } +
                                                    fadeIn(tween(duration))) togetherWith
                                                    (slideOutHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) { it / 5 } +
                                                        fadeOut(tween(duration / 2)))
                                            }
                                            isModalEnter -> {
                                                (scaleIn(
                                                    initialScale = 0.94f,
                                                    animationSpec = tween(duration, easing = ObscuraMotion.DecelerateEasing)
                                                ) + fadeIn(tween(duration))) togetherWith
                                                    fadeOut(tween(duration / 2))
                                            }
                                            isModalExit -> {
                                                fadeIn(tween(duration)) togetherWith
                                                    (scaleOut(
                                                        targetScale = 0.94f,
                                                        animationSpec = tween(duration, easing = ObscuraMotion.AccelerateEasing)
                                                    ) + fadeOut(tween(duration)))
                                            }
                                            else -> {
                                                val fromRank = screenRank(initialState)
                                                val toRank = screenRank(targetState)
                                                val goingForward = toRank >= fromRank
                                                val shift = if (kotlin.math.abs(toRank - fromRank) >= 10) 4 else 8
                                                (slideInHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) {
                                                    if (goingForward) it / shift else -it / shift
                                                } + fadeIn(tween(duration))) togetherWith
                                                    (slideOutHorizontally(tween(duration, easing = ObscuraMotion.StandardEasing)) {
                                                        if (goingForward) -it / shift else it / shift
                                                    } + fadeOut(tween(duration / 2)))
                                            }
                                        }
                                    }
                                },
                                contentKey = {
                                    when (it) {
                                        is Screen.AlbumDetail -> "AlbumDetail_${it.albumId}"
                                        is Screen.SettingsSection -> "SettingsSection_${it.sectionId}"
                                        else -> it::class
                                    }
                                },
                                label = "ScreenTransition"
                            ) { screen ->
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                when (screen) {
                                    is Screen.Gallery -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media, list ->
                                                backStack.navigate(
                                                    Screen.Viewer(
                                                        mediaId = media.id,
                                                        orderedIds = list.map { it.id }
                                                    )
                                                )
                                            },
                                            onLockRequested = { backStack.reset(Screen.Gallery) },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() },
                                            onLaunchCamera = { backStack.navigate(Screen.Camera) }
                                        )
                                    }
                                    is Screen.Albums -> {
                                        AlbumsScreen(
                                            repository = repository,
                                            onAlbumClick = { album ->
                                                backStack.navigate(Screen.AlbumDetail(album.id))
                                            }
                                        )
                                    }
                                    is Screen.AlbumDetail -> {
                                        val albums by repository.albums.collectAsState()
                                        val resolvedAlbum = albums.firstOrNull { it.id == screen.albumId }
                                        if (resolvedAlbum != null) {
                                            AlbumDetailScreen(
                                                album = resolvedAlbum,
                                                repository = repository,
                                                onPhotoClick = { media, list ->
                                                    backStack.navigate(
                                                        Screen.Viewer(
                                                            mediaId = media.id,
                                                            albumId = screen.albumId,
                                                            orderedIds = list.map { it.id },
                                                            isTrash = (screen.albumId == EncryptedMedia.TRASH_ALBUM_ID)
                                                        )
                                                    )
                                                },
                                                onBack = { backStack.pop() },
                                                onImportToAlbum = { targetAlbumId ->
                                                    launchPhotoPicker(targetAlbumId)
                                                }
                                            )
                                        } else {
                                            LaunchedEffect(Unit) { backStack.pop() }
                                        }
                                    }
                                    is Screen.Search -> {
                                        SearchScreen(
                                            repository = repository,
                                            onPhotoClick = { media, list ->
                                                backStack.navigate(
                                                    Screen.Viewer(
                                                        mediaId = media.id,
                                                        orderedIds = list.map { it.id }
                                                    )
                                                )
                                            }
                                        )
                                    }
                                    is Screen.Viewer -> {
                                        MediaViewerScreen(
                                            mediaId = screen.mediaId,
                                            orderedIds = screen.orderedIds,
                                            isTrashViewer = screen.isTrash,
                                            repository = repository,
                                            onBack = { backStack.pop() },
                                            onEdit = { media -> backStack.navigate(Screen.Editor(media.id)) }
                                        )
                                    }
                                    is Screen.Editor -> {
                                        val allMedia by repository.mediaList.collectAsState()
                                        val targetMedia = allMedia.firstOrNull { it.id == screen.mediaId }
                                        if (targetMedia != null) {
                                            PhotoEditorScreen(
                                                media = targetMedia,
                                                vaultRepository = repository,
                                                onBack = { backStack.pop() },
                                                onSaved = { saved ->
                                                    backStack.pop()
                                                    backStack.replaceTop(Screen.Viewer(mediaId = saved.id))
                                                }
                                            )
                                        } else {
                                            LaunchedEffect(Unit) { backStack.pop() }
                                        }
                                    }
                                    is Screen.Camera -> {
                                        val vaultMedia by galleryViewModel.mediaList.collectAsState()
                                        PrivateCameraScreen(
                                            cameraTempDir = repository.cameraTempDir,
                                            onPhotoCaptured = { bytes ->
                                                galleryViewModel.importCapturedPhoto(bytes)
                                            },
                                            onVideoCaptured = { file ->
                                                galleryViewModel.importCapturedVideo(file)
                                            },
                                            onClose = { backStack.pop() },
                                            latestMedia = vaultMedia.firstOrNull(),
                                            repository = repository,
                                            onOpenMedia = { media ->
                                                backStack.navigate(
                                                    Screen.Viewer(
                                                        mediaId = media.id,
                                                        orderedIds = vaultMedia.map { it.id }
                                                    )
                                                )
                                            }
                                        )
                                    }
                                    is Screen.Settings -> {
                                        SettingsScreen(
                                            preferences = preferences,
                                            onBack = { backStack.switchTab(Screen.Gallery) },
                                            onLockRequested = { backStack.reset(Screen.Gallery) },
                                            onOpenIntruderLogs = { backStack.navigate(Screen.IntruderLogs) },
                                            onOpenBackupRestore = { backStack.navigate(Screen.BackupRestore) },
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
                                        IntruderLogsScreen(
                                            repository = repository,
                                            onBack = { backStack.pop() }
                                        )
                                    }
                                    is Screen.BackupRestore -> {
                                        BackupRestoreScreen(
                                            isRestoreOnly = false,
                                            onRestoredAndUnlocked = { backStack.reset(Screen.Gallery) },
                                            onBack = { backStack.pop() }
                                        )
                                    }
                                    else -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media, list ->
                                                backStack.navigate(
                                                    Screen.Viewer(
                                                        mediaId = media.id,
                                                        orderedIds = list.map { it.id }
                                                    )
                                                )
                                            },
                                            onLockRequested = { backStack.reset(Screen.Gallery) },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() },
                                            onLaunchCamera = { backStack.navigate(Screen.Camera) }
                                        )
                                    }
                                }
                                }
                            }
                                }
                            }

                            // Soft blurred atmospheric fade cushion where scrolling app content meets the floating dock
                            AnimatedVisibility(
                                visible = showFloatingToolbar,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .height(104.dp)
                                        .blur(18.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                                                    MaterialTheme.colorScheme.background.copy(alpha = 0.94f)
                                                )
                                            )
                                        )
                                )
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
                                            backStack.switchTab(
                                                when (idx) {
                                                    0 -> Screen.Gallery
                                                    1 -> Screen.Albums
                                                    2 -> Screen.Search
                                                    else -> Screen.Settings
                                                }
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )

                                    // Detached Circular Quick Add / Camera Button
                                    Box {
                                        val addRotation by animateFloatAsState(
                                            targetValue = if (showQuickAddMenu) 45f else 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            ),
                                            label = "quickAddRotate"
                                        )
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
                                                    imageVector = ObscuraIcons.Add,
                                                    contentDescription = "Add or capture",
                                                    modifier = Modifier
                                                        .size(24.dp)
                                                        .graphicsLayer { rotationZ = addRotation }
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
                                                    Icon(
                                                        ObscuraIcons.Camera,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showQuickAddMenu = false
                                                    backStack.navigate(Screen.Camera)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Import from gallery") },
                                                leadingIcon = {
                                                    Icon(
                                                        ObscuraIcons.Photos,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showQuickAddMenu = false
                                                    launchPhotoPicker()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Choose from files") },
                                                leadingIcon = {
                                                    Icon(
                                                        ObscuraIcons.Folder,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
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
                                onDismissRequest = { repository.dismissRecoveryNotice() },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                title = { Text("Catalog recovery needed") },
                                text = {
                                    Text(
                                        "The primary encrypted database could not pass integrity verification ($recoveryRequiredMsg). Restored items remain safe in fallback storage or can be restored from your backup."
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        repository.dismissRecoveryNotice()
                                        backStack.navigate(Screen.BackupRestore)
                                    }) {
                                        Text("Open recovery")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { repository.dismissRecoveryNotice() }) {
                                        Text("Dismiss")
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

                    if (BuildConfig.DEBUG && debugCrashTrace != null) {
                        AlertDialog(
                            onDismissRequest = { debugCrashTrace = null },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            title = { Text("Previous crash trace") },
                            text = {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = debugCrashTrace ?: "",
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(260.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainer)
                                            .verticalScroll(rememberScrollState())
                                            .padding(8.dp)
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { debugCrashTrace = null }) {
                                    Text("Dismiss")
                                }
                            }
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
        if (VaultSession.isDecoyMode.value) {
            onFinished(false)
            return
        }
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
                        val wrapped = keystoreManager.wrapPrimaryBiometricSecret(cipher, vmkCopy)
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
        onAuthenticated: (ByteArray) -> Unit,
        onCancelled: () -> Unit = {},
        onKeyLost: () -> Unit = {}
    ) {
        val app = application as ObscuraApp
        val preferences = app.preferences
        val wrappedKey = preferences.wrappedBiometricKey
        val bioIv = preferences.biometricIv

        if (wrappedKey == null || bioIv == null || !preferences.isBiometricHardwareBound || app.attemptLimiter.isLockedOut()) {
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
        var prompt: BiometricPrompt? = null
        prompt = BiometricPrompt(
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
                        val rawVmk = keystoreManager.unwrapPrimaryBiometricSecret(cipher, cipherBytes)
                        onAuthenticated(rawVmk)
                    } catch (e: Exception) {
                        DebugLogger.e("MainActivity", "Failed unwrapping VMK with biometric cipher", e)
                        onKeyLost()
                    }
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    val lockout = app.attemptLimiter.recordFailedAttempt()
                    val failedCount = app.attemptLimiter.getFailedAttemptCount()
                    if (SilentIntruderCapture.shouldCapture(
                            isEnabled = preferences.isBreakInDetectionEnabled,
                            failedCount = failedCount,
                            threshold = preferences.breakInThreshold
                        )
                    ) {
                        app.appScope.launch(Dispatchers.IO) {
                            SilentIntruderCapture.captureAndSeal(
                                context = this@MainActivity,
                                sealDir = app.repository.intruderSealDir,
                                eventsDir = app.repository.intruderEventsDir,
                                attemptCount = failedCount
                            )
                        }
                    }
                    if (lockout > 0) {
                        prompt?.cancelAuthentication()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onCancelled()
                }
            }
        )

        val activeAlias = LauncherAliasManager.fromId(preferences.discreetAlias)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activeAlias.unlockTitle)
            .setSubtitle(activeAlias.biometricPromptSubtitle)
            .setNegativeButtonText("Use passcode")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(promptInfo, cryptoObject)
    }
}

private fun screenRank(screen: Screen): Int = when (screen) {
    is Screen.Gallery -> 0
    is Screen.Albums -> 1
    is Screen.AlbumDetail -> 11
    is Screen.Search -> 2
    is Screen.Settings -> 3
    is Screen.IntruderLogs -> 23
    is Screen.BackupRestore -> 24
    else -> 0
}

@Composable
private fun LiquidFloatingNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val navItems = remember {
        listOf(
            ObscuraIcons.Photos to "Photos",
            ObscuraIcons.Albums to "Albums",
            ObscuraIcons.Search to "Search",
            ObscuraIcons.Settings to "Settings"
        )
    }
    var previousIndex by remember { mutableStateOf(selectedIndex) }
    val movingRight = selectedIndex >= previousIndex
    LaunchedEffect(selectedIndex) {
        previousIndex = selectedIndex
    }

    val targetStartFrac = selectedIndex.toFloat() / navItems.size.toFloat()
    val targetEndFrac = (selectedIndex + 1).toFloat() / navItems.size.toFloat()

    // Asymmetric droplet springs: leading edge shoots ahead while tail stretches organically
    val startFrac by animateFloatAsState(
        targetValue = targetStartFrac,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = if (movingRight) 210f else 560f
        ),
        label = "dropletStartFrac"
    )
    val endFrac by animateFloatAsState(
        targetValue = targetEndFrac,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = if (movingRight) 560f else 210f
        ),
        label = "dropletEndFrac"
    )

    val dropletFill = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    val dropletHighlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)

    Surface(
        shape = FloatingToolbarShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f),
        shadowElevation = 12.dp,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.16f),
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            )
        ),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(FloatingToolbarShape)
        ) {
            // Full-height morphing water-droplet indicator spanning 100% of active nav slot
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                val strokeHalf = 0.5.dp.toPx()
                val tabW = (w / navItems.size.toFloat()).coerceAtLeast(1f)
                val bounds = computeLiquidDropletBounds(
                    width = w,
                    startFrac = startFrac,
                    endFrac = endFrac,
                    tabCount = navItems.size
                )
                val l = (bounds.first + strokeHalf).coerceAtLeast(strokeHalf)
                val r = (bounds.second - strokeHalf).coerceAtMost(w - strokeHalf)
                val t = strokeHalf
                val b = h - strokeHalf
                val span = (r - l).coerceAtLeast(2f)
                val boxH = (b - t).coerceAtLeast(2f)
                val stretch = (kotlin.math.abs(bounds.second - bounds.first - tabW) / tabW).coerceIn(0f, 1.5f)
                val waistPinch = (boxH * 0.22f * stretch).coerceAtMost(boxH * 0.30f)
                val cornerR = (24.dp.toPx() - strokeHalf).coerceIn(1f, minOf(boxH / 2f, span / 2f))
                val midX = (l + r) / 2f
                val gradRadius = (span * 0.7f).takeIf { it.isFinite() && it > 1f } ?: 1f

                val dropletPath = Path().apply {
                    moveTo(l + cornerR, t)
                    if (waistPinch > 0.5f) {
                        cubicTo(
                            l + span * 0.35f, t + waistPinch,
                            l + span * 0.65f, t + waistPinch,
                            r - cornerR, t
                        )
                    } else {
                        lineTo(r - cornerR, t)
                    }
                    arcTo(
                        rect = androidx.compose.ui.geometry.Rect(r - 2f * cornerR, t, r, t + 2f * cornerR),
                        startAngleDegrees = -90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(r, b - cornerR)
                    arcTo(
                        rect = androidx.compose.ui.geometry.Rect(r - 2f * cornerR, b - 2f * cornerR, r, b),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    if (waistPinch > 0.5f) {
                        cubicTo(
                            l + span * 0.65f, b - waistPinch,
                            l + span * 0.35f, b - waistPinch,
                            l + cornerR, b
                        )
                    } else {
                        lineTo(l + cornerR, b)
                    }
                    arcTo(
                        rect = androidx.compose.ui.geometry.Rect(l, b - 2f * cornerR, l + 2f * cornerR, b),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(l, t + cornerR)
                    arcTo(
                        rect = androidx.compose.ui.geometry.Rect(l, t, l + 2f * cornerR, t + 2f * cornerR),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    close()
                }

                drawPath(
                    path = dropletPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dropletFill.copy(alpha = 0.30f),
                            dropletFill.copy(alpha = 0.18f)
                        ),
                        center = androidx.compose.ui.geometry.Offset(midX, h / 2f),
                        radius = gradRadius
                    )
                )
                drawPath(
                    path = dropletPath,
                    color = dropletHighlight,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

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
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 0.96f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "navItemScale"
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
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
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

internal fun computeLiquidDropletBounds(
    width: Float,
    startFrac: Float,
    endFrac: Float,
    tabCount: Int
): Pair<Float, Float> {
    if (!width.isFinite() || width <= 0f || tabCount <= 0) return 0f to 1f
    val tabW = (width / tabCount.toFloat()).coerceAtLeast(1f)
    val minSpan = (tabW * 0.45f).coerceAtMost(width * 0.5f)
    val maxLeft = (width - minSpan).coerceAtLeast(0f)
    val safeStart = if (startFrac.isFinite()) startFrac else 0f
    val safeEnd = if (endFrac.isFinite()) endFrac else safeStart + (1f / tabCount)
    val left = (safeStart * width).coerceIn(0f, maxLeft)
    val minRight = (left + minSpan).coerceAtMost(width)
    val right = (safeEnd * width).coerceIn(minRight, width)
    return left to right
}
