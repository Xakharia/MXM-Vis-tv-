package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AudioAnalysisFrame
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.remote.TvPerformanceProfile
import com.example.remote.TvRenderResolution
import com.google.android.filament.Box as FilamentBox
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.filamat.MaterialBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Real Google Filament 3D unified layered rendering stage.
 * Composites ALL 6 ordered layers inside the SAME Filament 3D Scene & Renderer:
 *   Layer 0 (z = 0.00): Visualizer scene (all 25 styles via [FilamentGeometryBuilder])
 *   Layer 1 (z = 0.25): Depth-layered Glitter (star-glint far + blurred bokeh halos near; mutually exclusive with smoke)
 *   Layer 2 (z = 0.32): Lightning bolts + radial flashlight glow (additive mesh)
 *   Layer 3 (z = 0.45): Back volumetric smoke (textured transparent quad; mutually exclusive with glitter)
 *   Layer 4 (z = 0.60): Lyrics engine — Kinetic or plain/preset (textured transparent quad)
 *   Layer 5 (z = 0.75): Front foreground smoke wisps (textured transparent quad)
 */
@Composable
fun FilamentVisualizerSurface(
    frameProvider: () -> AudioAnalysisFrame,
    config: VisualizerConfig,
    phaseProvider: () -> Float,
    peaks: FloatArray,
    albumBitmap: Bitmap?,
    albumColors: Pair<Color?, Color?>,
    playback: PlaybackMetadata = PlaybackMetadata(),
    lyricsState: LyricsUiState = LyricsUiState(),
    showUnifiedLyrics: Boolean = false,
    globalSmokeController: GlobalSmokeController? = null,
    gravityProvider: () -> CalibratedGravity = { CalibratedGravity() },
    paused: Boolean = false,
    isTvHost: Boolean = false,
    tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    tvRenderResolution: TvRenderResolution = TvRenderResolution.P540,
    onFilamentStartupFailed: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFrameProvider by rememberUpdatedState(frameProvider)
    val currentPhaseProvider by rememberUpdatedState(phaseProvider)
    val currentConfig by rememberUpdatedState(config)
    val currentPeaks by rememberUpdatedState(peaks)
    val currentColors by rememberUpdatedState(albumColors)
    val currentPlayback by rememberUpdatedState(playback)
    val currentLyrics by rememberUpdatedState(lyricsState)
    val currentShowLyrics by rememberUpdatedState(showUnifiedLyrics)
    val currentSmoke by rememberUpdatedState(globalSmokeController)
    val currentGravity by rememberUpdatedState(gravityProvider)
    val currentOnFailed by rememberUpdatedState(onFilamentStartupFailed)

    val bgColor = when {
        config.activeStyle == VisualizerStyle.VFD_STEREO_VU -> Color(0xFF0A0D0E)
        config.activeStyle == VisualizerStyle.GOLD_WATTS_VU -> Color(0xFF140D04)
        config.useOledBlackBg || config.activeStyle.isVideoBackground -> Color.Black
        else -> Color(config.backgroundHex)
    }

    val controller = remember {
        FilamentStageController(
            frameProvider = { currentFrameProvider() },
            phaseProvider = { currentPhaseProvider() },
            configProvider = { currentConfig },
            peaksProvider = { currentPeaks },
            colorsProvider = { currentColors },
            playbackProvider = { currentPlayback },
            lyricsProvider = { currentLyrics },
            showLyricsProvider = { currentShowLyrics },
            smokeControllerProvider = { currentSmoke },
            gravityProvider = { currentGravity() },
            isTvHostProvider = { isTvHost },
            isSlowTvProvider = { isTvHost && tvProfile == TvPerformanceProfile.SLOW },
            bgColorProvider = { bgColor },
            onFailed = { msg -> currentOnFailed(msg) }
        )
    }

    DisposableEffect(paused) {
        controller.setPaused(paused)
        onDispose { }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME,
                Lifecycle.Event.ON_START -> controller.setLifecycleActive(true)
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> controller.setLifecycleActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.release()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("filament_visualizer_surface")
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    setZOrderOnTop(false)
                    setZOrderMediaOverlay(false)
                    holder.setFormat(PixelFormat.OPAQUE)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) {
                            val vw = width.coerceAtLeast(16)
                            val vh = height.coerceAtLeast(16)
                            val (rw, rh) = if (isTvHost) {
                                TvPerformanceProfile.computeScaledDimensions(vw, vh, tvProfile, tvRenderResolution)
                            } else {
                                vw to vh
                            }
                            runCatching { h.setFixedSize(rw, rh) }
                            controller.attachSurface(h, rw, rh)
                        }

                        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                            val vw = width.coerceAtLeast(w)
                            val vh = height.coerceAtLeast(hgt)
                            val (rw, rh) = if (isTvHost) {
                                TvPerformanceProfile.computeScaledDimensions(vw, vh, tvProfile, tvRenderResolution)
                            } else {
                                vw to vh
                            }
                            controller.resize(rw, rh)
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
                if (isTvHost && vw >= 16 && vh >= 16) {
                    val (rw, rh) = TvPerformanceProfile.computeScaledDimensions(vw, vh, tvProfile, tvRenderResolution)
                    runCatching { view.holder.setFixedSize(rw, rh) }
                }
                controller.setViewVisible(view.visibility == View.VISIBLE && view.windowVisibility == View.VISIBLE)
            }
        )

        val artAlpha = config.effectiveAlbumArtVisibility
        val showArtOverlay = artAlpha > 0.01f && albumBitmap != null && !albumBitmap.isRecycled
        if (showArtOverlay) {
            Image(
                bitmap = albumBitmap.asImageBitmap(),
                contentDescription = "Album artwork",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha((artAlpha * 0.34f).coerceIn(0f, 0.45f))
            )
        }
    }
}

