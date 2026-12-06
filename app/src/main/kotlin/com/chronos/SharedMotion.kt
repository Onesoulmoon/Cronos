package com.chronos

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/** The scopes that let a game's cover grow from the home carousel into its page (and shrink back). Null outside a transition host. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalVisScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Marks a composable as "this game's cover". The same key on the home carousel and on the details page makes Android animate the
 * cover between the two. With reduced motion, or outside a transition host, it does nothing.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(gameId: String): Modifier {
    val shared = LocalSharedScope.current
    val vis = LocalVisScope.current
    val motion = LocalMotion.current
    if (shared == null || vis == null || motion.reduced) return this
    val ms = motion.ms(380)
    return with(shared) {
        this@sharedCover.sharedBounds(
            rememberSharedContentState("cover-$gameId"), vis,
            boundsTransform = { _, _ -> tween(ms) },
        )
    }
}
