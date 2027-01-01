package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.DepthMaterial
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.max
import kotlin.math.min

enum class GlobalSmokeLayer {
    BACK,
    FRONT
}

/**
 * Reports this composable's live window bounding box as an obstacle so smoke curls,
 * splits, and deflects around rendered lyric words and lines.
 */
fun Modifier.reportSmokeLyricObstacle(key: String): Modifier = composed {
    DisposableEffect(key) {
        onDispose { LyricObstacleBus.remove(key) }
    }
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val bounds = coords.boundsInWindow()
            LyricObstacleBus.reportWindowRect(
                key = key,
                left = bounds.left,
                top = bounds.top,
                right = bounds.right,
                bottom = bounds.bottom
            )
        }
    }
}

private class GlobalSmokeWorker(
    val width: Int,
    val height: Int
) {
    private val stepper = FixedTimestepStepper(1f / 40f, maxSubStepsPerTick = 1)
    private val lock = ReentrantLock()
    private val wake = lock.newCondition()

    @Volatile private var running = false
    @Volatile private var paused = true
    @Volatile private var latestParams = FireSmokeParams(mode = FluidSolverMode.SMOKE)
    @Volatile private var latestOpacity = 0.80f
    @Volatile private var stageLeft = 0f
    @Volatile private var stageTop = 0f
    @Volatile private var stageRight = 0f
    @Volatile private var stageBottom = 0f
    @Volatile private var pendingObsHeights: FloatArray? = null
    @Volatile private var pendingObsSide = 0
    @Volatile private var pendingObsVer = -1L
    private var appliedObsVer = -1L

    @Volatile private var backBufs: Array<IntArray>? = null
    @Volatile private var frontBufs: Array<IntArray>? = null
    private val snapLock = Any()

    @Volatile private var frontIdx = 0
    @Volatile var snapshotVersion = 0L
        private set

    private var thread: Thread? = null

    fun start() {
        if (thread != null) return
        running = true
        val t = Thread({ loop() }, "GlobalSmokeWorker")
        t.isDaemon = true
        thread = t
        t.start()
    }

    fun stop() {
        running = false
        val t = thread
        thread = null
        lock.withLock {
            paused = false
            wake.signalAll()
        }
        // Detach without blocking the main thread; the daemon worker exits on its own.
        t?.interrupt()
    }

    fun setPaused(isPaused: Boolean) {
        lock.withLock {
            paused = isPaused
            wake.signalAll()
        }
    }

    fun updateParams(params: FireSmokeParams, opacity: Float) {
        latestParams = params
        latestOpacity = opacity.coerceIn(0f, 1f)
    }

    fun updateStageBounds(left: Float, top: Float, right: Float, bottom: Float) {
        if (right - left >= 16f && bottom - top >= 16f) {
            stageLeft = left
            stageTop = top
            stageRight = right
            stageBottom = bottom
        }
    }

    fun submitObstacleField(heights: FloatArray, side: Int, version: Long) {
        if (side <= 1 || heights.size < side * side) return
        pendingObsHeights = heights
        pendingObsSide = side
        pendingObsVer = version
    }

    fun copyLatestInto(backDst: Bitmap, frontDst: Bitmap): Long {
        val bCopy: IntArray
        val fCopy: IntArray
        val ver: Long
        synchronized(snapLock) {
            val idx = frontIdx
            ver = snapshotVersion
            val bBufs = backBufs ?: return 0L
            val fBufs = frontBufs ?: return 0L
            if (ver == 0L) return 0L
            bCopy = bBufs[idx]
            fCopy = fBufs[idx]
        }
        backDst.setPixels(bCopy, 0, width, 0, 0, width, height)
        frontDst.setPixels(fCopy, 0, width, 0, 0, width, height)
        return ver
    }

    private fun loop() {
        if (!running) return
        val localSolver = StableFluidSolver2D(width = width, height = height)
        val pixelCount = width * height
        val localBackBufs = arrayOf(IntArray(pixelCount), IntArray(pixelCount))
        val localFrontBufs = arrayOf(IntArray(pixelCount), IntArray(pixelCount))
        backBufs = localBackBufs
        frontBufs = localFrontBufs

        var lastNs = System.nanoTime()
        while (running) {
            lock.withLock {
                while (running && paused) {
                    runCatching { wake.await() }
                    lastNs = System.nanoTime()
                    stepper.reset()
                }
            }
            if (!running) break

            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastNs = nowNs

            val obsH = pendingObsHeights
            val obsVer = pendingObsVer
            if (obsH != null && obsVer != appliedObsVer) {
                localSolver.setObstacleField(obsH, pendingObsSide)
                appliedObsVer = obsVer
            }

            val sl = stageLeft
            val st = stageTop
            val sr = stageRight
            val sb = stageBottom
            if (sr - sl >= 16f && sb - st >= 16f) {
                localSolver.setLyricObstacles(LyricObstacleBus.snapshotRelativeTo(sl, st, sr, sb))
            } else {
                localSolver.setLyricObstacles(emptyList())
            }

            val params = latestParams
            val opacity = latestOpacity
            val stepped = stepper.advance(dtSec) { fixedDt ->
                localSolver.step(fixedDt, params)
            }
            if (stepped > 0 && running) {
                val writeIdx = 1 - frontIdx
                localSolver.packDualLayerArgb(localBackBufs[writeIdx], localFrontBufs[writeIdx], opacity)
                synchronized(snapLock) {
                    frontIdx = writeIdx
                    snapshotVersion++
                }
            }

            if (!running) break
            val elapsedNs = System.nanoTime() - nowNs
            val targetNs = 25_000_000L // ~40 Hz silky mist, very light CPU on phones & TV
            val sleepNs = targetNs - elapsedNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
            }
        }
    }
}

