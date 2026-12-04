package com.obscura.gallery.ui.screens.settings

import android.text.format.Formatter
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.obscura.gallery.BuildConfig
import com.obscura.gallery.R
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.designsystem.AlbumTileShape
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.ThemeMode
import com.obscura.gallery.util.LauncherAliasManager

/**
 * Grouped Settings landing page displaying a real-time hardware security card
 * and dedicated sub-page links.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLockRequested: () -> Unit,
    onOpenSection: (String) -> Unit,
    viewModel: SettingsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val diagnostic by viewModel.diagnostic.collectAsState()
    val mediaList by viewModel.mediaList.collectAsState()
    val deletedList by viewModel.deletedList.collectAsState()
    val autoLockSecs by viewModel.autoLockSeconds.collectAsState()
    val isBiometrics by viewModel.isBiometrics.collectAsState()
    val isAntiScreenshot by viewModel.isAntiScreenshot.collectAsState()
    val aliasId by viewModel.discreetAliasFlow.collectAsState()
    val currentAlias = remember(aliasId) { LauncherAliasManager.fromId(aliasId) }
    val themeMode by viewModel.themeModeFlow.collectAsState()

    val totalBytes = mediaList.sumOf { it.sizeBytes } + deletedList.sumOf { it.sizeBytes }
    val storageSummary = Formatter.formatShortFileSize(context, totalBytes)
    val themeSummary = when (themeMode) {
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
        ThemeMode.TRUE_DARK -> "True black (OLED)"
    }
    val autoLockSummary = when (autoLockSecs) {
        0 -> "Instant"
        30 -> "30s"
        60 -> "1m"
        else -> "${autoLockSecs / 60}m"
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
                        contentDescription = stringResource(R.string.nav_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.settings_title),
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
                SecurityStatusCard(
                    diagnostic = diagnostic,
                    itemCount = mediaList.size
                )

                SettingsGroupHeader(stringResource(R.string.settings_group_protection))
                SettingsGroupContainer {
                    SettingsActionRow(
                        icon = Icons.Rounded.Key,
                        title = SettingsPageId.SECURITY.title,
                        description = "Auto-lock $autoLockSummary · Biometrics ${if (isBiometrics) "on" else "off"} · Passcode & intrusion",
                        onClick = { onOpenSection(SettingsPageId.SECURITY.id) }
                    )
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = SettingsPageId.PRIVACY.title,
                        description = "Screen privacy ${if (isAntiScreenshot) "on" else "off"} · App icon: ${currentAlias.displayTitle}",
                        onClick = { onOpenSection(SettingsPageId.PRIVACY.id) }
                    )
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Backup,
                        title = SettingsPageId.STORAGE.title,
                        description = "$storageSummary used · Encrypted backup & recovery",
                        onClick = { onOpenSection(SettingsPageId.STORAGE.id) }
                    )
                }

                SettingsGroupHeader(stringResource(R.string.settings_group_preferences))
                SettingsGroupContainer {
                    SettingsActionRow(
                        icon = Icons.Rounded.Contrast,
                        title = SettingsPageId.APPEARANCE.title,
                        description = "$themeSummary theme",
                        onClick = { onOpenSection(SettingsPageId.APPEARANCE.id) }
                    )
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Info,
                        title = SettingsPageId.DIAGNOSTICS.title,
                        description = "Obscura ${BuildConfig.VERSION_NAME} · Hardware keystore & KDF profile",
                        onClick = { onOpenSection(SettingsPageId.DIAGNOSTICS.id) }
                    )
                }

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
                                text = stringResource(R.string.settings_lock_vault_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = stringResource(R.string.settings_lock_vault_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
