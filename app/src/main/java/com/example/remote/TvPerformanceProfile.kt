package com.example.remote

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

/**
 * Selectable TV rendering performance profile controlling frame rate, internal render
 * resolution, texture downscale, smoke simulation, tilt parallax, bloom passes, and 3D depth.
 */
enum class TvPerformanceProfile(
    val label: String,
    val shortLabel: String,
    val maxFps: Int,
    val maxHeightPx: Int,
    val textureScale: Float,
    val smokeEnabled: Boolean,
    val tiltEnabled: Boolean,
    val bloomPasses: Int,
    val depth3dEnabled: Boolean,
    val blurEnabled: Boolean,
    val glassEnabled: Boolean,
    val animationsEnabled: Boolean,
    val summary: String
) {
    SLOW(
        label = "Slow TV",
        shortLabel = "Slow",
        maxFps = 30,
        maxHeightPx = 720,
        textureScale = 0.50f,
        smokeEnabled = false,
        tiltEnabled = false,
        bloomPasses = 0,
        depth3dEnabled = false,
        blurEnabled = false,
        glassEnabled = false,
        animationsEnabled = false,
        summary = "30 FPS • 720p • No blur, glass, fade/morph, smoke or tilt"
    ),
    NORMAL(
        label = "Normal",
        shortLabel = "Normal",
        maxFps = 60,
        maxHeightPx = 1080,
        textureScale = 0.75f,
        smokeEnabled = true,
        tiltEnabled = true,
        bloomPasses = 1,
        depth3dEnabled = true,
        blurEnabled = true,
        glassEnabled = true,
        animationsEnabled = true,
        summary = "60 FPS • 1080p • Balanced glow & smoke"
    ),
    HIGH_END(
        label = "High-End",
        shortLabel = "High-End",
        maxFps = 120,
        maxHeightPx = 2160,
        textureScale = 1.0f,
        smokeEnabled = true,
        tiltEnabled = true,
        bloomPasses = 2,
        depth3dEnabled = true,
        blurEnabled = true,
        glassEnabled = true,
        animationsEnabled = true,
        summary = "Max FPS • 4K native • Full 3D, smoke & glow"
    );

    fun applyToConfig(
        config: com.example.model.VisualizerConfig,
        enableWhenNotSlow: Boolean = false
    ): com.example.model.VisualizerConfig {
        val clampedFps = config.targetFps.coerceAtMost(maxFps)
        return when {
            this == SLOW -> config.copy(
                targetFps = clampedFps,
                unfocusedMenuBlurEnabled = false,
                glassEffectEnabled = false,
                playerMenuGlassEnabled = false,
                menuAnimationsEnabled = false
            )
            enableWhenNotSlow -> config.copy(
                targetFps = clampedFps,
                unfocusedMenuBlurEnabled = blurEnabled,
                glassEffectEnabled = glassEnabled,
                playerMenuGlassEnabled = glassEnabled,
                menuAnimationsEnabled = animationsEnabled
            )
            else -> if (config.targetFps != clampedFps) config.copy(targetFps = clampedFps) else config
        }
    }

    companion object {
        fun fromStoredName(name: String?): TvPerformanceProfile =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: NORMAL

        /**
         * Computes internal GL scene FBO dimensions capped to [profile.maxHeightPx]
         * while preserving exact aspect ratio and even pixel alignment.
         */
        fun computeScaledDimensions(
            surfaceWidth: Int,
            surfaceHeight: Int,
            profile: TvPerformanceProfile
        ): Pair<Int, Int> {
            val w = surfaceWidth.coerceAtLeast(16)
            val h = surfaceHeight.coerceAtLeast(16)
            val maxH = profile.maxHeightPx.coerceAtLeast(360)
            if (h <= maxH) return w to h
            val scale = maxH.toFloat() / h.toFloat()
            val scaledW = ((w * scale).roundToInt() / 2 * 2).coerceAtLeast(16)
            val scaledH = (maxH / 2 * 2).coerceAtLeast(16)
            return scaledW to scaledH
        }

        /**
         * Recommends a TV profile purely from probed hardware metrics.
         */
        fun recommendFromMetrics(
            totalRamMb: Long,
            cpuCores: Int,
            glesMajor: Int,
            avgFrameMs: Float,
            gpuRenderer: String
        ): TvPerformanceProfile {
            val lowerGpu = gpuRenderer.lowercase()
            val isLowEndGpu = lowerGpu.contains("mali-400") ||
                lowerGpu.contains("mali-450") ||
                lowerGpu.contains("mali-t720") ||
                lowerGpu.contains("mali-g31") ||
                lowerGpu.contains("powervr ge8") ||
                lowerGpu.contains("powervr sgx") ||
                lowerGpu.contains("swiftshader") ||
                lowerGpu.contains("llvmpipe")

            if (glesMajor < 3 || totalRamMb in 1..2300 || cpuCores in 1..3 || avgFrameMs > 18f || isLowEndGpu) {
                return SLOW
            }

            val isHighEndGpu = lowerGpu.contains("nvidia") ||
                lowerGpu.contains("tegra") ||
                lowerGpu.contains("adreno 6") ||
                lowerGpu.contains("adreno 7") ||
                lowerGpu.contains("mali-g7") ||
                lowerGpu.contains("mali-g57") ||
                lowerGpu.contains("mali-g6") ||
                lowerGpu.contains("apple") ||
                lowerGpu.contains("immersalis")

            if (totalRamMb >= 3800 && cpuCores >= 4 && avgFrameMs in 0.01f..6.5f && isHighEndGpu) {
                return HIGH_END
            }
            return NORMAL
        }
    }
}

@Immutable
data class TvDiagnosticsResult(
    val gpuRenderer: String = "Unknown GPU",
    val glesMajor: Int = 2,
    val totalRamMb: Long = 0L,
    val cpuCores: Int = 0,
    val maxTextureSize: Int = 2048,
    val displayRefreshHz: Int = 60,
    val avgFrameMs: Float = 0f,
    val recommendedProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val timestampMs: Long = 0L
) {
    fun toCompactSummary(): String {
        val ramGb = if (totalRamMb > 0L) String.format(java.util.Locale.US, "%.1f GB", totalRamMb / 1024f) else "?"
        val frameStr = if (avgFrameMs > 0f) String.format(java.util.Locale.US, "%.1fms", avgFrameMs) else "n/a"
        val shortGpu = gpuRenderer.take(26).trim()
        return "$shortGpu • ES$glesMajor • $ramGb RAM • ${cpuCores}c • $frameStr • Rec: ${recommendedProfile.shortLabel}"
    }
}
