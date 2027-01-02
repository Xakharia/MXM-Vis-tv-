package com.example.ui.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.remote.TvPerformanceProfile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class UnifiedGlRenderSnapshot(
    val config: VisualizerConfig = VisualizerConfig(),
    val primaryRed: Float = 0f,
    val primaryGreen: Float = 0.90f,
    val primaryBlue: Float = 1.0f,
    val secondaryRed: Float = 0.49f,
    val secondaryGreen: Float = 0.30f,
    val secondaryBlue: Float = 1.0f,
    val tertiaryRed: Float = 0f,
    val tertiaryGreen: Float = 0.90f,
    val tertiaryBlue: Float = 0.46f,
    val highlightRed: Float = 1f,
    val highlightGreen: Float = 1f,
    val highlightBlue: Float = 1f,
    val bgRed: Float = 0.03f,
    val bgGreen: Float = 0.04f,
    val bgBlue: Float = 0.07f,
    val phase: Float = 0f,
    val compactLyrics: Boolean = false,
    val densityScale: Float = 2f,
    val isTvHost: Boolean = false,
    val tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val tvRenderResolution: com.example.remote.TvRenderResolution = com.example.remote.TvRenderResolution.P540,
    val phoneResolutionScale: Float = 1.0f,
    val phoneMaxFpsOverride: Int? = null,
    val phoneDisableBloom: Boolean = false,
    val renderPlainLyricsInGl: Boolean = false,
    val showUnifiedLyricsInGl: Boolean = false
)

/**
 * Shared OpenGL ES 3.0+ TextureView surface (with clean ES 2.0 fallback) that renders
 * all non-depth VisualizerStyles including:
 * - Bloom ping-pong FBO pipeline with VAO quad geometry
 * - 64x1 RGBA audio texture for zero-allocation shader spectrum/peaks/waveform sampling
 * - 3D Stereo VFD & Gold Watts analog meters with Gaussian glow and dynamic tilting needle shadows
 */
@Composable
fun UnifiedGlVisualizerSurface(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    compactLyrics: Boolean = false,
    paused: Boolean = false,
    isTvHost: Boolean = false,
    tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    tvRenderResolution: com.example.remote.TvRenderResolution = com.example.remote.TvRenderResolution.P540,
    useSurfaceView: Boolean = false,
    renderPlainLyricsInGl: Boolean = false,
    showUnifiedLyricsInGl: Boolean = false,
    globalSmokeController: GlobalSmokeController? = null,
    gravityProvider: () -> CalibratedGravity = { CalibratedGravity() },
    onGlStartupFailed: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val densityScale = LocalDensity.current.density
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentPhaseProvider by rememberUpdatedState(phaseProvider)
    val currentPlayback by rememberUpdatedState(playback)
    val currentLyricsState by rememberUpdatedState(lyricsState)
    val currentAlbumColors by rememberUpdatedState(albumColors)
    val currentAlbumBitmap by rememberUpdatedState(albumBitmap)
    val currentGravityProvider by rememberUpdatedState(gravityProvider)
    val currentOnGlFailed by rememberUpdatedState(onGlStartupFailed)

    val controller = remember { UnifiedGlSurfaceController() }
    val bgColor = when {
        config.activeStyle == VisualizerStyle.VFD_STEREO_VU -> Color(0xFF0A0D0E)
        config.activeStyle == VisualizerStyle.GOLD_WATTS_VU -> Color(0xFF140D04)
        config.activeStyle == VisualizerStyle.STEREO_NEON_DOTS ||
            config.activeStyle == VisualizerStyle.STEREO_VFD_TAPE -> Color.Black
        config.useOledBlackBg || config.activeStyle.isVideoBackground -> Color.Black
        else -> Color(config.backgroundHex)
    }
    val powerParams = com.example.model.LocalPowerSavingRuntime.current
    val palette = resolveEffectiveVisualizerPalette(config, albumColors.first, albumColors.second)

    controller.updateSnapshot(
        UnifiedGlRenderSnapshot(
            config = config,
            primaryRed = palette.primary.red,
            primaryGreen = palette.primary.green,
            primaryBlue = palette.primary.blue,
            secondaryRed = palette.secondary.red,
            secondaryGreen = palette.secondary.green,
            secondaryBlue = palette.secondary.blue,
            tertiaryRed = palette.tertiary.red,
            tertiaryGreen = palette.tertiary.green,
            tertiaryBlue = palette.tertiary.blue,
            highlightRed = palette.highlight.red,
            highlightGreen = palette.highlight.green,
            highlightBlue = palette.highlight.blue,
            bgRed = bgColor.red,
            bgGreen = bgColor.green,
            bgBlue = bgColor.blue,
            phase = phaseProvider(),
            compactLyrics = compactLyrics,
            densityScale = densityScale,
            isTvHost = isTvHost,
            tvProfile = tvProfile,
            tvRenderResolution = tvRenderResolution,
            phoneResolutionScale = if (isTvHost) 1.0f else powerParams.resolutionScale.coerceIn(0.50f, 1.00f),
            phoneMaxFpsOverride = if (isTvHost) null else powerParams.maxFpsOverride,
            phoneDisableBloom = if (isTvHost) false else powerParams.disableBloom,
            renderPlainLyricsInGl = renderPlainLyricsInGl,
            showUnifiedLyricsInGl = showUnifiedLyricsInGl
        )
    )
    controller.frameProvider = { currentFrameProvider() }
    controller.phaseProvider = { currentPhaseProvider() }
    controller.peaks = peaks
    controller.playbackProvider = { currentPlayback }
    controller.lyricsProvider = { currentLyricsState }
    controller.albumColorProvider = { currentAlbumColors }
    controller.gravityProvider = { currentGravityProvider() }
    controller.smokeController = globalSmokeController
    controller.updateAlbumBitmap(currentAlbumBitmap)
    controller.onGlFailed = { msg -> currentOnGlFailed(msg) }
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag(if (useSurfaceView) "unified_gl_surface_view_stage" else "unified_gl_visualizer_surface")
    ) {
        if (useSurfaceView) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    GlStageSurfaceView(ctx) { visible ->
                        controller.setViewVisible(visible)
                    }.apply {
                        setZOrderOnTop(false)
                        setZOrderMediaOverlay(false)
                        holder.setFormat(android.graphics.PixelFormat.OPAQUE)
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) {
                                val vw = width.coerceAtLeast(16)
                                val vh = height.coerceAtLeast(16)
                                val (rw, rh) = TvPerformanceProfile.computeScaledDimensions(
                                    vw, vh, tvProfile, tvRenderResolution
                                )
                                runCatching { h.setFixedSize(rw, rh) }
                                post {
                                    if (h.surface != null && h.surface.isValid) {
                                        controller.attachNativeSurface(
                                            ctx,
                                            h.surface,
                                            rw,
                                            rh
                                        )
                                        controller.setViewVisible(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
                                    }
                                }
                            }

                            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                                val vw = width.coerceAtLeast(w)
                                val vh = height.coerceAtLeast(hgt)
                                val (rw, rh) = TvPerformanceProfile.computeScaledDimensions(
                                    vw, vh, controller.snapshot.tvProfile, controller.snapshot.tvRenderResolution
                                )
                                controller.resizeSurface(rw, rh)
                            }

                            override fun surfaceDestroyed(h: SurfaceHolder) {
                                controller.detachSurface()
                            }
                        })
                    }
                },
                update = { view ->
                    val vw = view.width
                    val vh = view.height
                    if (vw >= 16 && vh >= 16) {
                        val (rw, rh) = TvPerformanceProfile.computeScaledDimensions(
                            vw, vh, tvProfile, tvRenderResolution
                        )
                        runCatching { view.holder.setFixedSize(rw, rh) }
                    }
                    controller.setViewVisible(view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE)
                }
            )
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    GlStageTextureView(ctx) { visible ->
                        controller.setViewVisible(visible)
                    }.apply {
                        isOpaque = true
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                st: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                // Post attach past the initial traversal so SurfaceSyncGroup finishes
                                // before GL context creation and shader compilation begin.
                                post {
                                    if (isAvailable && surfaceTexture === st) {
                                        controller.attachSurface(ctx, st, this@apply.width.coerceAtLeast(width), this@apply.height.coerceAtLeast(height))
                                        controller.setViewVisible(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
                                    }
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(
                                st: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                controller.resizeSurface(width, height)
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                controller.detachSurface()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                update = { view ->
                    controller.setViewVisible(view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE)
                }
            )
        }
    }
}

private class GlStageSurfaceView(
    context: Context,
    private val onVisibilityCallback: (Boolean) -> Unit
) : SurfaceView(context) {
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onVisibilityCallback(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibilityCallback(visibility == View.VISIBLE && this.visibility == View.VISIBLE)
    }
}

private class GlStageTextureView(
    context: Context,
    private val onVisibilityCallback: (Boolean) -> Unit
) : TextureView(context) {
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onVisibilityCallback(visibility == View.VISIBLE && windowVisibility == View.VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibilityCallback(visibility == View.VISIBLE && this.visibility == View.VISIBLE)
    }
}

private class UnifiedGlSurfaceController {
    @Volatile
    var snapshot = UnifiedGlRenderSnapshot()

    @Volatile
    var frameProvider: () -> AudioAnalysisFrame = { AudioAnalysisFrame() }

    @Volatile
    var phaseProvider: () -> Float = { 0f }

    @Volatile
    var peaks: FloatArray = FloatArray(68)

    @Volatile
    var playbackProvider: () -> PlaybackMetadata = { PlaybackMetadata() }

    @Volatile
    var lyricsProvider: () -> LyricsUiState = { LyricsUiState() }

    @Volatile
    var albumColorProvider: () -> Pair<Color?, Color?> = { null to null }

    @Volatile
    var gravityProvider: () -> CalibratedGravity = { CalibratedGravity() }