@Stable
class GlobalSmokeController internal constructor() {
    internal var enabled by mutableStateOf(true)
    internal var suppressBackLayer by mutableStateOf(false)
    internal var shouldRun by mutableStateOf(false)
    internal var frameVersion by mutableLongStateOf(0L)
    internal var backImage by mutableStateOf<ImageBitmap?>(null)
    internal var frontImage by mutableStateOf<ImageBitmap?>(null)
    internal var stageWidth by mutableFloatStateOf(0f)
    internal var stageHeight by mutableFloatStateOf(0f)

    private var worker: GlobalSmokeWorker? = null
    @Volatile private var backBitmap: Bitmap? = null
    @Volatile private var frontBitmap: Bitmap? = null
    private var currentW = 0
    private var currentH = 0
    private var lastCopiedVersion = 0L
    private var obsVersion = 0L
    private var stageLeft = 0f
    private var stageTop = 0f
    private var stageRight = 0f
    private var stageBottom = 0f
    private var cachedObsHeights: FloatArray? = null
    private var cachedObsSide = 0

    internal fun getBackBitmap(): Bitmap? = backBitmap
    internal fun getFrontBitmap(): Bitmap? = frontBitmap

    internal val hasActiveWorker: Boolean
        get() = worker != null

    internal fun ensureGrid(isLandscape: Boolean) {
        val targetW = if (isLandscape) 96 else 60
        val targetH = if (isLandscape) 60 else 96
        if (worker != null && currentW == targetW && currentH == targetH) return
        release()
        currentW = targetW
        currentH = targetH
        val bb = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val fb = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        backBitmap = bb
        frontBitmap = fb
        backImage = bb.asImageBitmap()
        frontImage = fb.asImageBitmap()
        lastCopiedVersion = 0L
        val w = GlobalSmokeWorker(targetW, targetH)
        cachedObsHeights?.let { h ->
            if (cachedObsSide > 1) w.submitObstacleField(h, cachedObsSide, obsVersion)
        }
        w.updateStageBounds(stageLeft, stageTop, stageRight, stageBottom)
        w.start()
        worker = w
    }

    internal fun setPaused(paused: Boolean) {
        worker?.setPaused(paused)
    }

