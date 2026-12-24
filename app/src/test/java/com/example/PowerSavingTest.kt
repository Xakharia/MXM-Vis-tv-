package com.example

import com.example.model.DeviceThermalSnapshot
import com.example.model.PowerSavingConfig
import com.example.model.PowerSavingPreset
import com.example.model.PowerSavingThermalEvaluator
import com.example.model.RenderEngineMode
import com.example.model.ThermalTriggerLevel
import com.example.model.VisualizerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSavingTest {

    @Test
    fun disabledPowerSavingReturnsBaseConfigUnchanged() {
        val base = VisualizerConfig(
            renderEngineMode = RenderEngineMode.OPENGL,
            targetFps = 60,
            glowBlur = 0.45f,
            glassEffectEnabled = true,
            unfocusedMenuBlurEnabled = true,
            menuAnimationsEnabled = true,
            useOledBlackBg = false,
            showAlbumArtBg = true,
            albumArtVisibility = 0.6f,
            stereo3dDepthEnabled = true,
            modernLyricAnimationsEnabled = true
        )
        val ps = PowerSavingConfig(enabled = false, forceCanvasEngineEnabled = true, dimBrightnessEnabled = true)
        assertEquals(base, ps.applyToVisualizerConfig(base))
        assertNull(ps.effectiveMaxFps)
        assertEquals(1.0f, ps.effectiveResolutionScale, 0.001f)
        assertNull(ps.effectiveScreenBrightness)
    }

    @Test
    fun enabledPowerSavingAppliesAllSelectedOverridesWithoutLosingBase() {
        val base = VisualizerConfig(
            renderEngineMode = RenderEngineMode.OPENGL,
            targetFps = 90,
            glowBlur = 0.55f,
            glassEffectEnabled = true,
            playerMenuGlassEnabled = true,
            unfocusedMenuBlurEnabled = true,
            menuAnimationsEnabled = true,
            useOledBlackBg = false,
            showAlbumArtBg = true,
            albumArtVisibility = 0.7f,
            depthStrength = 0.8f,
            smokeDensity = 1.1f,
            gaussianSplatDensity = 1.2f,
            stereo3dDepthEnabled = true,
            globalSmokeEnabled = true,
            modernLyricAnimationsEnabled = true,
            animationSpeed = 1.4f
        )
        val ps = PowerSavingConfig(
            enabled = true,
            capFpsEnabled = true,
            maxFps = 20,
            reduceResolutionEnabled = true,
            resolutionScale = 0.60f,
            disableBloomEnabled = true,
            disableGlassAndBlurEnabled = true,
            disableMenuAnimationsEnabled = true,
            dimBrightnessEnabled = true,
            appBrightnessPercent = 30,
            oledBlackBgEnabled = true,
            reduceShaderQualityEnabled = true,
            forceCanvasEngineEnabled = true,
            disableLyricMotionEnabled = true
        )
        val effective = ps.applyToVisualizerConfig(base)
        assertEquals(RenderEngineMode.STANDARD, effective.renderEngineMode)
        assertEquals(20, effective.targetFps)
        assertEquals(0f, effective.glowBlur, 0.001f)
        assertFalse(effective.glassEffectEnabled)
        assertFalse(effective.unfocusedMenuBlurEnabled)
        assertFalse(effective.menuAnimationsEnabled)
        assertTrue(effective.useOledBlackBg)
        assertFalse(effective.showAlbumArtBg)
        assertEquals(0f, effective.albumArtVisibility, 0.001f)
        assertFalse(effective.stereo3dDepthEnabled)
        assertFalse(effective.globalSmokeEnabled)
        assertFalse(effective.modernLyricAnimationsEnabled)
        assertEquals(0.75f, effective.animationSpeed, 0.001f)
        assertEquals(0.60f, ps.effectiveResolutionScale, 0.001f)
        assertEquals(0.30f, ps.effectiveScreenBrightness ?: 0f, 0.001f)

        // Original config stays untouched
        assertEquals(90, base.targetFps)
        assertEquals(RenderEngineMode.OPENGL, base.renderEngineMode)
    }

    @Test
    fun presetsConfigureExpectedPowerProfiles() {
        val light = PowerSavingConfig(enabled = true).withPreset(PowerSavingPreset.LIGHT)
        assertEquals(30, light.maxFps)
        assertEquals(0.85f, light.resolutionScale, 0.001f)
        assertFalse(light.disableBloomEnabled)

        val balanced = PowerSavingConfig(enabled = true).withPreset(PowerSavingPreset.BALANCED)
        assertEquals(24, balanced.maxFps)
        assertEquals(0.75f, balanced.resolutionScale, 0.001f)
        assertTrue(balanced.disableBloomEnabled)
        assertTrue(balanced.oledBlackBgEnabled)

        val extreme = PowerSavingConfig(enabled = true).withPreset(PowerSavingPreset.EXTREME)
        assertEquals(15, extreme.maxFps)
        assertEquals(0.50f, extreme.resolutionScale, 0.001f)
        assertTrue(extreme.forceCanvasEngineEnabled)
        assertTrue(extreme.dimBrightnessEnabled)
        assertEquals(25, extreme.appBrightnessPercent)
    }

    @Test
    fun thermalTriggerAndCoolDownHysteresisWorkCorrectly() {
        val cfg = PowerSavingConfig(
            autoThermalEnabled = true,
            thermalTriggerLevel = ThermalTriggerLevel.SEVERE,
            batteryTempCutoffEnabled = true,
            batteryTempCutoffC = 41f,
            autoLowBatteryEnabled = true,
            lowBatteryThresholdPercent = 20
        )

        val normal = DeviceThermalSnapshot(thermalStatusCode = 0, thermalStatusLabel = "Normal", batteryTempC = 34f, batteryPercent = 65, isCharging = false, thermalApiSupported = true)
        assertNull(PowerSavingThermalEvaluator.heatTriggerReason(cfg, normal))
        assertNull(PowerSavingThermalEvaluator.lowBatteryTriggerReason(cfg, normal))
        assertTrue(PowerSavingThermalEvaluator.isCooledDown(cfg, normal))

        val severe = normal.copy(thermalStatusCode = 3, thermalStatusLabel = "Hot (Severe)")
        assertNotNull(PowerSavingThermalEvaluator.heatTriggerReason(cfg, severe))
        assertFalse(PowerSavingThermalEvaluator.isCooledDown(cfg, severe))

        val warmBattery = normal.copy(batteryTempC = 41.5f)
        assertNotNull(PowerSavingThermalEvaluator.heatTriggerReason(cfg, warmBattery))
        assertFalse(PowerSavingThermalEvaluator.isCooledDown(cfg, warmBattery))

        // At 40.0C (only 1C below 41C cutoff), hysteresis should NOT claim cooled down yet
        val stillWarm = normal.copy(batteryTempC = 40.0f)
        assertFalse(PowerSavingThermalEvaluator.isCooledDown(cfg, stillWarm))

        // At 38.5C (> 2C below cutoff), cooled down is true -> prompt popup!
        val cooled = normal.copy(batteryTempC = 38.5f)
        assertTrue(PowerSavingThermalEvaluator.isCooledDown(cfg, cooled))

        // Low battery triggers only when NOT charging
        val lowDischarging = normal.copy(batteryPercent = 18, isCharging = false)
        assertNotNull(PowerSavingThermalEvaluator.lowBatteryTriggerReason(cfg, lowDischarging))
        val lowCharging = normal.copy(batteryPercent = 18, isCharging = true)
        assertNull(PowerSavingThermalEvaluator.lowBatteryTriggerReason(cfg, lowCharging))
    }
}
