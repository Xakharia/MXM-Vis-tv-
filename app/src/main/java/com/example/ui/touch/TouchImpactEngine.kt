package com.example.ui.touch

import android.content.Context
import android.provider.Settings
import com.example.model.TouchEffectConfig
import com.example.model.TouchEffectIntensity
import com.example.model.TouchEffectType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Normalized vector segment (relative to touch origin, radius = 1.0f).
 */
data class TouchLineSegment(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val widthRatio: Float,
    val depth: Int,
    val order: Float
)

/**
 * Micro-particle orbiting/drifting outward from the touch coordinate.
 */
data class TouchParticle(
    val angleRad: Float,
    val speedNorm: Float,
    val sizeDp: Float,
    val delay: Float,
    val spinRad: Float,
    val colorMix: Float
)

/**
 * Single active procedural Electric Spark instance.
 * When [isHeld] is true, the spark stays alive, tracks the finger, and grows smoothly
 * up to [TouchEffectConfig.MAX_HOLD_SCALE] (3.0x base size) until released.
 */
data class TouchImpactInstance(
    val id: Long,
    val xPx: Float,
    val yPx: Float,
    val type: TouchEffectType,
    val intensity: TouchEffectIntensity,
    val radiusDp: Float,
    val baseRadiusDp: Float = radiusDp,
    val startNanos: Long,
    val durationNanos: Long,
    val seed: Long,
    val segments: List<TouchLineSegment> = emptyList(),
    val particles: List<TouchParticle> = emptyList(),
    val isDragTrail: Boolean = false,
    val isHeld: Boolean = false,
    val holdStartNanos: Long = startNanos,
    val holdScale: Float = 1.0f,
    val lastArcRefreshNanos: Long = startNanos
)

/**
 * Checks Android's system reduced-motion setting (`ANIMATOR_DURATION_SCALE == 0f`).
 */
fun isDeviceReducedMotionEnabled(context: Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) <= 0.001f
    }.getOrDefault(false)
}

/**
 * Pure-Kotlin procedural geometry generator & lifecycle math for Electric Spark touch impacts.
 */
object TouchImpactEngine {
    const val MAX_ACTIVE_IMPACTS = 12
    const val DRAG_THROTTLE_MS = 95L
    const val DRAG_MIN_DISTANCE_DP = 18f
    const val HOLD_ARC_REFRESH_NANOS = 90_000_000L // ~90 ms crackling arc refresh while held

    /**
     * Smoothly maps hold duration to a spark scale factor in `[1.0f, 3.0f]`.
     * Uses a gentle ease-out ramp so growth feels immediately responsive and settles at 3x.
     */
    fun computeHoldScale(
        heldDurationMs: Long,
        growDurationMs: Long = TouchEffectConfig.HOLD_GROW_DURATION_MS,
        maxScale: Float = TouchEffectConfig.MAX_HOLD_SCALE
    ): Float {
        if (heldDurationMs <= 0L || growDurationMs <= 0L) return 1.0f
        val t = (heldDurationMs.toFloat() / growDurationMs.toFloat()).coerceIn(0f, 1f)
        val eased = 1f - (1f - t).pow(1.65f)
        return (1.0f + (maxScale - 1.0f) * eased).coerceIn(1.0f, maxScale)
    }

    /**
     * Generates a procedural Electric Spark instance centered at ([xPx], [yPx]).
     * Returns null when effects are disabled, set to NONE, or reduced motion is active.
     */
    fun createImpact(
        id: Long,
        xPx: Float,
        yPx: Float,
        config: TouchEffectConfig,
        startNanos: Long,
        reducedMotion: Boolean = false,
        isDragTrail: Boolean = false,
        isHeld: Boolean = false,
        seedOverride: Long? = null
    ): TouchImpactInstance? {
        if (reducedMotion || !config.isActive) return null

        val intensity = config.intensity
        val dragScale = if (isDragTrail) 0.72f else 1.0f
        val baseRadius = config.effectiveRadiusDp * dragScale
        val durationMs = (TouchEffectType.ELECTRIC_SPARK.durationMs / intensity.speedScale *
            if (isDragTrail) 0.75f else 1.0f)
            .toLong()
            .coerceIn(180L, 620L)
        val seed = seedOverride ?: (id * 2654435761L xor xPx.toLong() * 31L xor yPx.toLong() * 17L)
        val rng = Random(seed)

        return buildElectricSpark(
            id = id,
            xPx = xPx,
            yPx = yPx,
            intensity = intensity,
            baseRadiusDp = baseRadius,
            radiusDp = baseRadius,
            startNanos = startNanos,
            durationNanos = durationMs * 1_000_000L,
            seed = seed,
            rng = rng,
            isDragTrail = isDragTrail,
            isHeld = isHeld,
            holdStartNanos = startNanos,
            holdScale = 1.0f,
            lastArcRefreshNanos = startNanos
        )
    }

