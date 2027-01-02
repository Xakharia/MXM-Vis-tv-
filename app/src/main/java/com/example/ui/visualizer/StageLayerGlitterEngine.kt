package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import com.example.model.AudioAnalysisFrame
import com.example.model.GlitterColorMode
import com.example.model.GlitterDirection
import com.example.model.VisualizerConfig
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Depth-layered glitter particle engine shared across OpenGL ES, Filament 3D,
 * Direct 2D SurfaceView, Standard Canvas, and Compose fallback layers.
 *
 * - Far particles (`depth < 0.52f`): tiny specks with crisp periodic star-glint **shine**.
 * - Near particles (`depth >= 0.52f`): larger foreground motes with soft **blur / bokeh**.
 * - Reacts to [KineticLyricMotionBus] impulses so moving kinetic lyrics push nearby glitter
 *   along the text's trajectory.
 */
internal class StageLayerGlitterEngine(val maxParticles: Int = 160) {
    companion object {
        const val NEAR_DEPTH_THRESHOLD = 0.52f
        private const val WRAP_BOUND = 1.10f
    }

    val posX = FloatArray(maxParticles)
    val posY = FloatArray(maxParticles)
    val pushVx = FloatArray(maxParticles)
    val pushVy = FloatArray(maxParticles)
    val depth = FloatArray(maxParticles)       // 0 = far tiny shining speck, 1 = near large blurred bokeh
    val baseSize = FloatArray(maxParticles)
    val baseAlpha = FloatArray(maxParticles)
    val colorMix = FloatArray(maxParticles)
    val twinklePhase = FloatArray(maxParticles)
    val twinkleFreq = FloatArray(maxParticles)
    private val flutterSeed = FloatArray(maxParticles)

    // Per-frame computed visual properties (zero allocation)
    val renderSize = FloatArray(maxParticles)
    val renderAlpha = FloatArray(maxParticles)
    val shine = FloatArray(maxParticles)       // 0..1 crisp star glint intensity (strong on far particles)
    val blur = FloatArray(maxParticles)        // 0..1 soft bokeh blur factor (strong on near particles)
    val colR = FloatArray(maxParticles)
    val colG = FloatArray(maxParticles)
    val colB = FloatArray(maxParticles)

    private val impulseBuf = FloatArray(7)
    private var initialized = false

    fun seedIfNeeded() {
        if (initialized) return
        initialized = true
        val rng = Random(7309L)
        for (i in 0 until maxParticles) {
            posX[i] = rng.nextFloat() * 2f - 1f
            posY[i] = rng.nextFloat() * 2f - 1f
            pushVx[i] = 0f
            pushVy[i] = 0f

            // ~64% tiny far sparkling specks, ~36% larger near blurred bokeh motes
            val isNear = (i % 11) >= 7
            val d = if (isNear) {
                NEAR_DEPTH_THRESHOLD + rng.nextFloat() * (1f - NEAR_DEPTH_THRESHOLD)
            } else {
                rng.nextFloat() * (NEAR_DEPTH_THRESHOLD - 0.04f)
            }
            depth[i] = d

            if (isNear) {
                val nearT = ((d - NEAR_DEPTH_THRESHOLD) / (1f - NEAR_DEPTH_THRESHOLD)).coerceIn(0f, 1f)
                baseSize[i] = 0.022f + nearT * 0.028f + rng.nextFloat() * 0.012f
                baseAlpha[i] = 0.24f + (1f - nearT) * 0.16f + rng.nextFloat() * 0.12f
            } else {
                val farT = (d / NEAR_DEPTH_THRESHOLD).coerceIn(0f, 1f)
                baseSize[i] = 0.006f + farT * 0.008f + rng.nextFloat() * 0.004f
                baseAlpha[i] = 0.45f + rng.nextFloat() * 0.42f
            }

            colorMix[i] = rng.nextFloat()
            twinklePhase[i] = rng.nextFloat() * (Math.PI.toFloat() * 2f)
            twinkleFreq[i] = if (isNear) 0.9f + rng.nextFloat() * 1.1f else 2.0f + rng.nextFloat() * 3.8f
            flutterSeed[i] = rng.nextFloat() * 6.283185f
        }
    }

