package com.example.ui.lyrics.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

/**
 * Preset 2: Kinetic Cinema
 * Anamorphic letterbox framing with dramatic beat-cut scale, slide & condensed uppercase typography.
 */
@Composable
fun KineticCinemaRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val barHeight = if (state.compact) 12.dp else 44.dp
    val baseSp = (if (state.compact) 19f else 42f) * state.typographyScale
    val cutDir = if (state.lineIndex % 2 == 0) 1f else -1f
    val enterSlide = (1f - (state.lineProgress * 6f).coerceIn(0f, 1f)) * 46f * cutDir * state.effectiveIntensity
    val punchScale = 1f + state.reactiveBass * 0.08f * state.effectiveIntensity
    val microTilt = sin(state.timeSec * 1.1f) * 1.8f * state.effectiveIntensity

    Box(modifier = modifier.fillMaxSize()) {
        // Anamorphic letterbox bars
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(barHeight)
                .background(Color.Black)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(barHeight)
                .background(Color.Black)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (state.compact) 14.dp else 32.dp, vertical = barHeight + 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = state.activeText.uppercase(),
                style = TextStyle(
                    color = Color.White,
                    fontFamily = state.fontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = baseSp.sp,
                    letterSpacing = (state.letterSpacingSp + if (state.compact) 1.5f else 3.2f).sp,
                    textAlign = TextAlign.Center,
                    lineHeight = (baseSp * 1.04f).sp,
                    shadow = Shadow(
                        color = state.primaryColor.copy(alpha = 0.72f),
                        blurRadius = 22f * state.effectiveIntensity
                    )
                ),
                maxLines = 3,
                modifier = Modifier.graphicsLayer {
                    translationX = enterSlide
                    scaleX = punchScale
                    scaleY = punchScale
                    rotationZ = microTilt * cutDir * 0.5f
                }
            )

            // Theatrical accent rule
            Box(
                modifier = Modifier
                    .padding(top = if (state.compact) 6.dp else 14.dp)
                    .fillMaxWidth((0.28f + state.lineProgress * 0.44f).coerceIn(0.18f, 0.76f))
                    .height(if (state.compact) 2.dp else 3.dp)
                    .background(state.primaryColor)
            )
        }
    }
}
