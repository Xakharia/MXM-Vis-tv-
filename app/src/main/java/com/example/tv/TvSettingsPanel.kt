package com.example.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AudioInputSource
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.ReactiveVisualizerColorMode
import com.example.model.RenderEngineMode
import com.example.model.SandBassPulseMode
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.remote.AudioMode
import com.example.remote.RemoteConstants
import com.example.remote.TvHostUiState
import com.example.remote.TvPerformanceProfile
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

private enum class TvSettingsPage(val title: String) {
    ROOT("Settings"),
    STYLES("Visualizer Styles"),
    COLORS("Colors & Backdrop"),
    TUNING("Visual Tuning"),
    DEPTH("Depth & 3D Physics"),
    LYRICS("Lyrics"),
    VIDEOS("Videos"),
    AUDIO("Audio & Sync"),
    TV_HOST("TV Host")
}

private val BG_HEX_PRESETS = listOf(
    0xFF070911L to "Obsidian",
    0xFF000000L to "True Black",
    0xFF0B1426L to "Deep Navy",
    0xFF170B24L to "Plum",
    0xFF091B18L to "Pine"
)

/**
 * Slide-in right settings panel (40% width) keeping the live visualizer visible behind it.
 * Every phone setting and TV host setting is navigable strictly with D-pad + OK + Back.
 */
