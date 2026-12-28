package com.example.ui.lyrics.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Preset 4: Dual Vocal / Duet
 * Parses explicit singer tags ([A], [B], M:, F:, Duet:) when present in LRC lyrics.
 * When lyrics lack speaker tags, alternates vocal lanes cleanly on line index so both voices
 * remain visually distinct without claiming speaker-isolated stem separation.
 */
@Composable
fun DualVocalDuetRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val (speakerTag, cleanedText) = parseVocalTag(state.activeText, state.lineIndex)
    val isVoiceB = speakerTag == "B"
    val isBoth = speakerTag == "BOTH"
    val baseSp = (if (state.compact) 14f else 26f) * state.typographyScale
    val activeColor = when {
        isBoth -> Color.White
        isVoiceB -> state.secondaryColor
        else -> state.primaryColor
    }
    val pulse = 1f + state.reactiveEnergy * 0.06f * state.effectiveIntensity

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 10.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left lane — Voice A
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(end = if (state.compact) 6.dp else 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (!isVoiceB || isBoth) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (state.compact) 3.dp else 8.dp),
                    modifier = Modifier.graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                ) {
                    Text(
                        text = if (isBoth) "DUET" else "VOCAL A",
                        color = state.primaryColor.copy(alpha = 0.85f),
                        fontSize = if (state.compact) 8.sp else 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        text = cleanedText,
                        style = TextStyle(
                            color = activeColor,
                            fontFamily = state.fontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = baseSp.sp,
                            letterSpacing = state.letterSpacingSp.sp,
                            textAlign = TextAlign.Start,
                            shadow = Shadow(state.primaryColor.copy(alpha = 0.55f), blurRadius = 18f)
                        ),
                        maxLines = 4
                    )
                }
            } else if (state.prevLine != null) {
                Text(
                    text = parseVocalTag(state.prevLine.text, (state.lineIndex - 1).coerceAtLeast(0)).second,
                    color = state.primaryColor.copy(alpha = 0.25f),
                    fontFamily = state.fontFamily,
                    fontSize = (baseSp * 0.68f).sp,
                    maxLines = 2
                )
            }
        }

        // Center divider meter
        Box(
            modifier = Modifier
                .width(if (state.compact) 2.dp else 3.dp)
                .height(if (state.compact) 48.dp else 140.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .align(if (isVoiceB) Alignment.BottomCenter else Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(if (state.compact) 24.dp else 70.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(activeColor)
            )
        }

        // Right lane — Voice B
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = if (state.compact) 6.dp else 14.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            if (isVoiceB || isBoth) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (state.compact) 3.dp else 8.dp),
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                ) {
                    Text(
                        text = if (isBoth) "DUET" else "VOCAL B",
                        color = state.secondaryColor.copy(alpha = 0.85f),
                        fontSize = if (state.compact) 8.sp else 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        text = cleanedText,
                        style = TextStyle(
                            color = activeColor,
                            fontFamily = state.fontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = baseSp.sp,
                            letterSpacing = state.letterSpacingSp.sp,
                            textAlign = TextAlign.End,
                            shadow = Shadow(state.secondaryColor.copy(alpha = 0.55f), blurRadius = 18f)
                        ),
                        maxLines = 4
                    )
                }
            } else if (state.nextLine != null) {
                Text(
                    text = parseVocalTag(state.nextLine.text, state.lineIndex + 1).second,
                    color = state.secondaryColor.copy(alpha = 0.25f),
                    fontFamily = state.fontFamily,
                    fontSize = (baseSp * 0.68f).sp,
                    textAlign = TextAlign.End,
                    maxLines = 2
                )
            }
        }
    }
}

internal fun parseVocalTag(raw: String, lineIndex: Int): Pair<String, String> {
    val trimmed = raw.trim()
    val duetMatch = Regex("^(\\[(?:duet|both|all)]|(?:duet|both|all)\\s*:)\\s*(.+)$", RegexOption.IGNORE_CASE)
        .find(trimmed)
    if (duetMatch != null) return "BOTH" to duetMatch.groupValues[2].trim()

    val aMatch = Regex("^(\\[(?:a|1|m|male|v1)]|(?:a|m|male|v1)\\s*:)\\s*(.+)$", RegexOption.IGNORE_CASE)
        .find(trimmed)
    if (aMatch != null) return "A" to aMatch.groupValues[2].trim()

    val bMatch = Regex("^(\\[(?:b|2|f|female|v2)]|(?:b|f|female|v2)\\s*:)\\s*(.+)$", RegexOption.IGNORE_CASE)
        .find(trimmed)
    if (bMatch != null) return "B" to bMatch.groupValues[2].trim()

    return (if (lineIndex % 2 == 0) "A" else "B") to trimmed
}
