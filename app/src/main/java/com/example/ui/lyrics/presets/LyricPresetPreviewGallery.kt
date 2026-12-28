package com.example.ui.lyrics.presets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.model.SavedLyricConfiguration
import com.example.model.SyncedLyrics
import com.example.model.accentColorPair
import com.example.model.defaultBackgroundType
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Scrollable visual preview gallery showing a live animated mini-preview of EVERY
 * selectable lyric preset before the user taps to apply it.
 */
@Composable
fun LyricPresetPreviewGallery(
    selectedStyle: LyricEngineStyle,
    presetConfig: LyricPresetConfig,
    fontFamily: LyricFontFamily,
    albumPrimary: Color,
    albumSecondary: Color,
    onSelectStyle: (LyricEngineStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val sampleLyrics = remember {
        LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Preview",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Feel the rhythm light up the night", 3_600L),
                    LyricLine(3_600L, "Every beat carries us higher", 7_200L)
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )
    }
    val samplePlayback = remember {
        PlaybackMetadata(
            title = "Preview",
            artist = "Artist",
            positionMs = 1_450L,
            durationMs = 180_000L,
            isPlaying = true
        )
    }
    val sampleFrame = remember {
        AudioAnalysisFrame(
            bass = 0.58f,
            mid = 0.44f,
            treble = 0.36f,
            rms = 0.48f,
            beatIntensity = 0.55f,
            waveform = FloatArray(64) { i -> kotlin.math.sin(i * 0.35f) * 0.65f }
        )
    }

    val listState = rememberLazyListState()
    val pausePreviews = listState.isScrollInProgress

    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth().testTag("lyric_preset_preview_gallery"),
        contentPadding = PaddingValues(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(LyricEngineStyle.entries, key = { it.name }) { style ->
            val isSelected = style == selectedStyle
            val (c1Hex, c2Hex) = style.accentColorPair()
            val c1 = Color(c1Hex)
            val c2 = Color(c2Hex)
            Surface(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.16f)
                ),
                color = Color(0xFF0E131F),
                modifier = Modifier
                    .width(156.dp)
                    .clickable { onSelectStyle(style) }
                    .testTag("lyric_preset_card_${style.name.lowercase()}")
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(c1.copy(alpha = 0.22f), Color(0xFF090C14), c2.copy(alpha = 0.22f))
                                )
                            )
                    ) {
                        if (style.isExtendedPreset) {
                            LyricPresetHost(
                                style = style,
                                lyricsState = sampleLyrics,
                                playback = samplePlayback,
                                frame = sampleFrame,
                                presetConfig = presetConfig.copy(
                                    backgroundType = style.defaultBackgroundType(),
                                    adaptiveModeEnabled = false
                                ),
                                fontFamilyChoice = fontFamily,
                                albumPrimary = albumPrimary,
                                albumSecondary = albumSecondary,
                                compact = true,
                                showBackground = true,
                                showAdaptiveBadge = false,
                                paused = pausePreviews,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // Crisp representative preview for the 3 core engines
                            Column(
                                modifier = Modifier.fillMaxSize().padding(10.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = when (style) {
                                        LyricEngineStyle.MODERN -> "WORD GLOW"
                                        LyricEngineStyle.KINETIC -> "CINEMA TYPE"
                                        else -> "CLASSIC LINE"
                                    },
                                    color = c1,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                                Text(
                                    text = "Feel the rhythm",
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected preset",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = style.label,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (style.isExtendedPreset) "Preset" else "Core",
                            color = Color.White.copy(alpha = 0.54f),
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full user controls section for the 9 lyric visualizer presets:
 * Adaptive Mode, animation intensity, transition speed, background type,
 * font & typography scale/spacing, audio-reactive toggle, and Save/Load/Delete configs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricPresetControlsPanel(
    selectedStyle: LyricEngineStyle,
    presetConfig: LyricPresetConfig,
    selectedFont: LyricFontFamily,
    savedConfigs: List<SavedLyricConfiguration>,
    onUpdatePresetConfig: ((LyricPresetConfig) -> LyricPresetConfig) -> Unit,
    onSelectFont: (LyricFontFamily) -> Unit,
    onSaveConfig: (String) -> Unit,
    onApplySavedConfig: (SavedLyricConfiguration) -> Unit,
    onDeleteSavedConfig: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var presetNameInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier.fillMaxWidth().testTag("lyric_preset_controls_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Adaptive Mode Toggle
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Adaptive Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Adapts intensity & speed by detected Intro / Verse / Pre-Chorus / Chorus / Drop / Bridge / Outro using energy, beat, vocals & lyric timestamps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = presetConfig.adaptiveModeEnabled,
                    onCheckedChange = { enabled ->
                        onUpdatePresetConfig { it.copy(adaptiveModeEnabled = enabled) }
                    },
                    modifier = Modifier.testTag("adaptive_mode_switch")
                )
            }
        }

        // Audio-reactive toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Audio-Reactive Effects", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Drive bounce, glow, waveforms, and particles with live FFT energy",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = presetConfig.audioReactiveEnabled,
                onCheckedChange = { enabled ->
                    onUpdatePresetConfig { it.copy(audioReactiveEnabled = enabled) }
                },
                modifier = Modifier.testTag("audio_reactive_lyrics_switch")
            )
        }

        // Animation Intensity
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Animation Intensity", style = MaterialTheme.typography.labelLarge)
                Text("${(presetConfig.animationIntensity * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = presetConfig.animationIntensity,
                onValueChange = { v -> onUpdatePresetConfig { it.copy(animationIntensity = v) } },
                valueRange = 0.2f..1.8f,
                modifier = Modifier.testTag("preset_intensity_slider")
            )
        }

        // Transition Speed
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Transition Speed", style = MaterialTheme.typography.labelLarge)
                Text("${String.format(Locale.US, "%.1f", presetConfig.transitionSpeed)}x", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = presetConfig.transitionSpeed,
                onValueChange = { v -> onUpdatePresetConfig { it.copy(transitionSpeed = v) } },
                valueRange = 0.4f..2.0f,
                modifier = Modifier.testTag("preset_speed_slider")
            )
        }

        // Typography Scale & Letter Spacing
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Typography Scale", style = MaterialTheme.typography.labelLarge)
                Text("${(presetConfig.typographyScale * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = presetConfig.typographyScale,
                onValueChange = { v -> onUpdatePresetConfig { it.copy(typographyScale = v) } },
                valueRange = 0.7f..1.6f,
                modifier = Modifier.testTag("preset_type_scale_slider")
            )
        }
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Letter Spacing", style = MaterialTheme.typography.labelLarge)
                Text("${String.format(Locale.US, "%.1f", presetConfig.letterSpacingSp)} sp", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = presetConfig.letterSpacingSp,
                onValueChange = { v -> onUpdatePresetConfig { it.copy(letterSpacingSp = v) } },
                valueRange = -0.5f..6.0f,
                modifier = Modifier.testTag("preset_letter_spacing_slider")
            )
        }

        // Background Type selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Background Type", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LyricBackgroundType.entries.forEach { bg ->
                    FilterChip(
                        selected = presetConfig.backgroundType == bg,
                        onClick = { onUpdatePresetConfig { it.copy(backgroundType = bg) } },
                        label = { Text(bg.label) },
                        modifier = Modifier.testTag("preset_bg_chip_${bg.name.lowercase()}")
                    )
                }
            }
        }

        // Font selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Font Family", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LyricFontFamily.entries.forEach { family ->
                    FilterChip(
                        selected = selectedFont == family,
                        onClick = { onSelectFont(family) },
                        label = { Text(family.label) },
                        modifier = Modifier.testTag("preset_font_chip_${family.name.lowercase()}")
                    )
                }
            }
        }

        // Save Custom Configuration
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Saved Custom Configurations", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it.take(32) },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("save_lyric_preset_name_input")
                )
                Button(
                    onClick = {
                        onSaveConfig(presetNameInput.ifBlank { selectedStyle.shortLabel })
                        presetNameInput = ""
                    },
                    modifier = Modifier.testTag("save_lyric_preset_button")
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Save")
                }
            }

            if (savedConfigs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    savedConfigs.forEach { saved ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onApplySavedConfig(saved) }
                                .testTag("saved_lyric_preset_${saved.id}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(saved.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${saved.presetStyle.shortLabel} • ${saved.fontFamily.label}" +
                                            if (saved.config.adaptiveModeEnabled) " • Adaptive" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteSavedConfig(saved.id) },
                                    modifier = Modifier.testTag("delete_saved_lyric_preset_${saved.id}")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete saved preset")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
