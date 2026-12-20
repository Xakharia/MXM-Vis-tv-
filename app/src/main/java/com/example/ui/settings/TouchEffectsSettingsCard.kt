package com.example.ui.touch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.model.TouchEffectConfig
import com.example.model.TouchEffectIntensity
import com.example.model.TouchEffectType
import com.example.model.VisualizerConfig
import com.example.model.toTouchEffectConfig
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashSwitch
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

/**
 * Dedicated Settings section for configuring the Global Touch Impact Effects System
 * with live miniature effect cards, an interactive tap-to-test preview pad, enable toggle,
 * intensity gliding pill bar, size slider, and preview trigger button.
 */
@Composable
fun TouchEffectsSettingsCard(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val touchConfig = config.toTouchEffectConfig()
    val reducedMotion = remember(context) { isDeviceReducedMotionEnabled(context) }

    // Dedicated preview pad state so preview bursts play crisp & centered immediately
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var previewNextId by remember { mutableLongStateOf(1L) }
    val previewImpacts = remember { mutableStateListOf<TouchImpactInstance>() }
    val previewTickNanos = remember { mutableLongStateOf(System.nanoTime()) }

    fun firePreviewBurst(at: Offset? = null, overrideConfig: TouchEffectConfig = touchConfig) {
        if (previewSize.width <= 0 || previewSize.height <= 0) return
        val target = at ?: Offset(previewSize.width * 0.5f, previewSize.height * 0.52f)
        val now = System.nanoTime()
        val burst = TouchImpactEngine.createImpact(
            id = previewNextId++,
            xPx = target.x,
            yPx = target.y,
            config = overrideConfig,
            startNanos = now,
            reducedMotion = false // Explicit preview button shows what the user selected
        ) ?: return
        val alive = TouchImpactEngine.pruneExpired(previewImpacts, now, 6)
        previewImpacts.clear()
        previewImpacts.addAll(alive)
        previewImpacts.add(burst)
        previewTickNanos.longValue = now
    }

    LaunchedEffect(previewImpacts.isNotEmpty()) {
        if (!previewImpacts.isNotEmpty()) return@LaunchedEffect
        while (previewImpacts.isNotEmpty()) {
            val now = withFrameNanos { System.nanoTime() }
            val alive = TouchImpactEngine.pruneExpired(previewImpacts, now, 6)
            if (alive.size != previewImpacts.size) {
                previewImpacts.clear()
                previewImpacts.addAll(alive)
            }
            previewTickNanos.longValue = now
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("touch_effects_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + Enable/Disable Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "Touch Effects",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Touch Effects",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = touchConfig.effectType.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }
                SquashSwitch(
                    checked = touchConfig.enabled,
                    onCheckedChange = { enabled ->
                        onUpdateConfig { it.copy(touchEffectsEnabled = enabled) }
                        if (enabled && touchConfig.effectType != TouchEffectType.NONE) {
                            firePreviewBurst(overrideConfig = touchConfig.copy(enabled = true))
                        }
                    },
                    modifier = Modifier.testTag("touch_effects_enable_switch")
                )
            }

            if (reducedMotion) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "Reduced motion is enabled on your device. Global touch animations are paused automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // Live Interactive Preview Stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF131B29),
                                Color(0xFF070A11)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .onSizeChanged { previewSize = it }
                    .testTag("touch_effects_preview_box"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (touchConfig.isActive) {
                        "Tap anywhere or press Preview to test ${touchConfig.effectType.label}"
                    } else {
                        "Touch effects disabled"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = if (touchConfig.isActive) 0.52f else 0.35f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val now = previewTickNanos.longValue
                    for (i in 0 until previewImpacts.size) {
                        val imp = previewImpacts[i]
                        val p = TouchImpactEngine.progressAt(imp, now)
                        if (p in 0f..1f) drawTouchImpact(imp, p)
                    }
                }
            }

            // Effect Selection Cards with Live Miniature Previews
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(TouchEffectType.entries) { type ->
                    TouchEffectOptionCard(
                        type = type,
                        selected = touchConfig.effectType == type,
                        enabled = touchConfig.enabled || type == TouchEffectType.NONE,
                        intensity = touchConfig.intensity,
                        onSelect = {
                            onUpdateConfig {
                                it.copy(
                                    touchEffectType = type,
                                    touchEffectsEnabled = if (type == TouchEffectType.NONE) it.touchEffectsEnabled else true
                                )
                            }
                            if (type != TouchEffectType.NONE) {
                                firePreviewBurst(
                                    overrideConfig = touchConfig.copy(enabled = true, effectType = type)
                                )
                            }
                        }
                    )
                }
            }

            // Intensity & Size controls (active whenever an effect is selected and enabled)
            val controlsActive = touchConfig.isActive
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (controlsActive) 1f else 0.45f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Intensity",
                        style = MaterialTheme.typography.labelLarge
                    )
                    GlidingPillTabBar(
                        items = TouchEffectIntensity.entries,
                        selected = touchConfig.intensity,
                        enabled = controlsActive,
                        onSelect = { intensity ->
                            onUpdateConfig { it.copy(touchEffectIntensity = intensity) }
                            if (controlsActive) {
                                firePreviewBurst(overrideConfig = touchConfig.copy(intensity = intensity))
                            }
                        },
                        label = { it.label },
                        itemTestTag = { "touch_effect_intensity_${it.name}" }
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    val sizePct = (touchConfig.clampedSizeScale * 100f).roundToInt()
                    val approxDp = touchConfig.effectiveRadiusDp.roundToInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Animation Size",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = if (controlsActive) "$sizePct% (~$approxDp dp)" else "$sizePct%",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Slider(
                            value = touchConfig.clampedSizeScale,
                            enabled = controlsActive,
                            onValueChange = { v ->
                                onUpdateConfig {
                                    it.copy(
                                        touchEffectSize = v.coerceIn(
                                            TouchEffectConfig.MIN_TOUCH_EFFECT_SIZE,
                                            TouchEffectConfig.MAX_TOUCH_EFFECT_SIZE
                                        )
                                    )
                                }
                            },
                            onValueChangeFinished = {
                                if (controlsActive) firePreviewBurst()
                            },
                            valueRange = TouchEffectConfig.MIN_TOUCH_EFFECT_SIZE..TouchEffectConfig.MAX_TOUCH_EFFECT_SIZE,
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .testTag("touch_effect_size_slider")
                        )
                    }
                }
            }

            // Explicit Preview Button
            FilledTonalButton(
                onClick = { firePreviewBurst() },
                enabled = controlsActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("touch_effects_preview_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Preview touch effect",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Preview ${touchConfig.effectType.label}")
            }
        }
    }
}