private class FilamentStageController(
    private val frameProvider: () -> AudioAnalysisFrame,
    private val phaseProvider: () -> Float,
    private val configProvider: () -> VisualizerConfig,
    private val peaksProvider: () -> FloatArray,
    private val colorsProvider: () -> Pair<Color?, Color?>,
    private val playbackProvider: () -> PlaybackMetadata,
    private val lyricsProvider: () -> LyricsUiState,
    private val showLyricsProvider: () -> Boolean,
    private val smokeControllerProvider: () -> GlobalSmokeController?,
    private val gravityProvider: () -> CalibratedGravity,
    private val isTvHostProvider: () -> Boolean,
    private val isSlowTvProvider: () -> Boolean,
    private val bgColorProvider: () -> Color,
    private val onFailed: (String) -> Unit
) : Choreographer.FrameCallback {

    private companion object {
        const val CAM_Z = 4.1f
        const val TAN_HALF_FOV = 0.41421356f // tan(22.5°)
        const val Z_GLITTER = 0.25f
        const val Z_LIGHTNING = 0.32f
        const val Z_SMOKE_BACK = 0.45f
        const val Z_LYRICS = 0.60f
        const val Z_SMOKE_FRONT = 0.75f
        const val MAX_FX_QUADS = 360
    }

    // Layer 0: Visualizer buffers
    private val maxQuads = FilamentGeometryBuilder.DEFAULT_MAX_QUADS
    private val maxVerts = maxQuads * 4
    private val maxIndices = maxQuads * 6
    private val geometryBuilder = FilamentGeometryBuilder(maxQuads)
    private val posDirect: ByteBuffer = ByteBuffer.allocateDirect(maxVerts * 12).order(ByteOrder.nativeOrder())
    private val posFloats: FloatBuffer = posDirect.asFloatBuffer()
    private val colDirect: ByteBuffer = ByteBuffer.allocateDirect(maxVerts * 4).order(ByteOrder.nativeOrder())

    // Layer 1 (Glitter) + Layer 2 (Lightning & Flashlight) additive buffers
    private val maxFxVerts = MAX_FX_QUADS * 4
    private val maxFxIndices = MAX_FX_QUADS * 6
    private val fxPosDirect: ByteBuffer = ByteBuffer.allocateDirect(maxFxVerts * 12).order(ByteOrder.nativeOrder())
    private val fxPosFloats: FloatBuffer = fxPosDirect.asFloatBuffer()
    private val fxColDirect: ByteBuffer = ByteBuffer.allocateDirect(maxFxVerts * 4).order(ByteOrder.nativeOrder())

    // Shared layer simulation engines
    private val glitterEngine = StageLayerGlitterEngine(maxParticles = 120)
    private val lightningEngine = StageLayerLightningEngine()
    private val lyricsRenderer = StageLayerLyricsRenderer()

    private val linearSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE
    )

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: com.google.android.filament.View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var skybox: Skybox? = null

    // Layer 0 entities/materials
    private var material: Material? = null
    private var materialInstance: MaterialInstance? = null
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var renderableEntity: Int = 0

    // Layer 1 & 2 additive entities/materials
    private var fxMaterial: Material? = null
    private var fxMaterialInstance: MaterialInstance? = null
    private var fxVertexBuffer: VertexBuffer? = null
    private var fxIndexBuffer: IndexBuffer? = null
    private var fxRenderableEntity: Int = 0

    // Layers 3, 4, 5 textured overlay entities/materials
    private var overlayMaterial: Material? = null
    private var overlayIndexBuffer: IndexBuffer? = null

    private var smokeBackMi: MaterialInstance? = null
    private var smokeBackVb: VertexBuffer? = null
    private var smokeBackTex: Texture? = null
    private var smokeBackEntity: Int = 0
    private var smokeBackTexW = 0
    private var smokeBackTexH = 0

    private var smokeFrontMi: MaterialInstance? = null
    private var smokeFrontVb: VertexBuffer? = null
    private var smokeFrontTex: Texture? = null
    private var smokeFrontEntity: Int = 0
    private var smokeFrontTexW = 0
    private var smokeFrontTexH = 0
    private var lastUploadedSmokeVer = -1L

    private var lyricsMi: MaterialInstance? = null
    private var lyricsVb: VertexBuffer? = null
    private var lyricsTex: Texture? = null
    private var lyricsEntity: Int = 0
    private var lyricsTexW = 0
    private var lyricsTexH = 0
    private var lastUploadedLyricVer = -1L

    private var lastFrameNs = 0L
    private var lastAspect = -1f
    private var width = 960
    private var height = 540
    private var lifecycleActive = true
    private var viewVisible = true
    private var paused = false
    private var failed = false
    private var choreographerPosted = false
    private val choreographer: Choreographer = Choreographer.getInstance()

    init {
        geometryBuilder.bindBuffers(posFloats, colDirect)
    }

    fun attachSurface(holder: SurfaceHolder, w: Int, h: Int) {
        if (failed) return
        width = w.coerceAtLeast(16)
        height = h.coerceAtLeast(16)
        val ok = runCatching {
            if (engine == null) initFilamentEngine()
            destroySwapChainOnly()
            val eng = engine ?: error("Filament Engine unavailable")
            swapChain = eng.createSwapChain(holder.surface)
            updateViewportAndCamera()
            true
        }.getOrElse { err ->
            failed = true
            release()
            onFailed("Filament 3D unavailable: ${err.message ?: "init failed"}")
            false
        }
        if (ok) scheduleNextFrame()
    }

    fun resize(w: Int, h: Int) {
        width = w.coerceAtLeast(16)
        height = h.coerceAtLeast(16)
        if (engine != null) {
            runCatching { updateViewportAndCamera() }
        }
    }

    fun detachSurface() {
        stopLoop()
        destroySwapChainOnly()
    }

    fun setPaused(value: Boolean) {
        paused = value
        if (!paused) scheduleNextFrame() else stopLoop()
    }

    fun setLifecycleActive(active: Boolean) {
        lifecycleActive = active
        if (active) scheduleNextFrame() else stopLoop()
    }

    fun setViewVisible(visible: Boolean) {
        viewVisible = visible
        if (visible) scheduleNextFrame() else stopLoop()
    }

    private fun scheduleNextFrame() {
        if (failed || paused || !lifecycleActive || !viewVisible || swapChain == null) return
        if (!choreographerPosted) {
            choreographerPosted = true
            choreographer.postFrameCallback(this)
        }
    }

    private fun stopLoop() {
        if (choreographerPosted) {
            choreographerPosted = false
            choreographer.removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        choreographerPosted = false
        if (failed || paused || !lifecycleActive || !viewVisible) return
        val eng = engine ?: return
        val rnd = renderer ?: return
        val sc = swapChain ?: return
        val v = view ?: return
        val vb = vertexBuffer ?: return

        val dtSec = if (lastFrameNs == 0L) 0.016f else {
            ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameNs = frameTimeNanos

        runCatching {
            val cfg = configProvider()
            val af = frameProvider()
            val phase = phaseProvider()
            val colors = colorsProvider()
            val palette = resolveEffectiveVisualizerPalette(cfg, colors.first, colors.second)
            val isTv = isTvHostProvider()
            val isSlow = isSlowTvProvider()
            val aspect = (width.toFloat() / height.toFloat().coerceAtLeast(1f)).coerceIn(0.45f, 2.5f)
            if (kotlin.math.abs(aspect - lastAspect) > 0.01f) {
                lastAspect = aspect
                updateOverlayQuadGeometry(eng, aspect)
            }

            // Layer 0: Visualizer scene mesh (z = 0)
            geometryBuilder.buildFrame(
                style = cfg.activeStyle,
                config = cfg,
                frame = af,
                peaks = peaksProvider(),
                phase = phase,
                aspect = aspect,
                pR = palette.primary.red, pG = palette.primary.green, pB = palette.primary.blue,
                sR = palette.secondary.red, sG = palette.secondary.green, sB = palette.secondary.blue,
                tR = palette.tertiary.red, tG = palette.tertiary.green, tB = palette.tertiary.blue,
                hR = palette.highlight.red, hG = palette.highlight.green, hB = palette.highlight.blue
            )
            posDirect.position(0)
            colDirect.position(0)
            vb.setBufferAt(eng, 0, posDirect)
            vb.setBufferAt(eng, 1, colDirect)

            // Layers 1 & 2: Glitter + Lightning/Flashlight in additive Filament 3D mesh
            val g = gravityProvider()
            buildFxLayerMesh(
                eng = eng,
                dtSec = dtSec,
                phase = phase,
                frame = af,
                cfg = cfg,
                aspect = aspect,
                gx = g.gx,
                gy = g.gy,
                pR = palette.primary.red,
                pG = palette.primary.green,
                pB = palette.primary.blue,
                sR = palette.secondary.red,
                sG = palette.secondary.green,
                sB = palette.secondary.blue,
                isTv = isTv,
                isSlow = isSlow
            )

            // Layers 3 & 5: Back Smoke & Front Smoke textured Filament quads
            updateSmokeOverlayTextures(eng, cfg, isSlow)

            // Layer 4: Lyrics Engine (Kinetic & plain/preset) textured Filament quad
            updateLyricsOverlayTexture(
                eng = eng,
                cfg = cfg,
                frame = af,
                primary = palette.primary,
                secondary = palette.secondary,
                isTv = isTv
            )

            if (rnd.beginFrame(sc, frameTimeNanos)) {
                rnd.render(v)
                rnd.endFrame()
                StageFpsMeter.recordFrame(frameTimeNanos)
            }
        }.onFailure { err ->
            failed = true
            onFailed("Filament frame error: ${err.message ?: "unknown"}")
            release()
            return
        }

        scheduleNextFrame()
    }

    private fun buildFxLayerMesh(
        eng: Engine,
        dtSec: Float,
        phase: Float,
        frame: AudioAnalysisFrame,
        cfg: VisualizerConfig,
        aspect: Float,
        gx: Float,
        gy: Float,
        pR: Float,
        pG: Float,
        pB: Float,
        sR: Float,
        sG: Float,
        sB: Float,
        isTv: Boolean,
        isSlow: Boolean
    ) {
        val fvb = fxVertexBuffer ?: return
        fxPosFloats.clear()
        fxColDirect.clear()
        var q = 0

        val primaryCol = Color(pR, pG, pB)
        val secondaryCol = Color(sR, sG, sB)
        if (cfg.isGlitterActive) {
            val n = when {
                isSlow -> 38
                isTv -> 74
                else -> 112
            }
            glitterEngine.step(
                dtSec = dtSec,
                frame = frame,
                phase = phase,
                colorMode = cfg.glitterColorMode,
                intensity = cfg.glitterIntensity,
                sizeScale = cfg.glitterSize,
                speedScale = cfg.glitterSpeed,
                direction = cfg.glitterDirection,
                primaryColor = primaryCol,
                secondaryColor = secondaryCol,
                activeCount = n
            )
            val halfH = (CAM_Z - Z_GLITTER) * TAN_HALF_FOV
            val halfW = halfH * aspect
            for (i in 0 until n) {
                if (q >= MAX_FX_QUADS - 3) break
                val a = glitterEngine.renderAlpha[i]
                if (a < 0.02f) continue
                val cx = glitterEngine.posX[i] * halfW
                val cy = glitterEngine.posY[i] * halfH
                val sz = glitterEngine.renderSize[i] * halfH
                val blurVal = glitterEngine.blur[i]
                val shineVal = glitterEngine.shine[i]
                val crF = glitterEngine.colR[i]
                val cgF = glitterEngine.colG[i]
                val cbF = glitterEngine.colB[i]

                if (blurVal > 0.15f) {
                    // Near blurred bokeh: concentric translucent additive halos simulate depth-of-field blur
                    val outerR = sz * (1.75f + blurVal * 0.85f)
                    val oa = a * 0.24f
                    putFxQuad(
                        cx - outerR, cy - outerR, cx + outerR, cy + outerR, Z_GLITTER,
                        (crF * oa * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cgF * oa * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cbF * oa * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (oa * 255f).roundToInt().coerceIn(0, 255).toByte()
                    ); q++
                    val midR = sz * 1.15f
                    val ma = a * 0.36f
                    putFxQuad(
                        cx - midR, cy - midR, cx + midR, cy + midR, Z_GLITTER + 0.002f,
                        (crF * ma * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cgF * ma * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cbF * ma * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (ma * 255f).roundToInt().coerceIn(0, 255).toByte()
                    ); q++
                } else {
                    // Far tiny speck: pinpoint core + sharp 4-point star glint streaks
                    val coreR = (sz * 0.58f).coerceAtLeast(halfH * 0.003f)
                    putFxQuad(
                        cx - coreR, cy - coreR, cx + coreR, cy + coreR, Z_GLITTER + 0.004f,
                        (crF * a * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cgF * a * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (cbF * a * 255f).roundToInt().coerceIn(0, 255).toByte(),
                        (a * 255f).roundToInt().coerceIn(0, 255).toByte()
                    ); q++
                    if (shineVal > 0.22f) {
                        val rayLen = sz * (1.8f + shineVal * 2.8f)
                        val rayThick = (coreR * 0.42f).coerceAtLeast(halfH * 0.0016f)
                        val sa = (a * shineVal * 0.90f * 255f).roundToInt().coerceIn(0, 255).toByte()
                        putFxQuad(cx - rayLen, cy - rayThick, cx + rayLen, cy + rayThick, Z_GLITTER + 0.005f, sa, sa, sa, sa); q++
                        putFxQuad(cx - rayThick, cy - rayLen, cx + rayThick, cy + rayLen, Z_GLITTER + 0.005f, sa, sa, sa, sa); q++
                    }
                }
            }
        }

        val lightningEnabled = cfg.globalLightningEnabled
        val lightningIntensity = cfg.globalLightningIntensity.coerceIn(0.1f, 2.0f)
        val lightningColor = cfg.globalLightningColorMode.resolveColor(primaryCol)
        val strobeEnabled = cfg.globalStrobeEnabled
        val strobeIntensity = cfg.globalStrobeIntensity.coerceIn(0.1f, 2.0f)
        val strobeColor = cfg.globalStrobeColorMode.resolveColor(primaryCol)
        if (lightningEnabled || strobeEnabled) {
            lightningEngine.step(
                dtSec = dtSec,
                frame = frame,
                intensity = cfg.intensity,
                isSlowMode = isSlow,
                lightningEnabled = lightningEnabled,
                strobeEnabled = strobeEnabled,
                lightningIntensity = lightningIntensity,
                strobeIntensity = strobeIntensity
            )
            val halfH = (CAM_Z - Z_LIGHTNING) * TAN_HALF_FOV
            val halfW = halfH * aspect
            if (strobeEnabled && lightningEngine.flashEnv > 0.008f && q < MAX_FX_QUADS) {
                val f = lightningEngine.flashEnv.coerceIn(0f, 1.2f)
                val wash = (f * 0.42f).coerceIn(0f, 0.72f)
                val r = (strobeColor.red * wash * 255f).roundToInt().coerceIn(0, 255).toByte()
                val g = (strobeColor.green * wash * 255f).roundToInt().coerceIn(0, 255).toByte()
                val b = (strobeColor.blue * wash * 255f).roundToInt().coerceIn(0, 255).toByte()
                val ab = (wash * 255f).roundToInt().coerceIn(0, 255).toByte()
                putFxQuad(-halfW, -halfH, halfW, halfH, Z_LIGHTNING - 0.01f, r, g, b, ab)
                q++
            }
            if (lightningEnabled && lightningEngine.boltEnv > 0.02f) {
                val bEnv = lightningEngine.boltEnv
                for (i in 0 until lightningEngine.segmentCount) {
                    if (q >= MAX_FX_QUADS - 1) break
                    val x0 = lightningEngine.segX0[i] * halfW
                    val y0 = lightningEngine.segY0[i] * halfH
                    val x1 = lightningEngine.segX1[i] * halfW
                    val y1 = lightningEngine.segY1[i] * halfH
                    val w = lightningEngine.segWidth[i] * halfH * (0.82f + 0.28f * lightningIntensity)
                    val a = (lightningEngine.segAlpha[i] * bEnv).coerceIn(0f, 1f)
                    // Outer electric aura in chosen color
                    val ar = (lightningColor.red * a * 0.65f * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val ag = (lightningColor.green * a * 0.65f * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val ab = (lightningColor.blue * a * 0.65f * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val aa = (a * 0.55f * 255f).roundToInt().coerceIn(0, 255).toByte()
                    putFxSegment(x0, y0, x1, y1, Z_LIGHTNING, w * 2.6f, ar, ag, ab, aa)
                    q++
                    // Hot tinted core
                    val cr = ((0.65f + 0.35f * lightningColor.red) * a * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val cg = ((0.65f + 0.35f * lightningColor.green) * a * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val cb = ((0.65f + 0.35f * lightningColor.blue) * a * 255f).roundToInt().coerceIn(0, 255).toByte()
                    val cw = (a * 255f).roundToInt().coerceIn(0, 255).toByte()
                    putFxSegment(x0, y0, x1, y1, Z_LIGHTNING + 0.005f, w * 0.85f, cr, cg, cb, cw)
                    q++
                }
            }
        }

        // Collapse unused quads to origin so zero stale pixels render
        while (q < MAX_FX_QUADS) {
            putFxQuad(0f, 0f, 0f, 0f, Z_GLITTER, 0, 0, 0, 0)
            q++
        }
        fxPosDirect.position(0)
        fxColDirect.position(0)
        fvb.setBufferAt(eng, 0, fxPosDirect)
        fvb.setBufferAt(eng, 1, fxColDirect)
    }

    private fun putFxQuad(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, r: Byte, g: Byte, b: Byte, a: Byte) {
        fxPosFloats.put(x0); fxPosFloats.put(y0); fxPosFloats.put(z)
        fxPosFloats.put(x1); fxPosFloats.put(y0); fxPosFloats.put(z)
        fxPosFloats.put(x1); fxPosFloats.put(y1); fxPosFloats.put(z)
        fxPosFloats.put(x0); fxPosFloats.put(y1); fxPosFloats.put(z)
        repeat(4) {
            fxColDirect.put(r); fxColDirect.put(g); fxColDirect.put(b); fxColDirect.put(a)
        }
    }

    private fun putFxSegment(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, w: Float, r: Byte, g: Byte, b: Byte, a: Byte) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
        val nx = (-dy / len) * w * 0.5f
        val ny = (dx / len) * w * 0.5f
        fxPosFloats.put(x0 + nx); fxPosFloats.put(y0 + ny); fxPosFloats.put(z)
        fxPosFloats.put(x0 - nx); fxPosFloats.put(y0 - ny); fxPosFloats.put(z)
        fxPosFloats.put(x1 - nx); fxPosFloats.put(y1 - ny); fxPosFloats.put(z)
        fxPosFloats.put(x1 + nx); fxPosFloats.put(y1 + ny); fxPosFloats.put(z)
        repeat(4) {
            fxColDirect.put(r); fxColDirect.put(g); fxColDirect.put(b); fxColDirect.put(a)
        }
    }

    private fun updateSmokeOverlayTextures(eng: Engine, cfg: VisualizerConfig, isSlow: Boolean) {
        val sc = smokeControllerProvider()
        val active = sc != null && sc.enabled && cfg.isSmokeActive && !isSlow
        smokeBackMi?.setParameter("opacity", if (active && !sc!!.suppressBackLayer && lastUploadedSmokeVer > 0L) 1.0f else 0.0f)
        smokeFrontMi?.setParameter("opacity", if (active && lastUploadedSmokeVer > 0L) 1.0f else 0.0f)
        if (!active || sc == null) return
        val ver = sc.frameVersion
        if (ver <= 0L || ver == lastUploadedSmokeVer) return

        sc.getBackBitmap()?.takeUnless { it.isRecycled }?.let { bb ->
            if (smokeBackTex == null || smokeBackTexW != bb.width || smokeBackTexH != bb.height) {
                smokeBackTex?.let { runCatching { eng.destroyTexture(it) } }
                val tex = createRgbaTexture(eng, bb.width, bb.height)
                smokeBackTex = tex
                smokeBackTexW = bb.width
                smokeBackTexH = bb.height
                smokeBackMi?.setParameter("overlayTex", tex, linearSampler)
            }
            smokeBackTex?.let { TextureHelper.setBitmap(eng, it, 0, bb) }
        }
        sc.getFrontBitmap()?.takeUnless { it.isRecycled }?.let { fb ->
            if (smokeFrontTex == null || smokeFrontTexW != fb.width || smokeFrontTexH != fb.height) {
                smokeFrontTex?.let { runCatching { eng.destroyTexture(it) } }
                val tex = createRgbaTexture(eng, fb.width, fb.height)
                smokeFrontTex = tex
                smokeFrontTexW = fb.width
                smokeFrontTexH = fb.height
                smokeFrontMi?.setParameter("overlayTex", tex, linearSampler)
            }
            smokeFrontTex?.let { TextureHelper.setBitmap(eng, it, 0, fb) }
        }
        lastUploadedSmokeVer = ver
        smokeBackMi?.setParameter("opacity", if (!sc.suppressBackLayer) 1.0f else 0.0f)
        smokeFrontMi?.setParameter("opacity", 1.0f)
    }

    private fun updateLyricsOverlayTexture(
        eng: Engine,
        cfg: VisualizerConfig,
        frame: AudioAnalysisFrame,
        primary: Color,
        secondary: Color,
        isTv: Boolean
    ) {
        val mi = lyricsMi ?: return
        if (!showLyricsProvider() || !cfg.showLyricsOverlay) {
            mi.setParameter("opacity", 0.0f)
            return
        }
        val bmp = lyricsRenderer.getOrRenderBitmap(
            screenW = width,
            screenH = height,
            lyricsState = lyricsProvider(),
            playback = playbackProvider(),
            frame = frame,
            config = cfg,
            primaryColor = primary,
            secondaryColor = secondary,
            isTvHost = isTv
        )
        if (bmp == null || bmp.isRecycled) {
            mi.setParameter("opacity", 0.0f)
            return
        }
        if (lyricsRenderer.contentVersion != lastUploadedLyricVer || lyricsTex == null || lyricsTexW != bmp.width || lyricsTexH != bmp.height) {
            if (lyricsTex == null || lyricsTexW != bmp.width || lyricsTexH != bmp.height) {
                lyricsTex?.let { runCatching { eng.destroyTexture(it) } }
                val tex = createRgbaTexture(eng, bmp.width, bmp.height)
                lyricsTex = tex
                lyricsTexW = bmp.width
                lyricsTexH = bmp.height
                mi.setParameter("overlayTex", tex, linearSampler)
            }
            lyricsTex?.let { TextureHelper.setBitmap(eng, it, 0, bmp) }
            lastUploadedLyricVer = lyricsRenderer.contentVersion
        }
        mi.setParameter("opacity", 1.0f)
    }

    private fun createRgbaTexture(eng: Engine, w: Int, h: Int): Texture {
        return Texture.Builder()
            .width(w.coerceAtLeast(1))
            .height(h.coerceAtLeast(1))
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .build(eng)
    }

    private fun initFilamentEngine() {
        Filament.init()
        val eng = Engine.create()
        engine = eng
        val rnd = eng.createRenderer()
        renderer = rnd
        val scn = eng.createScene()
        scene = scn
        val v = eng.createView()
        view = v

        val bg = bgColorProvider()
        val sb = Skybox.Builder().color(bg.red, bg.green, bg.blue, 1.0f).build(eng)
        skybox = sb
        scn.skybox = sb

        cameraEntity = EntityManager.get().create()
        val cam = eng.createCamera(cameraEntity)
        camera = cam
        cam.lookAt(0.0, 0.0, CAM_Z.toDouble(), 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)

        v.scene = scn
        v.camera = cam
        v.antiAliasing = com.google.android.filament.View.AntiAliasing.NONE
        v.isPostProcessingEnabled = true

        MaterialBuilder.init()
        val (opaqueMat, addMat, ovMat) = try {
            val m0 = buildVertexColorMaterial(eng, "MXMVisFilamentUnlit", MaterialBuilder.BlendingMode.OPAQUE)
            val m1 = buildVertexColorMaterial(eng, "MXMVisFilamentAdditive", MaterialBuilder.BlendingMode.ADD)
            val m2 = buildOverlayMaterial(eng)
            Triple(m0, m1, m2)
        } finally {
            MaterialBuilder.shutdown()
        }
        material = opaqueMat
        val mi = opaqueMat.createInstance()
        materialInstance = mi

        fxMaterial = addMat
        val fxMi = addMat.createInstance()
        fxMaterialInstance = fxMi

        overlayMaterial = ovMat

        // Layer 0 buffers
        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(maxVerts)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.UBYTE4, 0, 4)
            .normalized(VertexBuffer.VertexAttribute.COLOR)
            .build(eng)
        vertexBuffer = vb
        val ib = buildQuadIndexBuffer(eng, maxQuads)
        indexBuffer = ib

        renderableEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(FilamentBox(0f, 0f, 0f, 20f, 20f, 20f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, maxIndices)
            .material(0, mi)
            .priority(0)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(eng, renderableEntity)
        scn.addEntity(renderableEntity)

        // Layers 1 & 2 additive buffers (Sands + Lightning/Flashlight)
        val fvb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(maxFxVerts)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.UBYTE4, 0, 4)
            .normalized(VertexBuffer.VertexAttribute.COLOR)
            .build(eng)
        fxVertexBuffer = fvb
        val fib = buildQuadIndexBuffer(eng, MAX_FX_QUADS)
        fxIndexBuffer = fib

        fxRenderableEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(FilamentBox(0f, 0f, 0f, 20f, 20f, 20f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, fvb, fib, 0, maxFxIndices)
            .material(0, fxMi)
            .priority(1)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(eng, fxRenderableEntity)
        scn.addEntity(fxRenderableEntity)

        // Layers 3, 4, 5 textured overlay quads (Back Smoke, Lyrics, Front Smoke)
        val ovIb = buildQuadIndexBuffer(eng, 1)
        overlayIndexBuffer = ovIb

        val placeholderTex = createRgbaTexture(eng, 1, 1)
        val clearBmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        TextureHelper.setBitmap(eng, placeholderTex, 0, clearBmp)
        clearBmp.recycle()

        smokeBackTex = placeholderTex
        smokeBackTexW = 1; smokeBackTexH = 1
        val sbMi = ovMat.createInstance().also {
            it.setParameter("overlayTex", placeholderTex, linearSampler)
            it.setParameter("opacity", 0.0f)
        }
        smokeBackMi = sbMi
        val sbVb = createOverlayQuadVb(eng)
        smokeBackVb = sbVb
        smokeBackEntity = createOverlayEntity(eng, scn, sbVb, ovIb, sbMi, priority = 2)

        val lyrMi = ovMat.createInstance().also {
            it.setParameter("overlayTex", placeholderTex, linearSampler)
            it.setParameter("opacity", 0.0f)
        }
        lyricsMi = lyrMi
        val lyrVb = createOverlayQuadVb(eng)
        lyricsVb = lyrVb
        lyricsEntity = createOverlayEntity(eng, scn, lyrVb, ovIb, lyrMi, priority = 3)

        val sfMi = ovMat.createInstance().also {
            it.setParameter("overlayTex", placeholderTex, linearSampler)
            it.setParameter("opacity", 0.0f)
        }
        smokeFrontMi = sfMi
        val sfVb = createOverlayQuadVb(eng)
        smokeFrontVb = sfVb
        smokeFrontEntity = createOverlayEntity(eng, scn, sfVb, ovIb, sfMi, priority = 4)

        updateOverlayQuadGeometry(eng, (width.toFloat() / height.toFloat().coerceAtLeast(1f)).coerceIn(0.45f, 2.5f))
    }

    private fun buildVertexColorMaterial(
        eng: Engine,
        name: String,
        blend: MaterialBuilder.BlendingMode
    ): Material {
        val pkg = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name(name)
            .shading(MaterialBuilder.Shading.UNLIT)
            .blending(blend)
            .culling(MaterialBuilder.CullingMode.NONE)
            .depthWrite(blend == MaterialBuilder.BlendingMode.OPAQUE)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .material(
                """
                void material(inout MaterialInputs material) {
                    prepareMaterial(material);
                    material.baseColor = getColor();
                }
                """.trimIndent()
            )
            .build(eng)
        check(pkg.isValid) { "Filament material $name compilation failed" }
        val buf = pkg.buffer
        return Material.Builder().payload(buf, buf.remaining()).build(eng)
    }

    private fun buildOverlayMaterial(eng: Engine): Material {
        val pkg = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name("MXMVisFilamentOverlay")
            .shading(MaterialBuilder.Shading.UNLIT)
            .blending(MaterialBuilder.BlendingMode.TRANSPARENT)
            .culling(MaterialBuilder.CullingMode.NONE)
            .depthWrite(false)
            .samplerParameter(
                MaterialBuilder.SamplerType.SAMPLER_2D,
                MaterialBuilder.SamplerFormat.FLOAT,
                MaterialBuilder.ParameterPrecision.DEFAULT,
                "overlayTex"
            )
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "opacity")
            .require(MaterialBuilder.VertexAttribute.UV0)
            .material(
                """
                void material(inout MaterialInputs material) {
                    prepareMaterial(material);
                    vec2 uv = getUV0();
                    uv.y = 1.0 - uv.y;
                    vec4 tex = texture(materialParams_overlayTex, uv);
                    material.baseColor = vec4(tex.rgb, tex.a * materialParams.opacity);
                }
                """.trimIndent()
            )
            .build(eng)
        check(pkg.isValid) { "Filament overlay material compilation failed" }
        val buf = pkg.buffer
        return Material.Builder().payload(buf, buf.remaining()).build(eng)
    }

    private fun buildQuadIndexBuffer(eng: Engine, quadCount: Int): IndexBuffer {
        val total = quadCount * 6
        val idxBytes = ByteBuffer.allocateDirect(total * 2).order(ByteOrder.nativeOrder())
        val idxShorts: ShortBuffer = idxBytes.asShortBuffer()
        for (q in 0 until quadCount) {
            val base = (q * 4).toShort()
            idxShorts.put(base)
            idxShorts.put((base + 1).toShort())
            idxShorts.put((base + 2).toShort())
            idxShorts.put(base)
            idxShorts.put((base + 2).toShort())
            idxShorts.put((base + 3).toShort())
        }
        idxBytes.position(0)
        return IndexBuffer.Builder()
            .indexCount(total)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(eng)
            .also { it.setBuffer(eng, idxBytes) }
    }

    private fun createOverlayQuadVb(eng: Engine): VertexBuffer {
        val uvBytes = ByteBuffer.allocateDirect(4 * 8).order(ByteOrder.nativeOrder())
        val uvs = uvBytes.asFloatBuffer()
        uvs.put(0f); uvs.put(0f)
        uvs.put(1f); uvs.put(0f)
        uvs.put(1f); uvs.put(1f)
        uvs.put(0f); uvs.put(1f)
        uvBytes.position(0)
        return VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(4)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.UV0, 1, VertexBuffer.AttributeType.FLOAT2, 0, 8)
            .build(eng)
            .also { it.setBufferAt(eng, 1, uvBytes) }
    }

    private fun createOverlayEntity(
        eng: Engine,
        scn: Scene,
        vb: VertexBuffer,
        ib: IndexBuffer,
        mi: MaterialInstance,
        priority: Int
    ): Int {
        val entity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(FilamentBox(0f, 0f, 0f, 20f, 20f, 20f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, 6)
            .material(0, mi)
            .priority(priority)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(eng, entity)
        scn.addEntity(entity)
        return entity
    }

    private fun updateOverlayQuadGeometry(eng: Engine, aspect: Float) {
        updateQuadPlane(eng, smokeBackVb, Z_SMOKE_BACK, aspect)
        updateQuadPlane(eng, lyricsVb, Z_LYRICS, aspect)
        updateQuadPlane(eng, smokeFrontVb, Z_SMOKE_FRONT, aspect)
    }

    private fun updateQuadPlane(eng: Engine, vb: VertexBuffer?, z: Float, aspect: Float) {
        if (vb == null) return
        val halfH = (CAM_Z - z) * TAN_HALF_FOV
        val halfW = halfH * aspect
        val posBytes = ByteBuffer.allocateDirect(4 * 12).order(ByteOrder.nativeOrder())
        val pf = posBytes.asFloatBuffer()
        pf.put(-halfW); pf.put(-halfH); pf.put(z)
        pf.put(halfW); pf.put(-halfH); pf.put(z)
        pf.put(halfW); pf.put(halfH); pf.put(z)
        pf.put(-halfW); pf.put(halfH); pf.put(z)
        posBytes.position(0)
        vb.setBufferAt(eng, 0, posBytes)
    }

    private fun updateViewportAndCamera() {
        val v = view ?: return
        val cam = camera ?: return
        val w = width.coerceAtLeast(16)
        val h = height.coerceAtLeast(16)
        v.viewport = Viewport(0, 0, w, h)
        val aspect = w.toDouble() / h.toDouble()
        cam.setProjection(45.0, aspect, 0.1, 30.0, Camera.Fov.VERTICAL)
    }

    private fun destroySwapChainOnly() {
        val eng = engine ?: return
        swapChain?.let {
            runCatching { eng.destroySwapChain(it) }
        }
        swapChain = null
    }

    private fun destroyEntity(eng: Engine, id: Int) {
        if (id != 0) {
            scene?.removeEntity(id)
            runCatching { eng.destroyEntity(id) }
            runCatching { EntityManager.get().destroy(id) }
        }
    }

    fun release() {
        stopLoop()
        lyricsRenderer.release()
        val eng = engine ?: return
        destroySwapChainOnly()
        destroyEntity(eng, renderableEntity); renderableEntity = 0
        destroyEntity(eng, fxRenderableEntity); fxRenderableEntity = 0
        destroyEntity(eng, smokeBackEntity); smokeBackEntity = 0
        destroyEntity(eng, lyricsEntity); lyricsEntity = 0
        destroyEntity(eng, smokeFrontEntity); smokeFrontEntity = 0

        vertexBuffer?.let { runCatching { eng.destroyVertexBuffer(it) } }; vertexBuffer = null
        indexBuffer?.let { runCatching { eng.destroyIndexBuffer(it) } }; indexBuffer = null
        fxVertexBuffer?.let { runCatching { eng.destroyVertexBuffer(it) } }; fxVertexBuffer = null
        fxIndexBuffer?.let { runCatching { eng.destroyIndexBuffer(it) } }; fxIndexBuffer = null
        overlayIndexBuffer?.let { runCatching { eng.destroyIndexBuffer(it) } }; overlayIndexBuffer = null
        smokeBackVb?.let { runCatching { eng.destroyVertexBuffer(it) } }; smokeBackVb = null
        smokeFrontVb?.let { runCatching { eng.destroyVertexBuffer(it) } }; smokeFrontVb = null
        lyricsVb?.let { runCatching { eng.destroyVertexBuffer(it) } }; lyricsVb = null

        val destroyedTex = mutableSetOf<Texture>()
        listOfNotNull(smokeBackTex, smokeFrontTex, lyricsTex).forEach { t ->
            if (destroyedTex.add(t)) runCatching { eng.destroyTexture(t) }
        }
        smokeBackTex = null; smokeFrontTex = null; lyricsTex = null

        materialInstance?.let { runCatching { eng.destroyMaterialInstance(it) } }; materialInstance = null
        fxMaterialInstance?.let { runCatching { eng.destroyMaterialInstance(it) } }; fxMaterialInstance = null
        smokeBackMi?.let { runCatching { eng.destroyMaterialInstance(it) } }; smokeBackMi = null
        smokeFrontMi?.let { runCatching { eng.destroyMaterialInstance(it) } }; smokeFrontMi = null
        lyricsMi?.let { runCatching { eng.destroyMaterialInstance(it) } }; lyricsMi = null

        material?.let { runCatching { eng.destroyMaterial(it) } }; material = null
        fxMaterial?.let { runCatching { eng.destroyMaterial(it) } }; fxMaterial = null
        overlayMaterial?.let { runCatching { eng.destroyMaterial(it) } }; overlayMaterial = null

        skybox?.let { runCatching { eng.destroySkybox(it) } }; skybox = null
        if (cameraEntity != 0) {
            runCatching { eng.destroyCameraComponent(cameraEntity) }
            runCatching { EntityManager.get().destroy(cameraEntity) }
            cameraEntity = 0
        }
        camera = null
        view?.let { runCatching { eng.destroyView(it) } }; view = null
        scene?.let { runCatching { eng.destroyScene(it) } }; scene = null
        renderer?.let { runCatching { eng.destroyRenderer(it) } }; renderer = null
        runCatching { eng.destroy() }
        engine = null
    }
}
