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
 * Preset 2: Kinetic Cinema (clean uppercase text only, no letterbox bars, shadows, or motion effects)
 */
@Composable
fun KineticCinemaRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 18f else 38f) * state.typographyScale

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 20.dp),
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
                letterSpacing = (state.letterSpacingSp + if (state.compact) 1.0f else 2.2f).sp,
                textAlign = TextAlign.Center,
                lineHeight = (baseSp * 1.08f).sp
            ),
            maxLines = 3
        )
    }
}
