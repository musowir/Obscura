package com.obscura.gallery

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.obscura.gallery.crypto.BiometricKeyManager
import com.obscura.gallery.core.session.VaultSessionManager
import com.obscura.gallery.core.upgrade.LegacyInstallDetector
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.ui.navigation.Screen
import com.obscura.gallery.ui.screens.albums.AlbumDetailScreen
import com.obscura.gallery.ui.screens.albums.AlbumsScreen
import com.obscura.gallery.ui.screens.gallery.GalleryScreen
import com.obscura.gallery.ui.screens.gallery.GalleryViewModel
import com.obscura.gallery.ui.screens.lock.LockScreen
import com.obscura.gallery.ui.screens.upgrade.LegacyUpgradePrompt
import com.obscura.gallery.ui.screens.search.SearchScreen
import com.obscura.gallery.ui.screens.settings.SettingsScreen
import com.obscura.gallery.ui.screens.viewer.MediaViewerScreen
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightSurface
import com.obscura.gallery.ui.theme.ObscuraTheme
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted
import java.util.concurrent.Executor

class MainActivity : FragmentActivity() {

    private val galleryViewModel: GalleryViewModel by viewModels()

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100)
    ) { uris ->
        DebugLogger.i("MainActivity", "pickMediaLauncher callback: received ${uris.size} URIs")
        uris.forEachIndexed { i, u -> DebugLogger.d("MainActivity", "picker uri[$i]=$u") }
        if (uris.isNotEmpty()) {
            galleryViewModel.importUris(this, uris)
        } else {
            VaultSession.isPickerActive = false
            DebugLogger.w("MainActivity", "pickMediaLauncher returned empty list or was cancelled")
            galleryViewModel.showPickerCancelledMessage()
        }
    }

    private val pickDocLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        DebugLogger.i("MainActivity", "pickDocLauncher callback: received ${uris.size} URIs")
        uris.forEachIndexed { i, u -> DebugLogger.d("MainActivity", "docPicker uri[$i]=$u") }
        if (uris.isNotEmpty()) {
            galleryViewModel.importUris(this, uris)
        } else {
            VaultSession.isPickerActive = false
            DebugLogger.w("MainActivity", "pickDocLauncher returned empty list or was cancelled")
            galleryViewModel.showPickerCancelledMessage()
        }
    }

    private fun launchPhotoPicker() {
        DebugLogger.i("MainActivity", "launchPhotoPicker called: opening PickVisualMedia(ImageOnly)")
        VaultSession.isPickerActive = true
        pickMediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    private fun launchDocumentPicker() {
        DebugLogger.i("MainActivity", "launchDocumentPicker called: opening GetMultipleContents(image/*)")
        VaultSession.isPickerActive = true
        pickDocLauncher.launch("image/*")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as ObscuraApp
        val preferences = app.preferences
        val repository = app.repository

        // Enforce FLAG_SECURE by default & recent-apps screenshot protection per Agent Brief §5 (P1-7)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }

        setContent {
            ObscuraTheme {
                val isUnlocked by VaultSession.isUnlocked.collectAsState()
                val isPrivacyMaskActive by VaultSessionManager.isPrivacyMaskActive.collectAsState()
                var currentScreen by remember { mutableStateOf<Screen>(Screen.Gallery) }
                var hasLegacyInstall by remember {
                    mutableStateOf(LegacyInstallDetector.isLegacyV1Detected(this@MainActivity))
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (hasLegacyInstall) {
                        LegacyUpgradePrompt(
                            onEraseConfirmed = {
                                LegacyInstallDetector.eraseLegacyV1Data(this@MainActivity)
                                hasLegacyInstall = false
                            }
                        )
                    } else if (!isUnlocked) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MidnightCanvas)
                        ) {
                            LockScreen(
                                preferences = preferences,
                                repository = repository,
                                onUnlocked = { currentScreen = Screen.Gallery },
                                onBiometricRequest = { onCancelled, onKeyLost ->
                                    launchBiometricPrompt(onCancelled, onKeyLost)
                                }
                            )
                        }
                    } else {
                    val showBottomNav = currentScreen !is Screen.Viewer

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = MidnightCanvas,
                        bottomBar = {
                            if (showBottomNav) {
                                NavigationBar(
                                    containerColor = MidnightSurface,
                                    tonalElevation = 0.dp
                                ) {
                                    NavigationBarItem(
                                        icon = { Icon(Icons.Default.PhotoLibrary, contentDescription = "Photos") },
                                        label = { Text("Photos", fontSize = 11.sp) },
                                        selected = currentScreen is Screen.Gallery,
                                        onClick = { currentScreen = Screen.Gallery },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = PearlBlue,
                                            selectedTextColor = PearlBlue,
                                            unselectedIconColor = SlateMuted,
                                            unselectedTextColor = SlateMuted,
                                            indicatorColor = MidnightCard
                                        )
                                    )
                                    NavigationBarItem(
                                        icon = { Icon(Icons.Default.Folder, contentDescription = "Albums") },
                                        label = { Text("Albums", fontSize = 11.sp) },
                                        selected = currentScreen is Screen.Albums || currentScreen is Screen.AlbumDetail,
                                        onClick = { currentScreen = Screen.Albums },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = PearlBlue,
                                            selectedTextColor = PearlBlue,
                                            unselectedIconColor = SlateMuted,
                                            unselectedTextColor = SlateMuted,
                                            indicatorColor = MidnightCard
                                        )
                                    )
                                    NavigationBarItem(
                                        icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                                        label = { Text("Search", fontSize = 11.sp) },
                                        selected = currentScreen is Screen.Search,
                                        onClick = { currentScreen = Screen.Search },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = PearlBlue,
                                            selectedTextColor = PearlBlue,
                                            unselectedIconColor = SlateMuted,
                                            unselectedTextColor = SlateMuted,
                                            indicatorColor = MidnightCard
                                        )
                                    )
                                    NavigationBarItem(
                                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                                        label = { Text("Settings", fontSize = 11.sp) },
                                        selected = currentScreen is Screen.Settings,
                                        onClick = { currentScreen = Screen.Settings },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = PearlBlue,
                                            selectedTextColor = PearlBlue,
                                            unselectedIconColor = SlateMuted,
                                            unselectedTextColor = SlateMuted,
                                            indicatorColor = MidnightCard
                                        )
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            Crossfade(
                                targetState = currentScreen,
                                label = "ScreenTransition"
                            ) { screen ->
                                when (screen) {
                                    is Screen.Gallery -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media ->
                                                DebugLogger.i("MainActivity", "onPhotoClick: opening Screen.Viewer for media id=${media.id}")
                                                currentScreen = Screen.Viewer(media)
                                            },
                                            onLockRequested = { currentScreen = Screen.Gallery },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() }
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
                                            onPhotoClick = { media -> currentScreen = Screen.Viewer(media) },
                                            onBack = { currentScreen = Screen.Albums }
                                        )
                                    }
                                    is Screen.Search -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        SearchScreen(
                                            repository = repository,
                                            onPhotoClick = { media -> currentScreen = Screen.Viewer(media) }
                                        )
                                    }
                                    is Screen.Viewer -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        MediaViewerScreen(
                                            media = screen.media,
                                            repository = repository,
                                            onBack = { currentScreen = Screen.Gallery }
                                        )
                                    }
                                    is Screen.Settings -> {
                                        BackHandler { currentScreen = Screen.Gallery }
                                        SettingsScreen(
                                            preferences = preferences,
                                            onBack = { currentScreen = Screen.Gallery },
                                            onLockRequested = { currentScreen = Screen.Gallery }
                                        )
                                    }
                                    else -> {
                                        GalleryScreen(
                                            viewModel = galleryViewModel,
                                            onPhotoClick = { media ->
                                                DebugLogger.i("MainActivity", "onPhotoClick: opening Screen.Viewer for media id=${media.id}")
                                                currentScreen = Screen.Viewer(media)
                                            },
                                            onLockRequested = { currentScreen = Screen.Gallery },
                                            onLaunchPicker = { launchPhotoPicker() },
                                            onLaunchDocPicker = { launchDocumentPicker() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                    // Blank neutral privacy mask (no logo, no previews) for recent-apps switcher
                    // Drawn as an overlay on top so content underneath is preserved and never torn down
                    if (isPrivacyMaskActive && !VaultSession.isPickerActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MidnightCanvas)
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        DebugLogger.d("MainActivity", "onPause: setting privacy mask true")
        VaultSessionManager.setPrivacyMask(true)
    }

    override fun onResume() {
        super.onResume()
        DebugLogger.d("MainActivity", "onResume: privacy mask false, isUnlocked=${VaultSession.isUnlocked.value}, isPickerActive=${VaultSession.isPickerActive}")
        VaultSessionManager.setPrivacyMask(false)
        val app = application as ObscuraApp
        if (VaultSession.isUnlocked.value && VaultSession.shouldAutoLock(app.preferences.autoLockTimeoutSeconds)) {
            DebugLogger.w("MainActivity", "onResume: Auto-lock triggered! Locking vault.")
            VaultSession.lock()
        } else {
            VaultSession.updateInteraction()
        }
    }

    override fun onStop() {
        super.onStop()
        DebugLogger.d("MainActivity", "onStop: isPickerActive=${VaultSession.isPickerActive}, hasActiveExemption=${VaultSessionManager.hasActiveExemption()}")
        VaultSessionManager.onActivityStopped(this)
    }

    private fun updateScreenSecurity(enable: Boolean) {
        if (enable) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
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

        if (wrappedKey == null || bioIv == null) {
            onCancelled()
            return
        }

        val executor: Executor = ContextCompat.getMainExecutor(this)
        DebugLogger.d("MainActivity", "launchBiometricPrompt called: prompting user")
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    DebugLogger.i("MainActivity", "Biometric authentication succeeded, unwrapping master key")
                    try {
                        val realMasterKey = BiometricKeyManager.unwrapMasterKey(wrappedKey, bioIv)
                        if (realMasterKey != null) {
                            VaultSession.unlock(realMasterKey, isDecoy = false)
                            lifecycleScope.launch {
                                repository.loadCatalog(isDecoy = false)
                            }
                            DebugLogger.i("MainActivity", "Biometric unlock success: vault unlocked")
                        } else {
                            DebugLogger.e("MainActivity", "unwrapMasterKey returned null (KeyPermanentlyInvalidated?)")
                            onKeyLost()
                        }
                    } catch (e: Exception) {
                        DebugLogger.e("MainActivity", "Exception during biometric unwrap", e)
                        onKeyLost()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    DebugLogger.w("MainActivity", "Biometric authentication error: code=$errorCode, msg=$errString")
                    onCancelled()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    DebugLogger.w("MainActivity", "Biometric authentication failed (fingerprint rejected)")
                    onCancelled()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Obscura")
            .setSubtitle("Confirm your biometric credentials")
            .setNegativeButtonText("Use passcode")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()

        prompt.authenticate(promptInfo)
    }
}
