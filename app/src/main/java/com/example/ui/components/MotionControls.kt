package com.example.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Material 3 [Switch] with a spring-driven horizontal-stretch / vertical-squash
 * feedback pulse on press and state toggle. Preserves standard 48.dp touch target,
 * accessibility semantics, and any testTag supplied via [modifier].
 */
@Composable
fun SquashSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null
) {
    val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val isPressed by resolvedInteraction.collectIsPressedAsState()
    val squash = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (!enabled) return@LaunchedEffect
        if (isPressed) {
            squash.animateTo(
                targetValue = 0.85f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessHigh
                )
            )
        } else if (initialized) {
            squash.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    LaunchedEffect(checked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (!enabled) return@LaunchedEffect
        squash.snapTo(1f)
        squash.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        thumbContent = thumbContent,
        enabled = enabled,
        colors = colors,
        interactionSource = resolvedInteraction,
        modifier = modifier.graphicsLayer {
            val s = squash.value
            scaleX = 1f + 0.14f * s
            scaleY = 1f - 0.14f * s
        }
    )
}

/**
 * Material 3 [FilterChip] with a subtle spring squash-and-stretch impulse on press
 * and selection toggle, intended for multi-row FlowRow / LazyRow chip groups where
 * a single-row gliding pill bar does not fit cleanly.
 */
@Composable
fun SquashFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(enabled, selected),
    interactionSource: MutableInteractionSource? = null
) {
    val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val isPressed by resolvedInteraction.collectIsPressedAsState()
    val squash = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (!enabled) return@LaunchedEffect
        if (isPressed) {
            squash.animateTo(
                targetValue = 0.75f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessHigh
                )
            )
        } else if (initialized) {
            squash.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    LaunchedEffect(selected) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (!enabled) return@LaunchedEffect
        squash.snapTo(1f)
        squash.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val glass = LocalGlassStyleConfig.current
    val resolvedColors = if (glass.enabled && colors == FilterChipDefaults.filterChipColors()) {
        val alpha = (glass.opacity.coerceIn(0.25f, 0.95f) * 0.45f).coerceIn(0.16f, 0.50f)
        FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha),
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = (alpha + 0.14f).coerceAtMost(0.45f))
        )
    } else colors
    val resolvedBorder = if (glass.enabled && border == FilterChipDefaults.filterChipBorder(enabled, selected)) {
        glassBorderStroke(width = 1.dp, accent = if (selected) MaterialTheme.colorScheme.primary else null, selected = selected)
    } else border

    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = resolvedColors,
        border = resolvedBorder,
        interactionSource = resolvedInteraction,
        modifier = modifier.graphicsLayer {
            val s = squash.value
            scaleX = 1f + 0.07f * s
            scaleY = 1f - 0.09f * s
        }
    )
}

/**
 * Single-row segmented pill selector with a single spring-animated gliding active pill.
 * Supports optional leading icons (e.g. color swatches) and preserves per-item testTags
 * and a 48.dp minimum touch target height.
 */