    fun step(
        dtSec: Float,
        frame: AudioAnalysisFrame,
        phase: Float,
        colorMode: GlitterColorMode,
        intensity: Float,
        sizeScale: Float,
        speedScale: Float,
        direction: GlitterDirection,
        primaryColor: Color,
        secondaryColor: Color,
        activeCount: Int = maxParticles,
        nowMs: Long = System.currentTimeMillis()
    ) {
        seedIfNeeded()
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        val n = activeCount.coerceIn(0, maxParticles)
        val safeIntensity = intensity.coerceIn(0.1f, 2.0f)
        val safeSize = sizeScale.coerceIn(0.4f, 2.2f)
        val safeSpeed = speedScale.coerceIn(0.2f, 2.5f)
        val beatBoost = (frame.kick * 0.35f + frame.hat * 0.30f + frame.beatIntensity * 0.25f).coerceIn(0f, 1f)

        val hasImpulse = KineticLyricMotionBus.copyActiveImpulse(impulseBuf, nowMs)
        val impCx = if (hasImpulse) impulseBuf[0] else 0f
        val impCy = if (hasImpulse) impulseBuf[1] else 0f
        val impHx = if (hasImpulse) impulseBuf[2] else 0f
        val impHy = if (hasImpulse) impulseBuf[3] else 0f
        val impVx = if (hasImpulse) impulseBuf[4] else 0f
        val impVy = if (hasImpulse) impulseBuf[5] else 0f
        val impDecay = if (hasImpulse) impulseBuf[6] else 0f
        val influenceMargin = 0.32f
        val pushDamping = exp((-dt * 2.8f).toDouble()).toFloat()

        // Base speed in NDC/sec
        val baseDriftMag = 0.16f * safeSpeed

        for (i in 0 until n) {
            val d = depth[i]
            val isNear = d >= NEAR_DEPTH_THRESHOLD
            // Smooth parallax: far particles glide slowly, near particles sweep past faster
            val parallax = 0.35f + d * 1.15f

            val px = posX[i]
            val py = posY[i]

            val dirVx: Float
            val dirVy: Float
            if (direction == GlitterDirection.SWIRL) {
                val dist = sqrt(px * px + py * py).coerceAtLeast(0.08f)
                // Tangential counter-clockwise drift + very gentle inward breathing
                val tx = -py / dist
                val ty = px / dist
                val radial = sin(phase * 0.6f + flutterSeed[i]) * 0.12f
                dirVx = (tx + (px / dist) * radial) * baseDriftMag * parallax
                dirVy = (ty + (py / dist) * radial) * baseDriftMag * parallax
            } else {
                val flutter = sin(phase * 1.35f + flutterSeed[i]) * 0.032f * safeSpeed * parallax
                // Apply subtle shimmer flutter perpendicular to travel vector
                dirVx = direction.dirX * baseDriftMag * parallax - direction.dirY * flutter
                dirVy = direction.dirY * baseDriftMag * parallax + direction.dirX * flutter
            }

            // Couple nearby particles smoothly to kinetic lyric motion
            var pvx = pushVx[i] * pushDamping
            var pvy = pushVy[i] * pushDamping
            if (hasImpulse) {
                val dxEdge = max(0f, abs(px - impCx) - impHx)
                val dyEdge = max(0f, abs(py - impCy) - impHy)
                val distToBox = sqrt(dxEdge * dxEdge + dyEdge * dyEdge)
                if (distToBox < influenceMargin) {
                    val falloff = (1f - distToBox / influenceMargin)
                    val smoothFalloff = falloff * falloff
                    // Weight deflection so nearby glitter clearly sweeps along with the lyric
                    val coupling = smoothFalloff * impDecay * (0.55f + d * 0.70f) * 3.4f * dt
                    pvx += impVx * coupling
                    pvy += impVy * coupling
                }
            }
            pvx = pvx.coerceIn(-2.4f, 2.4f)
            pvy = pvy.coerceIn(-2.4f, 2.4f)
            pushVx[i] = pvx
            pushVy[i] = pvy

            var nx = px + (dirVx + pvx) * dt
            var ny = py + (dirVy + pvy) * dt

            // Seamless wrap on all four sides for any travel direction
            if (nx > WRAP_BOUND) nx -= WRAP_BOUND * 2f
            else if (nx < -WRAP_BOUND) nx += WRAP_BOUND * 2f
            if (ny > WRAP_BOUND) ny -= WRAP_BOUND * 2f
            else if (ny < -WRAP_BOUND) ny += WRAP_BOUND * 2f

            posX[i] = nx
            posY[i] = ny

            // Twinkle & specular shine animation
            val osc = (sin(phase * twinkleFreq[i] + twinklePhase[i]) * 0.5f + 0.5f)
            val sharpGlint = osc.toDouble().pow(if (isNear) 2.2 else 4.8).toFloat()
            val shineVal = if (isNear) {
                (sharpGlint * 0.16f + beatBoost * 0.08f).coerceIn(0f, 0.30f)
            } else {
                (sharpGlint * 0.92f + beatBoost * 0.38f).coerceIn(0f, 1.0f)
            }
            val blurVal = if (isNear) {
                val nearT = ((d - NEAR_DEPTH_THRESHOLD) / (1f - NEAR_DEPTH_THRESHOLD)).coerceIn(0f, 1f)
                (0.58f + nearT * 0.42f).coerceIn(0f, 1f)
            } else {
                0f
            }

            shine[i] = shineVal
            blur[i] = blurVal

            // Far specks pulse slightly larger only during their bright shine flare
            val flareScale = if (isNear) {
                1.0f + 0.08f * osc + 0.12f * beatBoost
            } else {
                0.78f + 1.15f * shineVal
            }
            renderSize[i] = baseSize[i] * safeSize * flareScale
            renderAlpha[i] = (baseAlpha[i] * (0.45f + 0.55f * if (isNear) osc * 0.6f + 0.4f else shineVal * 0.85f + 0.15f) *
                (0.85f + beatBoost * 0.32f) * safeIntensity).coerceIn(0f, 1f)

            resolveColor(
                idx = i,
                mix = colorMix[i],
                shineVal = shineVal,
                mode = colorMode,
                primary = primaryColor,
                secondary = secondaryColor
            )
        }
    }

