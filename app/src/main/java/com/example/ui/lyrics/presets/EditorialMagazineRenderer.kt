package com.example.ui.lyrics.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LyricBackgroundType
import java.util.Locale

/**
 * Preset 7: Editorial / Magazine
 * Asymmetric pull-quote serif typography, oversized issue line index, and crisp hairline rules.
 */
@Composable
fun EditorialMagazineRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val onPaper = state.backgroundType == LyricBackgroundType.PAPER_EDITORIAL
    val ink = if (onPaper) Color(0xFF1A1714) else Color(0xFFF6F1E7)
    val accent = if (onPaper) Color(0xFFB85C38) else Color(0xFFE07A5F)
    val ruleColor = ink.copy(alpha = 0.24f)
    val displayIndex = ((state.lineIndex.coerceAtLeast(0)) + 1).let { String.format(Locale.US, "%02d", it) }
    val baseSp = (if (state.compact) 14f else 28f) * state.typographyScale
    val indexSp = if (state.compact) 26f else 54f
    val enterOffset = (1f - (state.lineProgress * 4f).coerceIn(0f, 1f)) * (if (state.compact) 8f else 20f) * state.effectiveIntensity

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (state.compact) 12.dp else 32.dp, vertical = if (state.compact) 8.dp else 28.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(if (state.compact) 3.dp else 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LYRIC EDITION",
                    color = accent,
                    fontSize = if (state.compact) 7.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.2.sp
                )
                Text(
                    text = displayIndex,
                    color = ink.copy(alpha = 0.28f),
                    fontFamily = state.fontFamily,
                    fontSize = indexSp.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = indexSp.sp
                )
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(ruleColor))
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(if (state.compact) 4.dp else 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = enterOffset }
        ) {
            Box(modifier = Modifier.width(if (state.compact) 22.dp else 44.dp).height(2.dp).background(accent))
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
                    color = ink.copy(alpha = 0.44f),
                    fontFamily = state.fontFamily,
                    fontSize = (baseSp * 0.54f).sp,
                    maxLines = 1
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(if (state.compact) 3.dp else 6.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(ruleColor))
            Box(
                modifier = Modifier
                    .fillMaxWidth(state.lineProgress.coerceIn(0.05f, 1f))
                    .height(2.dp)
                    .background(accent)
            )
        }
    }
}
