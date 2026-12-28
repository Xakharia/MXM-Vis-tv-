package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Preset 6: 3D Typography
 * Perspective camera tilt with stacked extruded shadow layers and bass-driven depth punch.
 */
@Composable
fun Typography3DRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 16f else 34f) * state.typographyScale
    val rotX = sin(state.timeSec * 0.9f) * 14f * state.effectiveIntensity
    val rotY = cos(state.timeSec * 0.72f) * 18f * state.effectiveIntensity
    val depthSteps = if (state.compact) 4 else 6
    val stepPx = (if (state.compact) 1.6f else 3.2f) * (1f + state.reactiveBass * 0.55f) * state.effectiveIntensity
    val zoom = 1f + state.reactiveBeat * 0.06f * state.effectiveIntensity

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.graphicsLayer {
                cameraDistance = 14f * density
                rotationX = rotX
                rotationY = rotY
                scaleX = zoom
                scaleY = zoom
            }
        ) {
            for (d in depthSteps downTo 1) {
                val frac = d / depthSteps.toFloat()
                val layerColor = androidx.compose.ui.graphics.lerp(
                    state.primaryColor,
                    state.secondaryColor,
                    frac
                ).copy(alpha = (0.78f - frac * 0.55f).coerceIn(0.14f, 0.78f))
                Text(
                    text = state.activeText,
                    color = layerColor,
                    fontFamily = state.fontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = baseSp.sp,
                    letterSpacing = state.letterSpacingSp.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = (baseSp * 1.08f).sp,
                    maxLines = 3,
                    modifier = Modifier.offset(
                        x = (d * stepPx * 0.7f).dp,
                        y = (d * stepPx * 0.55f).dp
                    )
                )
            }
            Text(
                text = state.activeText,
                color = Color.White,
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Black,
                fontSize = baseSp.sp,
                letterSpacing = state.letterSpacingSp.sp,
                textAlign = TextAlign.Center,
                lineHeight = (baseSp * 1.08f).sp,
                maxLines = 3
            )
        }
    }
}
