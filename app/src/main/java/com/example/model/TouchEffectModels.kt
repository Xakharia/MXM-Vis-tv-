package com.example.model

import androidx.compose.runtime.Immutable

/**
 * Touch feedback effect spawned at the exact finger touch location.
 * Electric Spark is the sole active visual effect; holding grows it smoothly up to 3x size.
 */
enum class TouchEffectType(
    val label: String,
    val description: String,
    val baseRadiusDp: Float,
    val durationMs: Long
) {
    ELECTRIC_SPARK(
        label = "Electric Spark",
        description = "Icy-blue micro discharge with branching filaments that grows up to 3x while held",
        baseRadiusDp = 22f,
        durationMs = 340L
    ),
    NONE(
        label = "None",
        description = "Disable all touch impact effects",
        baseRadiusDp = 0f,
        durationMs = 0L
    );

    companion object {
        /**
         * Parses persisted preference names safely, mapping removed legacy types
         * (FIRE, ICE, CRACK) to [ELECTRIC_SPARK].
         */
        fun fromStoredName(name: String?): TouchEffectType = when (name?.uppercase()) {
            "NONE" -> NONE
            else -> ELECTRIC_SPARK
        }
    }
}

/**
 * Visual intensity preset controlling opacity, detail density, and energy of touch sparks.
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
        const val MAX_HOLD_SCALE = 3.0f
        const val HOLD_GROW_DURATION_MS = 1_800L
    }
}

fun VisualizerConfig.toTouchEffectConfig(): TouchEffectConfig = TouchEffectConfig(
    enabled = touchEffectsEnabled,
    effectType = if (touchEffectType == TouchEffectType.NONE) TouchEffectType.NONE else TouchEffectType.ELECTRIC_SPARK,
    intensity = touchEffectIntensity,
    sizeScale = touchEffectSize.coerceIn(
        TouchEffectConfig.MIN_TOUCH_EFFECT_SIZE,
        TouchEffectConfig.MAX_TOUCH_EFFECT_SIZE
    )
)
