package com.example.ui.lyrics.presets

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricBackgroundType
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricLine
import com.example.model.LyricPresetConfig
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.SongStructureSnapshot
import com.example.model.accentColorPair
import com.example.model.recommendedFontFamily
import com.example.ui.lyrics.SongStructureAnalyzer
import com.example.ui.theme.toComposeFontFamily
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class LyricPresetRenderState(
    val style: LyricEngineStyle,
    val lines: List<LyricLine>,
    val lineIndex: Int,
    val prevLine: LyricLine?,
    val activeLine: LyricLine?,
    val nextLine: LyricLine?,
    val lineProgress: Float,
    val effectivePositionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val frame: AudioAnalysisFrame,
    val timeSec: Float,
    val effectiveIntensity: Float,
    val effectiveSpeed: Float,
    val typographyScale: Float,
    val letterSpacingSp: Float,
    val audioReactive: Boolean,
    val fontFamily: FontFamily,
    val primaryColor: Color,
    val secondaryColor: Color,
    val backgroundType: LyricBackgroundType,
    val structure: SongStructureSnapshot,
    val adaptiveModeEnabled: Boolean,
    val compact: Boolean
) {
    val activeText: String
        get() = activeLine?.text.orEmpty().ifBlank { "♪" }

    val reactiveEnergy: Float
        get() = if (audioReactive) {
            (frame.rms * 0.65f + frame.bass * 0.45f).coerceIn(0f, 1.4f)
        } else {
            0.25f
        }

    val reactiveBass: Float
        get() = if (audioReactive) frame.bass.coerceIn(0f, 1.4f) else 0.15f

    val reactiveBeat: Float
        get() = if (audioReactive) frame.beatIntensity.coerceIn(0f, 1f) else 0f

    val reactiveMid: Float
        get() = if (audioReactive) frame.mid.coerceIn(0f, 1.4f) else 0.2f

    val reactiveTreble: Float
        get() = if (audioReactive) frame.treble.coerceIn(0f, 1.4f) else 0.15f
}

/**
 * Shared authoritative lyric synchronization clock used across all 9 visualizer presets.
 * Anchored directly to playback.positionMs + lyricsState.syncOffsetMs so switching presets
 * never interrupts playback, resets lyrics, or introduces synchronization drift.
 */
