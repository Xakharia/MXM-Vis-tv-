package com.example.ui.visualizer

import com.example.model.FireOrigin
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class FluidSolverMode {
    FIRE,
    SMOKE
}

internal data class FireSmokeParams(
    val mode: FluidSolverMode = FluidSolverMode.FIRE,
    val fireOrigin: FireOrigin = FireOrigin.SIDES_AND_TOP,
    val gravityX: Float = 0f,
    val gravityY: Float = -1f,
    val tiltVelX: Float = 0f,
    val tiltVelY: Float = 0f,
    val amount: Float = 0.55f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val intensity: Float = 1.0f,
    val sideOutflowOnly: Boolean = false,
    val artRectUMin: Float = 0.18f,
    val artRectVMin: Float = 0.16f,
    val artRectUMax: Float = 0.82f,
    val artRectVMax: Float = 0.84f
)

/**
 * Normalized obstacle rectangle in solver UV space where u in [0,1] left->right
 * and v in [0,1] bottom->top (matching StableFluidSolver2D rows).
 */
internal data class LyricObstacleRect(
    val uMin: Float,
    val vMin: Float,
    val uMax: Float,
    val vMax: Float
)

/**
 * Lightweight thread-safe registry of live lyric word/line window rects so smoke
 * solvers can deflect, split, and curl smoothly around rendered lyric text.
 */
internal object LyricObstacleBus {
    private const val MAX_RECTS = 32
    private const val TTL_MS = 800L

    private data class Entry(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val updatedAtMs: Long
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(MAX_RECTS)

    @Volatile
    var version: Long = 0L
        private set

    @Volatile
    private var stageLeft = 0f

    @Volatile
    private var stageTop = 0f

    @Volatile
    private var stageRight = 0f

    @Volatile
    private var stageBottom = 0f

    fun updateActiveStageWindowBounds(left: Float, top: Float, right: Float, bottom: Float) {
        if (right - left >= 16f && bottom - top >= 16f) {
            stageLeft = left
            stageTop = top
            stageRight = right
            stageBottom = bottom
        }
    }

    fun snapshotForActiveStage(nowMs: Long = System.currentTimeMillis()): List<LyricObstacleRect> {
        val r = stageRight
        val l = stageLeft
        val b = stageBottom
        val t = stageTop
        if (r - l < 16f || b - t < 16f) return emptyList()
        return snapshotRelativeTo(l, t, r, b, nowMs)
    }

    fun reportWindowRect(
        key: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (right - left < 2f || bottom - top < 2f) {
            remove(key)
            return
        }
        synchronized(lock) {
            val prev = entries[key]
            if (prev != null &&
                abs(prev.left - left) < 1.5f &&
                abs(prev.top - top) < 1.5f &&
                abs(prev.right - right) < 1.5f &&
                abs(prev.bottom - bottom) < 1.5f
            ) {
                entries[key] = prev.copy(updatedAtMs = nowMs)
                return
            }
            if (!entries.containsKey(key) && entries.size >= MAX_RECTS) {
                val oldestKey = entries.entries.minByOrNull { it.value.updatedAtMs }?.key
                if (oldestKey != null) entries.remove(oldestKey)
            }
            entries[key] = Entry(left, top, right, bottom, nowMs)
            version++
        }
    }

    fun remove(key: String) {
        synchronized(lock) {
            if (entries.remove(key) != null) {
                version++
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            if (entries.isNotEmpty()) {
                entries.clear()
                version++
            }
        }
    }

    fun snapshotRelativeTo(
        stageLeft: Float,
        stageTop: Float,
        stageRight: Float,
        stageBottom: Float,
        nowMs: Long = System.currentTimeMillis()
    ): List<LyricObstacleRect> {
        val stageW = (stageRight - stageLeft).coerceAtLeast(1f)
        val stageH = (stageBottom - stageTop).coerceAtLeast(1f)
        synchronized(lock) {
            if (entries.isEmpty()) return emptyList()
            val it = entries.entries.iterator()
            var removedAny = false
            val out = ArrayList<LyricObstacleRect>(entries.size)
            while (it.hasNext()) {
                val e = it.next().value
                if (nowMs - e.updatedAtMs > TTL_MS) {
                    it.remove()
                    removedAny = true
                    continue
                }
                val uMin = ((e.left - stageLeft) / stageW).coerceIn(0f, 1f)
                val uMax = ((e.right - stageLeft) / stageW).coerceIn(0f, 1f)
                // Flip Y so solver v=0 is stage bottom and v=1 is stage top
                val vMin = (1f - (e.bottom - stageTop) / stageH).coerceIn(0f, 1f)
                val vMax = (1f - (e.top - stageTop) / stageH).coerceIn(0f, 1f)
                if (uMax - uMin > 0.01f && vMax - vMin > 0.01f) {
                    out.add(LyricObstacleRect(uMin, vMin, uMax, vMax))
                }
            }
            if (removedAny) version++
            return out
        }
    }
}

/**
 * Pure-Kotlin 2D Eulerian Stable Fluids solver at 128x256 resolution:
 * - Semi-Lagrangian velocity & scalar advection
 * - Vorticity confinement for gentle curling flames and dense heavy gas eddies
 * - Incompressible Jacobi pressure projection (divergence -> pressure -> gradient subtract)
 *
 * Fire burns slowly along the artwork sides and/or top edge with zero beat/drum reactivity.
 * Smoke behaves as a heavy gas driven purely by gravity/tilting and viscous drift.
 */
internal class StableFluidSolver2D(
    val width: Int = DEFAULT_GRID_WIDTH,
    val height: Int = DEFAULT_GRID_HEIGHT
) {
    private val size = width * height

    var velX = FloatArray(size)
        private set
    private var velX0 = FloatArray(size)

    var velY = FloatArray(size)
        private set
    private var velY0 = FloatArray(size)

    private val curl = FloatArray(size)
    private val div = FloatArray(size)
    private val pressure = FloatArray(size)
    private val pressureTmp = FloatArray(size)

    // Primary transported scalar fields:
    // FIRE mode: primary = fuel/heat, secondary = temperature
    // SMOKE mode: primary = dense gas concentration, secondary = vapor weight/lift mask
    var primaryField = FloatArray(size)
        private set
    private var primaryField0 = FloatArray(size)

    var secondaryField = FloatArray(size)
        private set
    private var secondaryField0 = FloatArray(size)

    var auxFieldA = FloatArray(size)
        private set
    private var auxFieldA0 = FloatArray(size)

    var auxFieldB = FloatArray(size)
        private set
    private var auxFieldB0 = FloatArray(size)

    private val obsGradX = FloatArray(size)
    private val obsGradY = FloatArray(size)
    private val obsEdge = FloatArray(size)
    private var rawObsHeights: FloatArray? = null
    private var rawObsSide: Int = 0
    private var lastObsUMin = -1f
    private var lastObsVMin = -1f
    private var lastObsUMax = -1f
    private var lastObsVMax = -1f

    private val lyricGradX = FloatArray(size)
    private val lyricGradY = FloatArray(size)
    private val lyricEdge = FloatArray(size)
    private val lyricElev = FloatArray(size)
    private var hasLyricObstacles = false

    private var simTimeSec = 0f
    private var activeMode = FluidSolverMode.FIRE
    private var activeSideOutflow = false
    private var activeFireOrigin = FireOrigin.SIDES_AND_TOP

    private val smokeRng = Random(1337)
    var smokeCycleCount = 0
        private set
    var smokeEntranceEdge = 0
        private set
    var smokeEntrancePos = 0.5f
        private set
    var smokePerimeterPos = 0.35f
        private set
    private var smokePerimeterDir = 1f
    private var smokePerimeterSpeed = 0.32f
    private var smokeTargetSpeed = 0.36f
    private var smokeWanderRetargetTimer = 0f
    private var smokeTargetU = 0.5f
    private var smokeTargetV = 0.5f
    private var smokeGoalTargetU = 0.5f
    private var smokeGoalTargetV = 0.5f
    private var smokeAimDirX = 1f
    private var smokeAimDirY = 0f
    private var smokeEntranceSpread = 0.12f

    init {
        initContinuousSmokeEmitter()
    }

    fun setObstacleField(heights: FloatArray, side: Int) {
        if (side <= 1 || heights.size < side * side) return
        rawObsHeights = heights
        rawObsSide = side
        lastObsUMin = -1f
    }

    /**
     * Rasterizes normalized lyric word/line obstacle rectangles into a soft beveled
     * elevation field so smoke bends, splits, and curls smoothly around words.
     */
    fun setLyricObstacles(rects: List<LyricObstacleRect>) {
        if (rects.isEmpty()) {
            if (hasLyricObstacles) {
                lyricEdge.fill(0f)
                lyricGradX.fill(0f)
                lyricGradY.fill(0f)
                hasLyricObstacles = false
            }
            return
        }
        lyricElev.fill(0f)
        val padU = 0.018f
        val padV = 0.018f
        val featherU = 0.022f
        val featherV = 0.022f
        val invW = 1f / (width - 1f)
        val invH = 1f / (height - 1f)
        for (r in rects) {
            val u0 = (r.uMin - padU).coerceIn(0f, 1f)
            val u1 = (r.uMax + padU).coerceIn(0f, 1f)
            val v0 = (r.vMin - padV).coerceIn(0f, 1f)
            val v1 = (r.vMax + padV).coerceIn(0f, 1f)
            if (u1 - u0 < 0.008f || v1 - v0 < 0.008f) continue
            val xStart = (u0 * (width - 1)).toInt().coerceIn(1, width - 2)
            val xEnd = (u1 * (width - 1)).toInt().coerceIn(xStart, width - 2)
            val yStart = (v0 * (height - 1)).toInt().coerceIn(1, height - 2)
            val yEnd = (v1 * (height - 1)).toInt().coerceIn(yStart, height - 2)
            for (y in yStart..yEnd) {
                val v = y * invH
                val dv = min(v - v0, v1 - v)
                val fy = (dv / featherV).coerceIn(0f, 1f)
                val row = y * width
                for (x in xStart..xEnd) {
                    val u = x * invW
                    val du = min(u - u0, u1 - u)
                    val fx = (du / featherU).coerceIn(0f, 1f)
                    val elev = min(fx, fy)
                    val idx = row + x
                    if (elev > lyricElev[idx]) lyricElev[idx] = elev
                }
            }
        }
        lyricGradX.fill(0f)
        lyricGradY.fill(0f)
        lyricEdge.fill(0f)
        var anyEdge = false
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val gx = (lyricElev[idx + 1] - lyricElev[idx - 1]) * 0.5f
                val gy = (lyricElev[idx + width] - lyricElev[idx - width]) * 0.5f
                val mag = sqrt(gx * gx + gy * gy)
                if (mag > 0.006f) {
                    lyricGradX[idx] = gx / mag
                    lyricGradY[idx] = gy / mag
                    lyricEdge[idx] = (mag * 7.5f).coerceIn(0f, 1f)
                    anyEdge = true
                }
            }
        }
        hasLyricObstacles = anyEdge
    }

