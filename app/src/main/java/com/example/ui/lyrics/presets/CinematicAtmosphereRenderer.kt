package com.example.ui.lyrics.presets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Preset 3: Cinematic Atmosphere
 * Soft drifting mist halos, floating breathing typography, and ethereal focus depth.
 */
@Composable
fun CinematicAtmosphereRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 15f else 28f) * state.typographyScale
    val subSp = (if (state.compact) 10f else 17f) * state.typographyScale
    val driftY = sin(state.timeSec * 0.9f) * (if (state.compact) 4f else 12f) * state.effectiveIntensity
    val breathScale = 1f + 0.03f * sin(state.timeSec * 0.7f) + state.reactiveEnergy * 0.04f

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * (0.5f + 0.16f * sin(state.timeSec * 0.4f))
            val cy = h * (0.48f + 0.12f * cos(state.timeSec * 0.35f))
            val r = maxOf(w, h) * (0.46f + state.reactiveEnergy * 0.12f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        state.primaryColor.copy(alpha = 0.24f),
                        state.secondaryColor.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = r.coerceAtLeast(10f)
                ),
                center = Offset(cx, cy),
                radius = r.coerceAtLeast(10f)
            )
            // Soft horizontal mist ribbon
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.045f + state.reactiveEnergy * 0.03f),
                        Color.Transparent
                    ),
                    startY = h * 0.32f,
                    endY = h * 0.68f
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (state.compact) 12.dp else 36.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.prevLine != null && !state.compact) {
                Text(
                    text = state.prevLine.text,
                    color = Color.White.copy(alpha = 0.24f),
                    fontFamily = state.fontFamily,
                    fontSize = subSp.sp,
                    letterSpacing = (state.letterSpacingSp + 1.2f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 18.dp)
                )
            }
            Text(
                text = state.activeText,
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.96f),
                    fontFamily = state.fontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = baseSp.sp,
                    letterSpacing = (state.letterSpacingSp + if (state.compact) 0.8f else 2.2f).sp,
                    lineHeight = (baseSp * 1.28f).sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(
                        color = state.primaryColor.copy(alpha = 0.65f),
                        blurRadius = 28f * state.effectiveIntensity
                    )
                ),
                maxLines = 3,
                modifier = Modifier.graphicsLayer {
                    translationY = driftY
                    scaleX = breathScale
                    scaleY = breathScale
                }
            )
            if (state.nextLine != null && !state.compact) {
                Text(
                    text = state.nextLine.text,
                    color = Color.White.copy(alpha = 0.30f),
                    fontFamily = state.fontFamily,
                    fontSize = subSp.sp,
                    letterSpacing = (state.letterSpacingSp + 1.0f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 18.dp)
                )
            }
        }
    }
}
