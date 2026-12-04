package com.obscura.gallery.ui.screens.viewer

import android.view.TextureView
import androidx.annotation.OptIn as AndroidOptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.obscura.gallery.core.crypto.EncryptedMedia3DataSource
import com.obscura.gallery.core.crypto.EncryptedMediaDataSource
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.ApertureSpinner
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.util.DebugLogger
import kotlinx.coroutines.delay

/**
 * Hardware-accelerated encrypted video playback page backed by Media3 [ExoPlayer]
 * and [EncryptedMedia3DataSource] with zero temporary plaintext files.
 */
@AndroidOptIn(UnstableApi::class)
@Composable
fun EncryptedVideoPage(
    media: EncryptedMedia,
    repository: VaultRepository,
    isActivePage: Boolean,
    showControls: Boolean,
    hasFilmstrip: Boolean,
    onToggleHud: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var dataSource by remember(media.id) { mutableStateOf<EncryptedMediaDataSource?>(null) }
    var exoPlayer by remember(media.id) { mutableStateOf<ExoPlayer?>(null) }
    var isPrepared by remember(media.id) { mutableStateOf(false) }
    var isPlaying by remember(media.id) { mutableStateOf(false) }
    var isMuted by remember(media.id) { mutableStateOf(false) }
    var playbackSpeed by remember(media.id) { mutableFloatStateOf(1.0f) }
    var loadError by remember(media.id) { mutableStateOf(false) }
    var durationMs by remember(media.id) { mutableIntStateOf(media.durationMs.toInt()) }
    var positionMs by remember(media.id) { mutableIntStateOf(0) }
    var videoAspect by remember(media.id) {
        val ratio = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height.toFloat() else 16f / 9f
        mutableFloatStateOf(ratio)
    }

    LaunchedEffect(media.id) {
        val source = repository.createEncryptedMediaDataSource(media)
        if (source == null) {
            loadError = true
            return@LaunchedEffect
        }
        dataSource = source
        val factory = DataSource.Factory { EncryptedMedia3DataSource(source) }
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    isPrepared = true
                    durationMs = player.duration.coerceAtLeast(1L).toInt()
                } else if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    positionMs = durationMs
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoAspect = videoSize.width.toFloat() / videoSize.height.toFloat()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                DebugLogger.e("VideoPlayer", "Media3 ExoPlayer error: ${error.errorCodeName}", error)
                loadError = true
            }
        })
        player.setMediaItem(MediaItem.fromUri("obscura://media/${media.id}"))
        player.playWhenReady = isActivePage
        player.prepare()
        exoPlayer = player
    }

    LaunchedEffect(isActivePage, exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (!isActivePage && player.isPlaying) {
            player.pause()
        }
    }

    LaunchedEffect(isPlaying, isPrepared, exoPlayer) {
        while (isPlaying && isPrepared) {
            positionMs = exoPlayer?.currentPosition?.toInt() ?: positionMs
            delay(250L)
        }
    }

    DisposableEffect(media.id) {
        onDispose {
            try {
                exoPlayer?.release()
            } catch (_: Exception) {}
            exoPlayer = null
            try {
                dataSource?.close()
            } catch (_: Exception) {}
            dataSource = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(media.id) {
                detectTapGestures(onTap = { onToggleHud() })
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            loadError -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text("Unable to decrypt video", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("Back to photos") }
                }
            }
            exoPlayer != null -> {
                val activePlayer = exoPlayer!!
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            activePlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        activePlayer.setVideoTextureView(tv)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(videoAspect.coerceIn(0.4f, 2.5f))
                )

                AnimatedVisibility(
                    visible = showControls && isPrepared,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        IconButton(
                            onClick = {
                                if (activePlayer.isPlaying) {
                                    activePlayer.pause()
                                } else {
                                    if (activePlayer.playbackState == Player.STATE_ENDED) {
                                        activePlayer.seekTo(0L)
                                    }
                                    activePlayer.play()
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    bottom = if (hasFilmstrip) 136.dp else 78.dp
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatVideoTime(positionMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color.White
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                                onValueChange = { newPos ->
                                    positionMs = newPos.toInt()
                                    activePlayer.seekTo(positionMs.toLong())
                                },
                                valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = formatVideoTime(durationMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color.White
                            )
                            TextButton(
                                onClick = {
                                    val nextSpeed = when (playbackSpeed) {
                                        1.0f -> 1.5f
                                        1.5f -> 2.0f
                                        2.0f -> 0.5f
                                        else -> 1.0f
                                    }
                                    playbackSpeed = nextSpeed
                                    activePlayer.setPlaybackSpeed(nextSpeed)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text(
                                    text = if (playbackSpeed == 1.0f) "1x" else "${playbackSpeed}x",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                    color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    val nextMute = !isMuted
                                    isMuted = nextMute
                                    activePlayer.volume = if (nextMute) 0f else 1f
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                ApertureSpinner(
                    size = 28.dp,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

private fun formatVideoTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%d:%02d".format(mins, secs)
}