    internal fun updateStageBounds(left: Float, top: Float, right: Float, bottom: Float) {
        stageLeft = left
        stageTop = top
        stageRight = right
        stageBottom = bottom
        val w = (right - left).coerceAtLeast(0f)
        val h = (bottom - top).coerceAtLeast(0f)
        if (w >= 16f && h >= 16f) {
            if (kotlin.math.abs(w - stageWidth) >= 2f) stageWidth = w
            if (kotlin.math.abs(h - stageHeight) >= 2f) stageHeight = h
        }
        worker?.updateStageBounds(left, top, right, bottom)
        LyricObstacleBus.updateActiveStageWindowBounds(left, top, right, bottom)
    }

    internal fun updateParams(params: FireSmokeParams, opacity: Float) {
        worker?.updateParams(params, opacity)
    }

    internal fun updateObstacleField(heights: FloatArray, side: Int) {
        obsVersion++
        cachedObsHeights = heights
        cachedObsSide = side
        worker?.submitObstacleField(heights, side, obsVersion)
    }

    internal fun pullLatestFrameIfNeeded() {
        val w = worker ?: return
        val ver = w.snapshotVersion
        if (ver == 0L || ver == lastCopiedVersion) return
        val bb = backBitmap ?: return
        val fb = frontBitmap ?: return
        val copiedVer = w.copyLatestInto(bb, fb)
        if (copiedVer > 0L) {
            lastCopiedVersion = copiedVer
            frameVersion = copiedVer
        }
    }

    internal fun release() {
        worker?.stop()
        worker = null
        backBitmap?.recycle()
        frontBitmap?.recycle()
        backBitmap = null
        frontBitmap = null
        backImage = null
        frontImage = null
        currentW = 0
        currentH = 0
        lastCopiedVersion = 0L
    }
}

private fun extractArtworkObstacleField(bitmap: Bitmap?, side: Int = 32): FloatArray {
    if (bitmap == null || bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) {
        // Gentle radial fallback obstacle so smoke still swirls softly around center
        return FloatArray(side * side) { idx ->
            val u = (idx % side) / (side - 1f) * 2f - 1f
            val v = (idx / side) / (side - 1f) * 2f - 1f
            (1f - kotlin.math.sqrt(u * u + v * v)).coerceIn(0f, 1f) * 0.55f
        }
    }
    val scaled = runCatching { Bitmap.createScaledBitmap(bitmap, side, side, true) }.getOrNull()
        ?: return FloatArray(side * side)
    val pixels = IntArray(side * side)
    scaled.getPixels(pixels, 0, side, 0, 0, side, side)
    if (scaled !== bitmap) scaled.recycle()
    return FloatArray(side * side) { i ->
        val c = pixels[i]
        val r = AndroidColor.red(c) / 255f
        val g = AndroidColor.green(c) / 255f
        val b = AndroidColor.blue(c) / 255f
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        (0.28f + lum * 0.72f).coerceIn(0f, 1f)
    }
}

