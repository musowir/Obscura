package com.obscura.gallery.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.designsystem.TabularFigures

/**
 * Asynchronously decrypts and displays a thumbnail from the encrypted vault envelope,
 * showing a restrained darkroom duration pill overlay for videos.
 */
@Composable
fun EncryptedThumbnail(
    media: EncryptedMedia,
    repository: VaultRepository,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var bitmap by remember(media.id, media.blobFileName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(media.id, media.blobFileName) {
        bitmap = repository.getThumbnail(media)
    }

    Box(modifier = modifier) {
        Crossfade(
            targetState = bitmap,
            label = "thumbnailCrossfade",
            modifier = Modifier.fillMaxSize()
        ) { currentBitmap ->
            if (currentBitmap != null) {
                Image(
                    bitmap = currentBitmap.asImageBitmap(),
                    contentDescription = if (media.isVideo) "Encrypted video" else "Encrypted photo",
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center
                ) {}
            }
        }

        if (media.isVideo) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    if (media.durationMs > 0L) {
                        Spacer(modifier = Modifier.width(2.dp))
                        val totalSecs = media.durationMs / 1000L
                        val mins = totalSecs / 60L
                        val secs = totalSecs % 60L
                        Text(
                            text = "%d:%02d".format(mins, secs),
                            color = Color.White,
                            fontSize = 10.sp,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures)
                        )
                    }
                }
            }
        }
    }
}
