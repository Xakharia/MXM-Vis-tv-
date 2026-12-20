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
    fun eachSelectableEffectGeneratesDistinctGeometryAtExactOrigin() {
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

        val fire = TouchImpactEngine.createImpact(
            2L, originX, originY,
            TouchEffectConfig(effectType = TouchEffectType.FIRE),
            startNanos = 0L
        )
        assertNotNull(fire)
        assertTrue(fire!!.flames.isNotEmpty())
        assertTrue(fire.particles.isNotEmpty())

        val ice = TouchImpactEngine.createImpact(
            3L, originX, originY,
            TouchEffectConfig(effectType = TouchEffectType.ICE),
            startNanos = 0L
        )
        assertNotNull(ice)
        assertTrue(ice!!.segments.size >= 18) // 6 crystal arms + side needles
        assertTrue(ice.particles.isNotEmpty())

        val crack = TouchImpactEngine.createImpact(
            4L, originX, originY,
            TouchEffectConfig(effectType = TouchEffectType.CRACK),
            startNanos = 0L
        )
        assertNotNull(crack)
        assertTrue(crack!!.segments.size >= 15) // jagged multi-segment fracture rays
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
        for (type in listOf(
            TouchEffectType.ELECTRIC_SPARK,
            TouchEffectType.FIRE,
            TouchEffectType.ICE,
            TouchEffectType.CRACK
        )) {
            assertEquals(0f, TouchImpactEngine.envelopeAlpha(0f, type, 1L), 0.01f)
            assertTrue(TouchImpactEngine.envelopeAlpha(0.18f, type, 1L) > 0.3f)
            assertEquals(0f, TouchImpactEngine.envelopeAlpha(1f, type, 1L), 0.01f)
        }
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
