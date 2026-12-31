package com.example.ui.lyrics.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
 * Preset 1: Karaoke Flow (clean text-only, no shadows, effects, or background bars)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KaraokeFlowRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseTextColor = Color.White
    val words = splitWordsWithProgress(state.activeLine, state.effectivePositionMs, state.lineProgress)
    val baseSp = (if (state.compact) 16f else 30f) * state.typographyScale
    val secondarySp = (if (state.compact) 11f else 18f) * state.typographyScale

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.compact && state.prevLine != null) {
            Text(
                text = state.prevLine.text,
                color = baseTextColor.copy(alpha = 0.35f),
                fontFamily = state.fontFamily,
                fontSize = secondarySp.sp,
                letterSpacing = state.letterSpacingSp.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 14.dp)
            )
        }

        if (words.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(if (state.compact) 4.dp else 10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(if (state.compact) 2.dp else 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                words.forEach { (word, wp) ->
                    val isCurrent = wp in 0.02f..0.98f
                    val sung = wp >= 0.98f
                    val color = when {
                        isCurrent -> state.secondaryColor
                        sung -> state.primaryColor
                        else -> baseTextColor.copy(alpha = 0.48f)
                    }
                    Text(
                        text = word,
                        style = TextStyle(
                            color = color,
                            fontFamily = state.fontFamily,
                            fontWeight = if (isCurrent || sung) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = baseSp.sp,
                            letterSpacing = state.letterSpacingSp.sp
                        )
                    )
                }
            }
        } else {
            Text(
                text = state.activeText,
                color = baseTextColor,
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = baseSp.sp,
                textAlign = TextAlign.Center
            )
        }

        if (state.nextLine != null) {
            Text(
                text = state.nextLine.text,
                color = baseTextColor.copy(alpha = 0.45f),
                fontFamily = state.fontFamily,
                fontSize = secondarySp.sp,
                letterSpacing = state.letterSpacingSp.sp,
                textAlign = TextAlign.Center,
                maxLines = if (state.compact) 1 else 2,
                modifier = Modifier.padding(top = if (state.compact) 6.dp else 16.dp)
            )
        }
    }
}
