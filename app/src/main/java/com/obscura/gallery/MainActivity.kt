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
import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.obscura.gallery.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.obscura.gallery.core.keystore.BiometricAuthHelper
import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.core.upgrade.LegacyInstallDetector
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.components.LiquidFloatingNavBar
import com.obscura.gallery.ui.components.ObscuraNavigationRail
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
import com.obscura.gallery.ui.screens.settings.SettingsPageId
import com.obscura.gallery.ui.screens.settings.SettingsScreen
import com.obscura.gallery.ui.screens.settings.SettingsSectionScreen
import com.obscura.gallery.ui.screens.upgrade.LegacyUpgradePrompt
import com.obscura.gallery.ui.screens.viewer.MediaViewerScreen
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.util.LauncherAliasManager
import com.obscura.gallery.util.MediaStoreDeleteHelper
import com.obscura.gallery.util.ScreenSecurityHelper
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
            DebugLogger.i("MainActivity", "Original deletion skipped/cancelled: resultCode=${result.resultCode}")
            galleryViewModel.notifyOriginalsKept()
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

        // Enforce FLAG_SECURE, recent-apps screenshot protection, and API 34+ accessibility privacy
        ScreenSecurityHelper.markAccessibilitySensitive(window.decorView)
        updateScreenSecurity(true)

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
                LaunchedEffect(isAntiScreenshot, isUnlocked, currentScreen) {
                    val mustSecure = isAntiScreenshot ||
                        !isUnlocked ||
                        currentScreen is Screen.Camera ||
                        currentScreen is Screen.BackupRestore ||
                        currentScreen is Screen.IntruderLogs
                    updateScreenSecurity(mustSecure)
                }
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
                        val (mediaStoreUris, safDeletedCount, skippedCount) = withContext(Dispatchers.IO) {
                            val resolved = mutableListOf<android.net.Uri>()
                            var safDeleted = 0
                            var skipped = 0
                            for (uri in uris) {
                                val mimeType = try {
                                    contentResolver.getType(uri)
                                } catch (_: Exception) {
                                    null
                                }
                                val docId = try {
                                    if (DocumentsContract.isDocumentUri(this@MainActivity, uri)) {
                                        DocumentsContract.getDocumentId(uri)
                                    } else null
                                } catch (_: Exception) {
                                    null
                                }

                                val candidates = linkedSetOf<android.net.Uri>()
                                if (MediaStoreDeleteHelper.isCanonicalMediaStoreUri(uri.toString())) {
                                    candidates.add(uri)
                                }
                                try {
                                    MediaStore.getMediaUri(this@MainActivity, uri)?.let { candidates.add(it) }
                                } catch (_: Exception) {}
                                candidates.addAll(
                                    MediaStoreDeleteHelper.resolveCandidateMediaStoreUris(uri, mimeType, docId)
                                )

                                var matchedUri: android.net.Uri? = null
                                var lastErr: String? = null
                                for (candidate in candidates) {
                                    try {
                                        MediaStore.createDeleteRequest(contentResolver, listOf(candidate))
                                        matchedUri = candidate
                                        break
                                    } catch (e: Exception) {
                                        lastErr = "${candidate}: ${e.javaClass.simpleName}: ${e.message}"
                                    }
                                }

                                if (matchedUri != null) {
                                    resolved.add(matchedUri)
                                } else {
                                    var deletedSaf = false
                                    if (docId != null && uri.authority != MediaStoreDeleteHelper.MEDIA_DOCUMENTS_AUTHORITY) {
                                        try {
                                            deletedSaf = DocumentsContract.deleteDocument(contentResolver, uri)
                                        } catch (e: Exception) {
                                            lastErr = "${uri}: ${e.javaClass.simpleName}: ${e.message}"
                                        }
                                    }
                                    if (deletedSaf) {
                                        safDeleted++
                                    } else {
                                        skipped++
                                        DebugLogger.w(
                                            "MainActivity",
                                            "Move mode could not resolve deletable original for $uri (${lastErr ?: "no candidates"})"
                                        )
                                    }
                                }
                            }
                            Triple(resolved, safDeleted, skipped)
                        }

                        if (mediaStoreUris.isNotEmpty()) {
                            try {
                                VaultSession.isPickerActive = true
                                val pendingIntent = MediaStore.createDeleteRequest(contentResolver, mediaStoreUris)
                                DebugLogger.i(
                                    "MainActivity",
                                    "Launching MediaStore delete request for ${mediaStoreUris.size} original(s)"
                                )
                                deleteOriginalsLauncher.launch(
                                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                )
                            } catch (e: Exception) {
                                VaultSession.isPickerActive = false
                                galleryViewModel.clearUrisPendingDeletion()
                                galleryViewModel.notifyOriginalsNotRemoved()
                                DebugLogger.w("MainActivity", "Could not launch delete request: ${e.message}")
                            }
                        } else {
                            galleryViewModel.clearUrisPendingDeletion()
                            if (skippedCount > 0 && safDeletedCount == 0) {
                                galleryViewModel.notifyOriginalsNotRemoved()
                            } else if (safDeletedCount > 0) {
                                DebugLogger.i("MainActivity", "Removed $safDeletedCount SAF original(s) after verified import")
                            }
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
                                            BiometricAuthHelper.launchBiometricPrompt(
                                                activity = this@MainActivity,
                                                onAuthenticated = onAuthenticated,
                                                onCancelled = onCancelled,
                                                onKeyLost = onKeyLost
                                            )
                                        },
                                        onBiometricEnroll = { vmkCopy, onDone ->
                                            BiometricAuthHelper.launchBiometricEnrollment(
                                                activity = this@MainActivity,
                                                vmkBytes = vmkCopy,
                                                onFinished = onDone
                                            )
                                        },
                                        onDeviceCredentialRequest = { onAuthorized, onCancelled ->
                                            BiometricAuthHelper.launchDeviceCredentialPrompt(
                                                activity = this@MainActivity,
                                                onAuthorized = onAuthorized,
                                                onCancelled = onCancelled
                                            )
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
                            currentScreen is Screen.Settings ||
                            currentScreen is Screen.AlbumDetail ||
                            currentScreen is Screen.SettingsSection) && !isSelectionMode

                        BoxWithConstraints(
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
                            val useNavRail = maxWidth >= 600.dp
                            val useTwoPane = maxWidth >= 840.dp
                            val showBottomBar = !useNavRail &&
                                (currentScreen is Screen.Gallery ||
                                    currentScreen is Screen.Albums ||
                                    currentScreen is Screen.Search ||
                                    currentScreen is Screen.Settings) &&
                                !isSelectionMode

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
                            Row(modifier = Modifier.fillMaxSize()) {
                                if (useNavRail && showFloatingToolbar) {
                                    val railTabIndex = when (currentScreen) {
                                        is Screen.Gallery -> 0
                                        is Screen.Albums, is Screen.AlbumDetail -> 1
                                        is Screen.Search -> 2
                                        is Screen.Settings, is Screen.SettingsSection -> 3
                                        else -> 0
                                    }
                                    ObscuraNavigationRail(
                                        selectedIndex = railTabIndex,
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
                                        onLaunchCamera = { backStack.navigate(Screen.Camera) },
                                        onLaunchPicker = { launchPhotoPicker() },
                                        onLaunchDocPicker = { launchDocumentPicker() }
                                    )
                                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                }

                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    IsolatedBox {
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
                                        if (useTwoPane) {
                                            val albums by repository.albums.collectAsState()
                                            val defaultAlbum = albums.firstOrNull { it.id == EncryptedMedia.DEFAULT_ALBUM_ID } ?: albums.firstOrNull()
                                            Row(modifier = Modifier.fillMaxSize()) {
                                                Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                                    AlbumsScreen(
                                                        repository = repository,
                                                        onAlbumClick = { album ->
                                                            backStack.navigate(Screen.AlbumDetail(album.id))
                                                        }
                                                    )
                                                }
                                                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                                    if (defaultAlbum != null) {
                                                        AlbumDetailScreen(
                                                            album = defaultAlbum,
                                                            repository = repository,
                                                            onPhotoClick = { media, list ->
                                                                backStack.navigate(
                                                                    Screen.Viewer(
                                                                        mediaId = media.id,
                                                                        albumId = defaultAlbum.id,
                                                                        orderedIds = list.map { it.id },
                                                                        isTrash = (defaultAlbum.id == EncryptedMedia.TRASH_ALBUM_ID)
                                                                    )
                                                                )
                                                            },
                                                            onBack = {},
                                                            onImportToAlbum = { targetAlbumId -> launchPhotoPicker(targetAlbumId) }
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            AlbumsScreen(
                                                repository = repository,
                                                onAlbumClick = { album ->
                                                    backStack.navigate(Screen.AlbumDetail(album.id))
                                                }
                                            )
                                        }
                                    }
                                    is Screen.AlbumDetail -> {
                                        val albums by repository.albums.collectAsState()
                                        val resolvedAlbum = albums.firstOrNull { it.id == screen.albumId }
                                        if (resolvedAlbum != null) {
                                            if (useTwoPane) {
                                                Row(modifier = Modifier.fillMaxSize()) {
                                                    Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                                        AlbumsScreen(
                                                            repository = repository,
                                                            onAlbumClick = { album ->
                                                                backStack.replaceTop(Screen.AlbumDetail(album.id))
                                                            }
                                                        )
                                                    }
                                                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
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
                                                            onImportToAlbum = { targetAlbumId -> launchPhotoPicker(targetAlbumId) }
                                                        )
                                                    }
                                                }
                                            } else {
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
                                            }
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
                                        if (useTwoPane) {
                                            Row(modifier = Modifier.fillMaxSize()) {
                                                Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                                    SettingsScreen(
                                                        onBack = { backStack.switchTab(Screen.Gallery) },
                                                        onLockRequested = { backStack.reset(Screen.Gallery) },
                                                        onOpenSection = { sectionId ->
                                                            backStack.navigate(Screen.SettingsSection(sectionId))
                                                        }
                                                    )
                                                }
                                                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                                    SettingsSectionScreen(
                                                        sectionId = SettingsPageId.SECURITY.id,
                                                        onBack = {},
                                                        onOpenIntruderLogs = { backStack.navigate(Screen.IntruderLogs) },
                                                        onOpenBackupRestore = { backStack.navigate(Screen.BackupRestore) },
                                                        onBiometricEnroll = { vmkCopy, onDone ->
                                                            BiometricAuthHelper.launchBiometricEnrollment(
                                                                activity = this@MainActivity,
                                                                vmkBytes = vmkCopy,
                                                                onFinished = onDone
                                                            )
                                                        },
                                                        onBiometricDisable = {
                                                            app.disableAndWipeBiometrics()
                                                        }
                                                    )
                                                }
                                            }
                                        } else {
                                            SettingsScreen(
                                                onBack = { backStack.switchTab(Screen.Gallery) },
                                                onLockRequested = { backStack.reset(Screen.Gallery) },
                                                onOpenSection = { sectionId ->
                                                    backStack.navigate(Screen.SettingsSection(sectionId))
                                                }
                                            )
                                        }
                                    }
                                    is Screen.SettingsSection -> {
                                        val sectionContent: @Composable () -> Unit = {
                                            SettingsSectionScreen(
                                                sectionId = screen.sectionId,
                                                onBack = { backStack.pop() },
                                                onOpenIntruderLogs = { backStack.navigate(Screen.IntruderLogs) },
                                                onOpenBackupRestore = { backStack.navigate(Screen.BackupRestore) },
                                                onBiometricEnroll = { vmkCopy, onDone ->
                                                    BiometricAuthHelper.launchBiometricEnrollment(
                                                        activity = this@MainActivity,
                                                        vmkBytes = vmkCopy,
                                                        onFinished = onDone
                                                    )
                                                },
                                                onBiometricDisable = {
                                                    app.disableAndWipeBiometrics()
                                                }
                                            )
                                        }
                                        if (useTwoPane) {
                                            Row(modifier = Modifier.fillMaxSize()) {
                                                Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                                    SettingsScreen(
                                                        onBack = { backStack.switchTab(Screen.Gallery) },
                                                        onLockRequested = { backStack.reset(Screen.Gallery) },
                                                        onOpenSection = { sectionId ->
                                                            backStack.replaceTop(Screen.SettingsSection(sectionId))
                                                        }
                                                    )
                                                }
                                                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                                    sectionContent()
                                                }
                                            }
                                        } else {
                                            sectionContent()
                                        }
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

                            FloatingBottomDockOverlay(
                                visible = showBottomBar,
                                activeTabIndex = when (currentScreen) {
                                    is Screen.Gallery -> 0
                                    is Screen.Albums, is Screen.AlbumDetail -> 1
                                    is Screen.Search -> 2
                                    is Screen.Settings, is Screen.SettingsSection -> 3
                                    else -> 0
                                },
                                showQuickAddMenu = showQuickAddMenu,
                                onToggleQuickAdd = { showQuickAddMenu = it },
                                onSelectTab = { idx ->
                                    backStack.switchTab(
                                        when (idx) {
                                            0 -> Screen.Gallery
                                            1 -> Screen.Albums
                                            2 -> Screen.Search
                                            else -> Screen.Settings
                                        }
                                    )
                                },
                                onLaunchCamera = { backStack.navigate(Screen.Camera) },
                                onLaunchPicker = { launchPhotoPicker() },
                                onLaunchDocPicker = { launchDocumentPicker() },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                                    } // IsolatedBox
                                } // Box(weight(1f))
                            } // Row(fillMaxSize)
                        } // BoxWithConstraints
                        } // AnimatedContent else

                        if (recoveryRequiredMsg != null) {
                            AlertDialog(
                                onDismissRequest = { repository.dismissRecoveryNotice() },
                                properties = ScreenSecurityHelper.secureDialogProperties,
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
                            properties = ScreenSecurityHelper.secureDialogProperties,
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
}

private fun screenRank(screen: Screen): Int = when (screen) {
    is Screen.Gallery -> 0
    is Screen.Albums -> 1
    is Screen.AlbumDetail -> 11
    is Screen.Search -> 2
    is Screen.Settings -> 3
    is Screen.SettingsSection -> 13
    is Screen.IntruderLogs -> 23
    is Screen.BackupRestore -> 24
    else -> 0
}

@Composable
private fun IsolatedBox(content: @Composable BoxScope.() -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), content = content)
}

