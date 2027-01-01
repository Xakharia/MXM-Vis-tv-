package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.remote.TvPerformanceProfile
import com.example.remote.TvRenderResolution
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

/**
 * Dedicated Android [SurfaceView] 2D Canvas renderer for Android TV.
 *
 * Bypasses Jetpack Compose UI draw passes completely and optionally caps internal buffer
 * resolution via [SurfaceHolder.setFixedSize] so the TV's hardware display scaler upscales
 * at zero shader/CPU cost.
 *
 * - [hardwareAccelerated] = true: uses [SurfaceHolder.lockHardwareCanvas] (API 26+) on a
 *   direct Hardware Composer plane — typically the lightest, fastest 2D option on Slow TV.
 * - [hardwareAccelerated] = false: uses CPU [SurfaceHolder.lockCanvas] for buggy GPU drivers.
 */
@Composable
fun DirectSurfaceCanvasStage(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumPrimary: Color?,
    albumSecondary: Color?,
    playback: com.example.model.PlaybackMetadata = com.example.model.PlaybackMetadata(),
    lyricsState: com.example.model.LyricsUiState = com.example.model.LyricsUiState(),
    showUnifiedLyrics: Boolean = false,
    globalSmokeController: GlobalSmokeController? = null,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    isTvHost: Boolean = true,
    tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    tvRenderResolution: TvRenderResolution = TvRenderResolution.P540,
    hardwareAccelerated: Boolean = true,
    paused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val baseDensity = LocalDensity.current.density
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentPhaseProvider by rememberUpdatedState(phaseProvider)
    val currentAlbumBitmap by rememberUpdatedState(albumBitmap)
    val currentAlbumPrimary by rememberUpdatedState(albumPrimary)
    val currentAlbumSecondary by rememberUpdatedState(albumSecondary)
    val currentPlayback by rememberUpdatedState(playback)
    val currentLyrics by rememberUpdatedState(lyricsState)
    val currentShowLyrics by rememberUpdatedState(showUnifiedLyrics)
    val currentSmoke by rememberUpdatedState(globalSmokeController)

    val controller = remember { DirectSurface2dController() }

    controller.updateState(
        DirectSurface2dSnapshot(
            config = config,
            gravityX = gravityX,
            gravityY = gravityY,
            isTvHost = isTvHost,
            tvProfile = tvProfile,
            tvRenderResolution = tvRenderResolution,
            hardwareAccelerated = hardwareAccelerated,
            baseDensity = baseDensity
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.phaseProvider = { currentPhaseProvider() }
    controller.peaks = peaks
    controller.albumPrimaryProvider = { currentAlbumPrimary }
    controller.albumSecondaryProvider = { currentAlbumSecondary }
    controller.playbackProvider = { currentPlayback }
    controller.lyricsProvider = { currentLyrics }
    controller.showLyricsProvider = { currentShowLyrics }
    controller.smokeController = currentSmoke
    controller.updateAlbumBitmap(currentAlbumBitmap)
    controller.setExternalPaused(paused)

    DisposableEffect(lifecycleOwner) {
        val started = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        controller.setLifecycleActive(started)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> controller.setLifecycleActive(true)
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> controller.setLifecycleActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.shutdown()
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag(
                if (hardwareAccelerated) "direct_surface_hw2d_stage"
                else "direct_surface_sw2d_stage"
            ),
        factory = { ctx ->
            DirectCanvasSurfaceView(ctx) { visible ->
                controller.setViewVisible(visible)
            }.apply {
                setZOrderOnTop(false)
                setZOrderMediaOverlay(false)
                holder.setFormat(PixelFormat.OPAQUE)
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) {
                        val vw = width.coerceAtLeast(16)
                        val vh = height.coerceAtLeast(16)
                        controller.attachHolder(h, vw, vh)
                        controller.setViewVisible(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
                    }

                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                        controller.onViewResized(this@apply.width.coerceAtLeast(width), this@apply.height.coerceAtLeast(height))
                    }

                    override fun surfaceDestroyed(h: SurfaceHolder) {
                        controller.detachHolder()
                    }
                })
            }
        },
        update = { view ->
            controller.updateViewMetrics(view.width, view.height)
            controller.setViewVisible(view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE)
        }
    )
}