    private fun rebuildObstacleMapIfNeeded(uMin: Float, vMin: Float, uMax: Float, vMax: Float) {
        if (abs(uMin - lastObsUMin) < 0.005f &&
            abs(vMin - lastObsVMin) < 0.005f &&
            abs(uMax - lastObsUMax) < 0.005f &&
            abs(vMax - lastObsVMax) < 0.005f
        ) {
            return
        }
        lastObsUMin = uMin
        lastObsVMin = vMin
        lastObsUMax = uMax
        lastObsVMax = vMax

        val heights = rawObsHeights
        val side = rawObsSide
        val spanU = max(0.05f, uMax - uMin)
        val spanV = max(0.05f, vMax - vMin)

        // Build scalar elevation field across the smoke grid (with a gentle image-frame bump around artRect)
        val elev = FloatArray(size)
        for (y in 0 until height) {
            val v = y / (height - 1f)
            val inV = (v - vMin) / spanV
            val row = y * width
            for (x in 0 until width) {
                val u = x / (width - 1f)
                val inU = (u - uMin) / spanU
                val idx = row + x
                if (inU in 0f..1f && inV in 0f..1f) {
                    val sampleH = if (heights != null && side > 1 && heights.size >= side * side) {
                        val fx = inU * (side - 1)
                        val fy = (1f - inV) * (side - 1)
                        val x0 = fx.toInt().coerceIn(0, side - 1)
                        val y0 = fy.toInt().coerceIn(0, side - 1)
                        val x1 = (x0 + 1).coerceAtMost(side - 1)
                        val y1 = (y0 + 1).coerceAtMost(side - 1)
                        val tx = fx - x0
                        val ty = fy - y0
                        val h00 = heights[y0 * side + x0]
                        val h10 = heights[y0 * side + x1]
                        val h01 = heights[y1 * side + x0]
                        val h11 = heights[y1 * side + x1]
                        (h00 + (h10 - h00) * tx) * (1f - ty) + (h01 + (h11 - h01) * tx) * ty
                    } else {
                        val dxC = (inU - 0.5f) * 2f
                        val dyC = (inV - 0.5f) * 2f
                        (1f - sqrt(dxC * dxC + dyC * dyC)).coerceIn(0f, 1f)
                    }
                    // Combine image silhouette step + internal relief height
                    val borderDist = min(min(inU, 1f - inU), min(inV, 1f - inV))
                    val borderRamp = (borderDist / 0.08f).coerceIn(0f, 1f)
                    elev[idx] = borderRamp * (0.28f + sampleH.coerceIn(0f, 1f) * 0.72f)
                } else {
                    elev[idx] = 0f
                }
            }
        }

        // Compute normalized gradients & contour edge magnitude
        obsGradX.fill(0f)
        obsGradY.fill(0f)
        obsEdge.fill(0f)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val gx = (elev[idx + 1] - elev[idx - 1]) * 0.5f
                val gy = (elev[idx + width] - elev[idx - width]) * 0.5f
                val mag = sqrt(gx * gx + gy * gy)
                if (mag > 0.004f) {
                    obsGradX[idx] = gx / mag
                    obsGradY[idx] = gy / mag
                    obsEdge[idx] = (mag * 9.5f).coerceIn(0f, 1f)
                }
            }
        }
    }

    private fun initContinuousSmokeEmitter() {
        smokePerimeterPos = smokeRng.nextFloat() * 4f
        smokePerimeterDir = if (smokeRng.nextBoolean()) 1f else -1f
        smokePerimeterSpeed = 0.17f + smokeRng.nextFloat() * 0.08f
        smokeTargetSpeed = smokePerimeterSpeed
        smokeWanderRetargetTimer = 2.4f + smokeRng.nextFloat() * 2.0f
        smokeGoalTargetU = 0.30f + smokeRng.nextFloat() * 0.40f
        smokeGoalTargetV = 0.22f + smokeRng.nextFloat() * 0.34f
        smokeTargetU = smokeGoalTargetU
        smokeTargetV = smokeGoalTargetV
        smokeEntranceSpread = 0.12f + smokeRng.nextFloat() * 0.03f
        updateSmokeEmitterDerivedState()
    }

    /**
     * Maps continuous perimeter parameter p in [0, 4) clockwise with exact corner continuity:
     * [0..1) Left (bottom->top), [1..2) Top (left->right), [2..3) Right (top->bottom), [3..4) Bottom (right->left).
     */
    fun getSmokeEmitterUv(): Pair<Float, Float> {
        val p = ((smokePerimeterPos % 4f) + 4f) % 4f
        val seg = p.toInt().coerceIn(0, 3)
        val frac = (p - seg).coerceIn(0f, 1f)
        val margin = 0.06f
        val span = 0.88f
        return when (seg) {
            0 -> margin to (margin + frac * span)          // Left edge: bottom-left -> top-left
            1 -> (margin + frac * span) to (margin + span) // Top edge: top-left -> top-right
            2 -> (margin + span) to (margin + (1f - frac) * span) // Right edge: top-right -> bottom-right
            else -> (margin + (1f - frac) * span) to margin       // Bottom edge: bottom-right -> bottom-left
        }
    }

    private fun updateSmokeEmitterDerivedState() {
        val p = ((smokePerimeterPos % 4f) + 4f) % 4f
        val seg = p.toInt().coerceIn(0, 3)
        val frac = (p - seg).coerceIn(0f, 1f)
        smokeEntranceEdge = when (seg) {
            0 -> 0 // Left
            1 -> 3 // Top
            2 -> 1 // Right
            else -> 2 // Bottom
        }
        smokeEntrancePos = when (seg) {
            0, 1 -> frac
            else -> 1f - frac
        }
        val (startU, startV) = getSmokeEmitterUv()
        val dx = smokeTargetU - startU
        val dy = smokeTargetV - startV
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
        smokeAimDirX = dx / len
        smokeAimDirY = dy / len
    }

    private fun advanceContinuousSmokeEmitter(dt: Float) {
        val prevSeg = ((((smokePerimeterPos % 4f) + 4f) % 4f).toInt()).coerceIn(0, 3)
        smokeWanderRetargetTimer -= dt
        if (smokeWanderRetargetTimer <= 0f) {
            smokeWanderRetargetTimer = 2.2f + smokeRng.nextFloat() * 2.6f
            smokeTargetSpeed = 0.16f + smokeRng.nextFloat() * 0.11f
            if (smokeRng.nextFloat() < 0.26f) {
                smokePerimeterDir = -smokePerimeterDir
            }
            smokeGoalTargetU = 0.24f + smokeRng.nextFloat() * 0.52f
            smokeGoalTargetV = 0.18f + smokeRng.nextFloat() * 0.40f
            smokeEntranceSpread = 0.13f + smokeRng.nextFloat() * 0.04f
        }
        val blend = (dt * 0.9f).coerceIn(0f, 1f)
        smokePerimeterSpeed += (smokeTargetSpeed - smokePerimeterSpeed) * blend
        smokeTargetU += (smokeGoalTargetU - smokeTargetU) * (dt * 0.55f).coerceIn(0f, 1f)
        smokeTargetV += (smokeGoalTargetV - smokeTargetV) * (dt * 0.55f).coerceIn(0f, 1f)

        val wobble = sin(simTimeSec * 0.45f) * 0.035f
        smokePerimeterPos = (((smokePerimeterPos + (smokePerimeterSpeed + wobble) * smokePerimeterDir * dt) % 4f) + 4f) % 4f
        val nextSeg = smokePerimeterPos.toInt().coerceIn(0, 3)
        if (nextSeg != prevSeg) {
            smokeCycleCount++
        }
        updateSmokeEmitterDerivedState()
    }

    fun clear() {
        velX.fill(0f)
        velX0.fill(0f)
        velY.fill(0f)
        velY0.fill(0f)
        curl.fill(0f)
        div.fill(0f)
        pressure.fill(0f)
        pressureTmp.fill(0f)
        primaryField.fill(0f)
        primaryField0.fill(0f)
        secondaryField.fill(0f)
        secondaryField0.fill(0f)
        auxFieldA.fill(0f)
        auxFieldA0.fill(0f)
        auxFieldB.fill(0f)
        auxFieldB0.fill(0f)
    }

    fun seedInitialSmoke(
        sideOutflowOnly: Boolean = false,
        artUMin: Float = 0.20f,
        artUMax: Float = 0.80f
    ) {
        if (sideOutflowOnly) {
            val leftEdge = artUMin.coerceIn(0.06f, 0.45f)
            val rightEdge = artUMax.coerceIn(0.55f, 0.94f)
            val bandHalf = 0.08f
            for (y in 0 until height) {
                val ny = y / (height - 1f)
                val row = y * width
                for (x in 0 until width) {
                    val nx = x / (width - 1f)
                    val w1 = 0.5f + 0.5f * sin(nx * 7.5f + ny * 4.2f)
                    val w2 = 0.5f + 0.5f * sin(nx * 13.0f - ny * 9.1f)
                    val leftCenter = (leftEdge - 0.04f).coerceAtLeast(0.04f)
                    val rightCenter = (rightEdge + 0.04f).coerceAtMost(0.96f)
                    val leftBand = if (nx in (leftCenter - bandHalf)..(leftEdge + 0.02f)) {
                        1f - abs(nx - leftCenter) / (bandHalf + 0.02f)
                    } else 0f
                    val rightBand = if (nx in (rightEdge - 0.02f)..(rightCenter + bandHalf)) {
                        1f - abs(nx - rightCenter) / (bandHalf + 0.02f)
                    } else 0f
                    val vertFade = (1f - abs(ny * 2f - 1f) * 0.35f).coerceIn(0.2f, 1f)
                    val band = max(leftBand, rightBand).coerceIn(0f, 1f) * vertFade
                    val d = band * (0.48f + w1 * 0.24f + w2 * 0.14f)
                    val idx = row + x
                    primaryField[idx] = d
                    secondaryField[idx] = d * 0.55f
                    if (nx < leftEdge + 0.04f) velX[idx] = -4.5f * band
                    else if (nx > rightEdge - 0.04f) velX[idx] = 4.5f * band
                }
            }
        } else {
            // Start with an incoming mist plume already entering from the continuous perimeter emitter
            initContinuousSmokeEmitter()
            val (startU, startV) = getSmokeEmitterUv()
            for (y in 1 until height - 1) {
                val ny = y / (height - 1f)
                val row = y * width
                for (x in 1 until width - 1) {
                    val nx = x / (width - 1f)
                    val dx = nx - startU
                    val dy = ny - startV
                    val dist = sqrt(dx * dx + dy * dy)
                    if (dist < 0.24f) {
                        val falloff = (1f - dist / 0.24f).coerceIn(0f, 1f)
                        val billow = 0.72f + 0.28f * sin(nx * 19f + ny * 14f)
                        val d = falloff * falloff * 0.92f * billow
                        val idx = row + x
                        primaryField[idx] = d
                        secondaryField[idx] = d * 0.6f
                        velX[idx] = smokeAimDirX * 1.6f * falloff
                        velY[idx] = smokeAimDirY * 1.6f * falloff
                    }
                }
            }
        }
    }

    /**
     * Beat/drum triggers are intentionally ignored for Fire & Smoke per tilt-only / slow-burn behavior.
     */
    fun triggerKick(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without beat reactivity.
    }

    fun triggerSnare(
        mode: FluidSolverMode,
        strength: Float,
        intensity: Float = 1.0f,
        sideOutflowOnly: Boolean = false
    ) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without snare reactivity.
    }

    fun triggerHatWisp(mode: FluidSolverMode, strength: Float) {
        // Intentional no-op: Smoke is tilt-only and Fire is slow-burning without hi-hat reactivity.
    }

    fun step(dtSec: Float, params: FireSmokeParams) {
        if (params.mode != activeMode ||
            params.sideOutflowOnly != activeSideOutflow ||
            (params.mode == FluidSolverMode.FIRE && params.fireOrigin != activeFireOrigin)
        ) {
            clear()
            activeMode = params.mode
            activeSideOutflow = params.sideOutflowOnly
            activeFireOrigin = params.fireOrigin
            if (activeMode == FluidSolverMode.SMOKE) {
                seedInitialSmoke(
                    sideOutflowOnly = params.sideOutflowOnly,
                    artUMin = params.artRectUMin,
                    artUMax = params.artRectUMax
                )
            }
        }

        val dt = dtSec.coerceIn(0.005f, 0.03f)
        simTimeSec += dt

        val amount = params.amount.coerceIn(0.10f, 1.5f)
        val weight = params.weight.coerceIn(0.2f, 2.5f)
        val thickness = params.thickness.coerceIn(0.2f, 2.0f)
        val refill = params.refillSpeed.coerceIn(0f, 3.0f)

        if (params.mode == FluidSolverMode.FIRE) {
            injectFireSources(
                dt = dt,
                amount = amount,
                refill = refill,
                fireOrigin = params.fireOrigin,
                artUMin = params.artRectUMin,
                artVMin = params.artRectVMin,
                artUMax = params.artRectUMax,
                artVMax = params.artRectVMax
            )
            // Steady upward buoyancy slightly influenced by tilt gravity, calm slow-burning curl
            val buoyDirX = -params.gravityX * 0.55f
            val buoyDirY = (-params.gravityY).coerceIn(0.35f, 1.25f)
            applyFireBuoyancy(
                buoyDirX = buoyDirX,
                buoyDirY = buoyDirY,
                buoyancyStrength = 21f * weight,
                dt = dt
            )
            applyVorticityConfinement(strength = (4.2f / thickness.coerceAtLeast(0.55f)).coerceIn(2.0f, 8.5f), dt = dt)
        } else {
            if (params.sideOutflowOnly) {
                injectSideSmokeSources(
                    dt = dt,
                    amount = amount,
                    refill = refill,
                    artUMin = params.artRectUMin,
                    artUMax = params.artRectUMax
                )
                applyHeavyGasTiltForces(
                    tiltVelX = params.tiltVelX,
                    tiltVelY = params.tiltVelY,
                    gx = params.gravityX,
                    gy = params.gravityY,
                    weight = weight,
                    dt = dt
                )
            } else {
                rebuildObstacleMapIfNeeded(
                    params.artRectUMin,
                    params.artRectVMin,
                    params.artRectUMax,
                    params.artRectVMax
                )
                advanceContinuousSmokeEmitter(dt)
                injectRandomEntranceSmoke(dt, amount, refill, weight)
                applySmokeCrossFlowAndObstacleMorph(
                    tiltVelX = params.tiltVelX,
                    tiltVelY = params.tiltVelY,
                    gx = params.gravityX,
                    gy = params.gravityY,
                    weight = weight,
                    thickness = thickness,
                    dt = dt
                )
            }
            applyVorticityConfinement(strength = (4.6f / thickness.coerceAtLeast(0.45f)).coerceIn(2.0f, 9.5f), dt = dt)
        }

        // Viscous damping controlled by thickness (heavy gas retains sluggish inertia)
        val velDamp = if (params.mode == FluidSolverMode.SMOKE) {
            if (params.sideOutflowOnly) {
                (1f - (0.022f * thickness)).coerceIn(0.90f, 0.992f)
            } else {
                // Heavier viscous inertia so mist drifts lazily and feels dense
                (1f - (1.85f * thickness) * dt).coerceIn(0.84f, 0.985f)
            }
        } else {
            (1f - (0.014f * thickness)).coerceIn(0.92f, 0.996f)
        }
        val clampSmokeVel = params.mode == FluidSolverMode.SMOKE && !params.sideOutflowOnly
        val maxVelSq = 1.40f * 1.40f
        for (i in 0 until size) {
            var vx = velX[i] * velDamp
            var vy = velY[i] * velDamp
            if (clampSmokeVel) {
                val spdSq = vx * vx + vy * vy
                if (spdSq > maxVelSq) {
                    val s = 1.40f / sqrt(spdSq)
                    vx *= s
                    vy *= s
                }
            }
            velX[i] = vx
            velY[i] = vy
        }

        val openBordersForSmoke = params.mode == FluidSolverMode.SMOKE && !params.sideOutflowOnly
        val projIter1 = if (params.mode == FluidSolverMode.SMOKE) 6 else 10
        val projIter2 = if (params.mode == FluidSolverMode.SMOKE) 4 else 8
        projectVelocity(iterations = projIter1, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)
        advectVelocities(dt, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)
        projectVelocity(iterations = projIter2, keepClosedVertical = params.mode == FluidSolverMode.SMOKE && !openBordersForSmoke)

        // Scalar advection + natural cooling / dissipation
        val primaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * (1.15f + 0.30f / amount.coerceAtLeast(0.25f))).coerceIn(0.84f, 0.99f)
        } else if (params.sideOutflowOnly) {
            (1f - dt * 0.16f).coerceIn(0.97f, 0.999f)
        } else {
            // Plumes linger longer so heavy smoke can drift down and pool at the bottom
            val decayRate = if (width > height) 0.13f else 0.19f
            (1f - dt * decayRate).coerceIn(0.96f, 0.999f)
        }
        val secondaryDecay = if (params.mode == FluidSolverMode.FIRE) {
            (1f - dt * 1.28f).coerceIn(0.82f, 0.985f)
        } else {
            (1f - dt * 0.34f).coerceIn(0.94f, 0.998f)
        }

        advectScalar(primaryField, primaryField0, dt, primaryDecay)
        swapPrimary()
        advectScalar(secondaryField, secondaryField0, dt, secondaryDecay)
        swapSecondary()
        // Skip unused auxA/auxB fields in SMOKE mode for nearly 2x faster advection on phones
        if (params.mode != FluidSolverMode.SMOKE) {
            val auxADecay = (1f - dt * 1.8f).coerceIn(0.78f, 0.98f)
            val auxBDecay = (1f - dt * 1.8f).coerceIn(0.78f, 0.98f)
            advectScalar(auxFieldA, auxFieldA0, dt, auxADecay)
            swapAuxA()
            advectScalar(auxFieldB, auxFieldB0, dt, auxBDecay)
            swapAuxB()
        }

        if (params.mode == FluidSolverMode.SMOKE) {
            if (params.sideOutflowOnly) {
                maskInteriorCenterForSideOutflow(params.artRectUMin, params.artRectUMax)
            } else {
                fadeSmokeAtOuterExitMargins(dt)
            }
        }
    }

    private fun maskInteriorCenterForSideOutflow(
        artUMin: Float = 0.20f,
        artUMax: Float = 0.80f
    ) {
        val leftEdge = artUMin.coerceIn(0.06f, 0.45f)
        val rightEdge = artUMax.coerceIn(0.55f, 0.94f)
        val feather = min(0.08f, (rightEdge - leftEdge) * 0.25f).coerceAtLeast(0.02f)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val nx = x / (width - 1f)
                val centerKeep = when {
                    nx <= leftEdge || nx >= rightEdge -> 1f
                    nx < leftEdge + feather -> 1f - (nx - leftEdge) / feather
                    nx > rightEdge - feather -> (nx - (rightEdge - feather)) / feather
                    else -> 0f
                }.coerceIn(0f, 1f)
                val idx = row + x
                primaryField[idx] *= centerKeep
                secondaryField[idx] *= centerKeep
                auxFieldA[idx] *= centerKeep
            }
        }
    }

    /**
     * Slow-burning border fire originating from artwork Sides and/or Top edge rising upward.
     * In portrait, artwork sits at u in [0.076..0.924], v in [0.00..0.781].
     * In landscape, flames anchor directly to the uncropped centered artwork rect inside the full-screen quad.
     */
    private fun injectFireSources(
        dt: Float,
        amount: Float,
        refill: Float,
        fireOrigin: FireOrigin,
        artUMin: Float = 0.08f,
        artVMin: Float = 0.06f,
        artUMax: Float = 0.92f,
        artVMax: Float = 0.78f
    ) {
        val emission = (0.35f + amount * 0.75f) * (0.30f + refill * 0.70f)
        val injectTop = fireOrigin == FireOrigin.TOP || fireOrigin == FireOrigin.SIDES_AND_TOP
        val injectSides = fireOrigin == FireOrigin.SIDES || fireOrigin == FireOrigin.SIDES_AND_TOP
        val isLandscape = width > height

        val topCenterV = if (isLandscape) artVMax.coerceIn(0.45f, 0.92f) else 0.77f
        val topHalfBandV = if (isLandscape) 0.045f else 0.04f
        val sideBottomV = if (isLandscape) artVMin.coerceIn(0.04f, 0.45f) else 0.06f
        val sideTopV = if (isLandscape) artVMax.coerceIn(sideBottomV + 0.12f, 0.94f) else 0.78f
        val leftCenterU = if (isLandscape) artUMin.coerceIn(0.05f, 0.46f) else 0.082f
        val rightCenterU = if (isLandscape) artUMax.coerceIn(0.54f, 0.95f) else 0.918f
        val sideHalfBandU = if (isLandscape) 0.025f else 0.03f
        val sideBandDenom = if (isLandscape) 0.030f else 0.036f
        val topUStart = if (isLandscape) leftCenterU else 0.08f
        val topUEnd = if (isLandscape) rightCenterU else 0.92f
        val topMidU = (topUStart + topUEnd) * 0.5f
        val topHalfSpanU = ((topUEnd - topUStart) * 0.5f).coerceAtLeast(0.08f)

        if (injectTop) {
            val yStart = (height * (topCenterV - topHalfBandV)).toInt().coerceIn(2, height - 4)
            val yEnd = (height * (topCenterV + topHalfBandV)).toInt().coerceIn(yStart, height - 3)
            val xStart = (width * topUStart).toInt().coerceIn(2, width - 3)
            val xEnd = (width * topUEnd).toInt().coerceIn(xStart, width - 3)
            for (y in yStart..yEnd) {
                val yMid = (yStart + yEnd) * 0.5f
                val bandW = (1f - abs(y - yMid) / max(1f, (yEnd - yStart) * 0.6f)).coerceIn(0.2f, 1f)
                val row = y * width
                for (x in xStart..xEnd) {
                    val nx = (x / (width - 1f) - topMidU) / topHalfSpanU
                    val edgeTaper = (1f - abs(nx) * 0.25f).coerceIn(0.35f, 1f)
                    val slowFlame = 0.50f +
                        0.30f * sin(x * 0.34f + simTimeSec * 2.6f) +
                        0.20f * sin(x * 0.71f - simTimeSec * 4.1f)
                    val inj = emission * bandW * edgeTaper * slowFlame * dt * 4.2f
                    val idx = row + x
                    primaryField[idx] = min(1.7f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.8f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.5f + 8.0f * slowFlame) * emission * dt * bandW
                    velX[idx] += sin(x * 0.25f + simTimeSec * 1.9f) * 2.6f * dt
                }
            }
        }

        if (injectSides) {
            val yMin = (height * sideBottomV).toInt().coerceIn(2, height - 4)
            val yMax = (height * sideTopV).toInt().coerceIn(yMin, height - 3)
            val leftStart = (width * (leftCenterU - sideHalfBandU)).toInt().coerceIn(2, width - 4)
            val leftEnd = (width * (leftCenterU + sideHalfBandU)).toInt().coerceIn(leftStart, width - 4)
            val rightStart = (width * (rightCenterU - sideHalfBandU)).toInt().coerceIn(2, width - 4)
            val rightEnd = (width * (rightCenterU + sideHalfBandU)).toInt().coerceIn(rightStart, width - 4)
            val sideSpreadPush = if (isLandscape) 1.6f else 1.0f

            for (y in yMin..yMax) {
                val ny = (y - yMin) / max(1f, (yMax - yMin).toFloat())
                val vertEnv = (0.35f + 0.65f * sin(ny * Math.PI.toFloat())).coerceIn(0.25f, 1f)
                val slowFlickerL = 0.52f + 0.28f * sin(ny * 10.5f - simTimeSec * 2.9f) +
                    0.20f * sin(ny * 21.0f + simTimeSec * 4.3f)
                val slowFlickerR = 0.52f + 0.28f * sin(ny * 11.2f - simTimeSec * 3.1f + 1.4f) +
                    0.20f * sin(ny * 19.0f - simTimeSec * 3.8f)
                val row = y * width

                for (x in leftStart..leftEnd) {
                    val band = (1f - abs((x / (width - 1f)) - leftCenterU) / sideBandDenom).coerceIn(0.15f, 1f)
                    val inj = emission * band * vertEnv * slowFlickerL * dt * 4.4f
                    val idx = row + x
                    primaryField[idx] = min(1.75f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.85f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.0f + 7.5f * slowFlickerL) * emission * dt * band
                    velX[idx] -= (2.4f + 2.2f * slowFlickerL) * sideSpreadPush * emission * dt * band
                }

                for (x in rightStart..rightEnd) {
                    val band = (1f - abs((x / (width - 1f)) - rightCenterU) / sideBandDenom).coerceIn(0.15f, 1f)
                    val inj = emission * band * vertEnv * slowFlickerR * dt * 4.4f
                    val idx = row + x
                    primaryField[idx] = min(1.75f, primaryField[idx] + inj)
                    secondaryField[idx] = min(1.85f, secondaryField[idx] + inj * 1.05f)
                    velY[idx] += (8.0f + 7.5f * slowFlickerR) * emission * dt * band
                    velX[idx] += (2.4f + 2.2f * slowFlickerR) * sideSpreadPush * emission * dt * band
                }
            }
        }
    }

    private fun injectRandomEntranceSmoke(dt: Float, amount: Float, refill: Float, weight: Float) {
        if (refill <= 0.005f) return
        // Continuous breathing plume as the emitter glides smoothly around all 4 edges
        val pulseEnv = (0.76f + 0.24f * sin(simTimeSec * 1.15f)).coerceIn(0.45f, 1f)

        val (startU, startV) = getSmokeEmitterUv()
        val perpX = -smokeAimDirY
        val perpY = smokeAimDirX
        val sway = sin(simTimeSec * 2.1f) * 0.022f
        val emitterU = (startU + perpX * sway).coerceIn(0.04f, 0.96f)
        val emitterV = (startV + perpY * sway).coerceIn(0.04f, 0.96f)

        val spread = smokeEntranceSpread
        val minX = ((emitterU - spread) * (width - 1)).toInt().coerceIn(2, width - 3)
        val maxX = ((emitterU + spread) * (width - 1)).toInt().coerceIn(minX, width - 3)
        val minY = ((emitterV - spread) * (height - 1)).toInt().coerceIn(2, height - 3)
        val maxY = ((emitterV + spread) * (height - 1)).toInt().coerceIn(minY, height - 3)

        val cap = (1.05f + 0.55f * amount).coerceIn(0.55f, 1.90f)
        val emitRate = (1.85f + amount * 1.65f) * (0.45f + refill * 0.55f) * pulseEnv * dt * 2.15f
        val jetSpeed = (1.50f + 0.70f * weight) * pulseEnv

        for (y in minY..maxY) {
            val v = y / (height - 1f)
            val dy = v - emitterV
            val row = y * width
            for (x in minX..maxX) {
                val u = x / (width - 1f)
                val dx = u - emitterU
                val dist = sqrt(dx * dx + dy * dy)
                if (dist >= spread) continue
                val falloff = (1f - dist / spread).coerceIn(0f, 1f)
                val billow = 0.70f + 0.30f * sin(simTimeSec * 2.2f + dist * 30f + (x + y) * 0.22f)
                val w = falloff * falloff * billow
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitRate * w)
                }
                secondaryField[idx] = min(1.35f, secondaryField[idx] + emitRate * 0.62f * w)
                val fan = cos(dist * 14f) * 0.24f
                velX[idx] += (smokeAimDirX * jetSpeed + perpX * sin(simTimeSec * 1.5f + y * 0.14f) * 0.65f + perpX * fan) * falloff * dt
                velY[idx] += (smokeAimDirY * jetSpeed + perpY * sin(simTimeSec * 1.3f + x * 0.14f) * 0.65f + perpY * fan) * falloff * dt
            }
        }
    }

    private fun currentBottomPoolWave(): Float {
        // Gentle ~26s heavy-gas wave: smoke drifts freely sometimes and settles/gathers at bottom other times
        val raw = 0.5f + 0.5f * sin(simTimeSec * 0.24f - 0.8f)
        return (raw * raw * (3f - 2f * raw)).coerceIn(0f, 1f)
    }

    private fun applySmokeCrossFlowAndObstacleMorph(
        tiltVelX: Float,
        tiltVelY: Float,
        gx: Float,
        gy: Float,
        weight: Float,
        thickness: Float,
        dt: Float
    ) {
        val swipePushX = tiltVelX * 7.5f
        val swipePushY = -tiltVelY * 7.5f
        val ambientDrift = 0.52f + 0.25f * weight
        val poolWave = currentBottomPoolWave()
        val baseGravityY = -0.68f * weight
        val poolingGravityY = -1.65f * weight * poolWave
        val invH = 1f / (height - 1f)

        for (y in 1 until height - 1) {
            val v = y * invH
            val ny = v * 2f - 1f
            val row = y * width
            val nearFloor = (1f - v / 0.24f).coerceIn(0f, 1f)
            for (x in 1 until width - 1) {
                val nx = x / (width - 1f) * 2f - 1f
                val idx = row + x
                val d = primaryField[idx]
                if (d <= 0.008f && abs(velX[idx]) < 0.03f && abs(velY[idx]) < 0.03f) continue

                val swirlX = sin(ny * 4.4f + simTimeSec * 0.58f) * 0.52f
                val swirlY = cos(nx * 4.6f - simTimeSec * 0.50f) * 0.45f
                val sinkMass = 0.35f + d.coerceIn(0f, 1.3f) * 0.95f

                // Slow directional drift + heavier mass-coupled sinking toward bottom (v = 0)
                var vx = velX[idx] + (smokeAimDirX * ambientDrift + gx * 2.6f * weight * sinkMass + swipePushX + swirlX) * dt
                var vy = velY[idx] + (
                    smokeAimDirY * ambientDrift * (1f - 0.55f * poolWave) +
                        (gy * 2.6f * weight + baseGravityY + poolingGravityY) * sinkMass +
                        swipePushY +
                        swirlY
                    ) * dt

                // Soft bottom cushion: arrest downward fall and spread heavy fog laterally along floor
                if (nearFloor > 0f && poolWave > 0.20f) {
                    if (vy < 0f) {
                        vy *= (1f - nearFloor * poolWave * 0.85f * dt * 12f).coerceIn(0.25f, 1f)
                    }
                    val spreadSign = if (nx >= 0f) 1f else -1f
                    vx += spreadSign * (0.28f + 0.42f * d.coerceIn(0f, 1f)) * nearFloor * poolWave * dt
                    vy += nearFloor * nearFloor * 0.42f * poolWave * dt
                }

                // Deflect tangentially & curl around artwork contours and live lyric word boxes
                val artEdge = obsEdge[idx]
                val txtEdge = if (hasLyricObstacles) lyricEdge[idx] else 0f
                val useLyric = txtEdge >= artEdge
                val edge = if (useLyric) txtEdge else artEdge
                if (edge > 0.04f) {
                    val ox = if (useLyric) lyricGradX[idx] else obsGradX[idx]
                    val oy = if (useLyric) lyricGradY[idx] else obsGradY[idx]
                    val vDotN = vx * ox + vy * oy
                    if (vDotN > 0f) {
                        val deflectStrength = if (useLyric) 0.70f + 0.26f * edge else 0.58f + 0.34f * edge
                        val deflect = deflectStrength.coerceIn(0f, 0.96f)
                        vx -= ox * vDotN * deflect
                        vy -= oy * vDotN * deflect
                        val speed = sqrt(vx * vx + vy * vy).coerceAtLeast(0.35f)
                        val tangSign = if (vx * (-oy) + vy * ox >= 0f) 1f else -1f
                        val curlGain = if (useLyric) 1.55f else 1.15f
                        val curlBoost = (speed * 0.65f + curlGain) * edge * dt * (1.15f / thickness.coerceAtLeast(0.5f))
                        vx += -oy * tangSign * curlBoost
                        vy += ox * tangSign * curlBoost
                    }
                    val flutter = sin(nx * 12f + ny * 10f + simTimeSec * 1.9f) * edge * (if (useLyric) 1.15f else 0.85f) * dt
                    vx += -oy * flutter
                    vy += ox * flutter
                }

                velX[idx] = vx
                velY[idx] = vy
            }
        }
    }

    private fun fadeSmokeAtOuterExitMargins(dt: Float) {
        val fadeRate = (1f - dt * 1.65f).coerceIn(0.84f, 0.985f)
        val poolWave = currentBottomPoolWave()
        val bottomFadeRate = (1f - dt * (0.28f + (1f - poolWave) * 1.15f)).coerceIn(0.86f, 0.996f)
        val (emitU, emitV) = getSmokeEmitterUv()
        val nearRadSq = (smokeEntranceSpread * 1.85f).let { it * it }
        for (y in 0 until height) {
            val v = y / (height - 1f)
            val edgeY = min(v, 1f - v)
            val isBottomStrip = v < 0.095f
            val rowFade = if (isBottomStrip) bottomFadeRate else fadeRate
            val row = y * width
            for (x in 0 until width) {
                val u = x / (width - 1f)
                val edgeX = min(u, 1f - u)
                val marginDist = min(edgeX, edgeY)
                if (marginDist < 0.065f) {
                    val du = u - emitU
                    val dv = v - emitV
                    if (du * du + dv * dv > nearRadSq) {
                        val idx = row + x
                        primaryField[idx] *= rowFade
                        secondaryField[idx] *= rowFade
                    }
                }
            }
        }
    }

    private fun injectSideSmokeSources(
        dt: Float,
        amount: Float,
        refill: Float,
        artUMin: Float = 0.20f,
        artUMax: Float = 0.80f
    ) {
        val effRefill = max(0.25f, refill)
        val emitStrength = amount * effRefill * dt * 1.8f
        val leftCenter = (artUMin - 0.02f).coerceIn(0.05f, 0.44f)
        val rightCenter = (artUMax + 0.02f).coerceIn(0.56f, 0.95f)
        val leftStart = (width * (leftCenter - 0.04f)).toInt().coerceIn(2, width - 3)
        val leftEnd = (width * (leftCenter + 0.04f)).toInt().coerceIn(leftStart, width - 3)
        val rightStart = (width * (rightCenter - 0.04f)).toInt().coerceIn(2, width - 3)
        val rightEnd = (width * (rightCenter + 0.04f)).toInt().coerceIn(rightStart, width - 3)
        val cap = (0.64f * amount).coerceIn(0.22f, 1.10f)

        for (y in 4 until height - 4) {
            val ny = y / (height - 1f)
            val vertEnv = (1f - abs(ny * 2f - 1f) * 0.30f).coerceIn(0.2f, 1f)
            val wave = 0.60f + 0.40f * sin(ny * 10f + simTimeSec * 1.6f)
            val row = y * width

            for (x in leftStart..leftEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - leftCenter) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(0.95f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] -= 9.5f * w * dt
                velY[idx] -= 1.8f * w * dt // heavy gas gently sinks/curls as it escapes the edge
            }

            for (x in rightStart..rightEnd) {
                val bandFrac = 1f - abs((x / (width - 1f)) - rightCenter) / 0.05f
                val w = bandFrac.coerceIn(0f, 1f) * vertEnv * wave
                val idx = row + x
                if (primaryField[idx] < cap) {
                    primaryField[idx] = min(cap, primaryField[idx] + emitStrength * w)
                }
                secondaryField[idx] = min(0.95f, secondaryField[idx] + emitStrength * 0.38f * w)
                velX[idx] += 9.5f * w * dt
                velY[idx] -= 1.8f * w * dt
            }
        }
    }

    /**
     * Heavy-gas dynamics driven exclusively by gravity/tilting and ambient swirling eddies.
     * Denser gas drifts slowly in the direction of gravity (+gx, +gy) and sloshes lazily on tilt.
     */
    private fun applyHeavyGasTiltForces(
        tiltVelX: Float,
        tiltVelY: Float,
        gx: Float,
        gy: Float,
        weight: Float,
        dt: Float
    ) {
        val speed = sqrt(tiltVelX * tiltVelX + tiltVelY * tiltVelY)
        val swipePushX = tiltVelX * 34f
        val swipePushY = -tiltVelY * 34f
        // Gentle downward settling pull when phone is level so smoke feels like heavy gas
        val heavySettleY = -3.6f * weight

        for (y in 1 until height - 1) {
            val ny = y / (height - 1f) * 2f - 1f
            val row = y * width
            for (x in 1 until width - 1) {
                val nx = x / (width - 1f) * 2f - 1f
                val idx = row + x
                val gasMass = (0.35f + primaryField[idx].coerceIn(0f, 1.2f) * 0.85f)
                // Soft ambient hovering swirl so the heavy gas drifts & floats lazily around
                val swirlX = sin(ny * 4.2f + simTimeSec * 0.9f) * 2.8f
                val swirlY = sin(nx * 4.5f - simTimeSec * 0.75f) * 2.2f

                velX[idx] += (gx * 26f * weight * gasMass + swipePushX + swirlX) * dt
                velY[idx] += ((gy * 22f * weight + heavySettleY) * gasMass + swipePushY + swirlY) * dt
                if (speed > 0.35f) {
                    val radialDist = sqrt(nx * nx + ny * ny).coerceAtLeast(0.08f)
                    val pushFactor = min(1.6f, (speed - 0.35f) * 1.05f)
                    velX[idx] += (nx / radialDist) * pushFactor * 18f * dt
                    velY[idx] += (ny / radialDist) * pushFactor * 18f * dt
                }
            }
        }
    }

    private fun applyFireBuoyancy(
        buoyDirX: Float,
        buoyDirY: Float,
        buoyancyStrength: Float,
        dt: Float
    ) {
        val bx = buoyDirX * 0.75f
        val by = buoyDirY.coerceIn(0.35f, 1.35f)
        for (i in 0 until size) {
            val lift = secondaryField[i].coerceIn(0f, 2f)
            if (lift > 0.002f) {
                velX[i] += bx * lift * buoyancyStrength * dt
                velY[i] += by * lift * buoyancyStrength * dt
            }
        }
    }

    private fun applyVorticityConfinement(strength: Float, dt: Float) {
        val invTwo = 0.5f
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val dVyDx = (velY[idx + 1] - velY[idx - 1]) * invTwo
                val dVxDy = (velX[idx + width] - velX[idx - width]) * invTwo
                curl[idx] = dVyDx - dVxDy
            }
        }

        for (y in 2 until height - 2) {
            val row = y * width
            for (x in 2 until width - 2) {
                val idx = row + x
                val dwDx = (abs(curl[idx + 1]) - abs(curl[idx - 1])) * invTwo
                val dwDy = (abs(curl[idx + width]) - abs(curl[idx - width])) * invTwo
                val len = sqrt(dwDx * dwDx + dwDy * dwDy).coerceAtLeast(1e-5f)
                val nx = dwDx / len
                val ny = dwDy / len
                val c = curl[idx]
                velX[idx] += (ny * c * strength) * dt
                velY[idx] += (-nx * c * strength) * dt
            }
        }
    }

    private fun projectVelocity(iterations: Int, keepClosedVertical: Boolean = false) {
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                div[idx] = -0.5f * (
                    velX[idx + 1] - velX[idx - 1] +
                        velY[idx + width] - velY[idx - width]
                    )
                pressure[idx] = 0f
            }
        }

        repeat(iterations) {
            for (y in 1 until height - 1) {
                val row = y * width
                for (x in 1 until width - 1) {
                    val idx = row + x
                    pressureTmp[idx] = (
                        div[idx] +
                            pressure[idx - 1] + pressure[idx + 1] +
                            pressure[idx - width] + pressure[idx + width]
                        ) * 0.25f
                }
            }
            for (y in 1 until height - 1) {
                val row = y * width
                System.arraycopy(pressureTmp, row + 1, pressure, row + 1, width - 2)
            }
        }

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                velX[idx] -= 0.5f * (pressure[idx + 1] - pressure[idx - 1])
                velY[idx] -= 0.5f * (pressure[idx + width] - pressure[idx - width])
            }
        }
        enforceBoundaryConditions(keepClosedVertical)
    }

    private fun advectVelocities(dt: Float, keepClosedVertical: Boolean = false) {
        val dtX = dt * width * 0.42f
        val dtY = dt * height * 0.42f
        val maxX = width - 1.5f
        val maxY = height - 1.5f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val px = (x - dtX * velX[idx]).coerceIn(0.5f, maxX)
                val py = (y - dtY * velY[idx]).coerceIn(0.5f, maxY)
                velX0[idx] = sampleBilinear(velX, px, py)
                velY0[idx] = sampleBilinear(velY, px, py)
            }
        }
        val tx = velX; velX = velX0; velX0 = tx
        val ty = velY; velY = velY0; velY0 = ty
        enforceBoundaryConditions(keepClosedVertical)
    }

    private fun advectScalar(src: FloatArray, dst: FloatArray, dt: Float, decay: Float) {
        val dtX = dt * width * 0.42f
        val dtY = dt * height * 0.42f
        val maxX = width - 1.5f
        val maxY = height - 1.5f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val px = (x - dtX * velX[idx]).coerceIn(0.5f, maxX)
                val py = (y - dtY * velY[idx]).coerceIn(0.5f, maxY)
                dst[idx] = (sampleBilinear(src, px, py) * decay).coerceIn(0f, 2.6f)
            }
        }
        // Clear outer 1-cell border so flames/smoke cleanly fade at perimeter
        for (x in 0 until width) {
            dst[x] = 0f
            dst[(height - 1) * width + x] = 0f
        }
        for (y in 0 until height) {
            dst[y * width] = 0f
            dst[y * width + width - 1] = 0f
        }
    }

    private fun enforceBoundaryConditions(keepClosedVertical: Boolean = false) {
        for (x in 0 until width) {
            velX[x] = velX[x + width] * 0.35f
            velY[x] = if (keepClosedVertical) -velY[x + width] * 0.25f else 0f
            val topIdx = (height - 1) * width + x
            velX[topIdx] = velX[topIdx - width] * 0.5f
            velY[topIdx] = if (keepClosedVertical) -velY[topIdx - width] * 0.25f else max(0f, velY[topIdx - width])
        }
        for (y in 0 until height) {
            val left = y * width
            val right = left + width - 1
            velX[left] = -velX[left + 1] * 0.25f
            velX[right] = -velX[right - 1] * 0.25f
            velY[left] = velY[left + 1] * 0.8f
            velY[right] = velY[right - 1] * 0.8f
        }
    }

    private fun sampleBilinear(field: FloatArray, x: Float, y: Float): Float {
        val x0 = x.toInt().coerceIn(0, width - 2)
        val y0 = y.toInt().coerceIn(0, height - 2)
        val tx = x - x0
        val ty = y - y0
        val row0 = y0 * width
        val row1 = row0 + width
        val a = field[row0 + x0]
        val b = field[row0 + x0 + 1]
        val c = field[row1 + x0]
        val d = field[row1 + x0 + 1]
        val top = a + (b - a) * tx
        val bot = c + (d - c) * tx
        return top + (bot - top) * ty
    }

    /**
     * Packs solver state into RGBA8 texture bytes:
     * - R: density / temperature (0..255)
     * - G: heat / illumination wisp (0..255)
     * - B: redShift (Kick deep red) in Fire / curl vorticity in Smoke
     * - A: blueShift (Snare blue flame) in Fire / secondary fade in Smoke
     * Note: row 0 (bottom) maps to GL texture row 0 cleanly so UV y=0 is the bottom edge.
     */
    fun packRgbaBytes(outBuffer: ByteBuffer, mode: FluidSolverMode) {
        outBuffer.position(0)
        for (i in 0 until size) {
            val r = if (mode == FluidSolverMode.FIRE) {
                (secondaryField[i] * 145f).toInt().coerceIn(0, 255)
            } else {
                (primaryField[i] * 210f).toInt().coerceIn(0, 255)
            }
            val g = if (mode == FluidSolverMode.FIRE) {
                (primaryField[i] * 145f).toInt().coerceIn(0, 255)
            } else {
                (auxFieldA[i] * 215f).toInt().coerceIn(0, 255)
            }
            val b = if (mode == FluidSolverMode.FIRE) {
                (auxFieldA[i] * 220f).toInt().coerceIn(0, 255)
            } else {
                (min(1f, abs(curl[i]) * 0.25f) * 255f).toInt().coerceIn(0, 255)
            }
            val a = if (mode == FluidSolverMode.FIRE) {
                (auxFieldB[i] * 220f).toInt().coerceIn(0, 255)
            } else {
                (secondaryField[i] * 210f).toInt().coerceIn(0, 255)
            }
            outBuffer.put(r.toByte())
            outBuffer.put(g.toByte())
            outBuffer.put(b.toByte())
            outBuffer.put(a.toByte())
        }
        outBuffer.position(0)
    }

    /**
     * Packs smoke into two ARGB_8888 pixel arrays flipped top-down for Android Bitmap display:
     * - [backPixels]: dense primary smoke body behind lyric text (with subtle contour edge highlights)
     * - [frontPixels]: wispy translucent foreground curl veil passing in front of lyric text
     */
    fun packDualLayerArgb(backPixels: IntArray, frontPixels: IntArray, opacity: Float = 0.80f) {
        val op = opacity.coerceIn(0f, 1f)
        for (y in 0 until height) {
            val srcRow = (height - 1 - y) * width
            val dstRow = y * width
            for (x in 0 until width) {
                val srcIdx = srcRow + x
                val dstIdx = dstRow + x
                val d = primaryField[srcIdx].coerceIn(0f, 1.5f)
                val sec = secondaryField[srcIdx].coerceIn(0f, 1.4f)
                if (d <= 0.015f && sec <= 0.02f) {
                    backPixels[dstIdx] = 0
                    frontPixels[dstIdx] = 0
                    continue
                }
                val curlAmt = min(1f, abs(curl[srcIdx]) * 0.22f)
                val edgeHit = if (hasLyricObstacles) max(obsEdge[srcIdx], lyricEdge[srcIdx]) else obsEdge[srcIdx]

                // Back body: cool misty grey-white plume, soft contrast near obstacles
                val backNorm = ((d * 1.15f + sec * 0.28f) * (1f + edgeHit * 0.22f)).coerceIn(0f, 1f)
                val backA = (backNorm * 0.65f + sqrt(backNorm) * 0.35f) * op * 205f
                val backAi = backA.toInt().coerceIn(0, 225)
                if (backAi > 2) {
                    val lum = (178f + 60f * backNorm + 18f * curlAmt).toInt().coerceIn(148, 250)
                    val b = (lum + 6).coerceAtMost(255)
                    backPixels[dstIdx] = (backAi shl 24) or (lum shl 16) or (lum shl 8) or b
                } else {
                    backPixels[dstIdx] = 0
                }

                // Front veil: wispy thinner curls passing in front of words while preserving legibility
                val wispMask = ((d - 0.14f) * 1.05f + sec * 0.38f + curlAmt * 0.30f + edgeHit * 0.18f).coerceIn(0f, 1f)
                val frontA = (wispMask * 0.72f + wispMask * wispMask * 0.28f) * op * 92f
                val frontAi = frontA.toInt().coerceIn(0, 105)
                if (frontAi > 2) {
                    val lum = (210f + 36f * wispMask + 10f * curlAmt).toInt().coerceIn(188, 255)
                    val b = (lum + 6).coerceAtMost(255)
                    frontPixels[dstIdx] = (frontAi shl 24) or (lum shl 16) or (lum shl 8) or b
                } else {
                    frontPixels[dstIdx] = 0
                }
            }
        }
    }

    private fun swapPrimary() {
        val t = primaryField; primaryField = primaryField0; primaryField0 = t
    }

    private fun swapSecondary() {
        val t = secondaryField; secondaryField = secondaryField0; secondaryField0 = t
    }

    private fun swapAuxA() {
        val t = auxFieldA; auxFieldA = auxFieldA0; auxFieldA0 = t
    }

    private fun swapAuxB() {
        val t = auxFieldB; auxFieldB = auxFieldB0; auxFieldB0 = t
    }

    companion object {
        const val DEFAULT_GRID_WIDTH = 128
        const val DEFAULT_GRID_HEIGHT = 256
        const val SMOKE_ENTRANCE_INTERVAL_SEC = 4.0f
    }
}

