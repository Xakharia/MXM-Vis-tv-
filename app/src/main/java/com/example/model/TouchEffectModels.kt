package com.example.model

import androidx.compose.runtime.Immutable

/**
 * User-selectable visual feedback effect spawned at the exact finger touch location.
 */
enum class TouchEffectType(
    val label: String,
    val description: String,
    val baseRadiusDp: Float,
    val durationMs: Long
) {
    ELECTRIC_SPARK(
        label = "Electric Spark",
        description = "Subtle icy-blue micro discharge with branching filaments",
        baseRadiusDp = 22f,
        durationMs = 340L
    ),
    FIRE(
        label = "Fire",
        description = "Compact flame tongues and glowing rising embers",
        baseRadiusDp = 24f,
        durationMs = 420L
    ),
    ICE(
        label = "Ice",
        description = "Crystalline frost star and twinkling ice shards",
        baseRadiusDp = 25f,
        durationMs = 440L
    ),
    CRACK(
        label = "Crack",
        description = "Razor-thin glass fracture radiating from touch point",
        baseRadiusDp = 27f,
        durationMs = 450L
    ),
    NONE(
        label = "None",
        description = "Disable all touch impact effects",
        baseRadiusDp = 0f,
        durationMs = 0L
    );
}

/**
 * Visual intensity preset controlling opacity, detail density, and energy of touch effects.
 */
enum class TouchEffectIntensity(
    val label: String,
    val alphaScale: Float,
    val detailScale: Float,
    val speedScale: Float
) {
    LOW("Low", alphaScale = 0.62f, detailScale = 0.72f, speedScale = 0.92f),
    MEDIUM("Medium", alphaScale = 1.0f, detailScale = 1.0f, speedScale = 1.0f),
    HIGH("High", alphaScale = 1.28f, detailScale = 1.32f, speedScale = 1.08f)
}

@Immutable
data class TouchEffectConfig(
    val enabled: Boolean = true,
    val effectType: TouchEffectType = TouchEffectType.ELECTRIC_SPARK,
    val intensity: TouchEffectIntensity = TouchEffectIntensity.MEDIUM,
    val sizeScale: Float = 1.0f
) {
    val clampedSizeScale: Float
        get() = sizeScale.coerceIn(MIN_TOUCH_EFFECT_SIZE, MAX_TOUCH_EFFECT_SIZE)

    val isActive: Boolean
        get() = enabled && effectType != TouchEffectType.NONE

    val effectiveRadiusDp: Float
        get() = effectType.baseRadiusDp * clampedSizeScale

    companion object {
        const val MIN_TOUCH_EFFECT_SIZE = 0.65f
        const val MAX_TOUCH_EFFECT_SIZE = 1.50f
    }
}

fun VisualizerConfig.toTouchEffectConfig(): TouchEffectConfig = TouchEffectConfig(
    enabled = touchEffectsEnabled,
    effectType = touchEffectType,
    intensity = touchEffectIntensity,
    sizeScale = touchEffectSize.coerceIn(
        TouchEffectConfig.MIN_TOUCH_EFFECT_SIZE,
        TouchEffectConfig.MAX_TOUCH_EFFECT_SIZE
    )
)
