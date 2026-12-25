/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Centralized Material 3 Expressive motion physics & scale tokens.
 * Spatial movement uses calibrated spring physics (interruptible, velocity-preserving);
 * opacity/fade effects use crisp duration curves.
 */
object MotionTokens {
    const val KEY_PRESS_SCALE = 0.92f
    const val ACTION_PRESS_SCALE = 0.94f
    const val FAB_PRESS_SCALE = 0.93f
    const val NAV_SELECTED_SCALE = 1.12f
    const val SWATCH_SELECTED_SCALE = 1.08f

    const val FADE_ENTER_MS = 150
    const val FADE_EXIT_MS = 110

    fun tactileKeySpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessHigh
    )

    fun tactileSurfaceSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun expressivePopSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun navIconSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun modalScaleSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun sheetEnterOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun sheetExitOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun horizontalNavOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun contentSizeSpring(): FiniteAnimationSpec<IntSize> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun colorSpring(): FiniteAnimationSpec<Color> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun tactileColorSpring(): FiniteAnimationSpec<Color> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun tactileDpSpring(): FiniteAnimationSpec<Dp> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun fastSnapSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh
    )

    fun elevationSpring(): FiniteAnimationSpec<Dp> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun callStatusSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun avatarCallStateSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun searchBarEnter(): EnterTransition =
        expandVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + slideInVertically(
            initialOffsetY = { -it / 5 },
            animationSpec = sheetEnterOffsetSpring()
        ) + fadeIn(animationSpec = tween(FADE_ENTER_MS))

    fun searchBarExit(): ExitTransition =
        shrinkVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + slideOutVertically(
            targetOffsetY = { -it / 6 },
            animationSpec = sheetExitOffsetSpring()
        ) + fadeOut(animationSpec = tween(FADE_EXIT_MS))

    fun callStatusEnter(): EnterTransition =
        slideInVertically(
            initialOffsetY = { -it / 2 },
            animationSpec = sheetEnterOffsetSpring()
        ) + fadeIn(animationSpec = tween(FADE_ENTER_MS))

    fun callStatusExit(): ExitTransition =
        slideOutVertically(
            targetOffsetY = { it / 2 },
            animationSpec = sheetExitOffsetSpring()
        ) + fadeOut(animationSpec = tween(FADE_EXIT_MS))

    fun sheetRevealEnter(): EnterTransition =
        slideInVertically(
            initialOffsetY = { it / 3 },
            animationSpec = sheetEnterOffsetSpring()
        ) + scaleIn(
            initialScale = 0.96f,
            animationSpec = tactileSurfaceSpring()
        ) + fadeIn(animationSpec = tween(FADE_ENTER_MS))

    fun sheetRevealExit(): ExitTransition =
        slideOutVertically(
            targetOffsetY = { it / 4 },
            animationSpec = sheetExitOffsetSpring()
        ) + scaleOut(
            targetScale = 0.96f,
            animationSpec = modalScaleSpring()
        ) + fadeOut(animationSpec = tween(FADE_EXIT_MS))

    fun expandVerticalEnter(): EnterTransition =
        expandVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + fadeIn(animationSpec = tween(FADE_ENTER_MS))

    fun shrinkVerticalExit(): ExitTransition =
        shrinkVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeOut(animationSpec = tween(FADE_EXIT_MS))

    fun fastLetterSwapTransition(): ContentTransform =
        (scaleIn(initialScale = 0.84f, animationSpec = tactileKeySpring()) +
            fadeIn(animationSpec = tween(90))) togetherWith
            (scaleOut(targetScale = 0.86f, animationSpec = modalScaleSpring()) +
                fadeOut(animationSpec = tween(70)))

    fun islandModeTransition(): ContentTransform =
        (fadeIn(tween(FADE_ENTER_MS)) +
            scaleIn(initialScale = 0.85f, animationSpec = tactileSurfaceSpring())) togetherWith
            (fadeOut(tween(FADE_EXIT_MS)) +
                scaleOut(targetScale = 0.9f, animationSpec = modalScaleSpring()))

    fun callerIdentityCrossfade(): ContentTransform =
        fadeIn(animationSpec = tween(FADE_ENTER_MS)) togetherWith
            fadeOut(animationSpec = tween(FADE_EXIT_MS))

    fun avatarIdentityTransition(): ContentTransform =
        (fadeIn(animationSpec = tween(FADE_ENTER_MS)) +
            scaleIn(initialScale = 0.90f, animationSpec = tactileSurfaceSpring())) togetherWith
            (fadeOut(animationSpec = tween(FADE_EXIT_MS)) +
                scaleOut(targetScale = 0.94f, animationSpec = modalScaleSpring()))

    @Composable
    fun rememberTactilePressScale(
        interactionSource: MutableInteractionSource,
        pressedScale: Float = KEY_PRESS_SCALE,
        animationSpec: FiniteAnimationSpec<Float> = tactileKeySpring(),
        label: String = "tactile_press_scale"
    ): State<Float> {
        val isPressed by interactionSource.collectIsPressedAsState()
        return animateFloatAsState(
            targetValue = if (isPressed) pressedScale else 1.0f,
            animationSpec = animationSpec,
            label = label
        )
    }
}

/**
 * Applies uniform press scaling in the GPU render layer (`graphicsLayer`)
 * to avoid layout invalidation during 120 FPS spring animations.
 */
fun Modifier.tactileScale(scale: Float): Modifier = graphicsLayer {
    scaleX = scale
    scaleY = scale
}

fun Modifier.tactileScale(scaleState: State<Float>): Modifier = graphicsLayer {
    val s = scaleState.value
    scaleX = s
    scaleY = s
}

fun Modifier.tactileScale(scaleProvider: () -> Float): Modifier = graphicsLayer {
    val s = scaleProvider()
    scaleX = s
    scaleY = s
}
