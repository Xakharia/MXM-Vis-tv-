package com.example.ui.lyrics.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LyricBackgroundType

/**
 * Preset 1: Karaoke Flow
 * Smooth word-by-word wipe fill bar, bounce scale on active syllable, and next-line anticipation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KaraokeFlowRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val isLightBg = state.backgroundType == LyricBackgroundType.PAPER_EDITORIAL
    val baseTextColor = if (isLightBg) Color(0xFF221D18) else Color.White
    val words = splitWordsWithProgress(state.activeLine, state.effectivePositionMs, state.lineProgress)
    val baseSp = (if (state.compact) 16f else 30f) * state.typographyScale
    val secondarySp = (if (state.compact) 11f else 18f) * state.typographyScale
    val bounce = state.reactiveBeat * 0.06f * state.effectiveIntensity

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.compact && state.prevLine != null) {
            Text(
                text = state.prevLine.text,
                color = baseTextColor.copy(alpha = 0.28f),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val s = 1f + bounce
                        scaleX = s
                        scaleY = s
                    }
            ) {
                words.forEach { (word, wp) ->
                    val isCurrent = wp in 0.02f..0.98f
                    val sung = wp >= 0.98f
                    val activeScale = if (isCurrent) 1f + 0.14f * state.effectiveIntensity else 1f
                    val color = when {
                        isCurrent -> state.secondaryColor
                        sung -> state.primaryColor
                        else -> baseTextColor.copy(alpha = 0.42f)
                    }
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = activeScale
                            scaleY = activeScale
                            translationY = if (isCurrent) -4f * state.effectiveIntensity else 0f
                        }
                    ) {
                        Text(
                            text = word,
                            style = TextStyle(
                                color = color,
                                fontFamily = state.fontFamily,
                                fontWeight = if (isCurrent || sung) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = baseSp.sp,
                                letterSpacing = state.letterSpacingSp.sp,
                                shadow = if (isCurrent) {
                                    Shadow(
                                        color = state.secondaryColor.copy(alpha = 0.72f),
                                        blurRadius = 18f * state.effectiveIntensity
                                    )
                                } else null
                            )
                        )
                    }
                }
            }
        } else {
            Text(
                text = state.activeText,
                color = state.primaryColor,
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = baseSp.sp,
                textAlign = TextAlign.Center
            )
        }

        // Smooth Karaoke Flow progress bar
        Box(
            modifier = Modifier
                .padding(top = if (state.compact) 8.dp else 20.dp)
                .fillMaxWidth(if (state.compact) 0.72f else 0.56f)
                .height(if (state.compact) 3.dp else 5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(baseTextColor.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(state.lineProgress.coerceIn(0.02f, 1f))
                    .height(if (state.compact) 3.dp else 5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(listOf(state.primaryColor, state.secondaryColor))
                    )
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
