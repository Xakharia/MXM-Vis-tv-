package com.example.ui.touch

import com.example.model.TouchEffectConfig
import com.example.model.TouchEffectIntensity
import com.example.model.TouchEffectType
import com.example.model.VisualizerConfig
import com.example.model.toTouchEffectConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchImpactEngineTest {

    @Test
    fun defaultsUseSubtleElectricSpark() {
        val defaults = VisualizerConfig().toTouchEffectConfig()
        assertTrue(defaults.enabled)
        assertEquals(TouchEffectType.ELECTRIC_SPARK, defaults.effectType)
        assertEquals(TouchEffectIntensity.MEDIUM, defaults.intensity)
        assertEquals(1.0f, defaults.sizeScale, 0.001f)
        // Spec: ~250-450 ms duration and ~15-30 dp radius
        assertTrue(defaults.effectType.durationMs in 250L..450L)
        assertTrue(defaults.effectiveRadiusDp in 15f..30f)
    }

    @Test
    fun reducedMotionAndDisabledSuppressSpawning() {
        val cfg = TouchEffectConfig(enabled = true, effectType = TouchEffectType.ELECTRIC_SPARK)
        assertNull(TouchImpactEngine.createImpact(1L, 50f, 80f, cfg, 1_000L, reducedMotion = true))

        val disabledCfg = cfg.copy(enabled = false)
        assertNull(TouchImpactEngine.createImpact(2L, 50f, 80f, disabledCfg, 1_000L))

        val noneCfg = cfg.copy(effectType = TouchEffectType.NONE)
        assertFalse(noneCfg.isActive)
        assertNull(TouchImpactEngine.createImpact(3L, 50f, 80f, noneCfg, 1_000L))
    }

    @Test
    fun sparkGeneratesCrispGeometryAtExactOriginAndLegacyNamesMapToSpark() {
        val originX = 187.5f
        val originY = 412.25f

        val spark = TouchImpactEngine.createImpact(
            1L, originX, originY,
            TouchEffectConfig(effectType = TouchEffectType.ELECTRIC_SPARK),
            startNanos = 0L
        )
        assertNotNull(spark)
        assertEquals(originX, spark!!.xPx, 0.001f)
        assertEquals(originY, spark.yPx, 0.001f)
        assertTrue(spark.segments.isNotEmpty())
        assertTrue(spark.particles.isNotEmpty())

        assertEquals(TouchEffectType.ELECTRIC_SPARK, TouchEffectType.fromStoredName("FIRE"))
        assertEquals(TouchEffectType.ELECTRIC_SPARK, TouchEffectType.fromStoredName("ICE"))
        assertEquals(TouchEffectType.ELECTRIC_SPARK, TouchEffectType.fromStoredName("CRACK"))
        assertEquals(TouchEffectType.ELECTRIC_SPARK, TouchEffectType.fromStoredName("ELECTRIC_SPARK"))
        assertEquals(TouchEffectType.NONE, TouchEffectType.fromStoredName("NONE"))
        assertEquals(TouchEffectType.ELECTRIC_SPARK, TouchEffectType.fromStoredName(null))
    }

    @Test
    fun holdingSparkGrowsSmoothlyAndCapsAt3x() {
        assertEquals(1.0f, TouchImpactEngine.computeHoldScale(0L), 0.001f)
        val midScale = TouchImpactEngine.computeHoldScale(TouchEffectConfig.HOLD_GROW_DURATION_MS / 2L)
        assertTrue(midScale > 1.5f && midScale < TouchEffectConfig.MAX_HOLD_SCALE)
        val maxScale = TouchImpactEngine.computeHoldScale(TouchEffectConfig.HOLD_GROW_DURATION_MS)
        assertEquals(TouchEffectConfig.MAX_HOLD_SCALE, maxScale, 0.001f)
        val beyondScale = TouchImpactEngine.computeHoldScale(TouchEffectConfig.HOLD_GROW_DURATION_MS * 5L)
        assertEquals(TouchEffectConfig.MAX_HOLD_SCALE, beyondScale, 0.001f)

        val cfg = TouchEffectConfig(effectType = TouchEffectType.ELECTRIC_SPARK)
        val initial = TouchImpactEngine.createImpact(10L, 100f, 120f, cfg, startNanos = 0L, isHeld = true)!!
        assertTrue(initial.isHeld)

        val grown = TouchImpactEngine.updateHeldSpark(
            existing = initial,
            xPx = 140f,
            yPx = 160f,
            nowNanos = TouchEffectConfig.HOLD_GROW_DURATION_MS * 1_000_000L
        )
        assertEquals(140f, grown.xPx, 0.001f)
        assertEquals(160f, grown.yPx, 0.001f)
        assertEquals(3.0f, grown.holdScale, 0.01f)
        assertEquals(initial.baseRadiusDp * 3.0f, grown.radiusDp, 0.05f)

        // Held sparks stay alive past normal expiry
        val kept = TouchImpactEngine.pruneExpired(listOf(grown), nowNanos = 10_000_000_000L)
        assertEquals(1, kept.size)

        // Released sparks fade out and expire cleanly
        val released = TouchImpactEngine.releaseHeldSpark(grown, nowNanos = 10_000_000_000L)
        assertFalse(released.isHeld)
        val expiredAfterRelease = TouchImpactEngine.pruneExpired(listOf(released), nowNanos = 12_000_000_000L)
        assertTrue(expiredAfterRelease.isEmpty())
    }

    @Test
    fun pruneExpiredAndCapKeepMemoryBounded() {
        val cfg = TouchEffectConfig(effectType = TouchEffectType.ELECTRIC_SPARK)
        val created = (1L..20L).map { i ->
            TouchImpactEngine.createImpact(i, i * 10f, i * 10f, cfg, startNanos = i * 10_000_000L)!!
        }
        val capped = TouchImpactEngine.pruneExpired(created, nowNanos = 210_000_000L)
        assertEquals(TouchImpactEngine.MAX_ACTIVE_IMPACTS, capped.size)
        assertEquals(20L, capped.last().id)

        val allExpired = TouchImpactEngine.pruneExpired(created, nowNanos = 10_000_000_000L)
        assertTrue(allExpired.isEmpty())
    }

    @Test
    fun envelopeAlphaFadesSmoothlyToZeroAtEnd() {
        assertEquals(0f, TouchImpactEngine.envelopeAlpha(0f, TouchEffectType.ELECTRIC_SPARK, 1L), 0.01f)
        assertTrue(TouchImpactEngine.envelopeAlpha(0.18f, TouchEffectType.ELECTRIC_SPARK, 1L) > 0.3f)
        assertEquals(0f, TouchImpactEngine.envelopeAlpha(1f, TouchEffectType.ELECTRIC_SPARK, 1L), 0.01f)
    }

    @Test
    fun dragTrailImpactsAreCompactAndShorter() {
        val cfg = TouchEffectConfig(effectType = TouchEffectType.ELECTRIC_SPARK)
        val tap = TouchImpactEngine.createImpact(1L, 0f, 0f, cfg, 0L, isDragTrail = false)!!
        val drag = TouchImpactEngine.createImpact(2L, 0f, 0f, cfg, 0L, isDragTrail = true)!!
        assertTrue(drag.radiusDp < tap.radiusDp)
        assertTrue(drag.durationNanos < tap.durationNanos)
    }
}