@Composable
fun LyricPresetHost(
    style: LyricEngineStyle,
    lyricsState: LyricsUiState,
    playback: PlaybackMetadata,
    frame: AudioAnalysisFrame,
    presetConfig: LyricPresetConfig,
    fontFamilyChoice: LyricFontFamily,
    albumPrimary: Color,
    albumSecondary: Color,
    compact: Boolean = false,
    showBackground: Boolean = true,
    showAdaptiveBadge: Boolean = true,
    paused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val analyzer = remember { SongStructureAnalyzer() }
    var anchorPosMs by remember { mutableLongStateOf(playback.positionMs) }
    var anchorElapsedMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var frameClockSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(playback.positionMs, playback.isPlaying, playback.title) {
        anchorPosMs = playback.positionMs
        anchorElapsedMs = SystemClock.elapsedRealtime()
    }

    LaunchedEffect(paused, compact) {
        if (paused) return@LaunchedEffect
        var startNs = 0L
        var lastEmitNs = 0L
        val minStepNs = if (compact) 33_333_333L else 0L
        while (isActive) {
            withFrameNanos { ns ->
                if (startNs == 0L) {
                    startNs = ns
                    lastEmitNs = ns
                    frameClockSec = 0f
                } else if (minStepNs == 0L || ns - lastEmitNs >= minStepNs) {
                    lastEmitNs = ns
                    frameClockSec = (ns - startNs) / 1_000_000_000f
                }
            }
        }
    }

    val effectivePosMs = remember(anchorPosMs, anchorElapsedMs, playback.isPlaying, lyricsState.syncOffsetMs, frameClockSec) {
        val elapsedDelta = if (playback.isPlaying) {
            (SystemClock.elapsedRealtime() - anchorElapsedMs).coerceIn(0L, 1_500L)
        } else {
            0L
        }
        (anchorPosMs + elapsedDelta + lyricsState.syncOffsetMs).coerceAtLeast(0L)
    }

    val lines = lyricsState.lyrics?.lines.orEmpty()
    val resolvedIndex = remember(lines, effectivePosMs, lyricsState.activeLineIndex) {
        if (lines.isEmpty()) {
            -1
        } else {
            var idx = -1
            for (i in lines.indices) {
                if (lines[i].timeMs <= effectivePosMs) idx = i else break
            }
            if (idx >= 0) idx else lyricsState.activeLineIndex.coerceIn(-1, lines.lastIndex)
        }
    }

    val activeLine = lines.getOrNull(resolvedIndex)
    val prevLine = lines.getOrNull(resolvedIndex - 1)
    val nextLine = lines.getOrNull(resolvedIndex + 1)

    val lineProgress = remember(activeLine, nextLine, effectivePosMs, playback.durationMs) {
        if (activeLine == null) {
            0f
        } else {
            val start = activeLine.timeMs
            val end = activeLine.endTimeMs
                ?: nextLine?.timeMs
                ?: (start + 3_800L)
            val span = (end - start).coerceAtLeast(400L)
            ((effectivePosMs - start).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        }
    }

    val trackKey = "${playback.title}|${playback.artist}|${playback.durationMs}"
    val structure = remember(
        trackKey,
        resolvedIndex,
        (effectivePosMs / 250L),
        presetConfig.adaptiveModeEnabled
    ) {
        analyzer.analyze(
            trackKey = trackKey,
            frame = frame,
            positionMs = effectivePosMs,
            durationMs = playback.durationMs,
            lines = lines,
            activeLineIndex = resolvedIndex,
            nowMs = effectivePosMs
        )
    }

    val clampedCfg = presetConfig.clamped()
    val sectionMultInt = if (clampedCfg.adaptiveModeEnabled) structure.section.intensityMultiplier else 1f
    val sectionMultSpd = if (clampedCfg.adaptiveModeEnabled) structure.section.speedMultiplier else 1f

    val effectiveIntensity = (clampedCfg.animationIntensity * sectionMultInt).coerceIn(0.2f, 2.2f)
    val effectiveSpeed = (clampedCfg.transitionSpeed * sectionMultSpd).coerceIn(0.35f, 2.4f)

    val (presetPrimHex, presetSecHex) = style.accentColorPair()
    val rawPrimary = if (style == LyricEngineStyle.EDITORIAL_MAGAZINE || style == LyricEngineStyle.RETRO_FILM_VHS) {
        Color(presetPrimHex)
    } else {
        androidx.compose.ui.graphics.lerp(albumPrimary, Color(presetPrimHex), 0.55f)
    }
    val rawSecondary = if (style == LyricEngineStyle.EDITORIAL_MAGAZINE || style == LyricEngineStyle.RETRO_FILM_VHS) {
        Color(presetSecHex)
    } else {
        androidx.compose.ui.graphics.lerp(albumSecondary, Color(presetSecHex), 0.55f)
    }
    val primaryColor by animateColorAsState(rawPrimary, tween(360), label = "lp_primary")
    val secondaryColor by animateColorAsState(rawSecondary, tween(360), label = "lp_secondary")

    val resolvedFont = remember(fontFamilyChoice, style) {
        if (fontFamilyChoice == LyricFontFamily.DEFAULT) {
            style.recommendedFontFamily().toComposeFontFamily()
        } else {
            fontFamilyChoice.toComposeFontFamily()
        }
    }

    val state = LyricPresetRenderState(
        style = style,
        lines = lines,
        lineIndex = resolvedIndex,
        prevLine = prevLine,
        activeLine = activeLine,
        nextLine = nextLine,
        lineProgress = lineProgress,
        effectivePositionMs = effectivePosMs,
        durationMs = playback.durationMs,
        isPlaying = playback.isPlaying,
        frame = frame,
        timeSec = frameClockSec * effectiveSpeed,
        effectiveIntensity = effectiveIntensity,
        effectiveSpeed = effectiveSpeed,
        typographyScale = clampedCfg.typographyScale,
        letterSpacingSp = clampedCfg.letterSpacingSp,
        audioReactive = clampedCfg.audioReactiveEnabled,
        fontFamily = resolvedFont,
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        backgroundType = clampedCfg.backgroundType,
        structure = structure,
        adaptiveModeEnabled = clampedCfg.adaptiveModeEnabled,
        compact = compact
    )

    Box(modifier = modifier.fillMaxSize().testTag("lyric_preset_host_${style.name.lowercase()}")) {
        if (showBackground && clampedCfg.backgroundType != LyricBackgroundType.TRANSPARENT) {
            LyricPresetBackground(
                backgroundType = clampedCfg.backgroundType,
                primary = primaryColor,
                secondary = secondaryColor,
                timeSec = state.timeSec,
                energy = state.reactiveEnergy,
                modifier = Modifier.fillMaxSize()
            )
        }

        when (style) {
            LyricEngineStyle.KARAOKE_FLOW -> KaraokeFlowRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.KINETIC_CINEMA -> KineticCinemaRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.CINEMATIC_ATMOSPHERE -> CinematicAtmosphereRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.DUAL_VOCAL_DUET -> DualVocalDuetRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.WAVEFORM_LYRICS -> WaveformLyricsRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.TYPOGRAPHY_3D -> Typography3DRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.EDITORIAL_MAGAZINE -> EditorialMagazineRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.PARTICLE_LIGHT -> ParticleLightRenderer(state, Modifier.fillMaxSize())
            LyricEngineStyle.RETRO_FILM_VHS -> RetroFilmVhsRenderer(state, Modifier.fillMaxSize())
            else -> KaraokeFlowRenderer(state, Modifier.fillMaxSize())
        }

        if (showAdaptiveBadge && clampedCfg.adaptiveModeEnabled && !compact) {
            val badgeColor = Color(structure.section.badgeColorHex)
            Surface(
                color = Color(0xAA0C1018),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .testTag("adaptive_section_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                    Text(
                        text = "${structure.section.label} • ${structure.estimatedBpm} BPM",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun LyricPresetBackground(
    backgroundType: LyricBackgroundType,
    primary: Color,
    secondary: Color,
    timeSec: Float,
    energy: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pulse = 1f + energy * 0.16f
        when (backgroundType) {
            LyricBackgroundType.TRANSPARENT -> Unit
            LyricBackgroundType.ARTWORK_GLOW -> {
                drawRect(Color(0xB806080E))
                val c1 = Offset(w * (0.28f + 0.08f * sin(timeSec * 0.45f)), h * (0.36f + 0.06f * cos(timeSec * 0.35f)))
                val c2 = Offset(w * (0.74f + 0.07f * cos(timeSec * 0.40f)), h * (0.64f + 0.07f * sin(timeSec * 0.32f)))
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(primary.copy(alpha = 0.28f), Color.Transparent),
                        center = c1,
                        radius = (w * 0.65f * pulse).coerceAtLeast(10f)
                    ),
                    radius = (w * 0.65f * pulse).coerceAtLeast(10f),
                    center = c1
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(secondary.copy(alpha = 0.22f), Color.Transparent),
                        center = c2,
                        radius = (w * 0.60f * pulse).coerceAtLeast(10f)
                    ),
                    radius = (w * 0.60f * pulse).coerceAtLeast(10f),
                    center = c2
                )
            }
            LyricBackgroundType.DARK_CINEMA -> {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xE8040508), Color(0xF0090B12), Color(0xF0040508))
                    )
                )
            }
            LyricBackgroundType.GRADIENT_AURORA -> {
                drawRect(Color(0xE6050712))
                for (i in 0 until 3) {
                    val phase = timeSec * (0.28f + i * 0.08f) + i * (2f * PI.toFloat() / 3f)
                    val cx = w * (0.5f + 0.30f * sin(phase))
                    val cy = h * (0.45f + 0.22f * cos(phase * 0.85f))
                    val col = if (i % 2 == 0) primary else secondary
                    val r = (w * 0.58f * pulse).coerceAtLeast(12f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(col.copy(alpha = 0.26f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                }
            }
            LyricBackgroundType.VIGNETTE_STAGE -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xAA1A1E2D), Color(0xEE080A10), Color(0xFF020305)),
                        center = Offset(w * 0.5f, h * 0.48f),
                        radius = maxOf(w, h) * 0.72f
                    )
                )
            }
            LyricBackgroundType.PAPER_EDITORIAL -> {
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFFF6F1E7), Color(0xFFEDE4D3))
                    )
                )
            }
            LyricBackgroundType.VHS_GRAIN -> {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xF208090F), Color(0xF2120E19), Color(0xF208090F))
                    )
                )
                val step = (h / 42f).coerceAtLeast(4f)
                var y = 0f
                while (y < h) {
                    drawLine(
                        color = Color.Black.copy(alpha = 0.26f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.4f
                    )
                    y += step
                }
            }
        }
    }
}

internal fun splitWordsWithProgress(
    line: LyricLine?,
    effectivePosMs: Long,
    fallbackLineProgress: Float
): List<Pair<String, Float>> {
    if (line == null || line.text.isBlank()) return emptyList()
    if (line.words.isNotEmpty()) {
        return line.words.map { w ->
            val span = (w.endTimeMs - w.timeMs).coerceAtLeast(80L)
            val p = ((effectivePosMs - w.timeMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            w.text to p
        }
    }
    val parts = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList()
    val total = parts.size.toFloat()
    return parts.mapIndexed { i, word ->
        val start = i / total
        val end = (i + 1) / total
        val p = ((fallbackLineProgress - start) / (end - start)).coerceIn(0f, 1f)
        word to p
    }
}

internal fun isRtlText(text: String): Boolean =
    text.any { it in '\u0590'..'\u08FF' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }
