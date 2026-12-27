package com.example.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * App-wide glass styling and menu/stage animation configuration driven by Settings.
 */
data class GlassStyleConfig(
    val enabled: Boolean = true,
    val opacity: Float = 0.65f,
    val animationsEnabled: Boolean = true
)

val LocalGlassStyleConfig = compositionLocalOf { GlassStyleConfig() }

/**
 * Shared spring specification for bouncy menus, dialogs, dropdowns, and sheets.
 */
fun <T> bouncyMenuSpring() = spring<T>(
    dampingRatio = 0.62f,
    stiffness = Spring.StiffnessMediumLow
)

fun menuEnterTransition(animationsEnabled: Boolean): EnterTransition {
    if (!animationsEnabled) return EnterTransition.None
    return fadeIn(tween(180, easing = FastOutSlowInEasing)) +
        scaleIn(initialScale = 0.88f, animationSpec = bouncyMenuSpring()) +
        slideInVertically(animationSpec = bouncyMenuSpring()) { it / 10 }
}

fun menuExitTransition(animationsEnabled: Boolean): ExitTransition {
    if (!animationsEnabled) return ExitTransition.None
    return fadeOut(tween(140, easing = FastOutSlowInEasing)) +
        scaleOut(targetScale = 0.92f, animationSpec = tween(140)) +
        slideOutVertically(animationSpec = tween(140)) { it / 14 }
}

fun tabFadeEnterTransition(animationsEnabled: Boolean, durationMs: Int = 220): EnterTransition {
    if (!animationsEnabled) return EnterTransition.None
    return fadeIn(animationSpec = tween(durationMs, easing = FastOutSlowInEasing))
}

fun tabFadeExitTransition(animationsEnabled: Boolean, durationMs: Int = 180): ExitTransition {
    if (!animationsEnabled) return ExitTransition.None
    return fadeOut(animationSpec = tween(durationMs, easing = FastOutSlowInEasing))
}

/**
 * Frosted glass container color derived from the active theme surface and user opacity slider.
 * Falls back cleanly to opaque [fallback] when Glass Effect is disabled.
 */
@Composable
fun glassContainerColor(
    fallback: Color = MaterialTheme.colorScheme.surface,
    alphaBoost: Float = 0f,
    tintAccent: Color? = null
): Color {
    val glass = LocalGlassStyleConfig.current
    if (!glass.enabled) return fallback
    val alpha = (glass.opacity.coerceIn(0.25f, 0.95f) * 0.72f + alphaBoost).coerceIn(0.18f, 0.92f)
    val base = if (tintAccent != null) {
        androidx.compose.ui.graphics.lerp(fallback, tintAccent, 0.10f)
    } else {
        fallback
    }
    return base.copy(alpha = alpha)
}

/**
 * Specular frosted-glass border brush (brighter top-left edge fading to subtle bottom-right rim).
 */
