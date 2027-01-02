package com.example.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import com.example.remote.TvRenderResolution
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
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
    tvRenderResolution: TvRenderResolution = TvRenderResolution.P540,
    paused: Boolean = false,
    glStartupFailed: Boolean = false,
    onGlStartupFailed: (String) -> Unit = {},
    videoFitMode: VideoFitMode = VideoFitMode.AUTO_ROTATE_FILL,
    videoLooping: Boolean = true,
    onVideoEnded: (() -> Unit)? = null,
    onVideoError: ((com.example.model.VisualizerVideoItem) -> Unit)? = null,
    stageFallbackContent: (@Composable () -> Unit)? = null,
    globalSmokeController: GlobalSmokeController? = null,
    renderPlainLyricsInGl: Boolean = false,
    showUnifiedLyrics: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var localGlFailure by remember { mutableStateOf(false) }

    val effectiveEngine = GlEngineRouting.resolveEffectiveEngine(
        config = config,
        glStartupFailed = glStartupFailed || localGlFailure
    )

    val tiltAllowed = config.tiltEnabled && (!isTvHost || tvProfile.tiltEnabled)
    val depth3dAllowed = !isTvHost || tvProfile.depth3dEnabled
    val needsNonDepthGravity = tiltAllowed && !config.activeStyle.isDepthFamily && (
        (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled && depth3dAllowed) ||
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
                !effectiveEngine.isOpenGl ||
                    config.activeStyle.isVideoBackground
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

    val engineHandlesUnifiedLayers =
        (effectiveEngine.isFilament && !config.activeStyle.isVideoBackground) ||
            (effectiveEngine.isOpenGl && !config.activeStyle.isDepthFamily) ||
            effectiveEngine == RenderEngineMode.SURFACE_HARDWARE_2D ||
            effectiveEngine == RenderEngineMode.SURFACE_SOFTWARE_2D ||
            (!config.activeStyle.isDepthFamily && !config.activeStyle.isVideoBackground)

    Box(
        modifier = modifier
            .fillMaxSize()
            .bindGlobalSmokeStage(globalSmokeController, config)
    ) {
        when {
            effectiveEngine.isFilament && !config.activeStyle.isVideoBackground -> {
                FilamentVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    playback = playback,
                    lyricsState = lyricsState,
                    showUnifiedLyrics = showUnifiedLyrics,
                    globalSmokeController = globalSmokeController,
                    gravityProvider = readGravity,
                    paused = paused,
                    isTvHost = isTvHost,
                    tvProfile = tvProfile,
                    tvRenderResolution = tvRenderResolution,
                    onFilamentStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            config.activeStyle.isDepthFamily && depth3dAllowed -> {
                DepthVisualizerSurface(
                    frameProvider = frameProvider,
                    config = config,
                    albumBitmap = albumBitmap,
                    albumColors = albumColors,
                    paused = paused,
                    tiltEnabled = tiltAllowed && depth3dAllowed,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            effectiveEngine.isOpenGl -> {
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
                    tvRenderResolution = tvRenderResolution,
                    useSurfaceView = effectiveEngine == RenderEngineMode.SURFACE_OPENGL ||
                        (isTvHost && effectiveEngine == RenderEngineMode.OPENGL),
                    renderPlainLyricsInGl = renderPlainLyricsInGl,
                    showUnifiedLyricsInGl = showUnifiedLyrics,
                    globalSmokeController = globalSmokeController,
                    gravityProvider = readGravity,
                    onGlStartupFailed = { msg ->
                        localGlFailure = true
                        onGlStartupFailed(msg)
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (config.activeStyle == VisualizerStyle.STEREO_LED_VERTICAL) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                        val layout = remember(wPx, hPx) { computeStereoVertLayout(wPx, hPx) }
                        val labelColor = Color(0xE64A4F5A)
                        val minDimDp = minOf(maxWidth, maxHeight)
                        val fontSize = with(density) { (minDimDp * 0.044f).coerceIn(14.dp, 26.dp).toSp() }
                        val leftXDp = with(density) { layout.leftLabelX.toDp() }
                        val rightXDp = with(density) { layout.rightLabelX.toDp() }
                        val centerYDp = maxHeight / 2f
                        Text(
                            text = "L",
                            color = labelColor,
                            fontSize = fontSize,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = (leftXDp - 10.dp).coerceAtLeast(4.dp), y = (centerYDp - 14.dp).coerceAtLeast(0.dp))
                        )
                        Text(
                            text = "R",
                            color = labelColor,
                            fontSize = fontSize,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = (rightXDp - 10.dp).coerceAtLeast(4.dp), y = (centerYDp - 14.dp).coerceAtLeast(0.dp))
                        )
                    }
                }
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
                        isLooping = videoLooping,
                        onVideoEnded = onVideoEnded,
                        onVideoError = onVideoError,
                        audioFrameProvider = frameProvider,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                val artAlpha = config.effectiveAlbumArtVisibility
                val artFadeMs = if (config.menuAnimationsEnabled && (!isTvHost || tvProfile != TvPerformanceProfile.SLOW)) 650 else 0
                if (artAlpha > 0.005f) {
                    Crossfade(
                        targetState = albumBitmap?.takeUnless { it.isRecycled },
                        animationSpec = tween(durationMillis = artFadeMs),
                        label = "video_artwork_fade",
                        modifier = Modifier.fillMaxSize()
                    ) { bmp ->
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Album artwork backdrop",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(artAlpha)
                            )
                        }
                    }
                }
            }

            effectiveEngine == RenderEngineMode.SURFACE_HARDWARE_2D ||
                effectiveEngine == RenderEngineMode.SURFACE_SOFTWARE_2D -> {
                val calG = if (needsNonDepthGravity) readGravity() else CalibratedGravity()
                DirectSurfaceCanvasStage(
                    frameProvider = frameProvider,
                    config = config,
                    phaseProvider = phaseProvider,
                    peaks = peaks,
                    albumBitmap = albumBitmap,
                    albumPrimary = albumColors.first,
                    albumSecondary = albumColors.second,
                    playback = playback,
                    lyricsState = lyricsState,
                    showUnifiedLyrics = showUnifiedLyrics,
                    globalSmokeController = globalSmokeController,
                    gravityX = calG.gx,
                    gravityY = calG.gy,
                    isTvHost = isTvHost,
                    tvProfile = tvProfile,
                    tvRenderResolution = tvRenderResolution,
                    hardwareAccelerated = effectiveEngine == RenderEngineMode.SURFACE_HARDWARE_2D,
                    paused = paused,
                    modifier = Modifier.fillMaxSize()
                )
            }

            else -> {
                val isSplitVuStyle = config.activeStyle == VisualizerStyle.VFD_STEREO_VU ||
                    config.activeStyle == VisualizerStyle.GOLD_WATTS_VU
                val isOrbitLayeredArtStyle = config.activeStyle == VisualizerStyle.PARTICLE_CONSTELLATION ||
                    config.activeStyle == VisualizerStyle.PSYCHEDELIC_PLASMA
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val stageW = constraints.maxWidth.toFloat()
                    val stageH = constraints.maxHeight.toFloat()
                    val isFramedArtStyle = config.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
                        config.activeStyle == VisualizerStyle.STEREO_LED_VERTICAL ||
                        config.activeStyle == VisualizerStyle.STEREO_LED_HORIZONTAL ||
                        config.activeStyle == VisualizerStyle.STEREO_VFD_TAPE ||
                        config.activeStyle == VisualizerStyle.WINAMP_PEAK ||
                        (config.activeStyle == VisualizerStyle.ELECTRIC_PLANET && stageH > stageW) ||
                        (config.activeStyle == VisualizerStyle.BLUE_SHIFT_CAPSULES && stageW > stageH * 1.02f)
                    val isCenteredArtStyle = isSplitVuStyle || isFramedArtStyle || isOrbitLayeredArtStyle
                    val splitVu = isSplitVuStyle
                    val artAlpha = config.effectiveAlbumArtVisibility
                    val calG = if (needsNonDepthGravity) readGravity() else CalibratedGravity()

                    val artFadeMs = if (config.menuAnimationsEnabled && (!isTvHost || tvProfile != TvPerformanceProfile.SLOW)) 650 else 0

                    if (!isCenteredArtStyle && artAlpha > 0.005f) {
                        Crossfade(
                            targetState = albumBitmap?.takeUnless { it.isRecycled },
                            animationSpec = tween(durationMillis = artFadeMs),
                            label = "canvas_backdrop_artwork_fade",
                            modifier = Modifier.fillMaxSize()
                        ) { bmp ->
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Album artwork backdrop",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(artAlpha)
                                )
                            }
                        }
                    }

                    if (isOrbitLayeredArtStyle && artAlpha > 0.005f && albumBitmap != null && !albumBitmap.isRecycled) {
                        // 1) Back orbit layer (behind centered album art)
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
                            layerMode = 1,
                            modifier = Modifier.fillMaxSize()
                        )
                        // 2) Full fit-to-screen centered album artwork with fade on track change
                        Crossfade(
                            targetState = albumBitmap.takeUnless { it.isRecycled },
                            animationSpec = tween(durationMillis = artFadeMs),
                            label = "orbit_artwork_fade",
                            modifier = Modifier.fillMaxSize()
                        ) { bmp ->
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Album artwork",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(artAlpha)
                                )
                            }
                        }
                        // 3) Front orbit layer (in front of centered album art)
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
                            layerMode = 2,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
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

                        if ((isSplitVuStyle || isFramedArtStyle) && albumBitmap != null && !albumBitmap.isRecycled &&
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
                                VisualizerStyle.WINAMP_PEAK -> computeWinampPeakArtRect(
                                    width = stageW,
                                    height = stageH,
                                    artworkAspect = artAspect
                                )
                                VisualizerStyle.ELECTRIC_PLANET -> computeElectricPlanetArtRect(
                                    width = stageW,
                                    height = stageH,
                                    artworkAspect = artAspect
                                )
                                VisualizerStyle.BLUE_SHIFT_CAPSULES -> computeBlueShiftArtRect(
                                    width = stageW,
                                    height = stageH,
                                    artworkAspect = artAspect
                                )
                                else -> StereoTiltMath.computeTvCenterAlbumRect(
                                    width = stageW,
                                    height = stageH,
                                    artworkAspect = artAspect
                                )
                            }
                            val leftDp = with(density) { centerRect.left.toDp() }
                            val topDp = with(density) { centerRect.top.toDp() }
                            val widthDp = with(density) { centerRect.width.toDp() }
                            val heightDp = with(density) { centerRect.height.toDp() }
                            Crossfade(
                                targetState = albumBitmap.takeUnless { it.isRecycled },
                                animationSpec = tween(durationMillis = artFadeMs),
                                label = "framed_artwork_fade",
                                modifier = Modifier
                                    .offset(x = leftDp, y = topDp)
                                    .size(width = widthDp, height = heightDp)
                            ) { bmp ->
                                if (bmp != null && !bmp.isRecycled) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Album artwork",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .alpha(if (splitVu) 1f else artAlpha)
                                    )
                                }
                            }
                        }
                    }

                    // Unified ordered layers on Standard Canvas (same Canvas renderer pass):
                    // Layer 1: Sands -> Layer 2: Lightning/Flash -> Layer 3: Back Smoke -> Layer 4: Lyrics -> Layer 5: Front Smoke
                    val canvasLayerRenderer = remember { UnifiedCanvasLayerRenderer() }
                    DisposableEffect(canvasLayerRenderer) {
                        onDispose { canvasLayerRenderer.release() }
                    }
                    val palette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        val phaseVal = phaseProvider()
                        // Trigger redraw when smoke frames arrive
                        @Suppress("UNUSED_VARIABLE")
                        val smokeVer = globalSmokeController?.frameVersion ?: 0L
                        val nativeCanvas = drawContext.canvas.nativeCanvas
                        canvasLayerRenderer.drawLayers(
                            canvas = nativeCanvas,
                            w = size.width.toInt().coerceAtLeast(1),
                            h = size.height.toInt().coerceAtLeast(1),
                            dtSec = 1f / config.targetFps.coerceIn(24, 60).toFloat(),
                            phase = phaseVal,
                            frame = frameProvider(),
                            config = config,
                            gravityX = calG.gx,
                            gravityY = calG.gy,
                            primaryColor = palette.primary,
                            secondaryColor = palette.secondary,
                            isTvHost = isTvHost,
                            isSlowTv = isTvHost && tvProfile == TvPerformanceProfile.SLOW,
                            smokeController = globalSmokeController,
                            lyricsState = lyricsState,
                            playback = playback,
                            showLyricsLayer = showUnifiedLyrics && config.showLyricsOverlay
                        )
                    }
                }
            }
        }

        if (!engineHandlesUnifiedLayers) {
            if (config.isGlitterActive) {
                val fallbackPalette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)
                GlobalGlitterCanvasLayer(
                    config = config,
                    frameProvider = frameProvider,
                    phaseProvider = phaseProvider,
                    primaryColor = fallbackPalette.primary,
                    secondaryColor = fallbackPalette.secondary,
                    isTvHost = isTvHost,
                    isSlowTv = isTvHost && tvProfile == TvPerformanceProfile.SLOW,
                    paused = paused,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (globalSmokeController != null && config.isSmokeActive) {
                GlobalSmokeCanvasLayer(
                    controller = globalSmokeController,
                    layer = GlobalSmokeLayer.BACK,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Cross-engine / Canvas morph pulse transition (intra-OpenGL style switches use a real
        // GPU pixel-level liquid morph shader inside UnifiedGlVisualizerSurface).
        val morphTransitionKey = when {
            config.activeStyle.isDepthFamily -> "depth_${config.styleIndex}"
            config.activeStyle.isVideoBackground -> "video_${config.selectedVideoId}"
            effectiveEngine.isOpenGl -> if (effectiveEngine == RenderEngineMode.SURFACE_OPENGL) "gl_surface_stage" else "gl_stage"
            effectiveEngine == RenderEngineMode.SURFACE_HARDWARE_2D -> "hw2d_${config.styleIndex}"
            effectiveEngine == RenderEngineMode.SURFACE_SOFTWARE_2D -> "sw2d_${config.styleIndex}"
            else -> "canvas_${config.styleIndex}"
        }
        VisualizerFadeTransitionOverlay(
            transitionKey = morphTransitionKey,
            enabled = config.menuAnimationsEnabled && (!isTvHost || tvProfile != TvPerformanceProfile.SLOW),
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

    val powerParams = com.example.model.LocalPowerSavingRuntime.current
    LaunchedEffect(config.animationSpeed, config.targetFps, config.styleIndex, powerParams.maxFpsOverride) {
        val fps = powerParams.maxFpsOverride?.let { cap ->
            config.targetFps.coerceIn(15, cap.coerceIn(15, 60))
        } ?: config.targetFps.coerceIn(30, 60)
        val intervalNs = (1_000_000_000L / fps).coerceAtLeast(10_000_000L)
        val minIntervalNs = (intervalNs - 2_500_000L).coerceAtLeast(8_000_000L)
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) {
                    lastNs = nowNs
                } else if (nowNs - lastNs >= minIntervalNs) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.35f)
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
                            text = "Video • ${config.activeVideo().title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .depthTwoFingerTiltGesture(
                        enabled = config.tiltEnabled && (
                            config.activeStyle.isDepthFamily ||
                                (config.activeStyle.isStereoMeter && config.stereo3dDepthEnabled) ||
                                showLyricsPreview
                            ),
                        enablePinchZoom = config.activeStyle.isDepthFamily
                    )
            )

            if (showLyricsPreview) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(5f)
                        .depthLyricOverlayTilt(
                            enabled = config.tiltEnabled,
                            depthStrength = config.depthStrength
                        )
                ) {
                    FadeBlurAnimatedContent(
                        targetState = config.lyricEngineStyle,
                        modifier = Modifier.fillMaxSize(),
                        allowHardwareBlur = false,
                        durationMs = 280,
                        maxBlurDp = 12f,
                        label = "preview_lyric_engine"
                    ) { engineStyle ->
                        when (engineStyle) {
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
                            else -> com.example.ui.lyrics.presets.LyricPresetHost(
                                style = engineStyle,
                                lyricsState = resolvedPreviewLyrics,
                                playback = effectivePlayback,
                                frame = frameProvider(),
                                presetConfig = config.lyricPresetConfig,
                                fontFamilyChoice = config.lyricFontFamily,
                                albumPrimary = albumColors.first ?: Color(0xFF00E5FF),
                                albumSecondary = albumColors.second ?: Color(0xFFFF5282),
                                compact = true,
                                showBackground = false,
                                showAdaptiveBadge = false,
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

