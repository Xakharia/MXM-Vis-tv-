package com.example.model

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

val POWER_SAVING_FPS_OPTIONS = listOf(15, 20, 24, 30, 45, 60)
val POWER_SAVING_RESOLUTION_OPTIONS = listOf(0.50f, 0.60f, 0.75f, 0.85f, 1.00f)

enum class ThermalTriggerLevel(
    val label: String,
    val subtitle: String,
    val statusCode: Int
) {
    MODERATE("Warm (Moderate)", "Trigger early when phone starts warming up", 2),
    SEVERE("Hot (Severe)", "Trigger when phone is hot / throttling", 3),
    CRITICAL("Critical Only", "Trigger only at critical thermal levels", 4);

    companion object {
        fun fromStoredName(name: String?): ThermalTriggerLevel =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SEVERE
    }
}

enum class PowerSavingPreset(val label: String, val subtitle: String) {
    LIGHT("Light", "30 FPS • 85% res • No blur"),
    BALANCED("Balanced", "24 FPS • 75% res • No bloom/blur/anim"),
    EXTREME("Extreme", "15 FPS • 50% res • Canvas • 25% bright")
}

@Immutable
data class PowerSavingConfig(
    val enabled: Boolean = false,
    // Auto-protection triggers (phone-only)
    val autoThermalEnabled: Boolean = true,
    val thermalTriggerLevel: ThermalTriggerLevel = ThermalTriggerLevel.SEVERE,
    val batteryTempCutoffEnabled: Boolean = true,
    val batteryTempCutoffC: Float = 41f,
    val notifyOnOverheat: Boolean = true,
    val autoLowBatteryEnabled: Boolean = false,
    val lowBatteryThresholdPercent: Int = 20,
    // Workload & performance caps
    val capFpsEnabled: Boolean = true,
    val maxFps: Int = 24,
    val reduceResolutionEnabled: Boolean = true,
    val resolutionScale: Float = 0.75f,
    val reduceShaderQualityEnabled: Boolean = true,
    val forceCanvasEngineEnabled: Boolean = false,
    val disableLyricMotionEnabled: Boolean = true,
    val reduceBackgroundPollingEnabled: Boolean = false,
    // Display & visual reductions
    val dimBrightnessEnabled: Boolean = false,
    val appBrightnessPercent: Int = 35,
    val disableBloomEnabled: Boolean = true,
    val disableGlassAndBlurEnabled: Boolean = true,
    val disableMenuAnimationsEnabled: Boolean = true,
    val oledBlackBgEnabled: Boolean = true
) {
    val effectiveMaxFps: Int?
        get() = if (enabled && capFpsEnabled) maxFps.coerceIn(15, 60) else null

    val effectiveResolutionScale: Float
        get() = if (enabled && reduceResolutionEnabled) resolutionScale.coerceIn(0.50f, 1.00f) else 1.0f

    val effectiveDisableBloom: Boolean
        get() = enabled && disableBloomEnabled

    val effectiveScreenBrightness: Float?
        get() = if (enabled && dimBrightnessEnabled) (appBrightnessPercent.coerceIn(5, 100) / 100f) else null

    val effectiveBackgroundPollIntervalMs: Long
        get() = if (enabled && reduceBackgroundPollingEnabled) 750L else 250L

    /**
     * Derives a non-destructive effective [VisualizerConfig] for phone rendering only.
     * The user's saved VisualizerConfig is never overwritten, so disabling Power Saving Mode
     * restores every visual preference immediately.
     */
    fun applyToVisualizerConfig(base: VisualizerConfig): VisualizerConfig {
        if (!enabled) return base
        val fpsCapped = if (capFpsEnabled) {
            base.targetFps.coerceAtMost(maxFps.coerceIn(15, 60))
        } else {
            base.targetFps
        }
        return base.copy(
            renderEngineMode = if (forceCanvasEngineEnabled) RenderEngineMode.STANDARD else base.renderEngineMode,
            targetFps = fpsCapped,
            glowBlur = if (disableBloomEnabled) 0f else base.glowBlur,
            glassEffectEnabled = if (disableGlassAndBlurEnabled) false else base.glassEffectEnabled,
            playerMenuGlassEnabled = if (disableGlassAndBlurEnabled) false else base.playerMenuGlassEnabled,
            unfocusedMenuBlurEnabled = if (disableGlassAndBlurEnabled) false else base.unfocusedMenuBlurEnabled,
            menuAnimationsEnabled = if (disableMenuAnimationsEnabled) false else base.menuAnimationsEnabled,
            useOledBlackBg = if (oledBlackBgEnabled) true else base.useOledBlackBg,
            showAlbumArtBg = if (oledBlackBgEnabled) false else base.showAlbumArtBg,
            albumArtVisibility = if (oledBlackBgEnabled) 0f else base.albumArtVisibility,
            depthStrength = if (reduceShaderQualityEnabled) base.depthStrength.coerceAtMost(0.10f) else base.depthStrength,
            smokeDensity = if (reduceShaderQualityEnabled) base.smokeDensity.coerceAtMost(0.35f) else base.smokeDensity,
            tiltEnabled = if (reduceShaderQualityEnabled) false else base.tiltEnabled,
            stereo3dDepthEnabled = if (reduceShaderQualityEnabled) false else base.stereo3dDepthEnabled,
            globalSmokeEnabled = if (reduceShaderQualityEnabled) false else base.globalSmokeEnabled,
            globalAtmosphereMode = if (reduceShaderQualityEnabled && base.globalAtmosphereMode == StageAtmosphereMode.SMOKE) {
                StageAtmosphereMode.OFF
            } else {
                base.globalAtmosphereMode
            },
            modernLyricAnimationsEnabled = if (disableLyricMotionEnabled) false else base.modernLyricAnimationsEnabled,
            animationSpeed = if (disableLyricMotionEnabled) base.animationSpeed.coerceAtMost(0.75f) else base.animationSpeed
        )
    }

    fun withPreset(preset: PowerSavingPreset): PowerSavingConfig = when (preset) {
        PowerSavingPreset.LIGHT -> copy(
            capFpsEnabled = true,
            maxFps = 30,
            reduceResolutionEnabled = true,
            resolutionScale = 0.85f,
            disableBloomEnabled = false,
            disableGlassAndBlurEnabled = true,
            disableMenuAnimationsEnabled = false,
            dimBrightnessEnabled = false,
            oledBlackBgEnabled = false,
            reduceShaderQualityEnabled = false,
            disableLyricMotionEnabled = false,
            forceCanvasEngineEnabled = false,
            reduceBackgroundPollingEnabled = false
        )
        PowerSavingPreset.BALANCED -> copy(
            capFpsEnabled = true,
            maxFps = 24,
            reduceResolutionEnabled = true,
            resolutionScale = 0.75f,
            disableBloomEnabled = true,
            disableGlassAndBlurEnabled = true,
            disableMenuAnimationsEnabled = true,
            dimBrightnessEnabled = false,
            oledBlackBgEnabled = true,
            reduceShaderQualityEnabled = true,
            disableLyricMotionEnabled = true,
            forceCanvasEngineEnabled = false,
            reduceBackgroundPollingEnabled = false
        )
        PowerSavingPreset.EXTREME -> copy(
            capFpsEnabled = true,
            maxFps = 15,
            reduceResolutionEnabled = true,
            resolutionScale = 0.50f,
            disableBloomEnabled = true,
            disableGlassAndBlurEnabled = true,
            disableMenuAnimationsEnabled = true,
            dimBrightnessEnabled = true,
            appBrightnessPercent = 25,
            oledBlackBgEnabled = true,
            reduceShaderQualityEnabled = true,
            disableLyricMotionEnabled = true,
            forceCanvasEngineEnabled = true,
            reduceBackgroundPollingEnabled = true
        )
    }

    fun activeSummaryTags(): List<String> = buildList {
        if (capFpsEnabled) add("${maxFps.coerceIn(15, 60)} FPS")
        if (reduceResolutionEnabled && resolutionScale < 0.99f) add("${(resolutionScale * 100).toInt()}% Res")
        if (dimBrightnessEnabled) add("${appBrightnessPercent}% Bright")
        if (disableBloomEnabled) add("No Bloom")
        if (disableGlassAndBlurEnabled) add("No Blur")
        if (disableMenuAnimationsEnabled) add("No Anim")
        if (oledBlackBgEnabled) add("OLED")
        if (forceCanvasEngineEnabled) add("Canvas")
        if (reduceShaderQualityEnabled) add("Low Shader")
        if (disableLyricMotionEnabled) add("Calm Lyrics")
        if (reduceBackgroundPollingEnabled) add("Slow Poll")
    }
}