    @Volatile
    var smokeController: GlobalSmokeController? = null

    @Volatile
    var onGlFailed: (String) -> Unit = {}

    @Volatile
    private var albumBitmapRef: Bitmap? = null

    @Volatile
    private var albumVersion = 0L

    private var lifecycleActive = true
    private var viewVisible = true
    private var externalPaused = false
    private var renderThread: UnifiedGlRenderThread? = null

    fun updateSnapshot(next: UnifiedGlRenderSnapshot) {
        snapshot = next
        renderThread?.notifyStateChanged()
    }

    fun updateAlbumBitmap(bmp: Bitmap?) {
        if (albumBitmapRef !== bmp) {
            albumBitmapRef = bmp
            albumVersion++
            renderThread?.submitAlbumBitmap(bmp, albumVersion)
        }
    }

    @Synchronized
    fun attachSurface(context: Context, surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        attachWindow(context, surfaceTexture, null, width, height)
    }

    @Synchronized
    fun attachNativeSurface(context: Context, surface: Surface, width: Int, height: Int) {
        attachWindow(context, null, surface, width, height)
    }

    private fun attachWindow(
        context: Context,
        surfaceTexture: SurfaceTexture?,
        nativeSurface: Surface?,
        width: Int,
        height: Int
    ) {
        detachSurface()
        val thread = UnifiedGlRenderThread(
            appContext = context.applicationContext,
            surfaceTexture = surfaceTexture,
            nativeSurface = nativeSurface,
            surfaceWidth = width,
            surfaceHeight = height,
            snapshotProvider = { snapshot.copy(phase = phaseProvider()) },
            frameProvider = { frameProvider() },
            peaksProvider = { peaks },
            playbackProvider = { playbackProvider() },
            lyricsProvider = { lyricsProvider() },
            albumColorProvider = { albumColorProvider() },
            gravityProvider = { gravityProvider() },
            smokeControllerProvider = { smokeController },
            onGlFailed = onGlFailed
        )
        thread.submitAlbumBitmap(albumBitmapRef, albumVersion)
        thread.setPaused(!shouldRenderLocked())
        thread.start()
        renderThread = thread
    }

    @Synchronized
    fun resizeSurface(width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    @Synchronized
    fun detachSurface() {
        renderThread?.requestStop()
        renderThread = null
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
        detachSurface()
    }

    private fun shouldRenderLocked(): Boolean = lifecycleActive && viewVisible && !externalPaused
}

private class UnifiedGlRenderThread(
    private val appContext: Context,
    private val surfaceTexture: SurfaceTexture?,
    private val nativeSurface: Surface?,
    private var surfaceWidth: Int,
    private var surfaceHeight: Int,
    private val snapshotProvider: () -> UnifiedGlRenderSnapshot,
    private val frameProvider: () -> AudioAnalysisFrame,
    private val peaksProvider: () -> FloatArray,
    private val playbackProvider: () -> PlaybackMetadata,
    private val lyricsProvider: () -> LyricsUiState,
    private val albumColorProvider: () -> Pair<Color?, Color?>,
    private val gravityProvider: () -> CalibratedGravity,
    private val smokeControllerProvider: () -> GlobalSmokeController?,
    private val onGlFailed: (String) -> Unit
) : Thread("UnifiedGlRenderThread") {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pauseLock = ReentrantLock()
    private val pauseCondition = pauseLock.newCondition()
    private val eglSession = GlEglWindowSession()
    private val bloomPipeline = GlBloomPipeline()
    private val layerOverlayRenderer = UnifiedGlLayerOverlayRenderer()
    private val adaptiveQuality = DepthAdaptiveQuality()
    private val glStereoBallistics = StereoMeterBallistics()
    private val crtKickRingState = CrtKickRingState()
    private val kickReactorState = KickReactorState()
    private var lastBallisticsStyle: VisualizerStyle? = null

    @Volatile
    private var running = true

    @Volatile
    private var paused = false

    @Volatile
    private var sizeDirty = true

    @Volatile
    private var pendingAlbumBitmap: Bitmap? = null

    @Volatile
    private var pendingAlbumVersion = -1L

    private var uploadedAlbumVersion = -1L
    private var hasAlbumTexture = false
    private var albumTexWidth = 1
    private var albumTexHeight = 1
    private var albumTextureId = 0
    private var prevAlbumTextureId = 0
    private var prevAlbumTexWidth = 1
    private var prevAlbumTexHeight = 1
    private var hasPrevAlbumTexture = false
    private var albumFadeProgress = 1f
    private var hasValidSceneFrame = false
    private var morphProgress = 1f
    private var activeMorphMode = 0
    private var lastMorphMode = -1
    private var lastMorphStyle: VisualizerStyle? = null
    private var audioTextureId = 0
    private var quadVboId = 0
    private var quadVaoId = 0

    // Pre-allocated 64x1 RGBA buffer (256 bytes) for zero-GC audio upload
    private val audioByteBuf: ByteBuffer = ByteBuffer.allocateDirect(64 * 4).order(ByteOrder.nativeOrder())
    private var smoothedFrame = AudioAnalysisFrame()

    // Backdrop blit shader
    private var blitProgramId = 0
    private var blitPosLoc = -1
    private var blitTexLoc = -1
    private var blitAlphaLoc = -1
    private var blitScaleLoc = -1
    private var blitOffsetLoc = -1

    // Lazily compiled per-style ES 3.00 / 2.00 stage shader cache
    private class StageShaderProgram(val programId: Int) {
        val posLoc = GLES20.glGetAttribLocation(programId, "aPos")
        val audioTexLoc = GLES20.glGetUniformLocation(programId, "uAudioTex")
        val styleLoc = GLES20.glGetUniformLocation(programId, "uStyleIndex")
        val phaseLoc = GLES20.glGetUniformLocation(programId, "uPhase")
        val bassLoc = GLES20.glGetUniformLocation(programId, "uBass")
        val midLoc = GLES20.glGetUniformLocation(programId, "uMid")
        val trebleLoc = GLES20.glGetUniformLocation(programId, "uTreble")
        val beatLoc = GLES20.glGetUniformLocation(programId, "uBeat")
        val kickLoc = GLES20.glGetUniformLocation(programId, "uKick")
        val intensityLoc = GLES20.glGetUniformLocation(programId, "uIntensity")
        val freqTiltLoc = GLES20.glGetUniformLocation(programId, "uFreqTilt")
        val glowLoc = GLES20.glGetUniformLocation(programId, "uGlow")
        val stereo3dLoc = GLES20.glGetUniformLocation(programId, "uStereo3d")
        val leftLvlLoc = GLES20.glGetUniformLocation(programId, "uLeftLevel")
        val rightLvlLoc = GLES20.glGetUniformLocation(programId, "uRightLevel")
        val leftPkLoc = GLES20.glGetUniformLocation(programId, "uLeftPeak")
        val rightPkLoc = GLES20.glGetUniformLocation(programId, "uRightPeak")
        val resLoc = GLES20.glGetUniformLocation(programId, "uResolution")
        val stereoTiltLoc = GLES20.glGetUniformLocation(programId, "uStereoTilt")
        val shadowOffLoc = GLES20.glGetUniformLocation(programId, "uShadowOffset")
        val primaryLoc = GLES20.glGetUniformLocation(programId, "uPrimary")
        val secondaryLoc = GLES20.glGetUniformLocation(programId, "uSecondary")
        val tertiaryLoc = GLES20.glGetUniformLocation(programId, "uTertiary")
        val highlightLoc = GLES20.glGetUniformLocation(programId, "uHighlight")
        val rainbowLoc = GLES20.glGetUniformLocation(programId, "uRainbowPrism")
        val stemLevelsLoc = GLES20.glGetUniformLocation(programId, "uStemLevels")
        val layerModeLoc = GLES20.glGetUniformLocation(programId, "uLayerMode")
        val drumsLoc = GLES20.glGetUniformLocation(programId, "uDrums")
        val leftDrumsLoc = GLES20.glGetUniformLocation(programId, "uLeftDrums")
        val rightDrumsLoc = GLES20.glGetUniformLocation(programId, "uRightDrums")
        val kickRingRLoc = GLES20.glGetUniformLocation(programId, "uKickRingR")
        val kickRingALoc = GLES20.glGetUniformLocation(programId, "uKickRingA")
        val kickReactLoc = GLES20.glGetUniformLocation(programId, "uKickReact")
        val wallTimeLoc = GLES20.glGetUniformLocation(programId, "uWallTimeSec")
        val artRectLoc = GLES20.glGetUniformLocation(programId, "uArtRect")
    }

    private val stagePrograms = HashMap<Int, StageShaderProgram>()
    private var fallbackStageProgram: StageShaderProgram? = null

    // 3D Analog Stereo Dial + Needle + Dynamic Tilting Shadow Shaders (styles 17..18)
    private var stereoDialTexId = 0
    private var stereoVuProgramsAttempted = false
    private var cachedDialStyle: VisualizerStyle? = null
    private var cachedDialW = -1
    private var cachedDialH = -1
    private var cachedDialTrueStereo: Boolean? = null
    private var cachedDialArtVisBucket = -1
    private var cachedDialTvSplit: Boolean? = null

    private var stereoOverlayTexId = 0
    private var cachedOverlayStyle: VisualizerStyle? = null
    private var cachedOverlayW = -1
    private var cachedOverlayH = -1

    private var stereoReadoutTexId = 0
    private var readoutBitmap: Bitmap? = null
    private var readoutCanvas: AndroidCanvas? = null
    private var cachedLeftDbText = ""
    private var cachedRightDbText = ""
    private var cachedReadoutStyle: VisualizerStyle? = null
    private var lastReadoutUploadNs = 0L
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        textSize = 27f
    }

