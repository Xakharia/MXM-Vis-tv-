package com.example.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import com.example.ui.components.CompactSliderRow
import com.example.ui.components.GlidingPillTabBar
import com.example.ui.components.SquashFilterChip
import com.example.ui.components.SquashSwitch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AudioAnalysisFrame
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.model.WordZoomLevel
import com.example.ui.theme.toComposeFontFamily
import com.example.ui.visualizer.StageLivePreviewBox
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsCustomizationSheet(
    lyricFontSize: LyricFontSize,
    lyricFontFamily: LyricFontFamily,
    bigLyricAnimation: BigLyricAnimation,
    bigLyricColor: BigLyricColorOption,
    bigLyricTransparencyPercent: Int,
    onSelectFontSize: (LyricFontSize) -> Unit,
    onSelectFontFamily: (LyricFontFamily) -> Unit,
    onSelectBigLyricAnimation: (BigLyricAnimation) -> Unit,
    onSelectBigLyricColor: (BigLyricColorOption) -> Unit,
    onSetBigLyricTransparencyPercent: (Int) -> Unit,
    lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    onSelectVisualEffect: (LyricVisualEffect) -> Unit = {},
    classicWordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    onSelectClassicWordMode: (ModernLyricWordMode) -> Unit = {},
    hasCustomBigLyricPosition: Boolean = false,
    onResetBigLyricPosition: () -> Unit = {},
    lyricEngineStyle: LyricEngineStyle = LyricEngineStyle.KINETIC,
    modernAnimationStyle: ModernLyricAnimationStyle = ModernLyricAnimationStyle.CINEMATIC,
    modernWordMode: ModernLyricWordMode = ModernLyricWordMode.WORD_BY_WORD,
    modernWordZoomEnabled: Boolean = true,
    modernNeonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    modernIntensity: Float = 1.0f,
    modernSpeed: Float = 1.0f,
    modernAnimationsEnabled: Boolean = true,
    onSelectEngineStyle: (LyricEngineStyle) -> Unit = {},
    onSelectModernAnimationStyle: (ModernLyricAnimationStyle) -> Unit = {},
    onSelectModernWordMode: (ModernLyricWordMode) -> Unit = {},
    onSetModernWordZoomEnabled: (Boolean) -> Unit = {},
    onSelectModernNeonStyle: (ModernLyricNeonStyle) -> Unit = {},
    onSetModernIntensity: (Float) -> Unit = {},
    onSetModernSpeed: (Float) -> Unit = {},
    onSetModernAnimationsEnabled: (Boolean) -> Unit = {},
    hasCustomModernLyricPosition: Boolean = false,
    onResetModernLyricPosition: () -> Unit = {},
    modernDragEnabled: Boolean = true,
    onSetModernDragEnabled: (Boolean) -> Unit = {},
    modernDoubleTapStyleEnabled: Boolean = true,
    onSetModernDoubleTapStyleEnabled: (Boolean) -> Unit = {},
    cinemaIntensity: Float = 1.0f,
    cinemaSpeed: Float = 1.0f,
    cinemaScale: Float = 1.0f,
    cinemaSpacing: Float = 1.0f,
    cinemaOpacity: Float = 0.95f,
    cinemaMatchVideoMotion: Boolean = true,
    cinemaColorMode: KineticLyricColorMode = KineticLyricColorMode.ARTWORK_NEON,
    onSetCinemaIntensity: (Float) -> Unit = {},
    onSetCinemaSpeed: (Float) -> Unit = {},
    onSetCinemaScale: (Float) -> Unit = {},
    onSetCinemaSpacing: (Float) -> Unit = {},
    onSetCinemaOpacity: (Float) -> Unit = {},
    onSetCinemaMatchVideoMotion: (Boolean) -> Unit = {},
    onSetCinemaColorMode: (KineticLyricColorMode) -> Unit = {},
    wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    wordGapScale: Float = 1.0f,
    onSelectWordZoomLevel: (WordZoomLevel) -> Unit = {},
    onSetWordGapScale: (Float) -> Unit = {},
    charPreZoomEnabled: Boolean = true,
    onSetCharPreZoomEnabled: (Boolean) -> Unit = {},
    onEnterFullscreen: (() -> Unit)? = null,
    visualizerConfig: VisualizerConfig? = null,
    frame: AudioAnalysisFrame = AudioAnalysisFrame(),
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null,
    presetConfig: com.example.model.LyricPresetConfig = com.example.model.LyricPresetConfig(),
    savedLyricConfigs: List<com.example.model.SavedLyricConfiguration> = emptyList(),
    onUpdatePresetConfig: ((com.example.model.LyricPresetConfig) -> com.example.model.LyricPresetConfig) -> Unit = {},
    onSaveLyricConfig: (String) -> Unit = {},
    onApplySavedLyricConfig: (com.example.model.SavedLyricConfiguration) -> Unit = {},
    onDeleteSavedLyricConfig: (String) -> Unit = {}
) {
    val livePreviewConfig = (visualizerConfig ?: VisualizerConfig()).copy(
        showLyricsOverlay = true,
        lyricEngineStyle = lyricEngineStyle,
        modernLyricAnimationStyle = modernAnimationStyle,
        modernLyricWordMode = modernWordMode,
        modernLyricWordZoomEnabled = modernWordZoomEnabled,
        wordZoomLevel = wordZoomLevel,
        wordGapScale = wordGapScale,
        lyricCharPreZoomEnabled = charPreZoomEnabled,
        modernLyricNeonStyle = modernNeonStyle,
        modernLyricIntensity = modernIntensity,
        modernLyricSpeed = modernSpeed,
        modernLyricAnimationsEnabled = modernAnimationsEnabled,
        cinemaIntensity = cinemaIntensity,
        cinemaSpeed = cinemaSpeed,
        cinemaScale = cinemaScale,
        cinemaSpacing = cinemaSpacing,
        cinemaOpacity = cinemaOpacity,
        cinemaMatchVideoMotion = cinemaMatchVideoMotion,
        cinemaColorMode = cinemaColorMode,
        classicWordMode = classicWordMode,
        lyricFontSize = lyricFontSize,
        lyricFontFamily = lyricFontFamily,
        bigLyricAnimation = bigLyricAnimation,
        bigLyricColor = bigLyricColor,
        bigLyricTransparencyPercent = bigLyricTransparencyPercent,
        lyricVisualEffect = lyricVisualEffect,
        lyricPresetConfig = presetConfig,
        savedLyricConfigs = savedLyricConfigs
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("lyrics_customization_sheet"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Lyrics & Text Effects",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        val previewLyricsState = if (lyricsState.lyrics != null && lyricsState.lyrics.lines.isNotEmpty()) {
            lyricsState
        } else {
            LyricsUiState(
                lyrics = com.example.model.SyncedLyrics(
                    trackTitle = playback.title.ifBlank { "Preview" },
                    artistName = playback.artist.ifBlank { "Artist" },
                    durationSec = 180,
                    lines = listOf(
                        com.example.model.LyricLine(0L, "Feel the rhythm light up the night", 3_600L),
                        com.example.model.LyricLine(3_600L, "Every word moves in time", 7_200L)
                    ),
                    isSynced = true
                ),
                activeLineIndex = 0
            )
        }
        val previewPlayback = if (lyricsState.lyrics != null && lyricsState.lyrics.lines.isNotEmpty()) {
            playback
        } else {
            playback.copy(positionMs = 1_400L, durationMs = 180_000L, isPlaying = true)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0A0D14))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                .testTag("lyrics_sheet_live_preview"),
            contentAlignment = Alignment.Center
        ) {
            if (lyricEngineStyle == LyricEngineStyle.KINETIC) {
                CinemaKineticLyricsOverlay(
                    lyricsState = previewLyricsState,
                    playback = previewPlayback,
                    frame = AudioAnalysisFrame(),
                    intensity = cinemaIntensity,
                    speed = cinemaSpeed,
                    scale = cinemaScale,
                    spacing = cinemaSpacing,
                    opacity = cinemaOpacity,
                    colorMode = cinemaColorMode,
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    albumBitmap = albumBitmap,
                    matchVideoMotion = false,
                    isVideoBackground = false,
                    compact = true,
                    fitWithinBounds = true,
                    reportSmokeObstacles = false,
                    onDoubleTapLyric = { onSelectEngineStyle(lyricEngineStyle.next()) },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                com.example.ui.lyrics.presets.LyricPresetHost(
                    style = lyricEngineStyle,
                    lyricsState = previewLyricsState,
                    playback = previewPlayback,
                    frame = AudioAnalysisFrame(),
                    presetConfig = presetConfig,
                    fontFamilyChoice = lyricFontFamily,
                    albumPrimary = albumColors.first ?: Color(0xFF00E5FF),
                    albumSecondary = albumColors.second ?: Color(0xFFFF5282),
                    compact = true,
                    showBackground = false,
                    showAdaptiveBadge = false,
                    onDoubleTapLyric = { onSelectEngineStyle(lyricEngineStyle.next()) },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Lyric Styles (Tap to Select)",
                style = MaterialTheme.typography.labelLarge
            )
            com.example.ui.lyrics.presets.LyricPresetPreviewGallery(
                selectedStyle = lyricEngineStyle,
                presetConfig = presetConfig,
                fontFamily = lyricFontFamily,
                albumPrimary = albumColors.first ?: Color(0xFF00E5FF),
                albumSecondary = albumColors.second ?: Color(0xFFFF5282),
                onSelectStyle = onSelectEngineStyle
            )
            Text(
                text = lyricEngineStyle.description.ifBlank { lyricEngineStyle.label },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (lyricEngineStyle.isExtendedPreset) {
            com.example.ui.lyrics.presets.LyricPresetControlsPanel(
                selectedStyle = lyricEngineStyle,
                presetConfig = presetConfig,
                selectedFont = lyricFontFamily,
                savedConfigs = savedLyricConfigs,
                onUpdatePresetConfig = onUpdatePresetConfig,
                onSelectFont = onSelectFontFamily,
                onSaveConfig = onSaveLyricConfig,
                onApplySavedConfig = onApplySavedLyricConfig,
                onDeleteSavedConfig = onDeleteSavedLyricConfig
            )
            if (onEnterFullscreen != null) {
                OutlinedButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preset_fullscreen_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Fullscreen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(" Fullscreen ${lyricEngineStyle.shortLabel}", maxLines = 1)
                }
            }
            Spacer(Modifier.height(16.dp))
            return@Column
        }

        if (lyricEngineStyle == LyricEngineStyle.KINETIC) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Kinetic Color Effect",
                    style = MaterialTheme.typography.labelLarge
                )
                val (previewNeonPrimary, previewNeonSecondary) = resolveKineticArtworkNeonColors(
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    albumBitmap = albumBitmap
                )
                GlidingPillTabBar(
                    items = KineticLyricColorMode.entries,
                    selected = cinemaColorMode,
                    onSelect = onSetCinemaColorMode,
                    label = { it.label },
                    leadingIcon = { mode, _ ->
                        val swatchBrush = when (mode) {
                            KineticLyricColorMode.ARTWORK_NEON -> Brush.linearGradient(
                                listOf(previewNeonPrimary, previewNeonSecondary)
                            )
                            KineticLyricColorMode.WHITE -> Brush.linearGradient(
                                listOf(Color.White, Color(0xFFE0E6F0))
                            )
                            KineticLyricColorMode.SLOW_RGB -> Brush.linearGradient(
                                listOf(Color(0xFFFF3D77), Color(0xFF39FFB4), Color(0xFF4D88FF))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(swatchBrush)
                                .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                        )
                    },
                    itemTestTag = { mode -> "cinema_color_chip_${mode.name}" }
                )
                Text(
                    text = when (cinemaColorMode) {
                        KineticLyricColorMode.ARTWORK_NEON -> "Glows in vivid neon colors extracted from the current track artwork."
                        KineticLyricColorMode.WHITE -> "Crisp classic high-contrast editorial white typography."
                        KineticLyricColorMode.SLOW_RGB -> "Cycles smoothly and slowly through random vivid RGB hues."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val clampedCinemaInt = cinemaIntensity.coerceIn(0.2f, 1.5f)
            CompactSliderRow(
                label = "Motion Intensity",
                value = clampedCinemaInt,
                valueRange = 0.2f..1.5f,
                valueText = "${(clampedCinemaInt * 100f).roundToInt()}%",
                onValueChange = { onSetCinemaIntensity(it.coerceIn(0.2f, 1.5f)) },
                sliderModifier = Modifier.testTag("cinema_intensity_slider"),
                valueTestTag = "cinema_intensity_value"
            )

            val clampedCinemaSpd = cinemaSpeed.coerceIn(0.5f, 1.8f)
            CompactSliderRow(
                label = "Animation Speed",
                value = clampedCinemaSpd,
                valueRange = 0.5f..1.8f,
                valueText = "${"%.1f".format(Locale.US, clampedCinemaSpd)}x",
                onValueChange = { onSetCinemaSpeed(it.coerceIn(0.5f, 1.8f)) },
                sliderModifier = Modifier.testTag("cinema_speed_slider"),
                valueTestTag = "cinema_speed_value"
            )

            val clampedCinemaScale = cinemaScale.coerceIn(0.6f, 1.6f)
            CompactSliderRow(
                label = "Typography Scale",
                value = clampedCinemaScale,
                valueRange = 0.6f..1.6f,
                valueText = "${(clampedCinemaScale * 100f).roundToInt()}%",
                onValueChange = { onSetCinemaScale(it.coerceIn(0.6f, 1.6f)) },
                sliderModifier = Modifier.testTag("cinema_scale_slider"),
                valueTestTag = "cinema_scale_value"
            )

            val clampedCinemaSpacing = cinemaSpacing.coerceIn(0.6f, 1.6f)
            CompactSliderRow(
                label = "Layer Spacing",
                value = clampedCinemaSpacing,
                valueRange = 0.6f..1.6f,
                valueText = "${(clampedCinemaSpacing * 100f).roundToInt()}%",
                onValueChange = { onSetCinemaSpacing(it.coerceIn(0.6f, 1.6f)) },
                sliderModifier = Modifier.testTag("cinema_spacing_slider"),
                valueTestTag = "cinema_spacing_value"
            )

            val clampedCinemaOpacity = cinemaOpacity.coerceIn(0.3f, 1.0f)
            CompactSliderRow(
                label = "Text Opacity",
                value = clampedCinemaOpacity,
                valueRange = 0.3f..1.0f,
                valueText = "${(clampedCinemaOpacity * 100f).roundToInt()}%",
                onValueChange = { onSetCinemaOpacity(it.coerceIn(0.3f, 1.0f)) },
                sliderModifier = Modifier.testTag("cinema_opacity_slider"),
                valueTestTag = "cinema_opacity_value"
            )

            if (onEnterFullscreen != null) {
                OutlinedButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cinema_fullscreen_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Fullscreen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(" Fullscreen Kinetic Mode", maxLines = 1)
                }
            }

            Spacer(Modifier.height(16.dp))
            return@Column
        }

        Spacer(Modifier.height(16.dp))
    }
}
