package com.example.ui.lyrics.presets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.sin

/**
 * Preset 9: Retro Film / VHS
 * CRT scanlines, chromatic RGB split, analog jitter, and monospace REC timecode overlay.
 */
@Composable
fun RetroFilmVhsRenderer(
    state: LyricPresetRenderState,
    modifier: Modifier = Modifier
) {
    val baseSp = (if (state.compact) 14f else 26f) * state.typographyScale
    val jitter = sin(state.timeSec * 23f) * (if (state.compact) 0.7f else 1.8f) * state.effectiveIntensity
    val splitOffset = ((if (state.compact) 1.5f else 3.2f) + state.reactiveBass * 2.5f) * state.effectiveIntensity
    val blinkRec = sin(state.timeSec * 3.2f) > -0.2f

    val secTotal = (state.effectivePositionMs / 1000L).coerceAtLeast(0L)
    val mm = (secTotal / 60L) % 60L
    val ss = secTotal % 60L
    val ff = ((state.effectivePositionMs % 1000L) / 40L).coerceIn(0L, 24L)
    val timecode = String.format(Locale.US, "SP %02d:%02d:%02d", mm, ss, ff)

    Box(modifier = modifier.fillMaxSize()) {
        // Analog CRT scanlines + tracking bar
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val step = if (state.compact) 4f else 6f
            var y = 0f
            while (y < h) {
                drawLine(
                    color = Color.Black.copy(alpha = 0.24f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.2f
                )
                y += step
            }
            val barY = ((state.timeSec * 0.22f) % 1f) * h
            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(0f, barY),
                end = Offset(w, barY),
                strokeWidth = if (state.compact) 3f else 6f
            )
        }

        // Top REC stamp & timecode
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = if (state.compact) 8.dp else 20.dp, vertical = if (state.compact) 6.dp else 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (state.compact) 5.dp else 9.dp)
                        .clip(CircleShape)
                        .background(if (blinkRec) Color(0xFFFF3B5C) else Color(0x44FF3B5C))
                )
                Text(
                    text = "PLAY",
                    color = Color(0xFFD8F6EE).copy(alpha = 0.85f),
                    fontFamily = state.fontFamily,
                    fontSize = if (state.compact) 8.sp else 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = timecode,
                color = Color(0xFFD8F6EE).copy(alpha = 0.80f),
                fontFamily = state.fontFamily,
                fontSize = if (state.compact) 8.sp else 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Chromatic RGB split lyric layers
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (state.compact) 10.dp else 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = state.activeText.uppercase(),
                color = state.primaryColor.copy(alpha = 0.72f),
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = baseSp.sp,
                letterSpacing = (state.letterSpacingSp + 1.0f).sp,
                textAlign = TextAlign.Center,
                maxLines = 3,
                modifier = Modifier.offset(x = (-splitOffset + jitter).dp, y = (-0.5f).dp)
            )
            Text(
                text = state.activeText.uppercase(),
                color = state.secondaryColor.copy(alpha = 0.72f),
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = baseSp.sp,
                letterSpacing = (state.letterSpacingSp + 1.0f).sp,
                textAlign = TextAlign.Center,
                maxLines = 3,
                modifier = Modifier.offset(x = (splitOffset + jitter).dp, y = (0.5f).dp)
            )
            Text(
                text = state.activeText.uppercase(),
                color = Color(0xFFF3FFF9),
                fontFamily = state.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = baseSp.sp,
                letterSpacing = (state.letterSpacingSp + 1.0f).sp,
                textAlign = TextAlign.Center,
                maxLines = 3,
                modifier = Modifier.offset(x = jitter.dp)
            )
        }
    }
}