    /**
     * Updates an actively held spark's position, grown radius (up to 3x), and crackling arcs.
     */
    fun updateHeldSpark(
        existing: TouchImpactInstance,
        xPx: Float,
        yPx: Float,
        nowNanos: Long
    ): TouchImpactInstance {
        val heldMs = ((nowNanos - existing.holdStartNanos).coerceAtLeast(0L)) / 1_000_000L
        val scale = computeHoldScale(heldMs)
        val radius = existing.baseRadiusDp * scale
        val needsArcRefresh = (nowNanos - existing.lastArcRefreshNanos) >= HOLD_ARC_REFRESH_NANOS
        if (!needsArcRefresh) {
            return existing.copy(
                xPx = xPx,
                yPx = yPx,
                radiusDp = radius,
                holdScale = scale
            )
        }
        val nextSeed = existing.seed xor (nowNanos * 1103515245L + 12345L)
        val rng = Random(nextSeed)
        val fresh = buildElectricSpark(
            id = existing.id,
            xPx = xPx,
            yPx = yPx,
            intensity = existing.intensity,
            baseRadiusDp = existing.baseRadiusDp,
            radiusDp = radius,
            startNanos = nowNanos,
            durationNanos = existing.durationNanos,
            seed = nextSeed,
            rng = rng,
            isDragTrail = false,
            isHeld = true,
            holdStartNanos = existing.holdStartNanos,
            holdScale = scale,
            lastArcRefreshNanos = nowNanos
        )
        // Boost arc branch density slightly as spark approaches 3x size
        return fresh
    }

    /**
     * Transitions a held spark into its release fade-out keeping its grown size.
     */
    fun releaseHeldSpark(existing: TouchImpactInstance, nowNanos: Long): TouchImpactInstance {
        val decayDuration = (existing.durationNanos * (0.95f + 0.18f * (existing.holdScale - 1f))).toLong()
            .coerceIn(220_000_000L, 650_000_000L)
        return existing.copy(
            isHeld = false,
            startNanos = nowNanos,
            durationNanos = decayDuration
        )
    }

    /**
     * Computes normalized progress in [0f, 1f], returning > 1f once expired.
     * Held sparks cycle in the sweet-spot energy band (~0.32..0.52) so they stay vivid until released.
     */
    fun progressAt(impact: TouchImpactInstance, nowNanos: Long): Float {
        if (impact.isHeld) {
            val heldSec = ((nowNanos - impact.holdStartNanos).coerceAtLeast(0L)) / 1_000_000_000f
            return 0.36f + 0.10f * sin(heldSec * 14f)
        }
        if (impact.durationNanos <= 0L) return 1f
        return ((nowNanos - impact.startNanos).toFloat() / impact.durationNanos.toFloat()).coerceAtLeast(0f)
    }

    /**
     * Removes expired instances (never pruning actively held sparks) and caps active count.
     */
    fun pruneExpired(
        impacts: List<TouchImpactInstance>,
        nowNanos: Long,
        maxCount: Int = MAX_ACTIVE_IMPACTS
    ): List<TouchImpactInstance> {
        val alive = impacts.filter { it.isHeld || (nowNanos - it.startNanos) < it.durationNanos }
        if (alive.size <= maxCount) return alive
        val held = alive.filter { it.isHeld }
        val nonHeld = alive.filterNot { it.isHeld }
        val keepNonHeld = (maxCount - held.size).coerceAtLeast(0)
        return nonHeld.takeLast(keepNonHeld) + held
    }

    /**
     * Envelope alpha curve tuned for crisp electric spark strike and decay.
     */
    fun envelopeAlpha(progress: Float, type: TouchEffectType, seed: Long): Float {
        val p = progress.coerceIn(0f, 1f)
        return when (type) {
            TouchEffectType.ELECTRIC_SPARK -> {
                val attack = (p / 0.08f).coerceIn(0f, 1f)
                val decay = (1f - p) * (1f - p * 0.55f)
                val phase = (seed and 0xFF).toFloat() * 0.13f
                val flicker = if (p in 0.10f..0.72f) {
                    0.82f + 0.18f * sin(p * 42f + phase)
                } else {
                    1f
                }
                (attack * decay * flicker).coerceIn(0f, 1f)
            }
            TouchEffectType.NONE -> 0f
        }
    }

