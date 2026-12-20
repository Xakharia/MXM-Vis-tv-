package com.example.ui.touch

import android.content.Context
import android.provider.Settings
import com.example.model.TouchEffectConfig
import com.example.model.TouchEffectIntensity
import com.example.model.TouchEffectType
import kotlin.math.PI
import kotlin.math.cos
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
 * Curved flame tongue geometry descriptor for [TouchEffectType.FIRE].
 */
data class TouchFlameTongue(
    val angleRad: Float,
    val lengthNorm: Float,
    val widthNorm: Float,
    val curlNorm: Float,
    val phase: Float
)

/**
 * Single active procedural touch impact instance.
 */
data class TouchImpactInstance(
    val id: Long,
    val xPx: Float,
    val yPx: Float,
    val type: TouchEffectType,
    val intensity: TouchEffectIntensity,
    val radiusDp: Float,
    val startNanos: Long,
    val durationNanos: Long,
    val seed: Long,
    val segments: List<TouchLineSegment> = emptyList(),
    val particles: List<TouchParticle> = emptyList(),
    val webLinks: List<TouchLineSegment> = emptyList(),
    val flames: List<TouchFlameTongue> = emptyList(),
    val rotationOffsetRad: Float = 0f,
    val isDragTrail: Boolean = false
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
 * Pure-Kotlin procedural geometry generator & lifecycle math for the
 * Global Touch Impact Effects System.
 */
object TouchImpactEngine {
    const val MAX_ACTIVE_IMPACTS = 12
    const val DRAG_THROTTLE_MS = 95L
    const val DRAG_MIN_DISTANCE_DP = 18f

    /**
     * Generates a realistic procedural impact instance centered at ([xPx], [yPx]).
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
        seedOverride: Long? = null
    ): TouchImpactInstance? {
        if (reducedMotion || !config.isActive) return null

        val type = config.effectType
        val intensity = config.intensity
        val dragScale = if (isDragTrail) 0.72f else 1.0f
        val baseRadius = config.effectiveRadiusDp * dragScale
        val durationMs = (type.durationMs / intensity.speedScale * if (isDragTrail) 0.75f else 1.0f)
            .toLong()
            .coerceIn(180L, 620L)
        val seed = seedOverride ?: (id * 2654435761L xor xPx.toLong() * 31L xor yPx.toLong() * 17L)
        val rng = Random(seed)

        return when (type) {
            TouchEffectType.ELECTRIC_SPARK -> buildElectricSpark(
                id, xPx, yPx, intensity, baseRadius, startNanos, durationMs * 1_000_000L, seed, rng, isDragTrail
            )
            TouchEffectType.FIRE -> buildFireBurst(
                id, xPx, yPx, intensity, baseRadius, startNanos, durationMs * 1_000_000L, seed, rng, isDragTrail
            )
            TouchEffectType.ICE -> buildIceFrost(
                id, xPx, yPx, intensity, baseRadius, startNanos, durationMs * 1_000_000L, seed, rng, isDragTrail
            )
            TouchEffectType.CRACK -> buildGlassCrack(
                id, xPx, yPx, intensity, baseRadius, startNanos, durationMs * 1_000_000L, seed, rng, isDragTrail
            )
            TouchEffectType.NONE -> null
        }
    }

    /**
     * Computes normalized progress in [0f, 1f], returning > 1f once expired.
     */
    fun progressAt(impact: TouchImpactInstance, nowNanos: Long): Float {
        if (impact.durationNanos <= 0L) return 1f
        return ((nowNanos - impact.startNanos).toFloat() / impact.durationNanos.toFloat()).coerceAtLeast(0f)
    }

    /**
     * Removes expired instances and caps active count by keeping the newest entries.
     */
    fun pruneExpired(
        impacts: List<TouchImpactInstance>,
        nowNanos: Long,
        maxCount: Int = MAX_ACTIVE_IMPACTS
    ): List<TouchImpactInstance> {
        val alive = impacts.filter { (nowNanos - it.startNanos) < it.durationNanos }
        return if (alive.size > maxCount) alive.takeLast(maxCount) else alive
    }

    /**
     * Envelope alpha curve tuned individually for each material's physical feel.
     */
    fun envelopeAlpha(progress: Float, type: TouchEffectType, seed: Long): Float {
        val p = progress.coerceIn(0f, 1f)
        return when (type) {
            TouchEffectType.ELECTRIC_SPARK -> {
                val attack = (p / 0.08f).coerceIn(0f, 1f)
                val decay = (1f - p) * (1f - p * 0.55f)
                // Delicate high-frequency electric micro-flicker (subtle, never strobing)
                val phase = (seed and 0xFF).toFloat() * 0.13f
                val flicker = if (p in 0.10f..0.72f) {
                    0.82f + 0.18f * sin(p * 42f + phase)
                } else {
                    1f
                }
                (attack * decay * flicker).coerceIn(0f, 1f)
            }
            TouchEffectType.FIRE -> {
                val attack = (p / 0.14f).coerceIn(0f, 1f)
                val tail = (1f - p).let { it * it }
                (attack * tail * 1.12f).coerceIn(0f, 1f)
            }
            TouchEffectType.ICE -> {
                val attack = (p / 0.16f).coerceIn(0f, 1f)
                val holdFade = if (p < 0.42f) 1f else {
                    val t = ((p - 0.42f) / 0.58f).coerceIn(0f, 1f)
                    1f - t * t
                }
                (attack * holdFade).coerceIn(0f, 1f)
            }
            TouchEffectType.CRACK -> {
                val attack = (p / 0.07f).coerceIn(0f, 1f)
                val holdFade = if (p < 0.36f) 1f else {
                    val t = ((p - 0.36f) / 0.64f).coerceIn(0f, 1f)
                    1f - t * t
                }
                (attack * holdFade).coerceIn(0f, 1f)
            }
            TouchEffectType.NONE -> 0f
        }
    }

    private fun buildElectricSpark(
        id: Long,
        xPx: Float,
        yPx: Float,
        intensity: TouchEffectIntensity,
        radiusDp: Float,
        startNanos: Long,
        durationNanos: Long,
        seed: Long,
        rng: Random,
        isDragTrail: Boolean
    ): TouchImpactInstance {
        val branchCount = when {
            isDragTrail -> 3
            intensity == TouchEffectIntensity.LOW -> 4
            intensity == TouchEffectIntensity.MEDIUM -> 5 + rng.nextInt(2)
            else -> 7
        }
        val segments = ArrayList<TouchLineSegment>(branchCount * 8)
        val baseAngle = rng.nextFloat() * (2f * PI.toFloat())

        for (i in 0 until branchCount) {
            val sector = (2f * PI.toFloat()) / branchCount
            val angle = baseAngle + i * sector + (rng.nextFloat() - 0.5f) * sector * 0.62f
            val length = 0.58f + rng.nextFloat() * 0.46f
            val endX = cos(angle) * length
            val endY = sin(angle) * length

            // Midpoint-displaced primary lightning arc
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

            // Fine secondary branching fork off mid-arc
            val forkChance = if (isDragTrail) 0.35f else 0.78f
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

        val particleCount = (if (isDragTrail) 2 else (4 * intensity.detailScale).toInt().coerceIn(3, 8))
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
            startNanos = startNanos,
            durationNanos = durationNanos,
            seed = seed,
            segments = segments,
            particles = particles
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
        for (s in 1..steps) {
            val t = s.toFloat() / (steps + 1)
            val taper = sin(t * PI.toFloat())
            val disp = (rng.nextFloat() - 0.5f) * 2f * jitter * taper
            pts.add((x0 + dx * t + nx * disp) to (y0 + dy * t + ny * disp))
        }
        pts.add(x1 to y1)

        for (i in 0 until pts.lastIndex) {
            val o = orderStart + (orderEnd - orderStart) * (i.toFloat() / pts.lastIndex)
            val w = baseWidth * (1f - i * 0.14f).coerceAtLeast(0.28f)
            out.add(TouchLineSegment(pts[i].first, pts[i].second, pts[i + 1].first, pts[i + 1].second, w, depth, o))
        }
    }

    private fun buildFireBurst(
        id: Long,
        xPx: Float,
        yPx: Float,
        intensity: TouchEffectIntensity,
        radiusDp: Float,
        startNanos: Long,
        durationNanos: Long,
        seed: Long,
        rng: Random,
        isDragTrail: Boolean
    ): TouchImpactInstance {
        val tongueCount = (if (isDragTrail) 4 else (6 * intensity.detailScale).toInt().coerceIn(5, 9))
        val flames = List(tongueCount) { idx ->
            val spread = (idx.toFloat() / (tongueCount - 1).coerceAtLeast(1) - 0.5f) * 1.65f
            TouchFlameTongue(
                angleRad = -PI.toFloat() / 2f + spread + (rng.nextFloat() - 0.5f) * 0.30f,
                lengthNorm = 0.58f + rng.nextFloat() * 0.48f - kotlin.math.abs(spread) * 0.16f,
                widthNorm = 0.22f + rng.nextFloat() * 0.12f,
                curlNorm = (rng.nextFloat() - 0.5f) * 0.36f,
                phase = rng.nextFloat() * 2f * PI.toFloat()
            )
        }
        val emberCount = (if (isDragTrail) 3 else (7 * intensity.detailScale).toInt().coerceIn(5, 11))
        val particles = List(emberCount) {
            TouchParticle(
                angleRad = -PI.toFloat() / 2f + (rng.nextFloat() - 0.5f) * 1.95f,
                speedNorm = 0.72f + rng.nextFloat() * 0.85f,
                sizeDp = 0.9f + rng.nextFloat() * 1.3f,
                delay = rng.nextFloat() * 0.22f,
                spinRad = rng.nextFloat() * 3f,
                colorMix = rng.nextFloat()
            )
        }
        return TouchImpactInstance(
            id = id,
            xPx = xPx,
            yPx = yPx,
            type = TouchEffectType.FIRE,
            intensity = intensity,
            radiusDp = radiusDp,
            startNanos = startNanos,
            durationNanos = durationNanos,
            seed = seed,
            particles = particles,
            flames = flames
        )
    }

    private fun buildIceFrost(
        id: Long,
        xPx: Float,
        yPx: Float,
        intensity: TouchEffectIntensity,
        radiusDp: Float,
        startNanos: Long,
        durationNanos: Long,
        seed: Long,
        rng: Random,
        isDragTrail: Boolean
    ): TouchImpactInstance {
        val armCount = 6
        val rotationOffset = rng.nextFloat() * (PI.toFloat() / 3f)
        val segments = ArrayList<TouchLineSegment>(armCount * 5)

        for (i in 0 until armCount) {
            val angle = rotationOffset + i * (2f * PI.toFloat() / armCount)
            val len = 0.86f + (rng.nextFloat() - 0.5f) * 0.14f
            val ex = cos(angle) * len
            val ey = sin(angle) * len
            segments.add(TouchLineSegment(0f, 0f, ex, ey, 1.0f, 0, 0.1f))

            // Symmetric dendritic crystal side needles
            val barbPositions = if (isDragTrail) floatArrayOf(0.55f) else floatArrayOf(0.42f, 0.70f)
            for (bp in barbPositions) {
                val bx = cos(angle) * len * bp
                val by = sin(angle) * len * bp
                val barbLen = len * (0.28f - (bp - 0.42f) * 0.22f)
                for (side in -1..1 step 2) {
                    val bAngle = angle + side * 0.92f
                    segments.add(
                        TouchLineSegment(
                            x0 = bx,
                            y0 = by,
                            x1 = bx + cos(bAngle) * barbLen,
                            y1 = by + sin(bAngle) * barbLen,
                            widthRatio = 0.62f,
                            depth = 1,
                            order = bp
                        )
                    )
                }
            }
        }

        val shardCount = (if (isDragTrail) 4 else (7 * intensity.detailScale).toInt().coerceIn(5, 11))
        val particles = List(shardCount) {
            TouchParticle(
                angleRad = rng.nextFloat() * (2f * PI.toFloat()),
                speedNorm = 0.52f + rng.nextFloat() * 0.68f,
                sizeDp = 1.6f + rng.nextFloat() * 1.9f,
                delay = rng.nextFloat() * 0.12f,
                spinRad = (rng.nextFloat() - 0.5f) * 2.4f,
                colorMix = rng.nextFloat()
            )
        }

        return TouchImpactInstance(
            id = id,
            xPx = xPx,
            yPx = yPx,
            type = TouchEffectType.ICE,
            intensity = intensity,
            radiusDp = radiusDp,
            startNanos = startNanos,
            durationNanos = durationNanos,
            seed = seed,
            segments = segments,
            particles = particles,
            rotationOffsetRad = rotationOffset
        )
    }

    private fun buildGlassCrack(
        id: Long,
        xPx: Float,
        yPx: Float,
        intensity: TouchEffectIntensity,
        radiusDp: Float,
        startNanos: Long,
        durationNanos: Long,
        seed: Long,
        rng: Random,
        isDragTrail: Boolean
    ): TouchImpactInstance {
        val rayCount = when {
            isDragTrail -> 4
            intensity == TouchEffectIntensity.LOW -> 5
            intensity == TouchEffectIntensity.MEDIUM -> 6
            else -> 7
        }
        val segments = ArrayList<TouchLineSegment>(rayCount * 5)
        val webLinks = ArrayList<TouchLineSegment>(rayCount * 2)
        val midNodes = ArrayList<Pair<Float, Float>>(rayCount)
        val baseAngle = rng.nextFloat() * (2f * PI.toFloat())
        val sector = (2f * PI.toFloat()) / rayCount

        for (i in 0 until rayCount) {
            val angle = baseAngle + i * sector + (rng.nextFloat() - 0.5f) * sector * 0.44f
            val r1 = 0.28f + rng.nextFloat() * 0.16f
            val a1 = angle + (rng.nextFloat() - 0.5f) * 0.22f
            val x1 = cos(a1) * r1
            val y1 = sin(a1) * r1

            val r2 = 0.62f + rng.nextFloat() * 0.18f
            val a2 = angle + (rng.nextFloat() - 0.5f) * 0.28f
            val x2 = cos(a2) * r2
            val y2 = sin(a2) * r2

            val r3 = 0.88f + rng.nextFloat() * 0.22f
            val a3 = a2 + (rng.nextFloat() - 0.5f) * 0.24f
            val x3 = cos(a3) * r3
            val y3 = sin(a3) * r3

            segments.add(TouchLineSegment(0f, 0f, x1, y1, 1.0f, 0, 0.0f))
            segments.add(TouchLineSegment(x1, y1, x2, y2, 0.72f, 0, 0.32f))
            segments.add(TouchLineSegment(x2, y2, x3, y3, 0.42f, 0, 0.68f))
            midNodes.add(x1 to y1)

            // Occasional razor micro-spur
            if (!isDragTrail && rng.nextFloat() < 0.65f) {
                val spurAngle = a2 + (if (rng.nextBoolean()) 1f else -1f) * (0.48f + rng.nextFloat() * 0.35f)
                val spurLen = 0.20f + rng.nextFloat() * 0.16f
                segments.add(
                    TouchLineSegment(
                        x1, y1,
                        x1 + cos(spurAngle) * spurLen,
                        y1 + sin(spurAngle) * spurLen,
                        0.40f, 1, 0.52f
                    )
                )
            }
        }

        // Subtle concentric web cross-cracks between adjacent inner nodes
        if (!isDragTrail) {
            for (i in 0 until midNodes.size) {
                if (rng.nextFloat() < 0.72f) {
                    val a = midNodes[i]
                    val b = midNodes[(i + 1) % midNodes.size]
                    webLinks.add(TouchLineSegment(a.first, a.second, b.first, b.second, 0.36f, 1, 0.45f))
                }
            }
        }

        return TouchImpactInstance(
            id = id,
            xPx = xPx,
            yPx = yPx,
            type = TouchEffectType.CRACK,
            intensity = intensity,
            radiusDp = radiusDp,
            startNanos = startNanos,
            durationNanos = durationNanos,
            seed = seed,
            segments = segments,
            webLinks = webLinks
        )
    }
}