@Composable
fun <T> GlidingPillTabBar(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable (T, Boolean) -> Unit)? = null,
    itemTestTag: ((T) -> String)? = null,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    trackBorderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
    indicatorColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
    indicatorBorderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
    selectedContentColor: Color = MaterialTheme.colorScheme.primary,
    unselectedContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (items.isEmpty()) return
    val selectedIndex = items.indexOf(selected).coerceAtLeast(0)
    val outerShape = RoundedCornerShape(14.dp)
    val pillShape = RoundedCornerShape(10.dp)
    val trackPadding = 4.dp

    // Subtle stretch pulse on the gliding pill whenever selection changes
    val glideSquash = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        glideSquash.snapTo(1f)
        glideSquash.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val glass = LocalGlassStyleConfig.current
    val effectiveTrackColor = if (glass.enabled) {
        trackColor.copy(alpha = (glass.opacity.coerceIn(0.25f, 0.95f) * 0.46f).coerceIn(0.16f, 0.52f))
    } else trackColor
    val effectiveTrackBorder = if (glass.enabled) {
        Color.White.copy(alpha = (0.14f + glass.opacity * 0.14f).coerceIn(0.14f, 0.34f))
    } else trackBorderColor
    val effectiveIndicatorColor = if (glass.enabled) {
        indicatorColor.copy(alpha = (indicatorColor.alpha + 0.08f).coerceAtMost(0.42f))
    } else indicatorColor

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(outerShape)
            .background(effectiveTrackColor, outerShape)
            .border(1.dp, effectiveTrackBorder, outerShape)
            .padding(trackPadding)
    ) {
        val segmentWidth = maxWidth / items.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = if (glass.animationsEnabled) {
                spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMediumLow
                )
            } else {
                tween(durationMillis = 0)
            },
            label = "pill_glide_offset"
        )

        // Single gliding active pill indicator
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    val s = glideSquash.value
                    scaleX = 1f + 0.06f * s
                    scaleY = 1f - 0.08f * s
                }
                .clip(pillShape)
                .background(effectiveIndicatorColor, pillShape)
                .border(1.dp, indicatorBorderColor, pillShape)
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                val interaction = remember { MutableInteractionSource() }
                val isPressed by interaction.collectIsPressedAsState()
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) selectedContentColor else unselectedContentColor,
                    animationSpec = tween(durationMillis = 180),
                    label = "pill_tab_color"
                )
                val pressScale by remember { Animatable(0f) }.let { anim ->
                    LaunchedEffect(isPressed) {
                        anim.animateTo(
                            targetValue = if (isPressed && enabled) 1f else 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessHigh
                            )
                        )
                    }
                    anim.asState()
                }

                val itemTagModifier = itemTestTag?.invoke(item)?.let { Modifier.testTag(it) } ?: Modifier

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .semantics {
                            role = Role.Tab
                            this.selected = isSelected
                        }
                        .clickable(
                            enabled = enabled,
                            interactionSource = interaction,
                            indication = ripple(bounded = true)
                        ) { onSelect(item) }
                        .then(itemTagModifier)
                        .graphicsLayer {
                            val p = pressScale
                            scaleX = 1f + 0.04f * p
                            scaleY = 1f - 0.08f * p
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (leadingIcon != null) {
                            leadingIcon(item, isSelected)
                        }
                        Text(
                            text = label(item),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact single-line slider row: `[Label (+ optional trailing icon)]  [===Slider===]  [Value]`.
 * Keeps the interactive [Slider] at its accessible 48.dp minimum touch target height while
 * cutting vertical menu height nearly in half compared to stacked label-above-slider layouts.
 */
@Composable
fun CompactSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    sliderModifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    labelWeight: Float = 0.36f,
    sliderWeight: Float = 0.48f,
    valueWidth: androidx.compose.ui.unit.Dp = 50.dp,
    labelColor: Color = Color.Unspecified,
    valueColor: Color = MaterialTheme.colorScheme.primary,
    infoAction: (@Composable () -> Unit)? = null,
    valueTestTag: String? = null
) {
    val resolvedLabelColor = if (labelColor == Color.Unspecified) {
        if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    } else labelColor

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.weight(labelWeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = resolvedLabelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            infoAction?.invoke()
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier
                .weight(sliderWeight)
                .then(sliderModifier)
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) valueColor else valueColor.copy(alpha = 0.45f),
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier
                .width(valueWidth)
                .then(if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier)
        )
    }
}

/**
 * Smoothly blurs unfocused background menus/screens on Android 12+ (API 31+) using
 * hardware-accelerated RenderEffect blur. On Android 11 and below (or when [allowHardwareBlur]
 * is false, e.g. on slow TV hardware profiles), this is a no-op so callers can pair it with
 * [UnfocusedDimScrim] for a graceful dim fallback without hurting performance.
 */
@Composable
fun Modifier.unfocusedMenuBlur(
    active: Boolean,
    enabled: Boolean,
    blurDp: Float,
    allowHardwareBlur: Boolean = true
): Modifier {
    val targetDp = if (active && enabled && allowHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        blurDp.coerceIn(0f, 20f).dp
    } else {
        0.dp
    }
    val animatedRadius by animateDpAsState(
        targetValue = targetDp,
        animationSpec = tween(durationMillis = 220),
        label = "unfocused_menu_blur_radius"
    )
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && animatedRadius > 0.2.dp) {
        this.blur(radius = animatedRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
    } else {
        this
    }
}

/**
 * Subtle translucent scrim placed between an unfocused background screen/stage and a focused
 * modal, panel, or dialog. Provides extra depth alongside [unfocusedMenuBlur] on Android 12+
 * and acts as the primary focus cue on Android 11 and older or low-end TV profiles.
 */
@Composable
fun UnfocusedDimScrim(
    active: Boolean,
    enabled: Boolean,
    blurDp: Float,
    modifier: Modifier = Modifier,
    hardwareBlurActive: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
) {
    val strength = (blurDp.coerceIn(0f, 20f) / 20f)
    val maxAlpha = if (hardwareBlurActive) 0.20f else 0.38f
    val targetAlpha = if (active && enabled && strength > 0.01f) {
        (0.08f + strength * maxAlpha).coerceIn(0f, 0.45f)
    } else {
        0f
    }
    val scrimColor by animateColorAsState(
        targetValue = Color.Black.copy(alpha = targetAlpha),
        animationSpec = tween(durationMillis = 220),
        label = "unfocused_dim_scrim"
    )
    if (scrimColor.alpha > 0.005f) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(scrimColor)
        )
    }
}