@Composable
fun TvSettingsPanel(
    visible: Boolean,
    config: VisualizerConfig,
    tvUi: TvHostUiState,
    syncOffsetMs: Long,
    isForceTvMode: Boolean,
    onClose: () -> Unit,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onSelectStyle: (Int) -> Unit,
    onToggleFavorite: (Int) -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onSelectVideo: (String) -> Unit,
    onSetAutoHide: (Int) -> Unit,
    onSetCacheLimitMb: (Int) -> Unit,
    onSetLatencyMs: (Int) -> Unit,
    onSetTvProfile: (TvPerformanceProfile) -> Unit = {},
    onRunDiagnostics: () -> Unit = {},
    onRequestClearCache: () -> Unit,
    onRequestForgetAll: () -> Unit,
    onExitForceTvMode: () -> Unit,
    onToggleTvLyrics: (Boolean) -> Unit = {},
    onSetTvRenderEngine: (RenderEngineMode) -> Unit = {},
    onSetTvRenderResolution: (com.example.remote.TvRenderResolution) -> Unit = {},
    onToggleFpsOverlay: (Boolean) -> Unit = {},
    onApplyRecommendedEngine: (RenderEngineMode) -> Unit = {},
    activeInputSource: AudioInputSource = AudioInputSource.REMOTE_STREAM,
    engineStatus: String = "",
    volumePercent: Int = 50,
    isVolumeMuted: Boolean = false,
    isVolumeFixed: Boolean = false,
    onSetTvAudioMode: (AudioMode) -> Unit = {},
    onSetTvAnalysisMode: (com.example.remote.TvAnalysisMode) -> Unit = {},
    onSelectTvInputSource: (AudioInputSource) -> Unit = {},
    onPickLocalAudioFileOnTv: () -> Unit = {},
    fastFlatMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    var page by remember { mutableStateOf(TvSettingsPage.ROOT) }
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(visible, page) {
        if (visible) {
            runCatching { firstItemFocus.requestFocus() }
        } else {
            page = TvSettingsPage.ROOT
        }
    }

    BackHandler(enabled = visible) {
        if (page != TvSettingsPage.ROOT) {
            page = TvSettingsPage.ROOT
        } else {
            onClose()
        }
    }

    val glass = com.example.ui.components.LocalGlassStyleConfig.current
    val useAnimations = glass.animationsEnabled && !fastFlatMode
    val panelColor = if (fastFlatMode || !glass.enabled) {
        Color(0xFF0B101B)
    } else {
        com.example.ui.components.glassContainerColor(
            fallback = Color(0xE80A0F1A),
            alphaBoost = 0.16f
        )
    }
    val panelBorder = if (fastFlatMode || !glass.enabled) {
        BorderStroke(1.dp, Color(0xFF28344B))
    } else {
        com.example.ui.components.glassBorderStroke(width = 1.dp)
    }
    AnimatedVisibility(
        visible = visible,
        enter = if (useAnimations) {
            slideInHorizontally(
                animationSpec = com.example.ui.components.bouncyMenuSpring(),
                initialOffsetX = { it }
            ) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180))
        } else androidx.compose.animation.EnterTransition.None,
        exit = if (useAnimations) {
            slideOutHorizontally(targetOffsetX = { it }) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
        } else androidx.compose.animation.ExitTransition.None,
        modifier = modifier
    ) {
        Surface(
            color = panelColor,
            border = panelBorder,
            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
            modifier = Modifier
                .fillMaxWidth(0.42f)
                .fillMaxHeight()
                .testTag("tv_settings_panel")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (page != TvSettingsPage.ROOT) {
                        TvFocusableSurface(
                            onClick = { page = TvSettingsPage.ROOT },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                        }
                    }
                    Text(
                        text = page.title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Back",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }

                // Content
                when (page) {
                    TvSettingsPage.ROOT -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            item {
                                TvNavRow(
                                    title = "Visualizer Styles",
                                    subtitle = config.activeStyle.title,
                                    onClick = { page = TvSettingsPage.STYLES },
                                    modifier = Modifier.focusRequester(firstItemFocus)
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Colors & Backdrop",
                                    subtitle = config.colorScheme.label,
                                    onClick = { page = TvSettingsPage.COLORS }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Visual Tuning",
                                    subtitle = "${config.renderEngineMode.label} • ${config.targetFps} FPS",
                                    onClick = { page = TvSettingsPage.TUNING }
                                )
                            }
                            if (tvUi.tvProfile.depth3dEnabled) {
                                item {
                                    TvNavRow(
                                        title = "Depth & 3D Physics",
                                        subtitle = config.depthMaterial.label,
                                        onClick = { page = TvSettingsPage.DEPTH }
                                    )
                                }
                            }
                            item {
                                TvNavRow(
                                    title = "Lyrics",
                                    subtitle = "${config.lyricEngineStyle.label} • ${if (config.showLyricsOverlay) "On" else "Off"}",
                                    onClick = { page = TvSettingsPage.LYRICS }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Videos",
                                    subtitle = config.activeVideo().title,
                                    onClick = { page = TvSettingsPage.VIDEOS }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Audio & Sync",
                                    subtitle = "${tvUi.audioMode.label} • ${activeInputSource.label}",
                                    onClick = { page = TvSettingsPage.AUDIO }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "TV Host",
                                    subtitle = "${tvUi.tvProfile.shortLabel} • Code ${tvUi.pairingCode}",
                                    onClick = { page = TvSettingsPage.TV_HOST }
                                )
                            }
                        }
                    }

                    TvSettingsPage.STYLES -> {
                        TvToggleRow(
                            title = "Favorites Only",
                            checked = config.favoritesOnlyMode,
                            onToggle = {
                                onUpdateConfig { cfg ->
                                    if (!cfg.favoritesOnlyMode && cfg.favoriteStyleIndices.isEmpty()) {
                                        cfg.copy(favoritesOnlyMode = true, favoriteStyleIndices = setOf(cfg.styleIndex))
                                    } else {
                                        cfg.copy(favoritesOnlyMode = !cfg.favoritesOnlyMode)
                                    }
                                }
                            },
                            modifier = Modifier.focusRequester(firstItemFocus)
                        )
                        Text(
                            text = "OK selects • Hold OK or Yellow toggles favorite",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                        val visibleStyles = remember(tvUi.tvProfile.depth3dEnabled) {
                            if (tvUi.tvProfile.depth3dEnabled) {
                                VisualizerStyle.entries
                            } else {
                                VisualizerStyle.entries.filterNot { it == VisualizerStyle.DEPTH_STAGE || it == VisualizerStyle.GAUSSIAN_3D_SPLAT }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(visibleStyles, key = { it.index }) { style ->
                                val selected = config.styleIndex == style.index
                                val fav = style.index in config.favoriteStyleIndices
                                TvFocusableSurface(
                                    onClick = { onSelectStyle(style.index) },
                                    onLongClick = { onToggleFavorite(style.index) },
                                    containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color(0xCC141B29)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = style.category.label,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Icon(
                                                imageVector = if (fav) Icons.Default.Star else Icons.Default.StarBorder,
                                                contentDescription = null,
                                                tint = if (fav) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.45f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            text = style.title,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TvSettingsPage.COLORS -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                TvOptionCycleRow(
                                    title = "Color Palette",
                                    valueLabel = config.colorScheme.label,
                                    onPrev = {
                                        val all = VisualizerColorScheme.entries
                                        val i = (all.indexOf(config.colorScheme) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(colorScheme = all[i]) }
                                    },
                                    onNext = {
                                        val all = VisualizerColorScheme.entries
                                        val i = (all.indexOf(config.colorScheme) + 1) % all.size
                                        onUpdateConfig { it.copy(colorScheme = all[i]) }
                                    },
                                    modifier = Modifier.focusRequester(firstItemFocus)
                                )
                            }
                            item {
                                val bgIdx = BG_HEX_PRESETS.indexOfFirst { it.first == config.backgroundHex }.coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Background",
                                    valueLabel = BG_HEX_PRESETS[bgIdx].second,
                                    onPrev = {
                                        val n = (bgIdx - 1 + BG_HEX_PRESETS.size) % BG_HEX_PRESETS.size
                                        onUpdateConfig { it.copy(backgroundHex = BG_HEX_PRESETS[n].first) }
                                    },
                                    onNext = {
                                        val n = (bgIdx + 1) % BG_HEX_PRESETS.size
                                        onUpdateConfig { it.copy(backgroundHex = BG_HEX_PRESETS[n].first) }
                                    }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Pure Black OLED",
                                    checked = config.useOledBlackBg,
                                    onToggle = { onUpdateConfig { it.copy(useOledBlackBg = !it.useOledBlackBg) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Artwork Backdrop Visibility",
                                    value = config.effectiveAlbumArtVisibility,
                                    valueRange = 0f..1f,
                                    step = 0.05f,
                                    valueText = "${(config.effectiveAlbumArtVisibility * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(albumArtVisibility = v, showAlbumArtBg = v > 0.005f) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Reactive Stem Color Mode",
                                    valueLabel = config.reactiveColorMode.label,
                                    onPrev = {
                                        val all = ReactiveVisualizerColorMode.entries
                                        val n = (all.indexOf(config.reactiveColorMode) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(reactiveColorMode = all[n]) }
                                    },
                                    onNext = {
                                        val all = ReactiveVisualizerColorMode.entries
                                        val n = (all.indexOf(config.reactiveColorMode) + 1) % all.size
                                        onUpdateConfig { it.copy(reactiveColorMode = all[n]) }
                                    }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Show Track Overlay",
                                    checked = config.showTrackOverlay,
                                    onToggle = { onUpdateConfig { it.copy(showTrackOverlay = !it.showTrackOverlay) } }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Show Clock Overlay",
                                    checked = config.showClockOverlay,
                                    onToggle = { onUpdateConfig { it.copy(showClockOverlay = !it.showClockOverlay) } }
                                )
                            }
                        }
                    }

                    TvSettingsPage.TUNING -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                val engines = RenderEngineMode.entries
                                val curIdx = engines.indexOf(config.renderEngineMode).coerceAtLeast(0)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TvOptionCycleRow(
                                        title = "Render Engine",
                                        valueLabel = config.renderEngineMode.label,
                                        onPrev = {
                                            val next = engines[(curIdx - 1 + engines.size) % engines.size]
                                            onSetTvRenderEngine(next)
                                            onUpdateConfig { it.copy(renderEngineMode = next) }
                                        },
                                        onNext = {
                                            val next = engines[(curIdx + 1) % engines.size]
                                            onSetTvRenderEngine(next)
                                            onUpdateConfig { it.copy(renderEngineMode = next) }
                                        },
                                        modifier = Modifier
                                            .focusRequester(firstItemFocus)
                                            .testTag("tv_render_engine_cycle")
                                    )
                                    Text(
                                        text = config.renderEngineMode.subtitle,
                                        fontSize = 11.sp,
                                        color = Color.White.copy(alpha = 0.62f),
                                        modifier = Modifier.padding(horizontal = 6.dp)
                                    )
                                }
                            }
                            item {
                                val resOpts = com.example.remote.TvRenderResolution.entries
                                val curIdx = resOpts.indexOf(tvUi.tvRenderResolution).coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Render Resolution",
                                    valueLabel = tvUi.tvRenderResolution.label,
                                    onPrev = { onSetTvRenderResolution(resOpts[(curIdx - 1 + resOpts.size) % resOpts.size]) },
                                    onNext = { onSetTvRenderResolution(resOpts[(curIdx + 1) % resOpts.size]) },
                                    modifier = Modifier.testTag("tv_render_resolution_cycle")
                                )
                            }
                            item {
                                val fpsOpts = ALLOWED_FPS_OPTIONS.filter { it <= 60 }
                                val curIdx = fpsOpts.indexOf(config.targetFps).coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Frame Rate (TV Max 60)",
                                    valueLabel = "${config.targetFps.coerceAtMost(60)} FPS",
                                    onPrev = {
                                        val n = (curIdx - 1 + fpsOpts.size) % fpsOpts.size
                                        onUpdateConfig { it.copy(targetFps = fpsOpts[n]) }
                                    },
                                    onNext = {
                                        val n = (curIdx + 1) % fpsOpts.size
                                        onUpdateConfig { it.copy(targetFps = fpsOpts[n]) }
                                    }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Show Actual FPS",
                                    subtitle = "Display live rendered FPS in the top-left corner",
                                    checked = tvUi.showFpsOverlay,
                                    onToggle = { onToggleFpsOverlay(!tvUi.showFpsOverlay) },
                                    modifier = Modifier.testTag("tv_fps_overlay_toggle")
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Intensity",
                                    value = config.intensity,
                                    valueRange = 0.3f..2.0f,
                                    step = 0.1f,
                                    valueText = "%.1fx".format(Locale.US, config.intensity),
                                    onChange = { v -> onUpdateConfig { it.copy(intensity = v) } }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Auto Sensitivity",
                                    subtitle = "Normalize music & drum gain for quiet or loud tracks",
                                    checked = config.autoSensitivityEnabled,
                                    onToggle = {
                                        onUpdateConfig { it.copy(autoSensitivityEnabled = !it.autoSensitivityEnabled) }
                                    }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Sensitivity",
                                    value = config.sensitivity,
                                    valueRange = 0.4f..2.5f,
                                    step = 0.1f,
                                    valueText = if (config.autoSensitivityEnabled) "Auto" else "%.1fx".format(Locale.US, config.sensitivity),
                                    onChange = { v -> onUpdateConfig { it.copy(sensitivity = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Drum Sensitivity",
                                    value = config.drumSensitivity,
                                    valueRange = 0.3f..2.5f,
                                    step = 0.1f,
                                    valueText = if (config.autoSensitivityEnabled) "Auto" else "%.1fx".format(Locale.US, config.drumSensitivity),
                                    onChange = { v -> onUpdateConfig { it.copy(drumSensitivity = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Frequency Tilt",
                                    value = config.frequencyTilt,
                                    valueRange = -1f..1f,
                                    step = 0.1f,
                                    valueText = "%.1f".format(Locale.US, config.frequencyTilt),
                                    onChange = { v -> onUpdateConfig { it.copy(frequencyTilt = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Animation Speed",
                                    value = config.animationSpeed,
                                    valueRange = 0.3f..2.0f,
                                    step = 0.1f,
                                    valueText = "%.1fx".format(Locale.US, config.animationSpeed),
                                    onChange = { v -> onUpdateConfig { it.copy(animationSpeed = v) } }
                                )
                            }
                            if (tvUi.tvProfile.bloomPasses > 0 || tvUi.tvProfile.blurEnabled) {
                                item {
                                    TvSliderRow(
                                        title = "Glow / Blur",
                                        value = config.glowBlur,
                                        valueRange = 0f..1f,
                                        step = 0.05f,
                                        valueText = "${(config.glowBlur * 100).toInt()}%",
                                        onChange = { v -> onUpdateConfig { it.copy(glowBlur = v) } }
                                    )
                                }
                            }
                            item {
                                TvSliderRow(
                                    title = "Brightness",
                                    value = config.brightness,
                                    valueRange = 0.2f..1f,
                                    step = 0.05f,
                                    valueText = "${(config.brightness * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(brightness = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Transparency",
                                    value = config.transparency,
                                    valueRange = 0.2f..1f,
                                    step = 0.05f,
                                    valueText = "${(config.transparency * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(transparency = v) } }
                                )
                            }
                        }
                    }

                    TvSettingsPage.DEPTH -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                TvOptionCycleRow(
                                    title = "Depth Material",
                                    valueLabel = config.depthMaterial.label,
                                    onPrev = {
                                        val all = DepthMaterial.entries
                                        val n = (all.indexOf(config.depthMaterial) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(depthMaterial = all[n]) }
                                    },
                                    onNext = {
                                        val all = DepthMaterial.entries
                                        val n = (all.indexOf(config.depthMaterial) + 1) % all.size
                                        onUpdateConfig { it.copy(depthMaterial = all[n]) }
                                    },
                                    modifier = Modifier.focusRequester(firstItemFocus)
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Depth Strength",
                                    value = config.depthStrength,
                                    valueRange = 0f..2f,
                                    step = 0.1f,
                                    valueText = "%.1fx".format(Locale.US, config.depthStrength),
                                    onChange = { v -> onUpdateConfig { it.copy(depthStrength = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Movement Amount",
                                    value = config.depthMovementAmount,
                                    valueRange = 0f..2f,
                                    step = 0.1f,
                                    valueText = "%.1fx".format(Locale.US, config.depthMovementAmount),
                                    onChange = { v -> onUpdateConfig { it.copy(depthMovementAmount = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Gaussian Splat Density",
                                    value = config.gaussianSplatDensity,
                                    valueRange = 0.6f..1.4f,
                                    step = 0.1f,
                                    valueText = "%.1fx".format(Locale.US, config.gaussianSplatDensity),
                                    onChange = { v -> onUpdateConfig { it.copy(gaussianSplatDensity = v) } }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Stereo 3D Depth & Shadows",
                                    checked = config.stereo3dDepthEnabled,
                                    onToggle = { onUpdateConfig { it.copy(stereo3dDepthEnabled = !it.stereo3dDepthEnabled) } }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Sand Bass Pulse",
                                    checked = config.sandBassPulseEnabled,
                                    onToggle = { onUpdateConfig { it.copy(sandBassPulseEnabled = !it.sandBassPulseEnabled) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Sand Pulse Mode",
                                    valueLabel = config.sandBassPulseMode.label,
                                    onPrev = {
                                        val all = SandBassPulseMode.entries
                                        val n = (all.indexOf(config.sandBassPulseMode) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(sandBassPulseMode = all[n]) }
                                    },
                                    onNext = {
                                        val all = SandBassPulseMode.entries
                                        val n = (all.indexOf(config.sandBassPulseMode) + 1) % all.size
                                        onUpdateConfig { it.copy(sandBassPulseMode = all[n]) }
                                    }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Fire Origin",
                                    valueLabel = config.fireOrigin.label,
                                    onPrev = {
                                        val all = FireOrigin.entries
                                        val n = (all.indexOf(config.fireOrigin) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(fireOrigin = all[n]) }
                                    },
                                    onNext = {
                                        val all = FireOrigin.entries
                                        val n = (all.indexOf(config.fireOrigin) + 1) % all.size
                                        onUpdateConfig { it.copy(fireOrigin = all[n]) }
                                    }
                                )
                            }
                        }
                    }

                    TvSettingsPage.LYRICS -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                TvToggleRow(
                                    title = "Show Lyrics Overlay",
                                    checked = config.showLyricsOverlay,
                                    onToggle = {
                                        val next = !config.showLyricsOverlay
                                        onToggleTvLyrics(next)
                                        onUpdateConfig { it.copy(showLyricsOverlay = next) }
                                    },
                                    modifier = Modifier.focusRequester(firstItemFocus)
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Lyric Engine",
                                    valueLabel = config.lyricEngineStyle.label,
                                    onPrev = {
                                        val all = LyricEngineStyle.entries
                                        val n = (all.indexOf(config.lyricEngineStyle) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(lyricEngineStyle = all[n]) }
                                    },
                                    onNext = {
                                        val all = LyricEngineStyle.entries
                                        val n = (all.indexOf(config.lyricEngineStyle) + 1) % all.size
                                        onUpdateConfig { it.copy(lyricEngineStyle = all[n]) }
                                    }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Sync Offset",
                                    value = syncOffsetMs.toFloat(),
                                    valueRange = -5000f..5000f,
                                    step = 100f,
                                    valueText = "${syncOffsetMs} ms",
                                    onChange = { v -> onAdjustLyricsOffset(v.toLong() - syncOffsetMs) }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Font Family",
                                    valueLabel = config.lyricFontFamily.label,
                                    onPrev = {
                                        val all = LyricFontFamily.entries
                                        val n = (all.indexOf(config.lyricFontFamily) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(lyricFontFamily = all[n]) }
                                    },
                                    onNext = {
                                        onUpdateConfig { it.copy(lyricFontFamily = it.lyricFontFamily.next()) }
                                    }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Font Size",
                                    valueLabel = config.lyricFontSize.label,
                                    onPrev = {
                                        val all = LyricFontSize.entries
                                        val n = (all.indexOf(config.lyricFontSize) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(lyricFontSize = all[n]) }
                                    },
                                    onNext = { onUpdateConfig { it.copy(lyricFontSize = it.lyricFontSize.next()) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Modern Style",
                                    valueLabel = config.modernLyricAnimationStyle.label,
                                    onPrev = {
                                        val all = ModernLyricAnimationStyle.entries
                                        val n = (all.indexOf(config.modernLyricAnimationStyle) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(modernLyricAnimationStyle = all[n]) }
                                    },
                                    onNext = { onUpdateConfig { it.copy(modernLyricAnimationStyle = it.modernLyricAnimationStyle.next()) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Word Mode",
                                    valueLabel = config.modernLyricWordMode.label,
                                    onPrev = { onUpdateConfig { it.copy(modernLyricWordMode = it.modernLyricWordMode.next()) } },
                                    onNext = { onUpdateConfig { it.copy(modernLyricWordMode = it.modernLyricWordMode.next()) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Word Zoom",
                                    valueLabel = config.wordZoomLevel.label,
                                    onPrev = { onUpdateConfig { it.copy(wordZoomLevel = it.wordZoomLevel.next()) } },
                                    onNext = { onUpdateConfig { it.copy(wordZoomLevel = it.wordZoomLevel.next()) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Big Lyric Animation",
                                    valueLabel = config.bigLyricAnimation.label,
                                    onPrev = {
                                        val all = BigLyricAnimation.entries
                                        val n = (all.indexOf(config.bigLyricAnimation) - 1 + all.size) % all.size
                                        onUpdateConfig { it.copy(bigLyricAnimation = all[n]) }
                                    },
                                    onNext = { onUpdateConfig { it.copy(bigLyricAnimation = it.bigLyricAnimation.next()) } }
                                )
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Big Lyric Color",
                                    valueLabel = config.bigLyricColor.label,
                                    onPrev = { onUpdateConfig { it.copy(bigLyricColor = it.bigLyricColor.next()) } },
                                    onNext = { onUpdateConfig { it.copy(bigLyricColor = it.bigLyricColor.next()) } }
                                )
                            }
                            if (tvUi.tvProfile.smokeEnabled) {
                                item {
                                    TvOptionCycleRow(
                                        title = "Visual Effect",
                                        valueLabel = config.lyricVisualEffect.label,
                                        onPrev = { onUpdateConfig { it.copy(lyricVisualEffect = it.lyricVisualEffect.next()) } },
                                        onNext = { onUpdateConfig { it.copy(lyricVisualEffect = it.lyricVisualEffect.next()) } }
                                    )
                                }
                            }
                            item {
                                TvOptionCycleRow(
                                    title = "Cinema Color",
                                    valueLabel = config.cinemaColorMode.label,
                                    onPrev = { onUpdateConfig { it.copy(cinemaColorMode = it.cinemaColorMode.next()) } },
                                    onNext = { onUpdateConfig { it.copy(cinemaColorMode = it.cinemaColorMode.next()) } }
                                )
                            }
                            if (tvUi.tvProfile.bloomPasses > 0) {
                                item {
                                    TvOptionCycleRow(
                                        title = "Neon Style",
                                        valueLabel = config.modernLyricNeonStyle.label,
                                        onPrev = { onUpdateConfig { it.copy(modernLyricNeonStyle = it.modernLyricNeonStyle.next()) } },
                                        onNext = { onUpdateConfig { it.copy(modernLyricNeonStyle = it.modernLyricNeonStyle.next()) } }
                                    )
                                }
                            }
                            if (tvUi.tvProfile.animationsEnabled) {
                                item {
                                    TvOptionCycleRow(
                                        title = "Transition",
                                        valueLabel = config.lyricTransitionEffect.label,
                                        onPrev = { onUpdateConfig { it.copy(lyricTransitionEffect = it.lyricTransitionEffect.next()) } },
                                        onNext = { onUpdateConfig { it.copy(lyricTransitionEffect = it.lyricTransitionEffect.next()) } }
                                    )
                                }
                            }
                            item {
                                TvSliderRow(
                                    title = "Position X",
                                    value = config.modernLyricOffsetX,
                                    valueRange = -0.42f..0.42f,
                                    step = 0.01f,
                                    valueText = "${(config.modernLyricOffsetX * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(modernLyricOffsetX = v, bigLyricOffsetX = v) } }
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Position Y",
                                    value = config.modernLyricOffsetY,
                                    valueRange = -0.42f..0.42f,
                                    step = 0.01f,
                                    valueText = "${(config.modernLyricOffsetY * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(modernLyricOffsetY = v, bigLyricOffsetY = v) } }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Reset Lyric Position",
                                    subtitle = "Center X and Y offsets",
                                    onClick = {
                                        onUpdateConfig {
                                            it.copy(
                                                modernLyricOffsetX = 0f,
                                                modernLyricOffsetY = 0f,
                                                bigLyricOffsetX = 0f,
                                                bigLyricOffsetY = 0f
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }

                    TvSettingsPage.VIDEOS -> {
                        Text(
                            text = stringResource(R.string.tv_video_phone_only_note),
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.68f)
                        )
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(BUNDLED_VISUALIZER_VIDEOS.size) { idx ->
                                val vid = BUNDLED_VISUALIZER_VIDEOS[idx]
                                val selected = config.selectedVideoId == vid.id
                                TvFocusableSurface(
                                    onClick = {
                                        onSelectVideo(vid.id)
                                        onSelectStyle(VisualizerStyle.VIDEO_BACKGROUND.index)
                                    },
                                    containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color(0xCC141B29),
                                    modifier = if (idx == 0) Modifier.focusRequester(firstItemFocus) else Modifier
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(vid.title, fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("Built-in loop", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
                                        }
                                    }
                                }
                            }
                            items(tvUi.phoneVideoLibrary.size) { idx ->
                                val remoteVid = tvUi.phoneVideoLibrary[idx]
                                val cached = remoteVid.sha256 in tvUi.cachedMediaHashes
                                val selected = config.selectedVideoId == remoteVid.id
                                TvFocusableSurface(
                                    onClick = {
                                        onSelectVideo(remoteVid.id)
                                        onSelectStyle(VisualizerStyle.VIDEO_BACKGROUND.index)
                                    },
                                    containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color(0xCC141B29)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (cached) Icons.Default.Movie else Icons.Default.CloudDownload,
                                            contentDescription = null,
                                            tint = if (cached) MaterialTheme.colorScheme.primary else Color(0xFFFFB74D)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(remoteVid.title, fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                if (cached) "Cached on TV" else "Tap to download from phone",
                                                fontSize = 13.sp,
                                                color = Color.White.copy(alpha = 0.6f)
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                TvSliderRow(
                                    title = "Video Brightness",
                                    value = config.videoBrightness,
                                    valueRange = 0.2f..1.0f,
                                    step = 0.05f,
                                    valueText = "${(config.videoBrightness * 100).toInt()}%",
                                    onChange = { v -> onUpdateConfig { it.copy(videoBrightness = v) } }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Video Bass Pulse",
                                    checked = config.videoBassBoostEnabled,
                                    onToggle = { onUpdateConfig { it.copy(videoBassBoostEnabled = !it.videoBassBoostEnabled) } }
                                )
                            }
                        }
                    }

                    TvSettingsPage.AUDIO -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White.copy(alpha = 0.08f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isVolumeMuted || volumePercent == 0) {
                                                Icons.AutoMirrored.Filled.VolumeOff
                                            } else {
                                                Icons.AutoMirrored.Filled.VolumeUp
                                            },
                                            contentDescription = "TV volume",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Actual TV Volume", fontSize = 13.sp, color = Color.White.copy(alpha = 0.68f))
                                            if (isVolumeFixed) {
                                                Text(
                                                    "Fixed output (control on TV/soundbar)",
                                                    fontSize = 11.sp,
                                                    color = Color(0xFFFFB74D)
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (isVolumeMuted || volumePercent == 0) "Muted" else "$volumePercent%",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                            item {
                                Text(
                                    text = "Playback / Audio Mode",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            AudioMode.entries.forEachIndexed { idx, mode ->
                                item(key = "tv_audio_mode_${mode.name}") {
                                    val selected = tvUi.audioMode == mode
                                    TvFocusableSurface(
                                        onClick = { onSetTvAudioMode(mode) },
                                        shape = RoundedCornerShape(14.dp),
                                        containerColor = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            Color.White.copy(alpha = 0.06f)
                                        },
                                        unfocusedBorderColor = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .then(if (idx == 0) Modifier.focusRequester(firstItemFocus) else Modifier)
                                            .testTag("tv_audio_mode_${mode.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = mode.label,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (selected) {
                                                Text(
                                                    text = "Active",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                Text(
                                    text = "Phone → TV Music Analysis",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            com.example.remote.TvAnalysisMode.entries.forEach { aMode ->
                                item(key = "tv_analysis_mode_${aMode.name}") {
                                    val selected = tvUi.tvAnalysisMode == aMode
                                    TvFocusableSurface(
                                        onClick = { onSetTvAnalysisMode(aMode) },
                                        shape = RoundedCornerShape(14.dp),
                                        containerColor = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            Color.White.copy(alpha = 0.06f)
                                        },
                                        unfocusedBorderColor = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .testTag("tv_analysis_mode_${aMode.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = aMode.label,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White
                                                )
                                                Text(
                                                    text = aMode.subtitle,
                                                    fontSize = 11.sp,
                                                    color = Color.White.copy(alpha = 0.65f)
                                                )
                                            }
                                            if (selected) {
                                                Text(
                                                    text = "Active",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                Text(
                                    text = "TV Visualizer Input Source",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            if (engineStatus.isNotBlank()) {
                                item {
                                    Text(
                                        text = engineStatus,
                                        fontSize = 12.sp,
                                        color = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                            AudioInputSource.entries.forEach { src ->
                                item(key = "tv_input_${src.name}") {
                                    val selected = activeInputSource == src
                                    val unsupported = src == AudioInputSource.PLAYBACK_CAPTURE && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                                    val icon = when (src) {
                                        AudioInputSource.REMOTE_STREAM -> Icons.Default.PhoneAndroid
                                        AudioInputSource.EXTERNAL_SESSION -> Icons.Default.GraphicEq
                                        AudioInputSource.MICROPHONE -> Icons.Default.Mic
                                        AudioInputSource.PLAYBACK_CAPTURE -> Icons.AutoMirrored.Filled.ScreenShare
                                        AudioInputSource.LOCAL_FILE -> Icons.Default.AudioFile
                                    }
                                    TvFocusableSurface(
                                        onClick = {
                                            if (!unsupported) {
                                                if (src == AudioInputSource.LOCAL_FILE) {
                                                    onPickLocalAudioFileOnTv()
                                                } else {
                                                    onSelectTvInputSource(src)
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        containerColor = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            Color.White.copy(alpha = 0.06f)
                                        },
                                        unfocusedBorderColor = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 60.dp)
                                            .testTag("tv_input_option_${src.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = if (unsupported) {
                                                    Color.White.copy(alpha = 0.35f)
                                                } else if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    Color.White.copy(alpha = 0.78f)
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = src.label,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (unsupported) {
                                                        Color.White.copy(alpha = 0.45f)
                                                    } else if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        Color.White
                                                    }
                                                )
                                                Text(
                                                    text = if (unsupported) {
                                                        "Requires Android 10+"
                                                    } else if (src == AudioInputSource.LOCAL_FILE) {
                                                        "Browse and play an audio file on this TV"
                                                    } else {
                                                        src.description
                                                    },
                                                    fontSize = 11.sp,
                                                    color = Color.White.copy(alpha = if (unsupported) 0.38f else 0.66f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (selected) {
                                                Text(
                                                    text = "Active",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                Text(
                                    text = "Note: Physical HDMI/AV TV inputs cannot be switched or analyzed by standard Android TV apps.",
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.50f),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            item {
                                TvSliderRow(
                                    title = "Visual Latency",
                                    value = tvUi.remoteLatencyMs.toFloat(),
                                    valueRange = -500f..500f,
                                    step = 25f,
                                    valueText = "${tvUi.remoteLatencyMs} ms",
                                    onChange = { v -> onSetLatencyMs(v.toInt()) }
                                )
                            }
                        }
                    }

                    TvSettingsPage.TV_HOST -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White.copy(alpha = 0.08f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(tvUi.tvName, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        Text(
                                            text = "${tvUi.ipAddress}:${tvUi.port}  •  Code ${tvUi.pairingCode}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            item {
                                Text(
                                    text = "Performance Profile",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            TvPerformanceProfile.entries.forEachIndexed { idx, prof ->
                                item(key = "tv_profile_${prof.name}") {
                                    val selected = tvUi.tvProfile == prof
                                    TvFocusableSurface(
                                        onClick = { onSetTvProfile(prof) },
                                        shape = RoundedCornerShape(14.dp),
                                        containerColor = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            Color.White.copy(alpha = 0.06f)
                                        },
                                        unfocusedBorderColor = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 60.dp)
                                            .then(if (idx == 0) Modifier.focusRequester(firstItemFocus) else Modifier)
                                            .testTag("tv_profile_option_${prof.name.lowercase()}")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = prof.label,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White
                                                )
                                                if (selected) {
                                                    Text(
                                                        text = "Active",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            Text(
                                                text = prof.summary,
                                                fontSize = 12.sp,
                                                color = Color.White.copy(alpha = 0.72f)
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                val engines = RenderEngineMode.entries
                                val curIdx = engines.indexOf(config.renderEngineMode).coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Graphics Engine",
                                    valueLabel = config.renderEngineMode.label,
                                    onPrev = {
                                        val next = engines[(curIdx - 1 + engines.size) % engines.size]
                                        onSetTvRenderEngine(next)
                                        onUpdateConfig { it.copy(renderEngineMode = next) }
                                    },
                                    onNext = {
                                        val next = engines[(curIdx + 1) % engines.size]
                                        onSetTvRenderEngine(next)
                                        onUpdateConfig { it.copy(renderEngineMode = next) }
                                    },
                                    modifier = Modifier.testTag("tv_host_graphics_engine_cycle")
                                )
                            }
                            item {
                                val resOpts = com.example.remote.TvRenderResolution.entries
                                val curIdx = resOpts.indexOf(tvUi.tvRenderResolution).coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Render Resolution",
                                    valueLabel = tvUi.tvRenderResolution.label,
                                    onPrev = { onSetTvRenderResolution(resOpts[(curIdx - 1 + resOpts.size) % resOpts.size]) },
                                    onNext = { onSetTvRenderResolution(resOpts[(curIdx + 1) % resOpts.size]) },
                                    modifier = Modifier.testTag("tv_host_resolution_cycle")
                                )
                            }
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White.copy(alpha = 0.05f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = tvUi.tvDiagnosticsSummary,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        color = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            tvUi.tvRecommendedEngine?.let { recEngine ->
                                if (recEngine != config.renderEngineMode) {
                                    item(key = "tv_apply_rec_engine") {
                                        TvNavRow(
                                            title = "Use Recommended: ${recEngine.label}",
                                            subtitle = recEngine.subtitle,
                                            onClick = { onApplyRecommendedEngine(recEngine) }
                                        )
                                    }
                                }
                            }
                            item {
                                TvNavRow(
                                    title = if (tvUi.isRunningDiagnostics) "Running Hardware Check…" else "Run Hardware Diagnostics",
                                    subtitle = "Measure GPU, Vulkan, GL vs 2D speed & pick best match",
                                    onClick = onRunDiagnostics
                                )
                            }
                            item {
                                val opts = RemoteConstants.AUTO_HIDE_OPTIONS_SEC
                                val i = opts.indexOf(tvUi.autoHideSeconds).coerceAtLeast(0)
                                TvOptionCycleRow(
                                    title = "Auto-hide Player Bar",
                                    valueLabel = if (tvUi.autoHideSeconds == 0) "Off" else "${tvUi.autoHideSeconds}s",
                                    onPrev = { onSetAutoHide(opts[(i - 1 + opts.size) % opts.size]) },
                                    onNext = { onSetAutoHide(opts[(i + 1) % opts.size]) }
                                )
                            }
                            item {
                                TvToggleRow(
                                    title = "Show Actual FPS",
                                    subtitle = "Display live rendered FPS in the top-left corner",
                                    checked = tvUi.showFpsOverlay,
                                    onToggle = { onToggleFpsOverlay(!tvUi.showFpsOverlay) }
                                )
                            }
                            item {
                                val opts = RemoteConstants.CACHE_LIMIT_OPTIONS_MB
                                val i = opts.indexOf(tvUi.cacheLimitMb).coerceAtLeast(2)
                                TvOptionCycleRow(
                                    title = "Cache Size Limit",
                                    valueLabel = if (tvUi.cacheLimitMb >= 1024) "${tvUi.cacheLimitMb / 1024} GB" else "${tvUi.cacheLimitMb} MB",
                                    onPrev = { onSetCacheLimitMb(opts[(i - 1 + opts.size) % opts.size]) },
                                    onNext = { onSetCacheLimitMb(opts[(i + 1) % opts.size]) }
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Clear Cache",
                                    subtitle = "Currently using ${tvUi.cacheUsedMb} MB",
                                    onClick = onRequestClearCache
                                )
                            }
                            item {
                                TvNavRow(
                                    title = "Forget All Phones",
                                    subtitle = "Revoke access & generate a new pairing code",
                                    onClick = onRequestForgetAll
                                )
                            }
                            if (isForceTvMode) {
                                item {
                                    TvNavRow(
                                        title = "Exit Force TV Mode",
                                        subtitle = "Return to the standard phone UI",
                                        onClick = onExitForceTvMode
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