/**
 * Dedicated background CPU worker thread for the 128x256 Stable Fluids Fire & Smoke solver.
 */
internal class DepthFireSmokeWorker(
    val width: Int = StableFluidSolver2D.DEFAULT_GRID_WIDTH,
    val height: Int = StableFluidSolver2D.DEFAULT_GRID_HEIGHT
) {
    private val solver = StableFluidSolver2D(width = width, height = height)
    private val stepper = FixedTimestepStepper(1f / 45f, maxSubStepsPerTick = 2)

    private val paramsLock = ReentrantLock()
    private val wakeCondition = paramsLock.newCondition()

    @Volatile
    private var latestParams = FireSmokeParams()

    @Volatile
    private var paused = true

    @Volatile
    private var running = false

    @Volatile
    private var pendingKick = 0f

    @Volatile
    private var pendingSnare = 0f

    @Volatile
    private var pendingHat = 0f

    @Volatile
    private var pendingObstacleHeights: FloatArray? = null

    @Volatile
    private var pendingObstacleSide = 0

    @Volatile
    private var pendingObstacleVersion = -1L

    private var appliedObstacleVersion = -1L

    private val byteCount = width * height * 4
    private val buffers = arrayOf(
        ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder()),
        ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
    )
    private val snapshotLock = Any()

    @Volatile
    private var frontIdx = 0

    @Volatile
    var snapshotVersion = 0L
        private set

    private var workerThread: Thread? = null

    fun start() {
        if (workerThread != null) return
        running = true
        val thread = Thread({ runLoop() }, "DepthFireSmokeWorker")
        workerThread = thread
        thread.start()
    }

    fun stop() {
        running = false
        paramsLock.withLock {
            paused = false
            wakeCondition.signalAll()
        }
        runCatching { workerThread?.join(400L) }
        workerThread = null
    }

    fun setPaused(isPaused: Boolean) {
        paramsLock.withLock {
            paused = isPaused
            wakeCondition.signalAll()
        }
    }

    fun updateParams(params: FireSmokeParams) {
        latestParams = params
    }

    fun enqueueKick(strength: Float) {
        pendingKick = max(pendingKick, strength)
    }

    fun enqueueSnare(strength: Float) {
        pendingSnare = max(pendingSnare, strength)
    }

    fun enqueueHat(strength: Float) {
        pendingHat = max(pendingHat, strength)
    }

    fun submitObstacleField(heights: FloatArray, side: Int, version: Long) {
        if (side <= 1 || heights.size < side * side) return
        pendingObstacleHeights = heights
        pendingObstacleSide = side
        pendingObstacleVersion = version
    }

    fun readLatestSnapshot(consumer: (ByteBuffer, Long) -> Unit) {
        synchronized(snapshotLock) {
            val idx = frontIdx
            val buf = buffers[idx]
            buf.position(0)
            consumer(buf, snapshotVersion)
        }
    }

    private fun runLoop() {
        var lastNs = System.nanoTime()
        while (running) {
            paramsLock.withLock {
                while (running && paused) {
                    runCatching { wakeCondition.await() }
                    lastNs = System.nanoTime()
                    stepper.reset()
                }
            }
            if (!running) break

            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastNs = nowNs

            val obsH = pendingObstacleHeights
            val obsVer = pendingObstacleVersion
            if (obsH != null && obsVer != appliedObstacleVersion) {
                solver.setObstacleField(obsH, pendingObstacleSide)
                appliedObstacleVersion = obsVer
            }

            val params = latestParams
            if (params.mode == FluidSolverMode.SMOKE && !params.sideOutflowOnly) {
                solver.setLyricObstacles(LyricObstacleBus.snapshotForActiveStage())
            }
            val kick = pendingKick
            if (kick > 0.01f) {
                pendingKick = 0f
                solver.triggerKick(params.mode, kick, params.intensity, params.sideOutflowOnly)
            }
            val snare = pendingSnare
            if (snare > 0.01f) {
                pendingSnare = 0f
                solver.triggerSnare(params.mode, snare, params.intensity, params.sideOutflowOnly)
            }
            val hat = pendingHat
            if (hat > 0.01f) {
                pendingHat = 0f
                solver.triggerHatWisp(params.mode, hat)
            }

            val stepped = stepper.advance(dtSec) { fixedDt ->
                solver.step(fixedDt, params)
            }
            if (stepped > 0) {
                val backIdx = 1 - frontIdx
                solver.packRgbaBytes(buffers[backIdx], params.mode)
                synchronized(snapshotLock) {
                    frontIdx = backIdx
                    snapshotVersion++
                }
            }

            val elapsedNs = System.nanoTime() - nowNs
            val targetNs = 22_000_000L
            val sleepNs = targetNs - elapsedNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
            }
        }
    }
}