    // Cached plain TV lyric texture rendered in OpenGL after bloom so lyrics stay crisp and zero-Compose-overhead
    private var tvLyricTexId = 0
    private var tvLyricBitmap: Bitmap? = null
    private var tvLyricCanvas: AndroidCanvas? = null
    private var cachedTvLyricActive: String? = null
    private var cachedTvLyricNext: String? = null
    private var cachedTvLyricW = -1
    private var cachedTvLyricH = -1
    private val tvLyricActivePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(6f, 0f, 2f, android.graphics.Color.argb(180, 0, 0, 0))
    }
    private val tvLyricNextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(145, 255, 255, 255)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        setShadowLayer(4f, 0f, 1f, android.graphics.Color.argb(140, 0, 0, 0))
    }

    private var stereoDialProgramId = 0
    private var sdPosLoc = -1
    private var sdMvpLoc = -1
    private var sdZOffLoc = -1
    private var sdTexLoc = -1
    private var sdTiltLoc = -1
    private var sdStereo3dLoc = -1
    private var sdBeatLoc = -1
    private var sdIsGoldLoc = -1

    private var stereoNeedleProgramId = 0
    private var snPosLoc = -1
    private var snMvpLoc = -1
    private var snZOffLoc = -1
    private var snIsGoldLoc = -1
    private var snLeftNeedleLoc = -1
    private var snRightNeedleLoc = -1
    private var snLeftTrailNeedleLoc = -1
    private var snRightTrailNeedleLoc = -1
    private var snLeftMaxLedLoc = -1
    private var snRightMaxLedLoc = -1
    private var snDrawModeLoc = -1
    private var snShadowOffLoc = -1
    private var snPortraitLoc = -1
    private var snGlowLoc = -1
    private var snResLoc = -1
    private var snPrimaryBoundsLoc = -1
    private var snSecondaryBoundsLoc = -1

    private var stereoReadoutProgramId = 0
    private var srPosLoc = -1
    private var srMvpLoc = -1
    private var srZOffLoc = -1
    private var srQuadNdcLoc = -1
    private var srUvRectLoc = -1
    private var srTexLoc = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    fun onResize(width: Int, height: Int) {
        pauseLock.withLock {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            sizeDirty = true
            pauseCondition.signalAll()
        }
    }

    fun submitAlbumBitmap(bmp: Bitmap?, version: Long) {
        pauseLock.withLock {
            pendingAlbumBitmap = bmp
            pendingAlbumVersion = version
            pauseCondition.signalAll()
        }
    }

    fun setPaused(pause: Boolean) {
        pauseLock.withLock {
            paused = pause
            pauseCondition.signalAll()
        }
    }

    fun notifyStateChanged() {
        pauseLock.withLock {
            pauseCondition.signalAll()
        }
    }

    fun requestStop() {
        running = false
        pauseLock.withLock {
            paused = false
            pauseCondition.signalAll()
        }
        runCatching { join(500L) }
    }

    override fun run() {
        val initOk = when {
            nativeSurface != null -> eglSession.init(nativeSurface)
            surfaceTexture != null -> eglSession.init(surfaceTexture)
            else -> false
        }
        if (!initOk) {
            mainHandler.post {
                onGlFailed("OpenGL context failed to initialize on this device. Switched to Standard Canvas.")
            }
            eglSession.release()
            return
        }

        if (!initSharedResources()) {
            mainHandler.post {
                onGlFailed("OpenGL shader compiler failed to start. Switched to Standard Canvas.")
            }
            cleanupSharedResources()
            eglSession.release()
            return
        }

        var lastTickNs = System.nanoTime()
        var lastPresentNs = 0L

        try {
            while (running) {
                pauseLock.withLock {
                    var wasPaused = false
                    while (running && paused) {
                        wasPaused = true
                        runCatching { pauseCondition.await() }
                        lastTickNs = System.nanoTime()
                    }
                    if (wasPaused) {
                        lastPresentNs = 0L
                        adaptiveQuality.reset()
                        glStereoBallistics.reset()
                        crtKickRingState.reset()
                        hasValidSceneFrame = false
                        morphProgress = 1f
                    }
                }
                if (!running) break

                val frameStartNs = System.nanoTime()
                val dtSec = ((frameStartNs - lastTickNs) / 1_000_000_000f).coerceIn(0.001f, 0.35f)
                lastTickNs = frameStartNs

                val snap = snapshotProvider()
                val rawFrame = frameProvider()
                smoothedFrame = smoothAudioFrame(smoothedFrame, rawFrame, dtSec)
                val peaks = peaksProvider()

                val (renderW, renderH) = if (snap.isTvHost) {
                    TvPerformanceProfile.computeScaledDimensions(
                        surfaceWidth,
                        surfaceHeight,
                        snap.tvProfile,
                        snap.tvRenderResolution
                    )
                } else {
                    val scale = snap.phoneResolutionScale.coerceIn(0.50f, 1.00f)
                    (surfaceWidth * scale).toInt().coerceAtLeast(16) to (surfaceHeight * scale).toInt().coerceAtLeast(16)
                }
                if (sizeDirty || renderW != lastRenderW || renderH != lastRenderH) {
                    lastRenderW = renderW
                    lastRenderH = renderH
                    bloomPipeline.ensureSize(renderW, renderH)
                    hasValidSceneFrame = false
                    morphProgress = 1f
                    sizeDirty = false
                }

                syncAlbumTextureIfNeeded(snap)
                renderGlFrame(snap, smoothedFrame, peaks, dtSec, renderW, renderH)
                eglSession.swapBuffers()
                val postSwapNs = System.nanoTime()
                StageFpsMeter.recordFrame(postSwapNs)
                val targetFps = when {
                    snap.isTvHost -> snap.config.targetFps.coerceIn(24, snap.tvProfile.maxFps)
                    snap.phoneMaxFpsOverride != null -> snap.config.targetFps.coerceIn(15, snap.phoneMaxFpsOverride.coerceIn(15, 60))
                    else -> snap.config.targetFps.coerceIn(30, 60)
                }
                if (lastPresentNs > 0L) {
                    val observedMs = (postSwapNs - lastPresentNs) / 1_000_000f
                    adaptiveQuality.recordFrame(observedMs, targetFps)
                }
                lastPresentNs = postSwapNs

                val targetFrameNs = 1_000_000_000L / targetFps
                val elapsedNs = postSwapNs - frameStartNs
                val sleepNs = targetFrameNs - elapsedNs
                if (sleepNs > 1_000_000L) {
                    val sleepMs = sleepNs / 1_000_000L
                    val remNs = (sleepNs % 1_000_000L).toInt()
                    runCatching { Thread.sleep(sleepMs, remNs) }
                }
            }
        } finally {
            cleanupSharedResources()
            eglSession.release()
        }
    }

    private fun initSharedResources(): Boolean {
        val useEs3 = eglSession.isEs3
        quadVboId = GlUtils.createQuadVbo()
        if (quadVboId == 0) return false
        if (useEs3) {
            quadVaoId = GlUtils.createQuadVao(quadVboId, 0)
        }

        albumTextureId = GlUtils.createTexture2D()
        prevAlbumTextureId = GlUtils.createTexture2D()
        stereoDialTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        stereoOverlayTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        stereoReadoutTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        tvLyricTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)

        audioTextureId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 64, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        bloomPipeline.ensurePrograms(isEs3 = useEs3)

        blitProgramId = if (useEs3) {
            GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3, GlUtils.TEXTURE_BLIT_FRAGMENT_SHADER_ES3)
        } else 0
        if (blitProgramId == 0) {
            blitProgramId = GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER, GlUtils.TEXTURE_BLIT_FRAGMENT_SHADER)
        }
        if (blitProgramId == 0) return false
        blitPosLoc = GLES20.glGetAttribLocation(blitProgramId, "aPos")
        blitTexLoc = GLES20.glGetUniformLocation(blitProgramId, "uTexture")
        blitAlphaLoc = GLES20.glGetUniformLocation(blitProgramId, "uAlpha")
        blitScaleLoc = GLES20.glGetUniformLocation(blitProgramId, "uScale")
        blitOffsetLoc = GLES20.glGetUniformLocation(blitProgramId, "uOffset")

        val placeholder = GlUtils.createPlaceholderBitmap()
        GlUtils.uploadBitmapToTexture(albumTextureId, placeholder)
        GlUtils.uploadBitmapToTexture(prevAlbumTextureId, placeholder)
        placeholder.recycle()
        layerOverlayRenderer.initGl()
        return true
    }

    private fun getOrCompileStageProgram(styleIndex: Int): StageShaderProgram? {
        stagePrograms[styleIndex]?.let { return it }
        val useEs3 = eglSession.isEs3
        var progId = if (useEs3) {
            GlUtils.createProgram(
                GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3,
                UnifiedGlShaders.buildStyleFragmentShader(isEs3 = true, styleIndex = styleIndex)
            )
        } else 0
        if (progId == 0) {
            progId = GlUtils.createProgram(
                GlUtils.PASSTHROUGH_VERTEX_SHADER,
                UnifiedGlShaders.buildStyleFragmentShader(isEs3 = false, styleIndex = styleIndex)
            )
        }
        if (progId != 0) {
            val program = StageShaderProgram(progId)
            stagePrograms[styleIndex] = program
            return program
        }
        // Fallback to the full uber-shader only if the per-style shader fails on an unusual GPU driver
        fallbackStageProgram?.let { return it }
        var fbId = if (useEs3) {
            GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3, UnifiedGlShaders.UNIFIED_STAGE_FRAGMENT_SHADER_ES3)
        } else 0
        if (fbId == 0) {
            fbId = GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER, UnifiedGlShaders.UNIFIED_STAGE_FRAGMENT_SHADER_ES2)
        }
        if (fbId == 0) return null
        return StageShaderProgram(fbId).also { fallbackStageProgram = it }
    }

    private fun ensureStereoVuPrograms() {
        if (stereoVuProgramsAttempted) return
        stereoVuProgramsAttempted = true
        val useEs3 = eglSession.isEs3

        if (readoutBitmap == null && stereoReadoutTexId != 0) {
            readoutBitmap = Bitmap.createBitmap(READOUT_ATLAS_W, READOUT_ATLAS_H, Bitmap.Config.ARGB_8888).also { bmp ->
                readoutCanvas = AndroidCanvas(bmp)
                GlUtils.uploadBitmapToTexture(stereoReadoutTexId, bmp)
            }
        }

        stereoDialProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_DIAL_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoDialProgramId == 0) {
            stereoDialProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_DIAL_FRAGMENT_SHADER_ES2)
        }
        if (stereoDialProgramId != 0) {
            sdPosLoc = GLES20.glGetAttribLocation(stereoDialProgramId, "aPos")
            sdMvpLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uMvp")
            sdZOffLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uZOffset")
            sdTexLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uDialTex")
            sdTiltLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uTilt")
            sdStereo3dLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uStereo3d")
            sdBeatLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uBeat")
            sdIsGoldLoc = GLES20.glGetUniformLocation(stereoDialProgramId, "uIsGold")
        }

        stereoNeedleProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_NEEDLE_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoNeedleProgramId == 0) {
            stereoNeedleProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_3D_QUAD_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_NEEDLE_FRAGMENT_SHADER_ES2)
        }
        if (stereoNeedleProgramId != 0) {
            snPosLoc = GLES20.glGetAttribLocation(stereoNeedleProgramId, "aPos")
            snMvpLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uMvp")
            snZOffLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uZOffset")
            snIsGoldLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uIsGold")
            snLeftNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftNeedle")
            snRightNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightNeedle")
            snLeftTrailNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftTrailNeedle")
            snRightTrailNeedleLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightTrailNeedle")
            snLeftMaxLedLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uLeftMaxLed")
            snRightMaxLedLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uRightMaxLed")
            snDrawModeLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uDrawMode")
            snShadowOffLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uShadowOffset")
            snPortraitLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uIsPortrait")
            snGlowLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uGlow")
            snResLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uResolution")
            snPrimaryBoundsLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uPrimaryBounds")
            snSecondaryBoundsLoc = GLES20.glGetUniformLocation(stereoNeedleProgramId, "uSecondaryBounds")
        }

        stereoReadoutProgramId = if (useEs3) {
            GlUtils.createProgram(UnifiedGlShaders.STEREO_READOUT_VERTEX_SHADER_ES3, UnifiedGlShaders.STEREO_READOUT_FRAGMENT_SHADER_ES3)
        } else 0
        if (stereoReadoutProgramId == 0) {
            stereoReadoutProgramId = GlUtils.createProgram(UnifiedGlShaders.STEREO_READOUT_VERTEX_SHADER_ES2, UnifiedGlShaders.STEREO_READOUT_FRAGMENT_SHADER_ES2)
        }
        if (stereoReadoutProgramId != 0) {
            srPosLoc = GLES20.glGetAttribLocation(stereoReadoutProgramId, "aPos")
            srMvpLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uMvp")
            srZOffLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uZOffset")
            srQuadNdcLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uQuadNdc")
            srUvRectLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uUvRect")
            srTexLoc = GLES20.glGetUniformLocation(stereoReadoutProgramId, "uTexture")
        }
    }

    private var lastRenderW: Int = 0
    private var lastRenderH: Int = 0
    private var lastUploadedAlbumScale: Float = -1f

    private fun syncAlbumTextureIfNeeded(snap: UnifiedGlRenderSnapshot) {
        val texScale = if (snap.isTvHost) snap.tvProfile.textureScale else 1f
        val (bmp, ver) = pauseLock.withLock { pendingAlbumBitmap to pendingAlbumVersion }
        if (ver == uploadedAlbumVersion && texScale == lastUploadedAlbumScale) return

        val isTrackArtChange = uploadedAlbumVersion >= 0L && ver != uploadedAlbumVersion
        val fadeAllowed = isTrackArtChange &&
            snap.config.menuAnimationsEnabled &&
            (!snap.isTvHost || snap.tvProfile != TvPerformanceProfile.SLOW)
        if (fadeAllowed && prevAlbumTextureId != 0 && albumTextureId != 0) {
            val tmpTex = albumTextureId
            albumTextureId = prevAlbumTextureId
            prevAlbumTextureId = tmpTex
            prevAlbumTexWidth = albumTexWidth
            prevAlbumTexHeight = albumTexHeight
            hasPrevAlbumTexture = hasAlbumTexture
            albumFadeProgress = 0f
        } else if (isTrackArtChange) {
            hasPrevAlbumTexture = false
            albumFadeProgress = 1f
        }

        if (bmp != null && !bmp.isRecycled) {
            val maxEdge = if (snap.isTvHost) {
                (1024f * texScale.coerceAtLeast(0.625f)).roundToInt().coerceIn(640, 1024)
            } else {
                1024
            }
            val largest = maxOf(bmp.width, bmp.height)
            val uploadBmp = if (largest > maxEdge) {
                val s = maxEdge.toFloat() / largest.toFloat()
                val targetW = ((bmp.width * s).roundToInt().coerceAtLeast(2)).let { if (it % 2 == 1) it + 1 else it }
                val targetH = ((bmp.height * s).roundToInt().coerceAtLeast(2)).let { if (it % 2 == 1) it + 1 else it }
                Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
            } else if (bmp.config == Bitmap.Config.HARDWARE) {
                bmp.copy(Bitmap.Config.ARGB_8888, false) ?: bmp
            } else {
                bmp
            }
            GlUtils.uploadBitmapToTexture(albumTextureId, uploadBmp)
            albumTexWidth = uploadBmp.width.coerceAtLeast(1)
            albumTexHeight = uploadBmp.height.coerceAtLeast(1)
            if (uploadBmp !== bmp) {
                uploadBmp.recycle()
            }
            hasAlbumTexture = true
        } else {
            albumTexWidth = 1
            albumTexHeight = 1
            hasAlbumTexture = false
        }
        uploadedAlbumVersion = ver
        lastUploadedAlbumScale = texScale
    }

    private fun uploadAudioFrameToTexture(audioFrame: AudioAnalysisFrame, peaks: FloatArray) {
        val spec = audioFrame.spectrum
        val wave = audioFrame.waveform
        audioByteBuf.position(0)
        for (i in 0 until 64) {
            val s = if (i < spec.size) spec[i].coerceIn(0f, 1f) else 0f
            val p = if (i < peaks.size) peaks[i].coerceIn(0f, 1f) else 0f
            val w1 = if (i < wave.size) (wave[i].coerceIn(-1f, 1f) * 0.5f + 0.5f) else 0.5f
            val w2 = if (i + 64 < wave.size) (wave[i + 64].coerceIn(-1f, 1f) * 0.5f + 0.5f) else w1
            audioByteBuf.put((s * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((p * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((w1 * 255f).toInt().coerceIn(0, 255).toByte())
            audioByteBuf.put((w2 * 255f).toInt().coerceIn(0, 255).toByte())
        }
        audioByteBuf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 64, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, audioByteBuf)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun renderGlFrame(
        snap: UnifiedGlRenderSnapshot,
        audioFrame: AudioAnalysisFrame,
        peaks: FloatArray,
        dtSec: Float,
        renderW: Int = surfaceWidth.coerceAtLeast(16),
        renderH: Int = surfaceHeight.coerceAtLeast(16)
    ) {
        val w = renderW.coerceAtLeast(16)
        val h = renderH.coerceAtLeast(16)
        val style = snap.config.activeStyle
        if (lastBallisticsStyle != style) {
            glStereoBallistics.reset()
            crtKickRingState.reset()
            kickReactorState.reset()
            lastBallisticsStyle = style
        }

        // Update peak-hold array identically to standard canvas path
        val baseIntensity = snap.config.intensity.coerceIn(0.3f, 2.0f)
        val spec = audioFrame.spectrum
        for (i in 0 until min(spec.size, peaks.size)) {
            val v = (spec[i] * baseIntensity).coerceIn(0f, 1f)
            peaks[i] = if (v >= peaks[i]) v else (peaks[i] - 0.012f).coerceAtLeast(v)
        }

        val tiltAllowed = snap.config.tiltEnabled && (!snap.isTvHost || snap.tvProfile.tiltEnabled)
        val depth3dAllowed = !snap.isTvHost || snap.tvProfile.depth3dEnabled
        val calGrav = if (tiltAllowed) gravityProvider() else CalibratedGravity()
        val tiltMovementAmount = if (!tiltAllowed) {
            0.0f
        } else when {
            style == VisualizerStyle.CLASSIC_BARS || style == VisualizerStyle.MIRROR_SPECTRUM -> 0.62f
            style.isStereoMeter && snap.config.stereo3dDepthEnabled && depth3dAllowed -> 0.42f
            else -> 0.0f
        }
        val (yawRad, pitchRad) = if (tiltAllowed) {
            DepthTiltController.stepFrame(
                sensorX = calGrav.tiltX,
                sensorY = calGrav.tiltY,
                dtSec = dtSec,
                movementAmount = tiltMovementAmount,
                movementSpeed = 0.85f
            )
        } else {
            0f to 0f
        }

        // Trigger zero-copy GPU liquid morph when switching visualizer styles
        val morphAllowed = snap.config.menuAnimationsEnabled &&
            (!snap.isTvHost || snap.tvProfile != TvPerformanceProfile.SLOW)
        val prevStyle = lastMorphStyle
        if (prevStyle != null && prevStyle != style) {
            if (morphAllowed && hasValidSceneFrame && bloomPipeline.captureSceneForMorph()) {
                morphProgress = 0f
                activeMorphMode = if (!snap.isTvHost) {
                    val count = GlBloomPipeline.MORPH_MODE_COUNT
                    var next = kotlin.random.Random.nextInt(count)
                    if (next == lastMorphMode) {
                        next = (next + 1 + kotlin.random.Random.nextInt(count - 1)) % count
                    }
                    lastMorphMode = next
                    next
                } else {
                    0
                }
            } else {
                morphProgress = 1f
            }
        }
        lastMorphStyle = style
        if (morphProgress < 1f) {
            morphProgress = (morphProgress + dtSec / MORPH_DURATION_SEC).coerceAtMost(1f)
        }

        // Advance album artwork crossfade progress
        if (albumFadeProgress < 1f) {
            albumFadeProgress = (albumFadeProgress + dtSec / ART_FADE_DURATION_SEC).coerceAtMost(1f)
            if (albumFadeProgress >= 1f) {
                hasPrevAlbumTexture = false
            }
        }
        val artFadeEased = albumFadeProgress * albumFadeProgress * (3f - 2f * albumFadeProgress)
        val isCrossfadingArt = hasPrevAlbumTexture && albumFadeProgress < 0.999f

        bloomPipeline.bindSceneTarget()
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glClearColor(snap.bgRed, snap.bgGreen, snap.bgBlue, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Optional album art backdrop inside GL (fit-to-screen, centered, 0%..100%)
        val isSplitVu = style == VisualizerStyle.VFD_STEREO_VU || style == VisualizerStyle.GOLD_WATTS_VU
        val isOrbitLayeredArtStyle = style == VisualizerStyle.PARTICLE_CONSTELLATION ||
            style == VisualizerStyle.PSYCHEDELIC_PLASMA
        val isFramedArtStyle = style == VisualizerStyle.STEREO_NEON_DOTS ||
            style == VisualizerStyle.STEREO_LED_VERTICAL ||
            style == VisualizerStyle.STEREO_LED_HORIZONTAL ||
            style == VisualizerStyle.STEREO_VFD_TAPE ||
            style == VisualizerStyle.WINAMP_PEAK ||
            (style == VisualizerStyle.ELECTRIC_PLANET && h > w) ||
            (style == VisualizerStyle.BLUE_SHIFT_CAPSULES && w > h * 1.02f)
        val isCenteredArtStyle = isSplitVu || isFramedArtStyle || isOrbitLayeredArtStyle
        val artAlpha = snap.config.effectiveAlbumArtVisibility

        fun blitSingleArtTexture(texId: Int, centerRect: androidx.compose.ui.geometry.Rect, alpha: Float) {
            if (texId == 0 || alpha <= 0.002f) return
            val scaleX = (centerRect.width / w.toFloat()).coerceIn(0.05f, 1f)
            val scaleY = (centerRect.height / h.toFloat()).coerceIn(0.05f, 1f)
            val centerUvX = centerRect.center.x / w.toFloat()
            val centerUvY = 1f - (centerRect.center.y / h.toFloat())
            val offsetX = (centerUvX - 0.5f) / scaleX
            val offsetY = (centerUvY - 0.5f) / scaleY
            GLES20.glUseProgram(blitProgramId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(blitTexLoc, 0)
            GLES20.glUniform1f(blitAlphaLoc, alpha)
            GLES20.glUniform2f(blitScaleLoc, scaleX, scaleY)
            GLES20.glUniform2f(blitOffsetLoc, offsetX, offsetY)
            GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        fun drawPositionedAlbumArt(centerRect: androidx.compose.ui.geometry.Rect, alpha: Float) {
            if (isCrossfadingArt) {
                blitSingleArtTexture(prevAlbumTextureId, centerRect, alpha * (1f - artFadeEased))
            }
            if (hasAlbumTexture) {
                val currA = if (isCrossfadingArt) alpha * artFadeEased else alpha
                blitSingleArtTexture(albumTextureId, centerRect, currA)
            }
        }

        val activeArtAspect = if (hasAlbumTexture) {
            albumTexWidth.toFloat() / albumTexHeight.toFloat().coerceAtLeast(1f)
        } else {
            prevAlbumTexWidth.toFloat() / prevAlbumTexHeight.toFloat().coerceAtLeast(1f)
        }
        val activeArtRect = when {
            style == VisualizerStyle.STEREO_NEON_DOTS -> computeNeonDotsArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.STEREO_LED_VERTICAL -> computeStereoVertArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.STEREO_LED_HORIZONTAL -> computeStereoHorizArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.STEREO_VFD_TAPE -> computeTapeDeckArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.WINAMP_PEAK -> computeWinampPeakArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.ELECTRIC_PLANET -> computeElectricPlanetArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            style == VisualizerStyle.BLUE_SHIFT_CAPSULES -> computeBlueShiftArtRect(w.toFloat(), h.toFloat(), activeArtAspect)
            else -> fitRectCenteredInBox(0f, 0f, w.toFloat(), h.toFloat(), activeArtAspect)
        }

        if (!isCenteredArtStyle && artAlpha > 0.005f && (hasAlbumTexture || isCrossfadingArt)) {
            if (isCrossfadingArt) {
                val prevAspect = prevAlbumTexWidth.toFloat() / prevAlbumTexHeight.toFloat().coerceAtLeast(1f)
                val prevRect = fitRectCenteredInBox(0f, 0f, w.toFloat(), h.toFloat(), prevAspect)
                blitSingleArtTexture(prevAlbumTextureId, prevRect, artAlpha * (1f - artFadeEased))
            }
            if (hasAlbumTexture) {
                val currAspect = albumTexWidth.toFloat() / albumTexHeight.toFloat().coerceAtLeast(1f)
                val currRect = fitRectCenteredInBox(0f, 0f, w.toFloat(), h.toFloat(), currAspect)
                val currA = if (isCrossfadingArt) artAlpha * artFadeEased else artAlpha
                blitSingleArtTexture(albumTextureId, currRect, currA)
            }
        } else if (isFramedArtStyle && artAlpha > 0.005f && (hasAlbumTexture || isCrossfadingArt)) {
            drawPositionedAlbumArt(activeArtRect, artAlpha)
        }

        val stereo3d = style.isStereoMeter && snap.config.stereo3dDepthEnabled && tiltAllowed && depth3dAllowed
        val (shOffX, shOffY) = if (stereo3d) {
            StereoTiltMath.computeNormalizedShadowOffset(
                gravityX = calGrav.gx,
                gravityY = calGrav.gy,
                stereo3dEnabled = true
            )
        } else {
            0f to 0f
        }

        if (style == VisualizerStyle.VFD_STEREO_VU || style == VisualizerStyle.GOLD_WATTS_VU) {
            renderAnalogStereo3d(
                snap = snap,
                audioFrame = audioFrame,
                peaks = peaks,
                w = w,
                h = h,
                dtSec = dtSec,
                yawRad = yawRad,
                pitchRad = pitchRad,
                shadowOffX = shOffX,
                shadowOffY = shOffY,
                stereo3d = stereo3d
            )
        } else if (!style.isVideoBackground && !style.isDepthFamily) {
            uploadAudioFrameToTexture(audioFrame, peaks)
            val isFastStereoLed = style == VisualizerStyle.STEREO_LED_VERTICAL ||
                style == VisualizerStyle.STEREO_LED_HORIZONTAL
            val stereoPeak = if (style.isStereoMeter) {
                updateStereoPeakState(
                    frame = audioFrame,
                    peaks = peaks,
                    intensity = baseIntensity,
                    isGlowPass = false,
                    dtSec = dtSec,
                    ballistics = glStereoBallistics,
                    fastRelease = isFastStereoLed
                )
            } else null

            if (style == VisualizerStyle.CRT_PHOSPHOR) {
                crtKickRingState.step(audioFrame.kick, audioFrame.kickCount, dtSec)
            }
            if (style.index in 23..27) {
                kickReactorState.step(
                    kickStrength = audioFrame.kick,
                    rawKickCount = audioFrame.kickCount,
                    dtSec = dtSec,
                    bpmPulse = audioFrame.bpmPulse,
                    estimatedBpm = audioFrame.estimatedBpm
                )
            }

            val stageProg = getOrCompileStageProgram(style.index) ?: return

            fun uploadStageUniforms(layerMode: Int) {
                GLES20.glUseProgram(stageProg.programId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, audioTextureId)
                if (stageProg.audioTexLoc >= 0) GLES20.glUniform1i(stageProg.audioTexLoc, 0)
                if (stageProg.styleLoc >= 0) GLES20.glUniform1i(stageProg.styleLoc, style.index)
                if (stageProg.phaseLoc >= 0) GLES20.glUniform1f(stageProg.phaseLoc, snap.phase)
                if (stageProg.bassLoc >= 0) GLES20.glUniform1f(stageProg.bassLoc, audioFrame.bass.coerceIn(0f, 1f))
                if (stageProg.midLoc >= 0) GLES20.glUniform1f(stageProg.midLoc, audioFrame.mid.coerceIn(0f, 1f))
                if (stageProg.trebleLoc >= 0) GLES20.glUniform1f(stageProg.trebleLoc, audioFrame.treble.coerceIn(0f, 1f))
                if (stageProg.beatLoc >= 0) GLES20.glUniform1f(stageProg.beatLoc, audioFrame.beatIntensity.coerceIn(0f, 1f))
                if (stageProg.kickLoc >= 0) GLES20.glUniform1f(stageProg.kickLoc, audioFrame.kick.coerceIn(0f, 1f))
                if (stageProg.intensityLoc >= 0) GLES20.glUniform1f(stageProg.intensityLoc, baseIntensity)
                if (stageProg.freqTiltLoc >= 0) GLES20.glUniform1f(stageProg.freqTiltLoc, snap.config.frequencyTilt.coerceIn(-1f, 1f))
                if (stageProg.glowLoc >= 0) GLES20.glUniform1f(stageProg.glowLoc, snap.config.glowBlur.coerceIn(0f, 1f))
                if (stageProg.stereo3dLoc >= 0) GLES20.glUniform1f(stageProg.stereo3dLoc, if (stereo3d) 1f else 0f)
                if (stageProg.leftLvlLoc >= 0) GLES20.glUniform1f(stageProg.leftLvlLoc, stereoPeak?.left ?: audioFrame.leftLevel)
                if (stageProg.rightLvlLoc >= 0) GLES20.glUniform1f(stageProg.rightLvlLoc, stereoPeak?.right ?: audioFrame.rightLevel)
                if (stageProg.leftPkLoc >= 0) GLES20.glUniform1f(stageProg.leftPkLoc, stereoPeak?.leftPeak ?: audioFrame.leftLevel)
                if (stageProg.rightPkLoc >= 0) GLES20.glUniform1f(stageProg.rightPkLoc, stereoPeak?.rightPeak ?: audioFrame.rightLevel)
                if (stageProg.resLoc >= 0) GLES20.glUniform2f(stageProg.resLoc, w.toFloat(), h.toFloat())
                if (stageProg.stereoTiltLoc >= 0) GLES20.glUniform2f(stageProg.stereoTiltLoc, yawRad, pitchRad)
                if (stageProg.shadowOffLoc >= 0) GLES20.glUniform2f(stageProg.shadowOffLoc, shOffX, shOffY)
                if (stageProg.primaryLoc >= 0) GLES20.glUniform3f(stageProg.primaryLoc, snap.primaryRed, snap.primaryGreen, snap.primaryBlue)
                if (stageProg.secondaryLoc >= 0) GLES20.glUniform3f(stageProg.secondaryLoc, snap.secondaryRed, snap.secondaryGreen, snap.secondaryBlue)
                if (stageProg.tertiaryLoc >= 0) GLES20.glUniform3f(stageProg.tertiaryLoc, snap.tertiaryRed, snap.tertiaryGreen, snap.tertiaryBlue)
                if (stageProg.highlightLoc >= 0) GLES20.glUniform3f(stageProg.highlightLoc, snap.highlightRed, snap.highlightGreen, snap.highlightBlue)
                if (stageProg.rainbowLoc >= 0) {
                    GLES20.glUniform1i(
                        stageProg.rainbowLoc,
                        if (snap.config.colorScheme == VisualizerColorScheme.RAINBOW_PRISM && !style.isReactiveStemStyle) 1 else 0
                    )
                }
                if (stageProg.stemLevelsLoc >= 0) {
                    val stems = computeReactiveStemLevels(audioFrame, snap.config)
                    GLES20.glUniform4f(stageProg.stemLevelsLoc, stems.bass, stems.snare, stems.hiHat, stems.vocal)
                }
                if (stageProg.layerModeLoc >= 0) {
                    GLES20.glUniform1i(stageProg.layerModeLoc, layerMode)
                }
                if (stageProg.drumsLoc >= 0) {
                    val kickLevel = maxOf(audioFrame.kick, audioFrame.bass * 0.25f).coerceIn(0f, 1f)
                    val snareLevel = maxOf(audioFrame.snare, audioFrame.mid * 0.20f).coerceIn(0f, 1f)
                    val hatLevel = maxOf(audioFrame.hat, audioFrame.treble * 0.22f).coerceIn(0f, 1f)
                    GLES20.glUniform3f(stageProg.drumsLoc, kickLevel, snareLevel, hatLevel)
                }
                if (stageProg.leftDrumsLoc >= 0) {
                    GLES20.glUniform3f(
                        stageProg.leftDrumsLoc,
                        audioFrame.leftKick.coerceIn(0f, 1f),
                        audioFrame.leftSnare.coerceIn(0f, 1f),
                        audioFrame.leftHat.coerceIn(0f, 1f)
                    )
                }
                if (stageProg.rightDrumsLoc >= 0) {
                    GLES20.glUniform3f(
                        stageProg.rightDrumsLoc,
                        audioFrame.rightKick.coerceIn(0f, 1f),
                        audioFrame.rightSnare.coerceIn(0f, 1f),
                        audioFrame.rightHat.coerceIn(0f, 1f)
                    )
                }
                if (stageProg.kickRingRLoc >= 0 && stageProg.kickRingALoc >= 0) {
                    GLES20.glUniform3f(
                        stageProg.kickRingRLoc,
                        crtKickRingState.radii[0],
                        crtKickRingState.radii[1],
                        crtKickRingState.radii[2]
                    )
                    GLES20.glUniform3f(
                        stageProg.kickRingALoc,
                        crtKickRingState.alphas[0],
                        crtKickRingState.alphas[1],
                        crtKickRingState.alphas[2]
                    )
                }
                if (stageProg.kickReactLoc >= 0) {
                    GLES20.glUniform4f(
                        stageProg.kickReactLoc,
                        kickReactorState.kickPulse,
                        kickReactorState.kickShift,
                        kickReactorState.kickStep.toFloat(),
                        kickReactorState.warpOffset
                    )
                }
                if (stageProg.wallTimeLoc >= 0) {
                    val wallSec = ((System.nanoTime() / 1_000_000_000.0) % 3600.0).toFloat()
                    GLES20.glUniform1f(stageProg.wallTimeLoc, wallSec)
                }
                if (stageProg.artRectLoc >= 0) {
                    val u0 = (activeArtRect.left / w.toFloat()).coerceIn(0f, 1f)
                    val u1 = (activeArtRect.right / w.toFloat()).coerceIn(u0 + 0.01f, 1f)
                    val v0 = (1f - activeArtRect.bottom / h.toFloat()).coerceIn(0f, 1f)
                    val v1 = (1f - activeArtRect.top / h.toFloat()).coerceIn(v0 + 0.01f, 1f)
                    GLES20.glUniform4f(stageProg.artRectLoc, u0, v0, u1, v1)
                }
            }

            if (isOrbitLayeredArtStyle && artAlpha > 0.005f && (hasAlbumTexture || isCrossfadingArt)) {
                // 1) Back orbit layer (z < 0, behind fit-to-screen album artwork)
                uploadStageUniforms(layerMode = 1)
                GlUtils.drawTexturedQuad(quadVboId, stageProg.posLoc, quadVaoId)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

                // 2) Full fit-to-screen centered album artwork with smooth track-change crossfade
                if (isCrossfadingArt) {
                    val prevAspect = prevAlbumTexWidth.toFloat() / prevAlbumTexHeight.toFloat().coerceAtLeast(1f)
                    val prevRect = fitRectCenteredInBox(0f, 0f, w.toFloat(), h.toFloat(), prevAspect)
                    blitSingleArtTexture(prevAlbumTextureId, prevRect, artAlpha * (1f - artFadeEased))
                }
                if (hasAlbumTexture) {
                    val artAspect = albumTexWidth.toFloat() / albumTexHeight.toFloat().coerceAtLeast(1f)
                    val centerRect = fitRectCenteredInBox(0f, 0f, w.toFloat(), h.toFloat(), artAspect)
                    val currA = if (isCrossfadingArt) artAlpha * artFadeEased else artAlpha
                    blitSingleArtTexture(albumTextureId, centerRect, currA)
                }

                // 3) Front orbit layer (z >= 0, in front of fit-to-screen album artwork)
                uploadStageUniforms(layerMode = 2)
                GlUtils.drawTexturedQuad(quadVboId, stageProg.posLoc, quadVaoId)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            } else {
                uploadStageUniforms(layerMode = 0)
                GlUtils.drawTexturedQuad(quadVboId, stageProg.posLoc, quadVaoId)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }

            // Crisp cached static channel labels & dB scale overlay for stereo meter styles 18..19
            if (style == VisualizerStyle.STEREO_NEON_DOTS ||
                style == VisualizerStyle.STEREO_VFD_TAPE
            ) {
                if (cachedOverlayStyle != style || cachedOverlayW != w || cachedOverlayH != h) {
                    val overlayBmp = StereoReferenceOverlayRasterizer.rasterizeOverlayBitmap(
                        style = style,
                        widthPx = w,
                        heightPx = h,
                        densityScale = snap.densityScale
                    )
                    GlUtils.uploadBitmapToTexture(stereoOverlayTexId, overlayBmp)
                    overlayBmp.recycle()
                    cachedOverlayStyle = style
                    cachedOverlayW = w
                    cachedOverlayH = h
                }
                val parallaxScale = if (stereo3d) 0.025f else 0f
                val offX = -yawRad * parallaxScale
                val offY = -pitchRad * parallaxScale
                GLES20.glUseProgram(blitProgramId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoOverlayTexId)
                GLES20.glUniform1i(blitTexLoc, 0)
                GLES20.glUniform1f(blitAlphaLoc, 1.0f)
                GLES20.glUniform2f(blitScaleLoc, 1.0f, 1.0f)
                GLES20.glUniform2f(blitOffsetLoc, offX, offY)
                GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
        }

        val bloomStrength = if (style.supportsGlowBlur && !snap.phoneDisableBloom && (!snap.isTvHost || snap.tvProfile.bloomPasses > 0)) {
            (snap.config.glowBlur * 0.85f).coerceIn(0f, 1f)
        } else 0f
        val bloomPasses = when {
            snap.phoneDisableBloom -> 0
            snap.isTvHost -> snap.tvProfile.bloomPasses
            style.isStereoMeter && bloomStrength <= 0.35f -> 1
            adaptiveQuality.activeSmokeLayers <= 3 -> 1
            else -> 2
        }
        val outW = surfaceWidth.coerceAtLeast(16)
        val outH = surfaceHeight.coerceAtLeast(16)
        bloomPipeline.composeBloomToScreen(
            quadVboId = quadVboId,
            glowStrength = bloomStrength,
            brightness = snap.config.brightness.coerceIn(0.2f, 1.0f),
            passes = bloomPasses,
            quadVaoId = quadVaoId,
            screenWidth = outW,
            screenHeight = outH,
            morphProgress = morphProgress,
            morphMode = activeMorphMode
        )
        // Unified ordered layers inside the SAME OpenGL ES render pass:
        // Layer 1: Sands -> Layer 2: Lightning/Flash -> Layer 3: Back Smoke -> Layer 4: Lyrics -> Layer 5: Front Smoke
        val g = gravityProvider()
        val unifiedLyricsActive = snap.config.lyricEngineStyle != com.example.model.LyricEngineStyle.KINETIC &&
            (snap.showUnifiedLyricsInGl ||
                (snap.isTvHost && snap.renderPlainLyricsInGl && snap.config.showLyricsOverlay))
        layerOverlayRenderer.renderAllLayers(
            screenW = outW,
            screenH = outH,
            dtSec = dtSec,
            phase = snap.phase,
            frame = audioFrame,
            config = snap.config,
            gravityX = g.gx,
            gravityY = g.gy,
            primaryColor = Color(snap.primaryRed, snap.primaryGreen, snap.primaryBlue),
            secondaryColor = Color(snap.secondaryRed, snap.secondaryGreen, snap.secondaryBlue),
            isTvHost = snap.isTvHost,
            isSlowTv = snap.isTvHost && snap.tvProfile == TvPerformanceProfile.SLOW,
            smokeController = smokeControllerProvider(),
            lyricsState = lyricsProvider(),
            playback = playbackProvider(),
            showLyricsLayer = unifiedLyricsActive,
            blitProgramId = blitProgramId,
            blitPosLoc = blitPosLoc,
            blitTexLoc = blitTexLoc,
            blitAlphaLoc = blitAlphaLoc,
            blitScaleLoc = blitScaleLoc,
            blitOffsetLoc = blitOffsetLoc,
            quadVboId = quadVboId,
            quadVaoId = quadVaoId,
            lyricTexId = tvLyricTexId
        )
        hasValidSceneFrame = true
    }

    private fun renderTvPlainLyricsOverlay(screenW: Int, screenH: Int) {
        if (tvLyricTexId == 0 || blitProgramId == 0) return
        val ls = lyricsProvider()
        val lines = ls.lyrics?.lines.orEmpty()
        val activeText = lines.getOrNull(ls.activeLineIndex)?.text.orEmpty().trim()
        val nextText = lines.getOrNull(ls.activeLineIndex + 1)?.text.orEmpty().trim()
        if (activeText.isEmpty() && nextText.isEmpty()) return

        // Cap texture size to keep upload ultra-fast even on 1080p/4K TVs
        val texW = screenW.coerceIn(320, 1280)
        val texH = (texW * (screenH.toFloat() / screenW.coerceAtLeast(1).toFloat())).roundToInt().coerceIn(180, 720)
        if (activeText != cachedTvLyricActive || nextText != cachedTvLyricNext || texW != cachedTvLyricW || texH != cachedTvLyricH) {
            val bmp = tvLyricBitmap?.takeIf { !it.isRecycled && it.width == texW && it.height == texH }
                ?: run {
                    tvLyricBitmap?.recycle()
                    Bitmap.createBitmap(texW, texH, Bitmap.Config.ARGB_8888).also {
                        tvLyricBitmap = it
                        tvLyricCanvas = AndroidCanvas(it)
                    }
                }
            val canvas = tvLyricCanvas ?: return
            canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            val padX = (texW * 0.05f).roundToInt()
            val maxTextW = (texW - padX * 2).coerceAtLeast(64)
            tvLyricActivePaint.textSize = (texH * 0.088f).coerceIn(22f, 64f)
            tvLyricNextPaint.textSize = (texH * 0.046f).coerceIn(14f, 34f)

            val activeLayout = if (activeText.isNotEmpty()) {
                StaticLayout.Builder.obtain(activeText, 0, activeText.length, tvLyricActivePaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, 1.12f)
                    .setMaxLines(3)
                    .setIncludePad(false)
                    .build()
            } else null
            val nextLayout = if (nextText.isNotEmpty()) {
                StaticLayout.Builder.obtain(nextText, 0, nextText.length, tvLyricNextPaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, 1.08f)
                    .setMaxLines(2)
                    .setIncludePad(false)
                    .build()
            } else null

            val gap = (texH * 0.032f)
            val totalH = (activeLayout?.height ?: 0) + (if (activeLayout != null && nextLayout != null) gap.roundToInt() else 0) + (nextLayout?.height ?: 0)
            var y = ((texH - totalH) * 0.46f).coerceAtLeast(texH * 0.06f)
            if (activeLayout != null) {
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                activeLayout.draw(canvas)
                canvas.restore()
                y += activeLayout.height + gap
            }
            if (nextLayout != null) {
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                nextLayout.draw(canvas)
                canvas.restore()
            }

            GlUtils.uploadBitmapToTexture(tvLyricTexId, bmp)
            cachedTvLyricActive = activeText
            cachedTvLyricNext = nextText
            cachedTvLyricW = texW
            cachedTvLyricH = texH
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, screenW, screenH)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(blitProgramId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tvLyricTexId)
        GLES20.glUniform1i(blitTexLoc, 0)
        GLES20.glUniform1f(blitAlphaLoc, 1.0f)
        GLES20.glUniform2f(blitScaleLoc, 1.0f, 1.0f)
        GLES20.glUniform2f(blitOffsetLoc, 0f, 0f)
        GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun renderAnalogStereo3d(
        snap: UnifiedGlRenderSnapshot,
        audioFrame: AudioAnalysisFrame,
        peaks: FloatArray,
        w: Int,
        h: Int,
        dtSec: Float,
        yawRad: Float,
        pitchRad: Float,
        shadowOffX: Float,
        shadowOffY: Float,
        stereo3d: Boolean
    ) {
        ensureStereoVuPrograms()
        if (stereoDialProgramId == 0 || stereoNeedleProgramId == 0) return
        val style = snap.config.activeStyle
        val isGold = if (style == VisualizerStyle.GOLD_WATTS_VU) 1f else 0f
        val stereoRms = updateStereoRmsState(
            frame = audioFrame,
            peaks = peaks,
            intensity = snap.config.intensity,
            isGlowPass = false,
            dtSec = dtSec,
            ballistics = glStereoBallistics
        )

        val centerAlbumSplit = true
        val artAlpha = 0f
        val artVisBucket = (artAlpha * 25f).roundToInt()
        if (cachedDialStyle != style ||
            cachedDialW != w ||
            cachedDialH != h ||
            cachedDialTrueStereo != stereoRms.isTrueStereo ||
            cachedDialArtVisBucket != artVisBucket ||
            cachedDialTvSplit != centerAlbumSplit
        ) {
            val plateBmp = StereoTiltMath.rasterizeAnalogDialPlateBitmap(
                style = style,
                widthPx = w,
                heightPx = h,
                isTrueStereo = stereoRms.isTrueStereo,
                densityScale = snap.densityScale,
                artVisibility = artAlpha,
                centerAlbumSpace = centerAlbumSplit
            )
            GlUtils.uploadBitmapToTexture(stereoDialTexId, plateBmp)
            plateBmp.recycle()
            cachedDialStyle = style
            cachedDialW = w
            cachedDialH = h
            cachedDialTrueStereo = stereoRms.isTrueStereo
            cachedDialArtVisBucket = artVisBucket
            cachedDialTvSplit = centerAlbumSplit
        }

        // Compute 3D perspective camera so the stereo meter panel subtly tilts with phone angle
        val camDist = 2.4142135f // 1 / tan(22.5 deg) so a -1..1 quad exactly fills height at z = 0 when flat
        val fovYDeg = 45f
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        Matrix.perspectiveM(projMatrix, 0, fovYDeg, aspect, 0.2f, 20f)
        val effYaw = if (stereo3d) (yawRad * 0.42f).coerceIn(-0.16f, 0.16f) else 0f
        val effPitch = if (stereo3d) (pitchRad * 0.42f).coerceIn(-0.14f, 0.14f) else 0f
        val eyeX = sin(effYaw) * camDist
        val eyeY = sin(effPitch) * camDist
        val eyeZ = cos(effYaw) * cos(effPitch) * camDist
        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.scaleM(viewMatrix, 0, aspect, 1f, 1f)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // 1. Draw backlit 3D dial face
        GLES20.glUseProgram(stereoDialProgramId)
        GLES20.glUniformMatrix4fv(sdMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(sdZOffLoc, 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoDialTexId)
        GLES20.glUniform1i(sdTexLoc, 0)
        GLES20.glUniform2f(sdTiltLoc, effYaw, effPitch)
        GLES20.glUniform1f(sdStereo3dLoc, if (stereo3d) 1f else 0f)
        GLES20.glUniform1f(sdBeatLoc, audioFrame.beatIntensity.coerceIn(0f, 1f))
        GLES20.glUniform1f(sdIsGoldLoc, isGold)
        GlUtils.drawTexturedQuad(quadVboId, sdPosLoc, quadVaoId)

        // Render crisp uncropped album art centered between L and R meters with crossfade on track change
        val isCrossfadingArt = hasPrevAlbumTexture && albumFadeProgress < 0.999f
        if (centerAlbumSplit && (hasAlbumTexture || isCrossfadingArt) && blitProgramId != 0) {
            val activeAspect = if (hasAlbumTexture) {
                albumTexWidth.toFloat() / albumTexHeight.toFloat().coerceAtLeast(1f)
            } else {
                prevAlbumTexWidth.toFloat() / prevAlbumTexHeight.toFloat().coerceAtLeast(1f)
            }
            val centerRect = StereoTiltMath.computeTvCenterAlbumRect(w.toFloat(), h.toFloat(), activeAspect)
            val scaleX = (centerRect.width / w.toFloat()).coerceIn(0.05f, 1f)
            val scaleY = (centerRect.height / h.toFloat()).coerceIn(0.05f, 1f)
            val centerUvX = centerRect.center.x / w.toFloat()
            val centerUvY = 1f - (centerRect.center.y / h.toFloat())
            val offsetX = (centerUvX - 0.5f) / scaleX
            val offsetY = (centerUvY - 0.5f) / scaleY
            val artFadeEased = albumFadeProgress * albumFadeProgress * (3f - 2f * albumFadeProgress)
            GLES20.glUseProgram(blitProgramId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1i(blitTexLoc, 0)
            GLES20.glUniform2f(blitScaleLoc, scaleX, scaleY)
            GLES20.glUniform2f(blitOffsetLoc, offsetX, offsetY)
            if (isCrossfadingArt && prevAlbumTextureId != 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevAlbumTextureId)
                GLES20.glUniform1f(blitAlphaLoc, 1f - artFadeEased)
                GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
            }
            if (hasAlbumTexture && albumTextureId != 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, albumTextureId)
                GLES20.glUniform1f(blitAlphaLoc, if (isCrossfadingArt) artFadeEased else 1.0f)
                GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        // 2. Draw crisp floating needles + subtle fast-swing trails + tilting shadows above dial
        val slots = StereoTiltMath.computeSlotBoundsList(w.toFloat(), h.toFloat(), centerAlbumSpace = centerAlbumSplit)
        val b0 = slots.getOrNull(0)?.first
        val b1 = slots.getOrNull(1)?.first
        val wf = w.toFloat().coerceAtLeast(1f)
        val hf = h.toFloat().coerceAtLeast(1f)
        val nowNs = System.nanoTime()
        val ledPulse = 0.38f + 0.62f * (0.5f + 0.5f * sin((nowNs / 1_000_000_000.0) * 12.5).toFloat())

        val leftLedVal = (stereoRms.leftMaxLed * ledPulse).coerceIn(0f, 1f)
        val rightLedVal = (stereoRms.rightMaxLed * ledPulse).coerceIn(0f, 1f)

        GLES20.glUseProgram(stereoNeedleProgramId)
        GLES20.glUniformMatrix4fv(snMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(snIsGoldLoc, isGold)
        GLES20.glUniform1f(snLeftNeedleLoc, stereoRms.leftNeedle)
        GLES20.glUniform1f(snRightNeedleLoc, stereoRms.rightNeedle)
        GLES20.glUniform1f(snLeftTrailNeedleLoc, stereoRms.leftTrailNeedle)
        GLES20.glUniform1f(snRightTrailNeedleLoc, stereoRms.rightTrailNeedle)
        if (snLeftMaxLedLoc >= 0) {
            GLES20.glUniform1f(snLeftMaxLedLoc, leftLedVal)
        }
        if (snRightMaxLedLoc >= 0) {
            GLES20.glUniform1f(snRightMaxLedLoc, rightLedVal)
        }
        GLES20.glUniform2f(snShadowOffLoc, shadowOffX, shadowOffY)
        GLES20.glUniform1f(snPortraitLoc, if (h > w) 1f else 0f)
        GLES20.glUniform1f(snGlowLoc, snap.config.glowBlur.coerceIn(0f, 1f))
        GLES20.glUniform2f(snResLoc, wf, hf)
        if (b0 != null) {
            GLES20.glUniform4f(snPrimaryBoundsLoc, b0.left / wf, b0.top / hf, b0.right / wf, b0.bottom / hf)
        }
        if (b1 != null) {
            GLES20.glUniform4f(snSecondaryBoundsLoc, b1.left / wf, b1.top / hf, b1.right / wf, b1.bottom / hf)
        }
        // Pass A: MAX LED locked directly on the dial plane (z = 0) so tilt/perspective never moves it off bezel
        if (snDrawModeLoc >= 0 && (leftLedVal > 0.04f || rightLedVal > 0.04f)) {
            GLES20.glUniform1f(snZOffLoc, 0.0f)
            GLES20.glUniform1f(snDrawModeLoc, 1.0f)
            GlUtils.drawTexturedQuad(quadVboId, snPosLoc, quadVaoId)
        }
        // Pass B: Floating needles, motion trails, shadows, and pivot caps above dial plane
        GLES20.glUniform1f(snZOffLoc, if (stereo3d) 0.028f else 0.0f)
        if (snDrawModeLoc >= 0) {
            GLES20.glUniform1f(snDrawModeLoc, 2.0f)
        }
        GlUtils.drawTexturedQuad(quadVboId, snPosLoc, quadVaoId)

        // 3. Draw live channel + dB numeric readout from tiny 320x96 atlas quad (zero full-screen upload stall)
        val leftTxt = "L  ${formatDbReadout(stereoRms.leftDb)}"
        val rightTxt = "R  ${formatDbReadout(stereoRms.rightDb)}"
        val styleChanged = cachedReadoutStyle != style
        val textChanged = leftTxt != cachedLeftDbText || rightTxt != cachedRightDbText
        if (styleChanged || (textChanged && nowNs - lastReadoutUploadNs >= READOUT_THROTTLE_NS)) {
            val bmp = readoutBitmap
            val cvs = readoutCanvas
            if (bmp != null && !bmp.isRecycled && cvs != null && stereoReadoutTexId != 0) {
                cvs.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                readoutPaint.color = if (style == VisualizerStyle.GOLD_WATTS_VU) {
                    android.graphics.Color.rgb(34, 22, 6)
                } else {
                    android.graphics.Color.argb(235, 71, 216, 236)
                }
                cvs.drawText(leftTxt, 8f, 34f, readoutPaint)
                cvs.drawText(rightTxt, 8f, 82f, readoutPaint)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoReadoutTexId)
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            cachedLeftDbText = leftTxt
            cachedRightDbText = rightTxt
            cachedReadoutStyle = style
            lastReadoutUploadNs = nowNs
        }

        if (stereoReadoutProgramId != 0 && stereoReadoutTexId != 0) {
            GLES20.glUseProgram(stereoReadoutProgramId)
            GLES20.glUniformMatrix4fv(srMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(srZOffLoc, if (stereo3d) 0.008f else 0f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stereoReadoutTexId)
            GLES20.glUniform1i(srTexLoc, 0)

            fun drawSlotReadoutQuad(bounds: androidx.compose.ui.geometry.Rect, vTop: Float, vBottom: Float) {
                val quadW = bounds.width * 0.44f
                val quadH = bounds.height * 0.115f
                val leftPx = bounds.left + bounds.width * 0.035f
                val rightPx = leftPx + quadW
                val bottomPx = bounds.bottom - bounds.height * 0.045f
                val topPx = bottomPx - quadH

                val leftNdc = (leftPx / wf) * 2f - 1f
                val rightNdc = (rightPx / wf) * 2f - 1f
                val topNdc = 1f - (topPx / hf) * 2f
                val bottomNdc = 1f - (bottomPx / hf) * 2f

                GLES20.glUniform4f(srQuadNdcLoc, leftNdc, bottomNdc, rightNdc, topNdc)
                GLES20.glUniform4f(srUvRectLoc, 0f, vTop, 1f, vBottom)
                GlUtils.drawTexturedQuad(quadVboId, srPosLoc, quadVaoId)
            }

            b0?.let { drawSlotReadoutQuad(it, 0f, 0.5f) }
            b1?.let { drawSlotReadoutQuad(it, 0.5f, 1.0f) }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
    }

    private fun cleanupSharedResources() {
        bloomPipeline.releaseAll()
        if (quadVaoId != 0) {
            GlUtils.deleteVao(quadVaoId)
            quadVaoId = 0
        }
        if (quadVboId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(quadVboId), 0)
            quadVboId = 0
        }
        val texs = intArrayOf(
            albumTextureId,
            prevAlbumTextureId,
            audioTextureId,
            stereoDialTexId,
            stereoOverlayTexId,
            stereoReadoutTexId,
            tvLyricTexId
        )
            .filter { it != 0 }
            .toIntArray()
        if (texs.isNotEmpty()) {
            GLES20.glDeleteTextures(texs.size, texs, 0)
        }
        albumTextureId = 0
        prevAlbumTextureId = 0
        hasPrevAlbumTexture = false
        albumFadeProgress = 1f
        hasValidSceneFrame = false
        morphProgress = 1f
        lastMorphStyle = null
        audioTextureId = 0
        stereoDialTexId = 0
        stereoOverlayTexId = 0
        stereoReadoutTexId = 0
        tvLyricTexId = 0
        cachedOverlayStyle = null
        cachedDialStyle = null
        cachedDialArtVisBucket = -1
        cachedDialTvSplit = null
        cachedTvLyricActive = null
        cachedTvLyricNext = null
        cachedTvLyricW = -1
        cachedTvLyricH = -1

        readoutBitmap?.recycle()
        readoutBitmap = null
        readoutCanvas = null
        tvLyricBitmap?.recycle()
        tvLyricBitmap = null
        tvLyricCanvas = null

        intArrayOf(blitProgramId, stereoDialProgramId, stereoNeedleProgramId, stereoReadoutProgramId)
            .filter { it != 0 }
            .forEach { GLES20.glDeleteProgram(it) }
        stagePrograms.values.forEach { prog ->
            if (prog.programId != 0) GLES20.glDeleteProgram(prog.programId)
        }
        stagePrograms.clear()
        fallbackStageProgram?.let { prog ->
            if (prog.programId != 0) GLES20.glDeleteProgram(prog.programId)
        }
        fallbackStageProgram = null
        layerOverlayRenderer.releaseAll()
        blitProgramId = 0
        stereoDialProgramId = 0
        stereoNeedleProgramId = 0
        stereoReadoutProgramId = 0
        stereoVuProgramsAttempted = false
    }

    private companion object {
        const val READOUT_ATLAS_W = 320
        const val READOUT_ATLAS_H = 96
        const val READOUT_THROTTLE_NS = 75_000_000L
        const val ART_FADE_DURATION_SEC = 0.65f
        const val MORPH_DURATION_SEC = 0.56f
    }
}