private data class DirectSurface2dSnapshot(
    val config: VisualizerConfig = VisualizerConfig(),
    val gravityX: Float = 0f,
    val gravityY: Float = 0f,
    val isTvHost: Boolean = true,
    val tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val tvRenderResolution: TvRenderResolution = TvRenderResolution.P540,
    val hardwareAccelerated: Boolean = true,
    val baseDensity: Float = 1f
)

private class DirectCanvasSurfaceView(
    context: Context,
    private val onVisibilityChangedCb: (Boolean) -> Unit
) : SurfaceView(context) {
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onVisibilityChangedCb(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibilityChangedCb(visibility == View.VISIBLE && this.visibility == View.VISIBLE)
    }
}

private class DirectSurface2dController {
    @Volatile var snapshot = DirectSurface2dSnapshot()
    @Volatile var frameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }
    @Volatile var phaseProvider: () -> Float = { 0f }
    @Volatile var peaks: FloatArray = FloatArray(68)
    @Volatile var albumPrimaryProvider: () -> Color? = { null }
    @Volatile var albumSecondaryProvider: () -> Color? = { null }
    @Volatile var playbackProvider: () -> com.example.model.PlaybackMetadata = { com.example.model.PlaybackMetadata() }
    @Volatile var lyricsProvider: () -> com.example.model.LyricsUiState = { com.example.model.LyricsUiState() }
    @Volatile var showLyricsProvider: () -> Boolean = { false }
    @Volatile var smokeController: GlobalSmokeController? = null
    @Volatile private var albumBitmapRef: Bitmap? = null
    @Volatile private var albumImageBitmapRef: androidx.compose.ui.graphics.ImageBitmap? = null

    private var lifecycleActive = true
    private var viewVisible = true
    private var externalPaused = false
    private var viewWidth = 1280
    private var viewHeight = 720
    private var activeHolder: SurfaceHolder? = null
    private var renderThread: DirectSurface2dThread? = null
    private var lastFixedW = -1
    private var lastFixedH = -1

    fun updateState(next: DirectSurface2dSnapshot) {
        snapshot = next
        maybeApplyFixedBufferSize()
        renderThread?.notifyStateChanged()
    }

    fun updateViewMetrics(w: Int, h: Int) {
        if (w >= 16 && h >= 16 && (w != viewWidth || h != viewHeight)) {
            viewWidth = w
            viewHeight = h
            maybeApplyFixedBufferSize()
            renderThread?.notifyStateChanged()
        }
    }

    fun updateAlbumBitmap(bmp: Bitmap?) {
        val valid = bmp?.takeUnless { it.isRecycled }
        if (albumBitmapRef !== valid) {
            albumBitmapRef = valid
            albumImageBitmapRef = valid?.let { runCatching { it.asImageBitmap() }.getOrNull() }
        }
    }

    @Synchronized
    fun attachHolder(holder: SurfaceHolder, vw: Int, vh: Int) {
        detachHolder()
        activeHolder = holder
        viewWidth = vw.coerceAtLeast(16)
        viewHeight = vh.coerceAtLeast(16)
        lastFixedW = -1
        lastFixedH = -1
        maybeApplyFixedBufferSize()

        val thread = DirectSurface2dThread(
            holder = holder,
            snapshotProvider = { snapshot },
            frameProvider = { frameProvider() },
            phaseProvider = { phaseProvider() },
            peaksProvider = { peaks },
            albumBitmapProvider = { albumBitmapRef },
            albumImageBitmapProvider = { albumImageBitmapRef },
            albumPrimaryProvider = { albumPrimaryProvider() },
            albumSecondaryProvider = { albumSecondaryProvider() },
            playbackProvider = { playbackProvider() },
            lyricsProvider = { lyricsProvider() },
            showLyricsProvider = { showLyricsProvider() },
            smokeControllerProvider = { smokeController },
            viewHeightProvider = { viewHeight.toFloat().coerceAtLeast(1f) }
        )
        thread.setPaused(!shouldRenderLocked())
        thread.start()
        renderThread = thread
    }

    @Synchronized
    fun onViewResized(vw: Int, vh: Int) {
        if (vw >= 16 && vh >= 16) {
            viewWidth = vw
            viewHeight = vh
            maybeApplyFixedBufferSize()
        }
        renderThread?.notifyStateChanged()
    }

    @Synchronized
    fun detachHolder() {
        renderThread?.requestStop()
        renderThread = null
        activeHolder = null
        lastFixedW = -1
        lastFixedH = -1
    }

    @Synchronized
    fun setLifecycleActive(active: Boolean) {
        lifecycleActive = active
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setViewVisible(visible: Boolean) {
        viewVisible = visible
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun setExternalPaused(paused: Boolean) {
        externalPaused = paused
        renderThread?.setPaused(!shouldRenderLocked())
    }

    @Synchronized
    fun shutdown() {
        detachHolder()
    }

    @Synchronized
    private fun maybeApplyFixedBufferSize() {
        val holder = activeHolder ?: return
        val snap = snapshot
        val (scaledW, scaledH) = TvPerformanceProfile.computeScaledDimensions(
            surfaceWidth = viewWidth,
            surfaceHeight = viewHeight,
            profile = snap.tvProfile,
            resolutionOverride = snap.tvRenderResolution
        )
        if (scaledW != lastFixedW || scaledH != lastFixedH) {
            lastFixedW = scaledW
            lastFixedH = scaledH
            runCatching { holder.setFixedSize(scaledW, scaledH) }
        }
    }

    private fun shouldRenderLocked(): Boolean = lifecycleActive && viewVisible && !externalPaused
}

private class DirectSurface2dThread(
    private val holder: SurfaceHolder,
    private val snapshotProvider: () -> DirectSurface2dSnapshot,
    private val frameProvider: () -> AudioAnalysisFrame,
    private val phaseProvider: () -> Float,
    private val peaksProvider: () -> FloatArray,
    private val albumBitmapProvider: () -> Bitmap?,
    private val albumImageBitmapProvider: () -> androidx.compose.ui.graphics.ImageBitmap?,
    private val albumPrimaryProvider: () -> Color?,
    private val albumSecondaryProvider: () -> Color?,
    private val playbackProvider: () -> com.example.model.PlaybackMetadata,
    private val lyricsProvider: () -> com.example.model.LyricsUiState,
    private val showLyricsProvider: () -> Boolean,
    private val smokeControllerProvider: () -> GlobalSmokeController?,
    private val viewHeightProvider: () -> Float
) : Thread("DirectSurface2DRenderThread") {

    private val lock = ReentrantLock()
    private val cond = lock.newCondition()
    private val drawScope = CanvasDrawScope()
    private val stereoBallistics = StereoMeterBallistics()
    private val crtKickRings = CrtKickRingState()
    private val layerRenderer = UnifiedCanvasLayerRenderer()
    private val artPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val srcRect = Rect()
    private val dstRect = RectF()
    private var lastDtSec = 1f / 60f

    @Volatile private var running = true
    @Volatile private var paused = false

    fun setPaused(pause: Boolean) {
        lock.withLock {
            paused = pause
            cond.signalAll()
        }
    }

    fun notifyStateChanged() {
        lock.withLock {
            cond.signalAll()
        }
    }

    fun requestStop() {
        running = false
        lock.withLock {
            paused = false
            cond.signalAll()
        }
        runCatching { join(500L) }
    }

    override fun run() {
        while (running) {
            lock.withLock {
                var wasPaused = false
                while (running && paused) {
                    wasPaused = true
                    runCatching { cond.await() }
                }
                if (wasPaused) {
                    stereoBallistics.reset()
                    crtKickRings.reset()
                }
            }
            if (!running) break

            val frameStartNs = System.nanoTime()
            val snap = snapshotProvider()
            val cfg = snap.config
            val targetFps = if (snap.isTvHost) {
                cfg.targetFps.coerceIn(24, snap.tvProfile.maxFps)
            } else {
                cfg.targetFps.coerceIn(30, 60)
            }

            val canvas = try {
                if (snap.hardwareAccelerated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    holder.lockHardwareCanvas()
                } else {
                    holder.lockCanvas()
                }
            } catch (_: Throwable) {
                runCatching { holder.lockCanvas() }.getOrNull()
            }

            if (canvas != null) {
                try {
                    val w = canvas.width.toFloat().coerceAtLeast(1f)
                    val h = canvas.height.toFloat().coerceAtLeast(1f)
                    val dt = stereoBallistics.resolveCanvasDtSec(frameStartNs)
                    if (dt != null) lastDtSec = dt
                    val curFrame = frameProvider()
                    val phase = phaseProvider()
                    val peaks = peaksProvider()
                    val primary = albumPrimaryProvider()
                    val secondary = albumSecondaryProvider()
                    val artBmp = albumBitmapProvider()?.takeUnless { it.isRecycled }
                    val artImg = albumImageBitmapProvider()

                    if (cfg.activeStyle == VisualizerStyle.CRT_PHOSPHOR) {
                        crtKickRings.step(curFrame.kick, curFrame.kickCount, lastDtSec)
                    }

                    val bgColor = when {
                        cfg.activeStyle == VisualizerStyle.VFD_STEREO_VU -> Color(0xFF0A0D0E)
                        cfg.activeStyle == VisualizerStyle.GOLD_WATTS_VU -> Color(0xFF140D04)
                        cfg.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
                            cfg.activeStyle == VisualizerStyle.STEREO_VFD_TAPE -> Color.Black
                        cfg.useOledBlackBg || cfg.activeStyle.isVideoBackground -> Color.Black
                        else -> Color(cfg.backgroundHex)
                    }
                    canvas.drawColor(bgColor.toArgb(), PorterDuff.Mode.SRC)

                    val isSplitVu = cfg.activeStyle == VisualizerStyle.VFD_STEREO_VU ||
                        cfg.activeStyle == VisualizerStyle.GOLD_WATTS_VU
                    val isOrbitLayered = cfg.activeStyle == VisualizerStyle.PARTICLE_CONSTELLATION ||
                        cfg.activeStyle == VisualizerStyle.PSYCHEDELIC_PLASMA
                    val isFramedArt = cfg.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
                        cfg.activeStyle == VisualizerStyle.STEREO_LED_VERTICAL ||
                        cfg.activeStyle == VisualizerStyle.STEREO_LED_HORIZONTAL ||
                        cfg.activeStyle == VisualizerStyle.STEREO_VFD_TAPE ||
                        cfg.activeStyle == VisualizerStyle.WINAMP_PEAK ||
                        (cfg.activeStyle == VisualizerStyle.ELECTRIC_PLANET && h > w) ||
                        (cfg.activeStyle == VisualizerStyle.BLUE_SHIFT_CAPSULES && w > h * 1.02f)
                    val isCenteredArt = isSplitVu || isFramedArt || isOrbitLayered
                    val artAlpha = cfg.effectiveAlbumArtVisibility

                    val resScale = (h / viewHeightProvider()).coerceIn(0.25f, 1.5f)
                    val density = Density(density = (snap.baseDensity * resScale).coerceAtLeast(0.5f), fontScale = 1f)
                    val composeCanvas = ComposeCanvas(canvas)

                    if (!isCenteredArt && artAlpha > 0.005f && artBmp != null) {
                        drawFitBitmap(canvas, artBmp, 0f, 0f, w, h, artAlpha)
                    }

                    if (isOrbitLayered && artAlpha > 0.005f && artBmp != null) {
                        drawScope.draw(density, LayoutDirection.Ltr, composeCanvas, Size(w, h)) {
                            renderVisualizerFrame(
                                frame = curFrame,
                                config = cfg,
                                phase = phase,
                                peaks = peaks,
                                albumPrimary = primary,
                                albumSecondary = secondary,
                                albumImageBitmap = artImg,
                                isGlowPass = false,
                                gravityX = snap.gravityX,
                                gravityY = snap.gravityY,
                                dtSec = lastDtSec,
                                stereoBallistics = stereoBallistics,
                                crtKickRings = crtKickRings,
                                layerMode = 1,
                                isTvHost = snap.isTvHost
                            )
                        }
                        drawFitBitmap(canvas, artBmp, 0f, 0f, w, h, artAlpha)
                        drawScope.draw(density, LayoutDirection.Ltr, composeCanvas, Size(w, h)) {
                            renderVisualizerFrame(
                                frame = curFrame,
                                config = cfg,
                                phase = phase,
                                peaks = peaks,
                                albumPrimary = primary,
                                albumSecondary = secondary,
                                albumImageBitmap = artImg,
                                isGlowPass = false,
                                gravityX = snap.gravityX,
                                gravityY = snap.gravityY,
                                dtSec = lastDtSec,
                                stereoBallistics = stereoBallistics,
                                crtKickRings = crtKickRings,
                                layerMode = 2,
                                isTvHost = snap.isTvHost
                            )
                        }
                    } else {
                        drawScope.draw(density, LayoutDirection.Ltr, composeCanvas, Size(w, h)) {
                            renderVisualizerFrame(
                                frame = curFrame,
                                config = cfg,
                                phase = phase,
                                peaks = peaks,
                                albumPrimary = primary,
                                albumSecondary = secondary,
                                albumImageBitmap = artImg,
                                isGlowPass = false,
                                gravityX = snap.gravityX,
                                gravityY = snap.gravityY,
                                dtSec = lastDtSec,
                                stereoBallistics = stereoBallistics,
                                crtKickRings = crtKickRings,
                                layerMode = 0,
                                isTvHost = snap.isTvHost
                            )
                        }
                        if ((isSplitVu || isFramedArt) && artBmp != null && (isSplitVu || artAlpha > 0.005f)) {
                            val artAspect = artBmp.width.toFloat() / artBmp.height.toFloat().coerceAtLeast(1f)
                            val rect = when (cfg.activeStyle) {
                                VisualizerStyle.STEREO_NEON_DOTS -> computeNeonDotsArtRect(w, h, artAspect)
                                VisualizerStyle.STEREO_LED_VERTICAL -> computeStereoVertArtRect(w, h, artAspect)
                                VisualizerStyle.STEREO_LED_HORIZONTAL -> computeStereoHorizArtRect(w, h, artAspect)
                                VisualizerStyle.STEREO_VFD_TAPE -> computeTapeDeckArtRect(w, h, artAspect)
                                VisualizerStyle.WINAMP_PEAK -> computeWinampPeakArtRect(w, h, artAspect)
                                VisualizerStyle.ELECTRIC_PLANET -> computeElectricPlanetArtRect(w, h, artAspect)
                                VisualizerStyle.BLUE_SHIFT_CAPSULES -> computeBlueShiftArtRect(w, h, artAspect)
                                else -> StereoTiltMath.computeTvCenterAlbumRect(w, h, artAspect)
                            }
                            drawFitBitmap(
                                canvas = canvas,
                                bmp = artBmp,
                                left = rect.left,
                                top = rect.top,
                                width = rect.width,
                                height = rect.height,
                                alpha = if (isSplitVu) 1f else artAlpha
                            )
                        }
                    }

                    // Unified ordered layers in the SAME 2D Canvas pass:
                    // Layer 1: Sands -> Layer 2: Lightning/Flash -> Layer 3: Back Smoke -> Layer 4: Lyrics -> Layer 5: Front Smoke
                    val pal = resolveEffectiveVisualizerPalette(cfg, primary, secondary)
                    layerRenderer.drawLayers(
                        canvas = canvas,
                        w = w.toInt().coerceAtLeast(1),
                        h = h.toInt().coerceAtLeast(1),
                        dtSec = lastDtSec,
                        phase = phase,
                        frame = curFrame,
                        config = cfg,
                        gravityX = snap.gravityX,
                        gravityY = snap.gravityY,
                        primaryColor = pal.primary,
                        secondaryColor = pal.secondary,
                        isTvHost = snap.isTvHost,
                        isSlowTv = snap.isTvHost && snap.tvProfile == TvPerformanceProfile.SLOW,
                        smokeController = smokeControllerProvider(),
                        lyricsState = lyricsProvider(),
                        playback = playbackProvider(),
                        showLyricsLayer = showLyricsProvider() && cfg.showLyricsOverlay
                    )
                } finally {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                    StageFpsMeter.recordFrame()
                }
            }

            val targetFrameNs = 1_000_000_000L / targetFps
            val elapsedNs = System.nanoTime() - frameStartNs
            val sleepNs = targetFrameNs - elapsedNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
            }
        }
    }

    private fun drawFitBitmap(
        canvas: android.graphics.Canvas,
        bmp: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        alpha: Float
    ) {
        if (bmp.isRecycled || width <= 1f || height <= 1f) return
        val scale = min(width / bmp.width.toFloat().coerceAtLeast(1f), height / bmp.height.toFloat().coerceAtLeast(1f))
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val dx = left + (width - drawW) * 0.5f
        val dy = top + (height - drawH) * 0.5f
        srcRect.set(0, 0, bmp.width, bmp.height)
        dstRect.set(dx, dy, dx + drawW, dy + drawH)
        artPaint.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        canvas.drawBitmap(bmp, srcRect, dstRect, artPaint)
    }
}
