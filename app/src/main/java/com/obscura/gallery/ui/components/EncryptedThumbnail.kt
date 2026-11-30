package com.obscura.gallery.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.theme.SurfaceContainerLow

/**
 * Asynchronously decrypts and displays a thumbnail from the encrypted vault envelope.
 */
@Composable
fun EncryptedThumbnail(
    media: EncryptedMedia,
    repository: VaultRepository,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var bitmap by remember(media.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(media.id) {
        bitmap = repository.getThumbnail(media)
    }

    Crossfade(
        targetState = bitmap,
        label = "thumbnailCrossfade",
        modifier = modifier
    ) { currentBitmap ->
        if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = "Encrypted Media",
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SurfaceContainerLow),
                contentAlignment = Alignment.Center
            ) {
                // Subtle dark placeholder while decrypting
            }
        }
    }
}
