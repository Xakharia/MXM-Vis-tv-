package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Preset 7: Editorial / Magazine (clean italic pull-quote typography only, no rules or backgrounds)
 */
@Composable
fun EditorialMagazineRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val ink = Color(0xFFF6F1E7)
    val baseSp = (if (state.compact) 14f else 28f) * state.typographyScale

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 20.dp, vertical = if (state.compact) 8.dp else 24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(if (state.compact) 4.dp else 12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "“${state.activeText}”",
                color = ink,
                fontFamily = state.fontFamily,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.SemiBold,
                fontSize = baseSp.sp,
                letterSpacing = state.letterSpacingSp.sp,
                lineHeight = (baseSp * 1.24f).sp,
                textAlign = TextAlign.Start,
                maxLines = 4
            )
            if (state.nextLine != null && !state.compact) {
                Text(
                    text = state.nextLine.text,
                    color = ink.copy(alpha = 0.48f),
                    fontFamily = state.fontFamily,
                    fontSize = (baseSp * 0.54f).sp,
                    maxLines = 1
                )
            }
        }
    }
}
