package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Preset 9: Retro Film / VHS (clean uppercase text only, no scanlines, REC chrome, RGB split, or jitter)
 */
@Composable
fun RetroFilmVhsRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 14f else 26f) * state.typographyScale

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 10.dp else 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = state.activeText.uppercase(),
            color = Color(0xFFF3FFF9),
            fontFamily = state.fontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = baseSp.sp,
            letterSpacing = (state.letterSpacingSp + 1.0f).sp,
            textAlign = TextAlign.Center,
            maxLines = 3
        )
    }
}
