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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

/**
 * Preset 5: Waveform Lyrics
 * Live oscilloscope ribbon behind and beneath typography driving vertical reactive motion.
 */
@Composable
fun WaveformLyricsRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 15f else 28f) * state.typographyScale
    val bounceY = sin(state.timeSec * 3.8f) * state.reactiveMid * (if (state.compact) 5f else 14f) * state.effectiveIntensity

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerY = h * 0.56f
            val amp = h * (if (state.compact) 0.16f else 0.18f) * state.effectiveIntensity * (0.35f + state.reactiveEnergy * 0.9f)
            val samples = state.frame.waveform
            val path = Path()
            val echoPath = Path()
            val steps = 48
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                val x = t * w
                val raw = if (state.audioReactive && samples.isNotEmpty()) {
                    val idx = ((t * (samples.size - 1)).toInt()).coerceIn(0, samples.lastIndex)
                    samples[idx]
                } else {
                    sin(t * 10f + state.timeSec * 3.2f) * 0.35f
                }
                val env = sin(t * kotlin.math.PI.toFloat())
                val y = centerY + raw * amp * env
                val ey = centerY - raw * amp * env * 0.55f
                if (i == 0) {
                    path.moveTo(x, y)
                    echoPath.moveTo(x, ey)
                } else {
                    path.lineTo(x, y)
                    echoPath.lineTo(x, ey)
                }
            }
            drawPath(
                path = echoPath,
                color = state.secondaryColor.copy(alpha = 0.42f),
                style = Stroke(width = if (state.compact) 2f else 3f, cap = StrokeCap.Round)
            )
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(listOf(state.primaryColor, state.secondaryColor, state.primaryColor)),
                style = Stroke(width = if (state.compact) 2.5f else 4.5f, cap = StrokeCap.Round)
            )
            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(0f, centerY),
                end = Offset(w, centerY),
                strokeWidth = 1f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (state.compact) 12.dp else 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = state.activeText,
                style = TextStyle(
                    color = Color.White,
                    fontFamily = state.fontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = baseSp.sp,
                    letterSpacing = state.letterSpacingSp.sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(state.primaryColor.copy(alpha = 0.78f), blurRadius = 20f)
                ),
                maxLines = 3,
                modifier = Modifier.graphicsLayer {
                    translationY = bounceY - (if (state.compact) 8f else 18f)
                }
            )
        }
    }
}
