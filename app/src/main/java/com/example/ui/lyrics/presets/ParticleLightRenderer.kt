package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Preset 8: Particle & Light (clean centered text only, no halo, light rays, particles, or shadows)
 */
@Composable
fun ParticleLightRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 15f else 30f) * state.typographyScale

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 20.dp),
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
                textAlign = TextAlign.Center
            ),
            maxLines = 3
        )
    }
}