    private fun buildElectricSpark(
        id: Long,
        xPx: Float,
        yPx: Float,
        intensity: TouchEffectIntensity,
        baseRadiusDp: Float,
        radiusDp: Float,
        startNanos: Long,
        durationNanos: Long,
        seed: Long,
        rng: Random,
        isDragTrail: Boolean,
        isHeld: Boolean,
        holdStartNanos: Long,
        holdScale: Float,
        lastArcRefreshNanos: Long
    ): TouchImpactInstance {
        val growthBonus = ((holdScale - 1f) * 1.5f).toInt().coerceIn(0, 3)
        val branchCount = when {
            isDragTrail -> 3
            intensity == TouchEffectIntensity.LOW -> 4 + growthBonus
            intensity == TouchEffectIntensity.MEDIUM -> 5 + rng.nextInt(2) + growthBonus
            else -> 7 + growthBonus
        }
        val segments = ArrayList<TouchLineSegment>(branchCount * 8)
        val baseAngle = rng.nextFloat() * (2f * PI.toFloat())

        for (i in 0 until branchCount) {
            val sector = (2f * PI.toFloat()) / branchCount
            val angle = baseAngle + i * sector + (rng.nextFloat() - 0.5f) * sector * 0.62f
            val length = 0.58f + rng.nextFloat() * 0.46f
            val endX = cos(angle) * length
            val endY = sin(angle) * length

            subdivideArc(
                out = segments,
                x0 = 0f,
                y0 = 0f,
                x1 = endX,
                y1 = endY,
                jitter = 0.24f,
                steps = 3,
                depth = 0,
                baseWidth = 1.0f - rng.nextFloat() * 0.22f,
                orderStart = 0f,
                orderEnd = 1f,
                rng = rng
            )

            val forkChance = if (isDragTrail) 0.35f else (0.78f + if (isHeld) 0.14f else 0f)
            if (rng.nextFloat() < forkChance && segments.isNotEmpty()) {
                val anchor = segments[segments.size - 2 - rng.nextInt(minOf(2, segments.size - 1))]
                val forkAngle = angle + (if (rng.nextBoolean()) 1f else -1f) * (0.42f + rng.nextFloat() * 0.50f)
                val forkLen = length * (0.28f + rng.nextFloat() * 0.24f)
                subdivideArc(
                    out = segments,
                    x0 = anchor.x0,
                    y0 = anchor.y0,
                    x1 = anchor.x0 + cos(forkAngle) * forkLen,
                    y1 = anchor.y0 + sin(forkAngle) * forkLen,
                    jitter = 0.16f,
                    steps = 2,
                    depth = 1,
                    baseWidth = 0.56f,
                    orderStart = anchor.order,
                    orderEnd = (anchor.order + 0.35f).coerceAtMost(1f),
                    rng = rng
                )
            }
        }

        val particleCount = if (isDragTrail) {
            2
        } else {
            ((4 * intensity.detailScale).toInt() + growthBonus).coerceIn(3, 12)
        }
        val particles = List(particleCount) {
            TouchParticle(
                angleRad = rng.nextFloat() * (2f * PI.toFloat()),
                speedNorm = 0.65f + rng.nextFloat() * 0.75f,
                sizeDp = 0.75f + rng.nextFloat() * 0.85f,
                delay = rng.nextFloat() * 0.18f,
                spinRad = 0f,
                colorMix = rng.nextFloat()
            )
        }

        return TouchImpactInstance(
            id = id,
            xPx = xPx,
            yPx = yPx,
            type = TouchEffectType.ELECTRIC_SPARK,
            intensity = intensity,
            radiusDp = radiusDp,
            baseRadiusDp = baseRadiusDp,
            startNanos = startNanos,
            durationNanos = durationNanos,
            seed = seed,
            segments = segments,
            particles = particles,
            isDragTrail = isDragTrail,
            isHeld = isHeld,
            holdStartNanos = holdStartNanos,
            holdScale = holdScale,
            lastArcRefreshNanos = lastArcRefreshNanos
        )
    }

    private fun subdivideArc(
        out: MutableList<TouchLineSegment>,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        jitter: Float,
        steps: Int,
        depth: Int,
        baseWidth: Float,
        orderStart: Float,
        orderEnd: Float,
        rng: Random
    ) {
        val pts = ArrayList<Pair<Float, Float>>(steps + 2)
        pts.add(x0 to y0)
        val dx = x1 - x0
        val dy = y1 - y0
        val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val nx = -dy / len
        val ny = dx / len

        for (i in 1..steps) {
            val t = i.toFloat() / (steps + 1)
            val taper = sin(t * PI.toFloat())
            val offset = (rng.nextFloat() - 0.5f) * 2f * jitter * len * taper
            pts.add((x0 + dx * t + nx * offset) to (y0 + dy * t + ny * offset))
        }
        pts.add(x1 to y1)

        val segCount = pts.size - 1
        for (i in 0 until segCount) {
            val a = pts[i]
            val b = pts[i + 1]
            val t0 = i.toFloat() / segCount
            val widthFade = baseWidth * (1f - t0 * 0.48f)
            val order = orderStart + (orderEnd - orderStart) * (i.toFloat() / segCount.coerceAtLeast(1))
            out.add(TouchLineSegment(a.first, a.second, b.first, b.second, widthFade, depth, order))
        }
    }
}
