package com.example.ui.lyrics.presets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Preset 8: Particle & Light
 * Radial light rays and deterministic beat-reactive glowing particles bursting behind lyrics.
 */
@Composable
fun ParticleLightRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 15f else 30f) * state.typographyScale
    val particleCount = if (state.compact) 16 else 36
    val pulse = 1f + state.reactiveBeat * 0.08f * state.effectiveIntensity

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val maxR = minOf(w, h) * 0.65f

            // Volumetric center halo
            val haloR = (maxR * (0.45f + state.reactiveEnergy * 0.35f)).coerceAtLeast(10f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        state.primaryColor.copy(alpha = 0.28f + state.reactiveBeat * 0.14f),
                        state.secondaryColor.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = haloR
                ),
                radius = haloR,
                center = Offset(cx, cy)
            )

            // Rotating light rays
            val rayCount = if (state.compact) 6 else 10
            for (r in 0 until rayCount) {
                val angle = state.timeSec * 0.18f + (r * 2f * PI.toFloat() / rayCount)
                val endX = cx + cos(angle) * maxR
                val endY = cy + sin(angle) * maxR
                drawLine(
                    brush = Brush.linearGradient(
                        listOf(state.primaryColor.copy(alpha = 0.22f), Color.Transparent),
                        start = Offset(cx, cy),
                        end = Offset(endX, endY)
                    ),
                    start = Offset(cx, cy),
                    end = Offset(endX, endY),
                    strokeWidth = if (state.compact) 1.5f else 2.5f
                )
            }

            // Deterministic floating particle sparks
            for (i in 0 until particleCount) {
                val seed = i * 1.6180339f
                val life = ((state.timeSec * (0.28f + (i % 5) * 0.08f) + seed) % 1f)
                val angle = seed * 6.283f + sin(state.timeSec * 0.5f + i) * 0.25f
                val dist = life * maxR * (0.72f + state.reactiveBass * 0.4f) * state.effectiveIntensity
                val px = cx + cos(angle) * dist
                val py = cy + sin(angle) * dist
                val alpha = (1f - life) * (0.55f + state.reactiveEnergy * 0.35f).coerceIn(0f, 0.95f)
                val radius = ((if (state.compact) 1.6f else 3.2f) + (i % 3) * 1.1f) * (1f - life * 0.5f)
                val col = if (i % 2 == 0) state.primaryColor else state.secondaryColor
                drawCircle(
                    color = col.copy(alpha = alpha),
                    radius = radius.coerceAtLeast(1f),
                    center = Offset(px, py)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (state.compact) 12.dp else 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = state.activeText,
                style = TextStyle(
                    color = Color.White,
                    fontFamily = state.fontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = baseSp.sp,
                    letterSpacing = state.letterSpacingSp.sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(
                        color = state.primaryColor.copy(alpha = 0.85f),
                        blurRadius = 26f * state.effectiveIntensity
                    )
                ),
                maxLines = 3,
                modifier = Modifier.graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                }
            )
        }
    }
}
