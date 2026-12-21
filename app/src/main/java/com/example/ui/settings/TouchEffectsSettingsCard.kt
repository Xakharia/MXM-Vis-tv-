package com.example.ui.touch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.model.TouchEffectConfig
import com.example.model.TouchEffectIntensity
import com.example.model.TouchEffectType
import com.example.model.VisualizerConfig
import com.example.model.toTouchEffectConfig
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashSwitch
import kotlin.math.roundToInt

/**
 * Compact Settings card for the Electric Spark touch effect with an interactive
 * tap-and-hold preview pad (grows sparks up to 3x while held), enable toggle,
 * intensity pills, and single-line base size slider.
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

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var previewNextId by remember { mutableLongStateOf(1L) }
    val previewImpacts = remember { mutableStateListOf<TouchImpactInstance>() }
    val previewTickNanos = remember { mutableLongStateOf(System.nanoTime()) }
    var heldPreviewId by remember { mutableStateOf<Long?>(null) }
    var heldPreviewPos by remember { mutableStateOf(Offset.Zero) }

    fun firePreviewBurst(at: Offset? = null, hold: Boolean = false) {
        if (previewSize.width <= 0 || previewSize.height <= 0) return
        val target = at ?: Offset(previewSize.width * 0.5f, previewSize.height * 0.52f)
        val now = System.nanoTime()
        val id = previewNextId++
        val burst = TouchImpactEngine.createImpact(
            id = id,
            xPx = target.x,
            yPx = target.y,
            config = touchConfig.copy(enabled = true, effectType = TouchEffectType.ELECTRIC_SPARK),
            startNanos = now,
            reducedMotion = false,
            isDragTrail = false,
            isHeld = hold
        ) ?: return
        if (hold) {
            heldPreviewId = id
            heldPreviewPos = target
        }
        val pruned = TouchImpactEngine.pruneExpired(previewImpacts, now, 6)
        previewImpacts.clear()
        previewImpacts.addAll(pruned)
        previewImpacts.add(burst)
        previewTickNanos.longValue = now
    }

    LaunchedEffect(previewImpacts.isNotEmpty()) {
        if (!previewImpacts.isNotEmpty()) return@LaunchedEffect
        while (previewImpacts.isNotEmpty()) {
            val now = withFrameNanos { System.nanoTime() }
            previewTickNanos.longValue = now
            val hId = heldPreviewId
            if (hId != null) {
                val idx = previewImpacts.indexOfFirst { it.id == hId }
                if (idx >= 0) {
                    previewImpacts[idx] = TouchImpactEngine.updateHeldSpark(
                        previewImpacts[idx],
                        heldPreviewPos.x,
                        heldPreviewPos.y,
                        now
                    )
                }
            }
            val alive = TouchImpactEngine.pruneExpired(previewImpacts, now, 8)
            if (alive.size != previewImpacts.size) {
                previewImpacts.clear()
                previewImpacts.addAll(alive)
            }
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row + Enable/Disable toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "Electric Spark",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Touch Spark Effect",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Hold anywhere to grow sparks up to 3x",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                SquashSwitch(
                    checked = touchConfig.isActive,
                    onCheckedChange = { enabled ->
                        onUpdateConfig {
                            it.copy(
                                touchEffectsEnabled = enabled,
                                touchEffectType = TouchEffectType.ELECTRIC_SPARK
                            )
                        }
                        if (enabled) firePreviewBurst()
                    },
                    modifier = Modifier.testTag("touch_effects_enabled_switch")
                )
            }

            if (reducedMotion) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "System Reduced Motion is enabled — live sparks are paused.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Live tap-and-hold preview pad
            val padShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(padShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0A0F1A), Color(0xFF05070D))
                        )
                    )
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.42f), padShape)
                    .onSizeChanged { previewSize = it }
                    .pointerInput(touchConfig) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                for (c in ev.changes) {
                                    if (c.pressed && !c.previousPressed) {
                                        firePreviewBurst(c.position, hold = true)
                                    } else if (c.pressed && c.previousPressed && heldPreviewId != null) {
                                        heldPreviewPos = c.position
                                    } else if (!c.pressed && heldPreviewId != null) {
                                        val now = System.nanoTime()
                                        val hId = heldPreviewId
                                        heldPreviewId = null
                                        val idx = previewImpacts.indexOfFirst { it.id == hId }
                                        if (idx >= 0) {
                                            previewImpacts[idx] = TouchImpactEngine.releaseHeldSpark(previewImpacts[idx], now)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .testTag("touch_effect_preview_pad")
            ) {
                if (previewImpacts.isEmpty()) {
                    Text(
                        text = if (touchConfig.isActive) "Tap or hold here to grow spark (up to 3x)" else "Touch spark is off",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.56f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 16.dp)
                    )
                }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val now = previewTickNanos.longValue
                    for (i in 0 until previewImpacts.size) {
                        val impact = previewImpacts[i]
                        val p = TouchImpactEngine.progressAt(impact, now)
                        if (p in 0f..1f) drawTouchImpact(impact, p)
                    }
                }
            }

            // Intensity pills
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (touchConfig.isActive) 1f else 0.5f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Spark Intensity",
                    style = MaterialTheme.typography.labelMedium
                )
                GlidingPillTabBar(
                    items = TouchEffectIntensity.entries,
                    selected = touchConfig.intensity,
                    enabled = touchConfig.isActive,
                    onSelect = { level ->
                        onUpdateConfig {
                            it.copy(
                                touchEffectIntensity = level,
                                touchEffectType = TouchEffectType.ELECTRIC_SPARK
                            )
                        }
                        firePreviewBurst()
                    },
                    label = { it.label },
                    itemTestTag = { "touch_effect_intensity_${it.name}" }
                )
            }

            // Single-line compact Size slider
            CompactSliderRow(
                label = "Base Size",
                value = touchConfig.clampedSizeScale,
                valueRange = TouchEffectConfig.MIN_TOUCH_EFFECT_SIZE..TouchEffectConfig.MAX_TOUCH_EFFECT_SIZE,
                valueText = "${(touchConfig.clampedSizeScale * 100f).roundToInt()}%",
                enabled = touchConfig.isActive,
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
                sliderModifier = Modifier.testTag("touch_effect_size_slider")
            )

            FilledTonalButton(
                onClick = { firePreviewBurst() },
                enabled = touchConfig.isActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("touch_effect_preview_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Preview spark",
                    modifier = Modifier.size(18.dp)
                )
                Text("  Preview Spark")
            }
        }
    }
}