private fun computeArtworkSolverUvRect(
    style: VisualizerStyle,
    stageWidth: Float,
    stageHeight: Float,
    albumBitmap: Bitmap?,
    artVisibility: Float
): FloatArray {
    if (stageWidth < 16f || stageHeight < 16f || albumBitmap == null || albumBitmap.isRecycled || albumBitmap.height <= 0) {
        return floatArrayOf(0.28f, 0.24f, 0.72f, 0.76f)
    }
    val artAspect = albumBitmap.width.toFloat() / albumBitmap.height.toFloat().coerceAtLeast(1f)
    val isSplitVu = style == VisualizerStyle.VFD_STEREO_VU || style == VisualizerStyle.GOLD_WATTS_VU
    val isFramedArtStyle = style == VisualizerStyle.STEREO_NEON_DOTS ||
        style == VisualizerStyle.STEREO_LED_VERTICAL ||
        style == VisualizerStyle.STEREO_LED_HORIZONTAL ||
        style == VisualizerStyle.STEREO_VFD_TAPE ||
        style == VisualizerStyle.WINAMP_PEAK ||
        (style == VisualizerStyle.ELECTRIC_PLANET && stageHeight > stageWidth) ||
        (style == VisualizerStyle.BLUE_SHIFT_CAPSULES && stageWidth > stageHeight * 1.02f)
    if (isSplitVu || isFramedArtStyle) {
        val rect = when (style) {
            VisualizerStyle.STEREO_NEON_DOTS -> computeNeonDotsArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.STEREO_LED_VERTICAL -> computeStereoVertArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.STEREO_LED_HORIZONTAL -> computeStereoHorizArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.STEREO_VFD_TAPE -> computeTapeDeckArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.WINAMP_PEAK -> computeWinampPeakArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.ELECTRIC_PLANET -> computeElectricPlanetArtRect(stageWidth, stageHeight, artAspect)
            VisualizerStyle.BLUE_SHIFT_CAPSULES -> computeBlueShiftArtRect(stageWidth, stageHeight, artAspect)
            else -> StereoTiltMath.computeTvCenterAlbumRect(stageWidth, stageHeight, artAspect)
        }
        val uMin = (rect.left / stageWidth).coerceIn(0.05f, 0.90f)
        val uMax = (rect.right / stageWidth).coerceIn(uMin + 0.05f, 0.95f)
        val vMin = (1f - rect.bottom / stageHeight).coerceIn(0.05f, 0.90f)
        val vMax = (1f - rect.top / stageHeight).coerceIn(vMin + 0.05f, 0.95f)
        return floatArrayOf(uMin, vMin, uMax, vMax)
    }
    if (artVisibility <= 0.02f) {
        // Collapsed tiny rect when artwork is hidden so smoke flows freely until hitting lyrics
        return floatArrayOf(0.49f, 0.49f, 0.51f, 0.51f)
    }
    val stageAspect = stageWidth / stageHeight.coerceAtLeast(1f)
    val drawW: Float
    val drawH: Float
    if (artAspect > stageAspect) {
        drawW = stageWidth
        drawH = stageWidth / artAspect
    } else {
        drawH = stageHeight
        drawW = stageHeight * artAspect
    }
    val left = (stageWidth - drawW) * 0.5f
    val top = (stageHeight - drawH) * 0.5f
    val uMin = (left / stageWidth).coerceIn(0.04f, 0.92f)
    val uMax = ((left + drawW) / stageWidth).coerceIn(uMin + 0.06f, 0.96f)
    val vMin = (1f - (top + drawH) / stageHeight).coerceIn(0.04f, 0.92f)
    val vMax = (1f - top / stageHeight).coerceIn(vMin + 0.06f, 0.96f)
    return floatArrayOf(uMin, vMin, uMax, vMax)
}