    private fun resolveColor(
        idx: Int,
        mix: Float,
        shineVal: Float,
        mode: GlitterColorMode,
        primary: Color,
        secondary: Color
    ) {
        val r: Float
        val g: Float
        val b: Float
        when (mode) {
            GlitterColorMode.GOLD -> {
                // Rich champagne-to-burnished metallic gold
                if (mix < 0.5f) {
                    val t = mix * 2f
                    r = 1.00f
                    g = 0.72f + 0.22f * t
                    b = 0.14f + 0.42f * t
                } else {
                    val t = (mix - 0.5f) * 2f
                    r = 0.90f + 0.10f * t
                    g = 0.66f + 0.20f * t
                    b = 0.16f + 0.30f * t
                }
            }
            GlitterColorMode.SILVER -> {
                // Luminous chrome / platinum silver with faint cool ice shimmer
                r = 0.74f + 0.26f * mix
                g = 0.79f + 0.21f * mix
                b = 0.86f + 0.14f * mix
            }
            GlitterColorMode.ALBUM_ART -> {
                // Vivid blend of album artwork primary & secondary colors, boosted so dark hues sparkle
                val baseR = primary.red * (1f - mix) + secondary.red * mix
                val baseG = primary.green * (1f - mix) + secondary.green * mix
                val baseB = primary.blue * (1f - mix) + secondary.blue * mix
                val lum = (0.299f * baseR + 0.587f * baseG + 0.114f * baseB).coerceAtLeast(0.01f)
                val lift = if (lum < 0.48f) (0.52f / lum).coerceAtMost(2.2f) else 1.0f
                r = (baseR * lift * 0.85f + 0.15f).coerceIn(0.20f, 1.0f)
                g = (baseG * lift * 0.85f + 0.15f).coerceIn(0.20f, 1.0f)
                b = (baseB * lift * 0.85f + 0.15f).coerceIn(0.20f, 1.0f)
            }
        }
        // Far shine peaks flash hot toward white for realistic specular sparkle
        val whiteFlash = (shineVal * 0.62f).coerceIn(0f, 0.72f)
        colR[idx] = (r + (1f - r) * whiteFlash).coerceIn(0f, 1f)
        colG[idx] = (g + (1f - g) * whiteFlash).coerceIn(0f, 1f)
        colB[idx] = (b + (1f - b) * whiteFlash).coerceIn(0f, 1f)
    }
}

