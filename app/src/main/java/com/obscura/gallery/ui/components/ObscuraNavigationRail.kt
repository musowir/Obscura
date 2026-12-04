package com.obscura.gallery.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.obscura.gallery.R
import com.obscura.gallery.ui.designsystem.ObscuraIcons

/**
 * Medium/Expanded navigation rail used on tablets, foldables, and landscape windows >= 600.dp.
 */
@Composable
fun ObscuraNavigationRail(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onLaunchCamera: () -> Unit,
    onLaunchPicker: () -> Unit,
    onLaunchDocPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddMenu by remember { mutableStateOf(false) }
    val photosLabel = stringResource(R.string.nav_photos)
    val albumsLabel = stringResource(R.string.nav_albums)
    val searchLabel = stringResource(R.string.nav_search)
    val settingsLabel = stringResource(R.string.nav_settings)
    val navItems = remember(photosLabel, albumsLabel, searchLabel, settingsLabel) {
        listOf(
            ObscuraIcons.Photos to photosLabel,
            ObscuraIcons.Albums to albumsLabel,
            ObscuraIcons.Search to searchLabel,
            ObscuraIcons.Settings to settingsLabel
        )
    }

    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.statusBarsPadding(),
        header = {
            Box(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                FloatingActionButton(
                    onClick = { showAddMenu = true },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = ObscuraIcons.Add,
                        contentDescription = stringResource(R.string.nav_add_or_capture),
                        modifier = Modifier.size(22.dp)
                    )
                }
                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { showAddMenu = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.quick_add_camera)) },
                        leadingIcon = {
                            Icon(ObscuraIcons.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            showAddMenu = false
                            onLaunchCamera()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.quick_add_gallery)) },
                        leadingIcon = {
                            Icon(ObscuraIcons.Photos, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            showAddMenu = false
                            onLaunchPicker()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.quick_add_files)) },
                        leadingIcon = {
                            Icon(ObscuraIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            showAddMenu = false
                            onLaunchDocPicker()
                        }
                    )
                }
            }
        }
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        navItems.forEachIndexed { index, (icon, label) ->
            NavigationRailItem(
                selected = selectedIndex == index,
                onClick = { onSelect(index) },
                icon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = { Text(label) }
            )
        }
    }
}