@Composable
fun rememberGlobalSmokeController(
    config: VisualizerConfig,
    albumBitmap: Bitmap?,
    paused: Boolean,
    forceDisableSmoke: Boolean = false
): GlobalSmokeController {
    val controller = remember { GlobalSmokeController() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var lifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> lifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> lifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.release()
        }
    }

    val isDepthSmokeActive = config.activeStyle.isDepthFamily && config.depthMaterial == DepthMaterial.SMOKE
    val effectiveSmokeEnabled = config.globalSmokeEnabled && !forceDisableSmoke
    val shouldRun = effectiveSmokeEnabled && !paused && lifecycleResumed
    controller.enabled = effectiveSmokeEnabled
    controller.suppressBackLayer = isDepthSmokeActive
    controller.shouldRun = shouldRun

    val stageW = controller.stageWidth
    val stageH = controller.stageHeight

    LaunchedEffect(albumBitmap, config.globalSmokeEnabled) {
        if (!config.globalSmokeEnabled) return@LaunchedEffect
        val heights = withContext(Dispatchers.Default) {
            extractArtworkObstacleField(albumBitmap, side = 32)
        }
        controller.updateObstacleField(heights, side = 32)
    }

    LaunchedEffect(shouldRun, config.smokePhysics, config.activeStyle, albumBitmap, stageW, stageH, isDepthSmokeActive) {
        if (!shouldRun) {
            controller.setPaused(true)
            return@LaunchedEffect
        }
        if (stageW < 16f || stageH < 16f) return@LaunchedEffect
        if (!controller.hasActiveWorker) {
            // Let the initial SurfaceSyncGroup frame commit before starting the fluid worker.
            withFrameNanos { }
            withFrameNanos { }
            delay(200L)
        }
        val isLandscape = stageW > stageH
        controller.ensureGrid(isLandscape)
        controller.setPaused(false)
        val artRect = computeArtworkSolverUvRect(
            style = config.activeStyle,
            stageWidth = stageW,
            stageHeight = stageH,
            albumBitmap = albumBitmap,
            artVisibility = config.effectiveAlbumArtVisibility
        )
        val smokeCfg = config.smokePhysics
        var lastTiltX = DepthTiltController.userTiltX
        var lastTiltY = DepthTiltController.userTiltY
        val params = FireSmokeParams(
            mode = FluidSolverMode.SMOKE,
            gravityX = lastTiltX * 0.45f,
            gravityY = -lastTiltY * 0.45f,
            tiltVelX = 0f,
            tiltVelY = 0f,
            amount = smokeCfg.amount.coerceIn(0.1f, 1.5f),
            weight = smokeCfg.weight.coerceIn(0.2f, 2.5f),
            thickness = smokeCfg.thickness.coerceIn(0.2f, 2.0f),
            refillSpeed = smokeCfg.refillSpeed.coerceIn(0f, 2.5f),
            intensity = config.intensity,
            sideOutflowOnly = false,
            artRectUMin = artRect[0],
            artRectVMin = artRect[1],
            artRectUMax = artRect[2],
            artRectVMax = artRect[3]
        )
        controller.updateParams(params, smokeCfg.opacity)

        var activeParams = params
        while (isActive) {
            withFrameNanos {
                val curTiltX = DepthTiltController.userTiltX
                val curTiltY = DepthTiltController.userTiltY
                if (kotlin.math.abs(curTiltX - lastTiltX) > 0.002f ||
                    kotlin.math.abs(curTiltY - lastTiltY) > 0.002f
                ) {
                    val tvx = ((curTiltX - lastTiltX) * 6f).coerceIn(-1.5f, 1.5f)
                    val tvy = ((curTiltY - lastTiltY) * 6f).coerceIn(-1.5f, 1.5f)
                    lastTiltX = curTiltX
                    lastTiltY = curTiltY
                    activeParams = activeParams.copy(
                        gravityX = curTiltX * 0.45f,
                        gravityY = -curTiltY * 0.45f,
                        tiltVelX = tvx,
                        tiltVelY = tvy
                    )
                    controller.updateParams(activeParams, smokeCfg.opacity)
                } else if (activeParams.tiltVelX != 0f || activeParams.tiltVelY != 0f) {
                    activeParams = activeParams.copy(tiltVelX = 0f, tiltVelY = 0f)
                    controller.updateParams(activeParams, smokeCfg.opacity)
                }
                controller.pullLatestFrameIfNeeded()
            }
        }
    }

    // Attach helper hook via modifier extension on the stage container
    return controller
}

/**
 * Tracks a stage container's window bounds and orientation for its [GlobalSmokeController].
 */
fun Modifier.bindGlobalSmokeStage(
    controller: GlobalSmokeController?,
    @Suppress("UNUSED_PARAMETER") config: VisualizerConfig
): Modifier = if (controller == null) {
    this
} else {
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val b = coords.boundsInWindow()
            val w = b.right - b.left
            val h = b.bottom - b.top
            if (w >= 16f && h >= 16f) {
                controller.updateStageBounds(b.left, b.top, b.right, b.bottom)
            }
        }
    }
}

@Composable
fun GlobalSmokeCanvasLayer(
    controller: GlobalSmokeController?,
    layer: GlobalSmokeLayer,
    modifier: Modifier = Modifier
) {
    if (controller == null || !controller.enabled) return
    if (layer == GlobalSmokeLayer.BACK && controller.suppressBackLayer) return

    // Observe frameVersion to redraw smoothly as new fluid frames arrive
    val ver = controller.frameVersion
    val img = if (layer == GlobalSmokeLayer.BACK) controller.backImage else controller.frontImage
    if (img == null || ver == 0L) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val dstW = size.width.toInt().coerceAtLeast(1)
        val dstH = size.height.toInt().coerceAtLeast(1)
        drawImage(
            image = img,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.Low // Hardware bilinear filtering; avoids expensive mipmap rebuilds per frame
        )
    }
}