@Composable
private fun TouchEffectOptionCard(
    type: TouchEffectType,
    selected: Boolean,
    enabled: Boolean,
    intensity: TouchEffectIntensity,
    onSelect: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val squash = remember { Animatable(0f) }

    LaunchedEffect(isPressed) {
        squash.animateTo(
            targetValue = if (isPressed) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        animationSpec = tween(180),
        label = "touch_option_border"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
        animationSpec = tween(180),
        label = "touch_option_bg"
    )

    // Precompute deterministic static/looping geometry per card (zero per-frame allocations)
    val sampleImpact = remember(type, intensity) {
        if (type == TouchEffectType.NONE) null
        else TouchImpactEngine.createImpact(
            id = 100L + type.ordinal,
            xPx = 0f,
            yPx = 0f,
            config = TouchEffectConfig(
                enabled = true,
                effectType = type,
                intensity = intensity,
                sizeScale = 0.85f
            ),
            startNanos = 0L,
            reducedMotion = false,
            seedOverride = 42L + type.ordinal * 997L
        )?.copy(radiusDp = 16f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(88.dp)
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                val s = squash.value
                scaleX = 1f + 0.06f * s
                scaleY = 1f - 0.08f * s
            }
            .clip(RoundedCornerShape(14.dp))
            .alpha(if (enabled) 1f else 0.55f)
            .semantics { contentDescription = "${type.label} touch effect" }
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onSelect
            )
            .testTag("touch_effect_option_${type.name}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0A101A)),
                contentAlignment = Alignment.Center
            ) {
                if (type == TouchEffectType.NONE || sampleImpact == null) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    // Only animate miniature emblem gently on the selected card to keep idle GPU ultra-light
                    val phase = remember(selected, type) { Animatable(0.32f) }
                    LaunchedEffect(selected, type) {
                        if (!selected) {
                            phase.snapTo(0.30f)
                            return@LaunchedEffect
                        }
                        while (true) {
                            phase.snapTo(0f)
                            phase.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 1200)
                            )
                        }
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val centered = sampleImpact.copy(
                            xPx = size.width * 0.5f,
                            yPx = size.height * (if (type == TouchEffectType.FIRE) 0.62f else 0.5f)
                        )
                        drawTouchImpact(centered, phase.value)
                    }
                }
            }

            Text(
                text = if (type == TouchEffectType.ELECTRIC_SPARK) "Spark" else type.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
