package com.obscura.gallery.ui.designsystem

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Attaches a shared-element transition key (`media_<mediaId>`) between thumbnail tiles
 * (Gallery, Albums, Search) and [MediaViewerScreen] when inside [SharedTransitionLayout].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.obscuraSharedMedia(
    mediaId: String,
    enabled: Boolean = true
): Modifier {
    if (!enabled) return this
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val animScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@obscuraSharedMedia.sharedElement(
            sharedContentState = rememberSharedContentState(key = "media_$mediaId"),
            animatedVisibilityScope = animScope
        )
    }
}