@Composable
private fun FloatingBottomDockOverlay(
    visible: Boolean,
    activeTabIndex: Int,
    showQuickAddMenu: Boolean,
    onToggleQuickAdd: (Boolean) -> Unit,
    onSelectTab: (Int) -> Unit,
    onLaunchCamera: () -> Unit,
    onLaunchPicker: () -> Unit,
    onLaunchDocPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = visible,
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

        AnimatedVisibility(
            visible = visible,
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
                LiquidFloatingNavBar(
                    selectedIndex = activeTabIndex,
                    onSelect = onSelectTab,
                    modifier = Modifier.weight(1f)
                )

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
                            .clickable { onToggleQuickAdd(true) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = ObscuraIcons.Add,
                                contentDescription = stringResource(R.string.nav_add_or_capture),
                                modifier = Modifier
                                    .size(24.dp)
                                    .graphicsLayer { rotationZ = addRotation }
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showQuickAddMenu,
                        onDismissRequest = { onToggleQuickAdd(false) },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.quick_add_camera)) },
                            leadingIcon = {
                                Icon(
                                    ObscuraIcons.Camera,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                onToggleQuickAdd(false)
                                onLaunchCamera()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.quick_add_gallery)) },
                            leadingIcon = {
                                Icon(
                                    ObscuraIcons.Photos,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                onToggleQuickAdd(false)
                                onLaunchPicker()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.quick_add_files)) },
                            leadingIcon = {
                                Icon(
                                    ObscuraIcons.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                onToggleQuickAdd(false)
                                onLaunchDocPicker()
                            }
                        )
                    }
                }
            }
        }
    }
}