@Composable
fun glassBorderStroke(
    width: Dp = 1.dp,
    accent: Color? = null,
    selected: Boolean = false
): BorderStroke {
    val glass = LocalGlassStyleConfig.current
    if (!glass.enabled) {
        val c = if (selected && accent != null) accent.copy(alpha = 0.65f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        return BorderStroke(width, c)
    }
    val topAlpha = if (selected) 0.58f else (0.18f + glass.opacity * 0.16f).coerceIn(0.18f, 0.42f)
    val botAlpha = if (selected) 0.24f else 0.08f
    val topColor = (accent ?: Color.White).copy(alpha = topAlpha)
    val midColor = Color.White.copy(alpha = (topAlpha * 0.42f).coerceIn(0.06f, 0.28f))
    val botColor = (accent ?: Color.White).copy(alpha = botAlpha)
    return BorderStroke(
        width = width,
        brush = Brush.linearGradient(colors = listOf(topColor, midColor, botColor))
    )
}

/**
 * Applies a sleek frosted-glass translucent gradient surface + specular highlight border
 * directly to any card, panel, navigation bar, or menu container.
 */
fun Modifier.glassPanel(
    shape: Shape,
    baseColor: Color? = null,
    accentColor: Color? = null,
    alphaBoost: Float = 0f,
    borderWidth: Dp = 1.dp
): Modifier = composed {
    val glass = LocalGlassStyleConfig.current
    val resolvedBase = baseColor ?: MaterialTheme.colorScheme.surface
    if (!glass.enabled) {
        this
            .clip(shape)
            .background(resolvedBase, shape)
            .border(borderWidth, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), shape)
    } else {
        val strength = glass.opacity.coerceIn(0.25f, 0.95f)
        val baseAlpha = (strength * 0.68f + alphaBoost).coerceIn(0.18f, 0.90f)
        val sheenTop = (accentColor ?: Color.White).copy(alpha = if (accentColor != null) 0.16f else 0.13f)
        val sheenBot = Color.White.copy(alpha = 0.03f)
        val fillBrush = Brush.verticalGradient(
            colors = listOf(
                androidx.compose.ui.graphics.lerp(resolvedBase, sheenTop, 0.45f).copy(alpha = (baseAlpha + 0.06f).coerceAtMost(0.92f)),
                resolvedBase.copy(alpha = baseAlpha),
                androidx.compose.ui.graphics.lerp(resolvedBase, sheenBot, 0.30f).copy(alpha = (baseAlpha - 0.04f).coerceAtLeast(0.16f))
            )
        )
        val borderBrush = Brush.linearGradient(
            colors = listOf(
                (accentColor ?: Color.White).copy(alpha = (0.20f + strength * 0.18f).coerceIn(0.20f, 0.46f)),
                Color.White.copy(alpha = 0.12f),
                Color.White.copy(alpha = 0.06f)
            )
        )
        this
            .clip(shape)
            .background(fillBrush, shape)
            .border(borderWidth, borderBrush, shape)
    }
}

/**
 * Glass styling colors for Material 3 [androidx.compose.material3.OutlinedTextField] inputs.
 */
@Composable
fun glassTextFieldColors(): TextFieldColors {
    val glass = LocalGlassStyleConfig.current
    if (!glass.enabled) return OutlinedTextFieldDefaults.colors()
    val alpha = (glass.opacity.coerceIn(0.25f, 0.95f) * 0.46f).coerceIn(0.16f, 0.56f)
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surfaceVariant
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = surface.copy(alpha = (alpha + 0.12f).coerceAtMost(0.68f)),
        unfocusedContainerColor = surface.copy(alpha = alpha),
        disabledContainerColor = surface.copy(alpha = alpha * 0.5f),
        focusedBorderColor = primary.copy(alpha = 0.85f),
        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
        focusedLabelColor = primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = primary
    )
}

/**
 * One-shot bouncy spring pop entrance when a dialog, bottom sheet body, or dropdown appears.
 */
fun Modifier.bouncyPopOnEnter(
    initialScale: Float = 0.88f,
    initialOffsetYPx: Float = 18f,
    triggerKey: Any = Unit
): Modifier = composed {
    val glass = LocalGlassStyleConfig.current
    if (!glass.animationsEnabled) return@composed this
    val progress = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = bouncyMenuSpring()
        )
    }
    this.graphicsLayer {
        val p = progress.value
        val clampedAlpha = p.coerceIn(0f, 1f)
        alpha = clampedAlpha
        val s = initialScale + (1f - initialScale) * p
        scaleX = s
        scaleY = s
        translationY = initialOffsetYPx * (1f - p)
    }
}

/**
 * Wrapper around [AnimatedVisibility] with the app's bouncy spring pop for expandable menus/banners.
 */
@Composable
fun BouncyMenuVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit
) {
    val glass = LocalGlassStyleConfig.current
    AnimatedVisibility(
        visible = visible,
        enter = menuEnterTransition(glass.animationsEnabled),
        exit = menuExitTransition(glass.animationsEnabled),
        modifier = modifier,
        content = content
    )
}

