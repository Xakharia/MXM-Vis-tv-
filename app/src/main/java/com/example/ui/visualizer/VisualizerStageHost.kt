package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricEngineStyle
import com.example.model.LyricLine
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.RenderEngineMode
import com.example.model.SyncedLyrics
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.remote.TvPerformanceProfile
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.ReactiveVisualizerColorMode
import kotlin.math.exp
import com.example.ui.components.FadeBlurAnimatedContent
import com.example.ui.components.VisualizerFadeTransitionOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Unified visualizer stage router shared across:
 * - Visualizer stage card
 * - Fullscreen visualizer stage
 * - Visualizer Dashboard
 * - Live Settings previews
 *
 * Uses OpenGL ES 3.0+ (with clean ES 2.0 fallback) when OPENGL mode is active,
 * falling back to Standard Canvas if hardware lacks ES 2.0+ or initialization fails.
 * Also keeps phone-tilt gravity active for Stereo 3D needle shadows and global 3D lyrics.
 */
@Composable
fun VisualizerStageHost(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    compactLyrics: Boolean = false,
    trackVideoMotion: Boolean = false,
    isFullscreenStage: Boolean = true,
    isTvHost: Boolean = false,
    tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    paused: Boolean = false,
    glStartupFailed: Boolean = false,
    onGlStartupFailed: (String) -> Unit = {},
    videoFitMode: VideoFitMode = VideoFitMode.AUTO_ROTATE_FILL,
    onVideoError: ((com.example.model.VisualizerVideoItem) -> Unit)? = null,
    stageFallbackContent: (@Composable () -> Unit)? = null,
    globalSmokeController: GlobalSmokeController? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var localGlFailure by remember { mutableStateOf(false) }

    val effectiveEngine = GlEngineRouting.resolveEffectiveEngine(
        config = config,
        glStartupFailed = glStartupFailed || localGlFailure
    )

    val tiltAllowed = !isTvHost || tvProfile.tiltEnabled
    val needsNonDepthGravity = tiltAllowed && !config.activeStyle.isDepthFamily && (
        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
            config.activeStyle == VisualizerStyle.CLASSIC_BARS ||
            config.activeStyle == VisualizerStyle.MIRROR_SPECTRUM ||
            config.showLyricsOverlay
        )
    val sensorTracker = remember(context) { DepthGravitySensorTracker(context) }
    sensorTracker.tiltSensitivity = config.depthTiltSensitivity.coerceIn(0.2f, 2.5f)

    DisposableEffect(lifecycleOwner, sensorTracker, needsNonDepthGravity) {
        if (!needsNonDepthGravity) {
            sensorTracker.stop()
            onDispose { sensorTracker.stop() }
        } else {
            val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (started) {
                sensorTracker.start(resetBaseline = false)
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START,
                    Lifecycle.Event.ON_RESUME -> sensorTracker.start(resetBaseline = false)
                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_STOP -> sensorTracker.stop()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                sensorTracker.stop()
            }
        }
    }

    // When Canvas or Video handles rendering (not GL render thread), drive DepthTiltController
    // so Stereo 3D needle shadows and global 3D tilted lyrics still react smoothly to phone tilt.
    LaunchedEffect(needsNonDepthGravity, effectiveEngine, paused, config.activeStyle) {
        if (needsNonDepthGravity && (
                effectiveEngine != RenderEngineMode.OPENGL ||
                    config.activeStyle.isVideoBackground ||
                    config.activeStyle == VisualizerStyle.SAPPHIRE_WISP
                )
        ) {
            var lastNs = 0L
            while (true) {
                withFrameNanos { nowNs ->
                    val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                    lastNs = nowNs
                    if (!paused) {
                        sensorTracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
                        val g = sensorTracker.latestGravity
                        DepthTiltController.stepFrame(
                            sensorX = g.tiltX,
                            sensorY = g.tiltY,
                            dtSec = dt,
                            movementAmount = 0f,
                            movementSpeed = 1f
                        )
                    }
                }
            }
        }
    }

    val readGravity: () -> CalibratedGravity = {
        sensorTracker.syncRecalibrateNonce(DepthTiltController.recalibrateNonce)
        sensorTracker.latestGravity
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .bindGlobalSmokeStage(globalSmokeController, config)
    ) {
        when {
            config.activeStyle.isDepthFamily -> {
                DepthVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    paused = paused,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            config.activeStyle == VisualizerStyle.SAPPHIRE_WISP -> {
                if (stageFallbackContent != null && !isFullscreenStage) {
                    stageFallbackContent()
                } else {
                    val sapphireVideo = remember {
                        BUNDLED_VISUALIZER_VIDEOS.firstOrNull { it.id == "bundled_sapphire_wisp" }
                    } ?: config.activeVideo()
                    LoopedVideoBackgroundSurface(
                        video = sapphireVideo,
                        trackMotion = trackVideoMotion,
                        brightness = config.brightness.coerceIn(0.20f, 1.00f),
                        bassBoostEnabled = config.reactiveBassEnabled,
                        // Keep bass 50% darker than default video boost (0.55f * 0.5f = 0.275f)
                        bassBoostIntensity = if (config.reactiveBassEnabled) 0.275f else 0f,
                        fitMode = videoFitMode,
                        onVideoError = onVideoError,
                        audioFrameProvider = frameProvider,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Optional tint overlay only when the user overrides Video Original color
                    if (config.reactiveColorMode != ReactiveVisualizerColorMode.VIDEO_ORIGINAL) {
                        val tintPalette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(tintPalette.primary.copy(alpha = 0.28f))
                        )
                    }

                    // Lightweight stem-reactive accent overlay keeping bass & snare 50% darker
                    val anyStemEnabled = config.reactiveBassEnabled ||
                        config.reactiveSnareEnabled ||
                        config.reactiveHiHatEnabled ||
                        config.reactiveVocalsEnabled
                    if (anyStemEnabled) {
                        var bassEnv by remember { mutableFloatStateOf(0f) }
                        var snareEnv by remember { mutableFloatStateOf(0f) }
                        var hatEnv by remember { mutableFloatStateOf(0f) }
                        var vocalEnv by remember { mutableFloatStateOf(0f) }
                        LaunchedEffect(paused, config.reactiveBassEnabled, config.reactiveSnareEnabled, config.reactiveHiHatEnabled, config.reactiveVocalsEnabled, config.sensitivity) {
                            if (paused) return@LaunchedEffect
                            var lastNs = 0L
                            while (true) {
                                withFrameNanos { nowNs ->
                                    val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                                    lastNs = nowNs
                                    val stems = computeReactiveStemLevels(frameProvider(), config)
                                    val attack = 1f - exp(-24f * dt)
                                    val decay = exp(-10f * dt)
                                    bassEnv = if (stems.bass >= bassEnv) bassEnv + (stems.bass - bassEnv) * attack else bassEnv * decay
                                    snareEnv = if (stems.snare >= snareEnv) snareEnv + (stems.snare - snareEnv) * attack else snareEnv * decay
                                    hatEnv = if (stems.hiHat >= hatEnv) hatEnv + (stems.hiHat - hatEnv) * attack else hatEnv * decay
                                    vocalEnv = if (stems.vocal >= vocalEnv) vocalEnv + (stems.vocal - vocalEnv) * attack else vocalEnv * decay
                                }
                            }
                        }
                        val accentPalette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val minDim = minOf(w, h)
                            val center = Offset(w * 0.5f, h * 0.5f)
                            // Bass & snare scaled by 0.5f to preserve the 50% darker look
                            val centerGlowAlpha = ((bassEnv * 0.16f * 0.5f) + (vocalEnv * 0.12f)).coerceIn(0f, 0.24f)
                            if (centerGlowAlpha > 0.008f) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            accentPalette.highlight.copy(alpha = centerGlowAlpha),
                                            accentPalette.primary.copy(alpha = centerGlowAlpha * 0.45f),
                                            Color.Transparent
                                        ),
                                        center = center,
                                        radius = minDim * (0.30f + bassEnv * 0.10f)
                                    ),
                                    radius = minDim * (0.30f + bassEnv * 0.10f),
                                    center = center,
                                    blendMode = BlendMode.Plus
                                )
                            }
                            val snareGlowAlpha = (snareEnv * 0.18f * 0.5f).coerceIn(0f, 0.12f)
                            if (snareGlowAlpha > 0.008f) {
                                val rx = w * 0.24f
                                val r = minDim * 0.28f
                                for (side in -1..1 step 2) {
                                    val c = Offset(w * 0.5f + side * rx, h * 0.5f)
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                accentPalette.tertiary.copy(alpha = snareGlowAlpha),
                                                Color.Transparent
                                            ),
                                            center = c,
                                            radius = r
                                        ),
                                        radius = r,
                                        center = c,
                                        blendMode = BlendMode.Plus
                                    )
                                }
                            }
                            val hatGlowAlpha = (hatEnv * 0.14f).coerceIn(0f, 0.16f)
                            if (hatGlowAlpha > 0.008f) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            accentPalette.secondary.copy(alpha = hatGlowAlpha)
                                        ),
                                        center = center,
                                        radius = maxOf(w, h) * 0.65f
                                    ),
                                    blendMode = BlendMode.Plus
                                )
                            }
                        }
                    }
                }
                val artAlpha = config.effectiveAlbumArtVisibility
                if (artAlpha > 0.005f && albumBitmap != null) {
                    Image(
                        bitmap = albumBitmap.asImageBitmap(),
                        contentDescription = "Album artwork backdrop",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(artAlpha)
                    )
                }
            }

            effectiveEngine == RenderEngineMode.OPENGL -> {
                UnifiedGlVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    playback = playback,
                    lyricsState = lyricsState,
                    compactLyrics = compactLyrics,
                    paused = paused,
                    isTvHost = isTvHost,
                    tvProfile = tvProfile,
                    gravityProvider = readGravity,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            config.activeStyle.isVideoBackground -> {
                if (stageFallbackContent != null && !isFullscreenStage) {
                    stageFallbackContent()
                } else {
                    LoopedVideoBackgroundSurface(
                        video = config.activeVideo(),
                        trackMotion = trackVideoMotion,
                        brightness = config.videoBrightness,
                        bassBoostEnabled = config.videoBassBoostEnabled,
                        bassBoostIntensity = config.videoBassBoostIntensity,
                        fitMode = videoFitMode,
                        onVideoError = onVideoError,
                        audioFrameProvider = frameProvider,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                val artAlpha = config.effectiveAlbumArtVisibility
                if (artAlpha > 0.005f && albumBitmap != null) {
                    Image(
                        bitmap = albumBitmap.asImageBitmap(),
                        contentDescription = "Album artwork backdrop",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(artAlpha)
                    )
                }
            }

            else -> {
                val isSplitVuStyle = config.activeStyle == VisualizerStyle.VFD_STEREO_VU ||
                    config.activeStyle == VisualizerStyle.GOLD_WATTS_VU
                val isFramedArtStyle = config.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
                    config.activeStyle == VisualizerStyle.STEREO_LED_VERTICAL ||
                    config.activeStyle == VisualizerStyle.STEREO_LED_HORIZONTAL ||
                    config.activeStyle == VisualizerStyle.STEREO_VFD_TAPE
                val isCenteredArtStyle = isSplitVuStyle || isFramedArtStyle
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val splitVu = isSplitVuStyle
                    val artAlpha = config.effectiveAlbumArtVisibility
                    if (!isCenteredArtStyle && artAlpha > 0.005f && albumBitmap != null) {
                        Image(
                            bitmap = albumBitmap.asImageBitmap(),
                            contentDescription = "Album artwork backdrop",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(artAlpha)
                        )
                    }

                    val calG = if (needsNonDepthGravity) readGravity() else CalibratedGravity()
                    VisualizerCanvas(
                        frameProvider = frameProvider,
                        config = config,
                        phaseProvider = phaseProvider,
                        peaks = peaks,
                        albumPrimary = albumColors.first,
                        albumSecondary = albumColors.second,
                        albumBitmap = albumBitmap,
                        gravityX = calG.gx,
                        gravityY = calG.gy,
                        isTvHost = isTvHost,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isCenteredArtStyle && albumBitmap != null && !albumBitmap.isRecycled &&
                        (splitVu || artAlpha > 0.005f)
                    ) {
                        val density = LocalDensity.current
                        val artAspect = albumBitmap.width.toFloat() / albumBitmap.height.toFloat().coerceAtLeast(1f)
                        val centerRect = when (config.activeStyle) {
                            VisualizerStyle.STEREO_NEON_DOTS -> computeNeonDotsArtRect(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                                artworkAspect = artAspect
                            )
                            VisualizerStyle.STEREO_LED_VERTICAL -> computeStereoVertArtRect(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                                artworkAspect = artAspect
                            )
                            VisualizerStyle.STEREO_LED_HORIZONTAL -> computeStereoHorizArtRect(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                                artworkAspect = artAspect
                            )
                            VisualizerStyle.STEREO_VFD_TAPE -> computeTapeDeckArtRect(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                                artworkAspect = artAspect
                            )
                            else -> StereoTiltMath.computeTvCenterAlbumRect(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                                artworkAspect = artAspect
                            )
                        }
                        val leftDp = with(density) { centerRect.left.toDp() }
                        val topDp = with(density) { centerRect.top.toDp() }
                        val widthDp = with(density) { centerRect.width.toDp() }
                        val heightDp = with(density) { centerRect.height.toDp() }
                        Image(
                            bitmap = albumBitmap.asImageBitmap(),
                            contentDescription = "Album artwork",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .offset(x = leftDp, y = topDp)
                                .size(width = widthDp, height = heightDp)
                                .alpha(if (splitVu) 1f else artAlpha)
                        )
                    }
                }
            }
        }

        if (globalSmokeController != null) {
            GlobalSmokeCanvasLayer(
                controller = globalSmokeController,
                layer = GlobalSmokeLayer.BACK,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Smooth fade veil whenever the user switches visualizer style or video background
        VisualizerFadeTransitionOverlay(
            transitionKey = if (config.activeStyle.isVideoBackground) {
                "style_${config.styleIndex}_video_${config.selectedVideoId}"
            } else {
                "style_${config.styleIndex}"
            },
            enabled = config.menuAnimationsEnabled,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Reusable live stage preview container embedded inside visualizer, lyric, and engine settings
 * menus. Acquires a [StagePreviewArbitrator] token so background stages pause automatically
 * while the user is inspecting or tweaking parameters.
 */
@Composable
fun StageLivePreviewBox(
    previewKey: String,
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    albumBitmap: Bitmap? = null,
    albumColors: Pair<Color?, Color?> = null to null,
    height: Dp = 176.dp,
    showLyricsPreview: Boolean = config.showLyricsOverlay,
    modifier: Modifier = Modifier,
    testTag: String = "live_stage_preview"
) {
    val previewToken = remember(previewKey) { "preview_${previewKey}_${UUID.randomUUID()}" }
    DisposableEffect(previewToken) {
        StagePreviewArbitrator.acquire(previewToken)
        onDispose { StagePreviewArbitrator.release(previewToken) }
    }

    val phaseState = remember { mutableFloatStateOf(0f) }
    val peaks = remember { FloatArray(68) }

    LaunchedEffect(config.animationSpeed, config.targetFps, config.styleIndex) {
        val fps = config.targetFps.coerceIn(30, 90)
        val intervalNs = (1_000_000_000L / fps).coerceAtLeast(10_000_000L)
        val minIntervalNs = (intervalNs - 2_500_000L).coerceAtLeast(8_000_000L)
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) {
                    lastNs = nowNs
                } else if (nowNs - lastNs >= minIntervalNs) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                    lastNs = nowNs
                    phaseState.floatValue += dt * config.animationSpeed
                }
            }
        }
    }

    val hasTrackLyrics = lyricsState.lyrics != null && lyricsState.lyrics.lines.isNotEmpty()
    val effectiveLyricsState = remember(lyricsState, playback.title, playback.artist) {
        val existing = lyricsState.lyrics
        if (existing != null && existing.lines.isNotEmpty()) {
            lyricsState
        } else {
            LyricsUiState(
                lyrics = SyncedLyrics(
                    trackTitle = playback.title.ifBlank { "Live Preview" },
                    artistName = playback.artist.ifBlank { "MXM Vis" },
                    durationSec = 180,
                    lines = listOf(
                        LyricLine(0L, "Feel the rhythm glow in the dark", endTimeMs = 3_000L),
                        LyricLine(3_000L, "Every beat shapes light and depth", endTimeMs = 6_000L)
                    ),
                    isSynced = true
                ),
                activeLineIndex = 0
            )
        }
    }

    val effectivePlayback = remember(playback, hasTrackLyrics) {
        if (hasTrackLyrics) playback else playback.copy(positionMs = 1_200L)
    }

    val effectiveActiveIndex = if (hasTrackLyrics) {
        lyricsState.activeLineIndex.coerceIn(0, lyricsState.lyrics.lines.lastIndex)
    } else {
        0
    }
    val resolvedPreviewLyrics = effectiveLyricsState.copy(activeLineIndex = effectiveActiveIndex)
    val previewActiveLyric = resolvedPreviewLyrics.lyrics?.lines?.getOrNull(effectiveActiveIndex)?.text

    val bgColor = if (config.useOledBlackBg || config.activeStyle.isVideoBackground) {
        Color.Black
    } else {
        Color(config.backgroundHex)
    }

    val previewSmokeController = rememberGlobalSmokeController(
        config = config,
        albumBitmap = albumBitmap,
        paused = false
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .testTag(testTag)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            VisualizerStageHost(
                frameProvider = frameProvider,
                config = config,
                phaseProvider = { phaseState.floatValue },
                peaks = peaks,
                albumBitmap = albumBitmap,
                albumColors = albumColors,
                playback = effectivePlayback,
                lyricsState = resolvedPreviewLyrics,
                compactLyrics = true,
                trackVideoMotion = false,
                isFullscreenStage = false,
                paused = false,
                globalSmokeController = previewSmokeController,
                stageFallbackContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (config.activeStyle == VisualizerStyle.SAPPHIRE_WISP) {
                                "Video • ${VisualizerStyle.SAPPHIRE_WISP.title}"
                            } else {
                                "Video • ${config.activeVideo().title}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .depthTwoFingerTiltGesture(
                        enabled = config.activeStyle.isDepthFamily ||
                            (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
                            showLyricsPreview,
                        enablePinchZoom = config.activeStyle.isDepthFamily
                    )
            )

            if (showLyricsPreview) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .depthLyricOverlayTilt(
                            enabled = true,
                            depthStrength = config.depthStrength
                        )
                ) {
                    FadeBlurAnimatedContent(
                        targetState = config.lyricEngineStyle,
                        durationMs = 280,
                        maxBlurDp = 12f,
                        label = "preview_lyric_engine"
                    ) { engineStyle ->
                        when (engineStyle) {
                            LyricEngineStyle.MODERN -> ModernKineticLyricsOverlay(
                                lyricsState = resolvedPreviewLyrics,
                                playback = effectivePlayback,
                                frame = frameProvider(),
                                animationStyle = config.modernLyricAnimationStyle,
                                wordMode = config.modernLyricWordMode,
                                wordZoomEnabled = config.modernLyricWordZoomEnabled,
                                wordZoomLevel = config.wordZoomLevel,
                                wordGapScale = config.wordGapScale,
                                charPreZoomEnabled = config.lyricCharPreZoomEnabled,
                                neonStyle = config.modernLyricNeonStyle,
                                intensity = config.modernLyricIntensity,
                                speed = config.modernLyricSpeed,
                                animationsEnabled = config.modernLyricAnimationsEnabled,
                                albumPrimary = albumColors.first,
                                albumSecondary = albumColors.second,
                                compact = true,
                                offsetXFrac = config.modernLyricOffsetX,
                                offsetYFrac = config.modernLyricOffsetY,
                                dragEnabled = false,
                                modifier = Modifier.fillMaxSize()
                            )
                            LyricEngineStyle.KINETIC -> CinemaKineticLyricsOverlay(
                                lyricsState = resolvedPreviewLyrics,
                                playback = effectivePlayback,
                                frame = frameProvider(),
                                intensity = config.cinemaIntensity,
                                speed = config.cinemaSpeed,
                                scale = config.cinemaScale,
                                spacing = config.cinemaSpacing,
                                opacity = config.cinemaOpacity,
                                colorMode = config.cinemaColorMode,
                                albumPrimary = albumColors.first,
                                albumSecondary = albumColors.second,
                                albumBitmap = albumBitmap,
                                matchVideoMotion = config.cinemaMatchVideoMotion,
                                isVideoBackground = config.activeStyle.isVideoBackground,
                                compact = true,
                                modifier = Modifier.fillMaxSize()
                            )
                            LyricEngineStyle.CLASSIC -> BigVisualizerLyricsOverlay(
                                lyricText = previewActiveLyric.orEmpty(),
                                config = config,
                                albumBitmap = albumBitmap,
                                albumPrimary = albumColors.first,
                                albumSecondary = albumColors.second,
                                activeLine = resolvedPreviewLyrics.lyrics?.lines?.getOrNull(effectiveActiveIndex),
                                allLines = resolvedPreviewLyrics.lyrics?.lines.orEmpty(),
                                playback = effectivePlayback,
                                syncOffsetMs = resolvedPreviewLyrics.syncOffsetMs,
                                isSyncedLyrics = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            GlobalSmokeCanvasLayer(
                controller = previewSmokeController,
                layer = GlobalSmokeLayer.FRONT,
                modifier = Modifier.fillMaxSize()
            )

            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "LIVE PREVIEW • ${config.activeStyle.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