/**
 * Reusable high-speed Canvas renderer for glitter particles (used by Direct 2D SurfaceView,
 * Standard Canvas, and the Video/Depth Compose fallback overlay).
 *
 * Uses a single cached soft bokeh sprite bitmap tinted via [PorterDuffColorFilter] so near
 * depth-of-field particles render velvety smooth with zero per-frame shader allocations.
 */
internal class GlitterCanvasDrawer {
    private var bokehSprite: Bitmap? = null
    private val bokehPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val dstRect = RectF()
    private val filterCache = HashMap<Int, ColorFilter>(64)

    private fun ensureBokehSprite(): Bitmap {
        bokehSprite?.takeUnless { it.isRecycled }?.let { return it }
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = AndroidCanvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val half = size * 0.5f
        p.shader = RadialGradient(
            half, half, half,
            intArrayOf(
                AndroidColor.argb(225, 255, 255, 255),
                AndroidColor.argb(150, 255, 255, 255),
                AndroidColor.argb(58, 255, 255, 255),
                AndroidColor.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.30f, 0.68f, 1.0f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(half, half, half, p)
        bokehSprite = bmp
        return bmp
    }

    private fun quantizeFilter(r: Int, g: Int, b: Int): ColorFilter {
        // Quantize to 5-bit channels to keep ColorFilter cache tiny and allocation-free
        val key = ((r and 0xF8) shl 16) or ((g and 0xF8) shl 8) or (b and 0xF8)
        return filterCache.getOrPut(key) {
            if (filterCache.size > 96) filterCache.clear()
            PorterDuffColorFilter(AndroidColor.rgb(r, g, b), PorterDuff.Mode.SRC_IN)
        }
    }

    fun draw(
        canvas: AndroidCanvas,
        w: Float,
        h: Float,
        engine: StageLayerGlitterEngine,
        activeCount: Int
    ) {
        val sprite = ensureBokehSprite()
        val n = activeCount.coerceIn(0, engine.maxParticles)

        for (i in 0 until n) {
            val aFloat = engine.renderAlpha[i]
            if (aFloat < 0.02f) continue

            val px = (engine.posX[i] * 0.5f + 0.5f) * w
            val py = (0.5f - engine.posY[i] * 0.5f) * h
            val radius = (engine.renderSize[i] * h * 0.52f).coerceAtLeast(1.2f)
            val r = (engine.colR[i] * 255f).roundToInt().coerceIn(0, 255)
            val g = (engine.colG[i] * 255f).roundToInt().coerceIn(0, 255)
            val b = (engine.colB[i] * 255f).roundToInt().coerceIn(0, 255)
            val alpha = (aFloat * 255f).roundToInt().coerceIn(0, 255)
            val blurVal = engine.blur[i]
            val shineVal = engine.shine[i]

            if (blurVal > 0.15f) {
                // Near depth-of-field blurred bokeh halo
                val haloR = radius * (1.25f + blurVal * 0.95f)
                dstRect.set(px - haloR, py - haloR, px + haloR, py + haloR)
                bokehPaint.colorFilter = quantizeFilter(r, g, b)
                bokehPaint.alpha = (alpha * (0.72f + 0.18f * (1f - blurVal))).roundToInt().coerceIn(0, 255)
                canvas.drawBitmap(sprite, null, dstRect, bokehPaint)
            } else {
                // Far tiny speck with crisp specular shine core + 4-point star glint
                val glowR = radius * 2.2f
                dstRect.set(px - glowR, py - glowR, px + glowR, py + glowR)
                bokehPaint.colorFilter = quantizeFilter(r, g, b)
                bokehPaint.alpha = (alpha * (0.45f + 0.45f * shineVal)).roundToInt().coerceIn(0, 255)
                canvas.drawBitmap(sprite, null, dstRect, bokehPaint)

                corePaint.color = AndroidColor.argb(alpha, r, g, b)
                canvas.drawCircle(px, py, (radius * 0.42f).coerceAtLeast(0.9f), corePaint)

                if (shineVal > 0.22f) {
                    val rayLen = radius * (1.9f + shineVal * 3.1f)
                    val rayAlpha = (alpha * shineVal * 0.95f).roundToInt().coerceIn(0, 255)
                    rayPaint.color = AndroidColor.argb(rayAlpha, 255, 255, 255)
                    rayPaint.strokeWidth = (radius * 0.22f).coerceIn(0.8f, 2.2f)
                    canvas.drawLine(px - rayLen, py, px + rayLen, py, rayPaint)
                    canvas.drawLine(px, py - rayLen, px, py + rayLen, rayPaint)
                }
            }
        }
    }

    fun release() {
        bokehSprite?.recycle()
        bokehSprite = null
        filterCache.clear()
    }
}

/**
 * Compose fallback layer for visualizers that bypass the unified GLES/Filament/Canvas
 * stage compositor (Video Background & Depth Stage), ensuring glitter works everywhere.
 */
@Composable
fun GlobalGlitterCanvasLayer(
    config: VisualizerConfig,
    frameProvider: () -> AudioAnalysisFrame,
    phaseProvider: () -> Float,
    primaryColor: Color,
    secondaryColor: Color,
    isTvHost: Boolean = false,
    isSlowTv: Boolean = false,
    paused: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!config.isGlitterActive) return

    val engine = remember { StageLayerGlitterEngine(maxParticles = 140) }
    val drawer = remember { GlitterCanvasDrawer() }
    var frameTick by remember { mutableLongStateOf(0L) }
    val activeCount = when {
        isSlowTv -> 42
        isTvHost -> 88
        else -> 132
    }

    androidx.compose.runtime.DisposableEffect(drawer) {
        onDispose { drawer.release() }
    }

    LaunchedEffect(config.isGlitterActive, paused, config.targetFps) {
        if (!config.isGlitterActive || paused) return@LaunchedEffect
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                val dtSec = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                lastNs = nowNs
                engine.step(
                    dtSec = dtSec,
                    frame = frameProvider(),
                    phase = phaseProvider(),
                    colorMode = config.glitterColorMode,
                    intensity = config.glitterIntensity,
                    sizeScale = config.glitterSize,
                    speedScale = config.glitterSpeed,
                    direction = config.glitterDirection,
                    primaryColor = primaryColor,
                    secondaryColor = secondaryColor,
                    activeCount = activeCount
                )
                frameTick++
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val t = frameTick
        drawer.draw(
            canvas = drawContext.canvas.nativeCanvas,
            w = size.width,
            h = size.height,
            engine = engine,
            activeCount = activeCount
        )
    }
}