/**
 * Smooth **fade + blur** transition container for lyric engine switches and lyric line changes.
 * On Android 12+ (API 31+), animates hardware RenderEffect blur radius smoothly alongside alpha.
 * On older API levels or when [allowHardwareBlur] is false (e.g., Slow TV), degrades cleanly to a
 * smooth opacity fade.
 */
@Composable
fun <S> FadeBlurAnimatedContent(
    targetState: S,
    modifier: Modifier = Modifier,
    allowHardwareBlur: Boolean = true,
    durationMs: Int = 280,
    maxBlurDp: Float = 10f,
    label: String = "fade_blur_content",
    contentKey: (targetState: S) -> Any? = { it },
    content: @Composable (targetState: S) -> Unit
) {
    val glass = LocalGlassStyleConfig.current
    val enabled = glass.animationsEnabled
    val canBlur = enabled && allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentKey = contentKey,
        transitionSpec = {
            if (!enabled) {
                ContentTransform(EnterTransition.None, ExitTransition.None)
            } else {
                fadeIn(tween(durationMs, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween((durationMs * 0.8f).toInt().coerceAtLeast(100), easing = FastOutSlowInEasing))
            }
        },
        label = label
    ) { state ->
        val isEntering = transition.targetState == state && transition.currentState != state
        val isExiting = transition.currentState == state && transition.targetState != state
        val blurTarget = if (canBlur && (isEntering || isExiting)) maxBlurDp.dp else 0.dp
        val animatedBlur by animateDpAsState(
            targetValue = blurTarget,
            animationSpec = tween(durationMillis = (durationMs * 0.85f).toInt().coerceAtLeast(100), easing = FastOutSlowInEasing),
            label = "${label}_blur"
        )
        val blurModifier = if (canBlur && animatedBlur > 0.25.dp) {
            Modifier.blur(radius = animatedBlur, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        } else {
            Modifier
        }
        Box(modifier = blurModifier) {
            content(state)
        }
    }
}

/**
 * Overlay that renders a smooth liquid radial **morph** pulse whenever [transitionKey] changes
 * (used for cross-engine switches such as GL <-> Depth <-> Video <-> Canvas and Canvas style changes).
 * Intra-OpenGL style switches use a dedicated GPU pixel-level liquid morph shader directly in
 * [com.example.ui.visualizer.UnifiedGlVisualizerSurface] without overlaying this veil.
 */
@Composable
fun VisualizerFadeTransitionOverlay(
    transitionKey: Any,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassStyleConfig.current
    val active = enabled && glass.animationsEnabled
    val morphProgress = remember { Animatable(1f) }
    var lastKey by remember { mutableStateOf<Any?>(null) }

    LaunchedEffect(transitionKey, active) {
        if (!active) {
            morphProgress.snapTo(1f)
            lastKey = transitionKey
            return@LaunchedEffect
        }
        if (lastKey == null) {
            lastKey = transitionKey
            return@LaunchedEffect
        }
        if (lastKey != transitionKey) {
            lastKey = transitionKey
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
            )
        }
    }

    val p = morphProgress.value
    if (p < 0.995f) {
        val accent = MaterialTheme.colorScheme.primary
        val veilAlpha = (1f - p) * (1f - p) * 0.62f
        val ringAlpha = kotlin.math.sin(p * Math.PI.toFloat()).coerceIn(0f, 1f) * 0.28f
        Box(
            modifier = modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 0.94f + 0.06f * p
                    scaleX = s
                    scaleY = s
                }
                .background(
                    Brush.radialGradient(
                        0.0f to accent.copy(alpha = ringAlpha * 0.45f),
                        (0.20f + p * 0.72f).coerceIn(0.05f, 0.95f) to accent.copy(alpha = ringAlpha),
                        1.0f to Color.Black.copy(alpha = veilAlpha)
                    )
                )
        )
    }
}

