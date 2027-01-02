package com.example.ui.visualizer

import kotlin.math.sqrt

/**
 * Lightweight, lock-free-friendly snapshot of a moving kinetic lyric block in NDC space
 * (`x in [-1, 1]` left-to-right, `y in [-1, 1]` bottom-to-top) so [StageLayerGlitterEngine]
 * can deflect nearby glitter particles in the direction of the lyric's motion across all
 * rendering engines (OpenGL ES, Filament 3D, Direct 2D SurfaceView, and Compose/Canvas).
 */
internal data class KineticLyricImpulse(
    val cx: Float = 0f,
    val cy: Float = 0f,
    val hx: Float = 0.55f,
    val hy: Float = 0.24f,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val strength: Float = 0f
)

internal object KineticLyricMotionBus {
    private const val STALE_MS = 260L

    private val lock = Any()
    private var activeKey: String = ""
    private var cx: Float = 0f
    private var cy: Float = 0f
    private var hx: Float = 0.55f
    private var hy: Float = 0.24f
    private var vx: Float = 0f
    private var vy: Float = 0f
    private var lastUpdateMs: Long = 0L

    /**
     * Publishes kinetic lyric center and velocity in NDC coordinates.
     * Ignores near-zero jitter while preserving smooth sustained sweeps.
     */
    fun publishNdc(
        key: String,
        centerX: Float,
        centerY: Float,
        halfWidth: Float,
        halfHeight: Float,
        velX: Float,
        velY: Float,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val speed = sqrt(velX * velX + velY * velY)
        if (speed < 0.015f) return
        val clampedVx = velX.coerceIn(-3.5f, 3.5f)
        val clampedVy = velY.coerceIn(-3.5f, 3.5f)
        synchronized(lock) {
            activeKey = key
            cx = centerX.coerceIn(-1.2f, 1.2f)
            cy = centerY.coerceIn(-1.2f, 1.2f)
            hx = halfWidth.coerceIn(0.18f, 1.0f)
            hy = halfHeight.coerceIn(0.10f, 0.70f)
            // Blend briefly for buttery-smooth glitter deflection across vsync jitter
            vx = vx * 0.35f + clampedVx * 0.65f
            vy = vy * 0.35f + clampedVy * 0.65f
            lastUpdateMs = nowMs
        }
    }

    /**
     * Writes the current active impulse into [out] without heap allocations.
     * Returns `true` if a non-expired kinetic motion impulse is active.
     */
    fun copyActiveImpulse(
        out: FloatArray,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (out.size < 7) return false
        synchronized(lock) {
            val age = nowMs - lastUpdateMs
            if (lastUpdateMs == 0L || age < 0L || age > STALE_MS) {
                if (age > STALE_MS) {
                    vx = 0f
                    vy = 0f
                }
                return false
            }
            val decay = (1f - age.toFloat() / STALE_MS.toFloat()).coerceIn(0f, 1f)
            val speed = sqrt(vx * vx + vy * vy)
            if (speed < 0.01f) return false
            out[0] = cx
            out[1] = cy
            out[2] = hx
            out[3] = hy
            out[4] = vx
            out[5] = vy
            out[6] = decay
            return true
        }
    }

    fun clear() {
        synchronized(lock) {
            activeKey = ""
            cx = 0f
            cy = 0f
            vx = 0f
            vy = 0f
            lastUpdateMs = 0L
        }
    }
}
