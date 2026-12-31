package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
 * Preset 3: Cinematic Atmosphere (clean centered typography only, no halos, mist, shadows, or drift)
 */
@Composable
fun CinematicAtmosphereRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 15f else 28f) * state.typographyScale
    val subSp = (if (state.compact) 10f else 17f) * state.typographyScale

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state.prevLine != null && !state.compact) {
            Text(
                text = state.prevLine.text,
                color = Color.White.copy(alpha = 0.30f),
                fontFamily = state.fontFamily,
                fontSize = subSp.sp,
                letterSpacing = (state.letterSpacingSp + 1.0f).sp,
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
                letterSpacing = (state.letterSpacingSp + if (state.compact) 0.6f else 1.8f).sp,
                lineHeight = (baseSp * 1.28f).sp,
                textAlign = TextAlign.Center
            ),
            maxLines = 3
        )
        if (state.nextLine != null && !state.compact) {
            Text(
                text = state.nextLine.text,
                color = Color.White.copy(alpha = 0.36f),
                fontFamily = state.fontFamily,
                fontSize = subSp.sp,
                letterSpacing = (state.letterSpacingSp + 0.8f).sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(top = 18.dp)
            )
        }
    }
}