@Immutable
data class DeviceThermalSnapshot(
    val thermalStatusCode: Int = 0,
    val thermalStatusLabel: String = "Normal",
    val batteryTempC: Float? = null,
    val batteryPercent: Int? = null,
    val isCharging: Boolean = false,
    val thermalApiSupported: Boolean = false
)

@Immutable
data class PowerSavingRuntimeState(
    val thermal: DeviceThermalSnapshot = DeviceThermalSnapshot(),
    val autoActivatedByHeat: Boolean = false,
    val autoActivatedReason: String? = null,
    val coolDownPromptVisible: Boolean = false
)

@Immutable
data class PowerSavingRenderParams(
    val active: Boolean = false,
    val resolutionScale: Float = 1.0f,
    val maxFpsOverride: Int? = null,
    val disableBloom: Boolean = false
)

val LocalPowerSavingRuntime = compositionLocalOf { PowerSavingRenderParams() }

object PowerSavingThermalEvaluator {
    private const val THERMAL_STATUS_LIGHT = 1
    const val TEMP_HYSTERESIS_C = 2.0f

    fun heatTriggerReason(
        config: PowerSavingConfig,
        snapshot: DeviceThermalSnapshot
    ): String? {
        if (!config.autoThermalEnabled) return null
        if (snapshot.thermalApiSupported && snapshot.thermalStatusCode >= config.thermalTriggerLevel.statusCode) {
            return "Device thermal status reached ${snapshot.thermalStatusLabel}"
        }
        val tempC = snapshot.batteryTempC
        if (config.batteryTempCutoffEnabled && tempC != null && tempC >= config.batteryTempCutoffC) {
            val formatted = "%.1f".format(tempC)
            return "Battery temperature reached ${formatted}°C"
        }
        return null
    }

    fun lowBatteryTriggerReason(
        config: PowerSavingConfig,
        snapshot: DeviceThermalSnapshot
    ): String? {
        if (!config.autoLowBatteryEnabled || snapshot.isCharging) return null
        val pct = snapshot.batteryPercent ?: return null
        return if (pct <= config.lowBatteryThresholdPercent.coerceIn(5, 50)) {
            "Battery dropped to $pct%"
        } else null
    }

    fun isCooledDown(
        config: PowerSavingConfig,
        snapshot: DeviceThermalSnapshot
    ): Boolean {
        val thermalCool = !snapshot.thermalApiSupported || snapshot.thermalStatusCode <= THERMAL_STATUS_LIGHT
        val tempC = snapshot.batteryTempC
        val tempCool = !config.batteryTempCutoffEnabled ||
            tempC == null ||
            tempC <= (config.batteryTempCutoffC - TEMP_HYSTERESIS_C)
        return thermalCool && tempCool
    }
}
