package com.example.model

import androidx.compose.runtime.Immutable

enum class LyricBackgroundType(val label: String, val subtitle: String) {
    TRANSPARENT("Transparent", "Show visualizer stage directly behind lyrics"),
    ARTWORK_GLOW("Artwork Glow", "Soft ambient glow tinted from album artwork"),
    DARK_CINEMA("Dark Cinema", "High-contrast obsidian theatrical backdrop"),
    GRADIENT_AURORA("Aurora", "Slow-drifting layered neon atmosphere gradient"),
    VIGNETTE_STAGE("Vignette", "Radial spotlight center with deep dark edges"),
    PAPER_EDITORIAL("Editorial Paper", "Warm matte cream surface with crisp dark ink"),
    VHS_GRAIN("VHS Tape", "Dark phosphor CRT wash with scanlines & noise");

    fun next(): LyricBackgroundType = entries[(ordinal + 1) % entries.size]
}

enum class SongSection(
    val label: String,
    val badgeColorHex: Long,
    val intensityMultiplier: Float,
    val speedMultiplier: Float
) {
    INTRO("Intro", 0xFF64B5F6, 0.72f, 0.78f),
    VERSE("Verse", 0xFF4DD0E1, 0.90f, 0.92f),
    PRE_CHORUS("Pre-Chorus", 0xFFFFB74D, 1.12f, 1.10f),
    CHORUS("Chorus", 0xFFFF5282, 1.32f, 1.22f),
    DROP("Drop", 0xFFFF3D00, 1.48f, 1.36f),
    BRIDGE("Bridge", 0xFFBA68C8, 0.80f, 0.84f),
    OUTRO("Outro", 0xFF90A4AE, 0.65f, 0.72f)
}

@Immutable
data class SongStructureSnapshot(
    val section: SongSection = SongSection.VERSE,
    val confidence: Float = 0.5f,
    val estimatedBpm: Int = 120,
    val vocalActivity: Float = 0.5f,
    val energyLevel: Float = 0.35f,
    val isChorusRepeat: Boolean = false
)

@Immutable
data class LyricPresetConfig(
    val adaptiveModeEnabled: Boolean = false,
    val animationIntensity: Float = 1.0f,
    val transitionSpeed: Float = 1.0f,
    val backgroundType: LyricBackgroundType = LyricBackgroundType.ARTWORK_GLOW,
    val typographyScale: Float = 1.0f,
    val letterSpacingSp: Float = 0.0f,
    val audioReactiveEnabled: Boolean = true
) {
    fun clamped(): LyricPresetConfig = copy(
        animationIntensity = animationIntensity.coerceIn(0.2f, 1.8f),
        transitionSpeed = transitionSpeed.coerceIn(0.4f, 2.0f),
        typographyScale = typographyScale.coerceIn(0.7f, 1.6f),
        letterSpacingSp = letterSpacingSp.coerceIn(-0.5f, 6.0f)
    )
}

@Immutable
data class SavedLyricConfiguration(
    val id: String,
    val name: String,
    val presetStyleName: String,
    val fontFamilyName: String,
    val config: LyricPresetConfig,
    val createdAtMs: Long
) {
    val presetStyle: LyricEngineStyle
        get() = LyricEngineStyle.entries.firstOrNull { it.name == presetStyleName }
            ?: LyricEngineStyle.KARAOKE_FLOW

    val fontFamily: LyricFontFamily
        get() = LyricFontFamily.entries.firstOrNull { it.name == fontFamilyName }
            ?: LyricFontFamily.DEFAULT
}

private fun esc(s: String): String =
    s.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n")

private fun unesc(s: String): String {
    val sb = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) {
            when (s[i + 1]) {
                '\\' -> sb.append('\\')
                'p' -> sb.append('|')
                'n' -> sb.append('\n')
                else -> sb.append(s[i + 1])
            }
            i += 2
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}

fun encodeSavedLyricConfigurations(list: List<SavedLyricConfiguration>): String =
    list.joinToString("\n") { item ->
        val c = item.config.clamped()
        listOf(
            esc(item.id),
            esc(item.name),
            item.presetStyleName,
            item.fontFamilyName,
            c.adaptiveModeEnabled.toString(),
            c.animationIntensity.toString(),
            c.transitionSpeed.toString(),
            c.backgroundType.name,
            c.typographyScale.toString(),
            c.letterSpacingSp.toString(),
            c.audioReactiveEnabled.toString(),
            item.createdAtMs.toString()
        ).joinToString("|")
    }

fun decodeSavedLyricConfigurations(raw: String?): List<SavedLyricConfiguration> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lineSequence()
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 12) return@mapNotNull null
            runCatching {
                val bg = LyricBackgroundType.entries.firstOrNull { it.name == parts[7] }
                    ?: LyricBackgroundType.ARTWORK_GLOW
                SavedLyricConfiguration(
                    id = unesc(parts[0]),
                    name = unesc(parts[1]),
                    presetStyleName = parts[2],
                    fontFamilyName = parts[3],
                    config = LyricPresetConfig(
                        adaptiveModeEnabled = parts[4].toBoolean(),
                        animationIntensity = parts[5].toFloatOrNull() ?: 1.0f,
                        transitionSpeed = parts[6].toFloatOrNull() ?: 1.0f,
                        backgroundType = bg,
                        typographyScale = parts[8].toFloatOrNull() ?: 1.0f,
                        letterSpacingSp = parts[9].toFloatOrNull() ?: 0.0f,
                        audioReactiveEnabled = parts[10].toBoolean()
                    ).clamped(),
                    createdAtMs = parts[11].toLongOrNull() ?: 0L
                )
            }.getOrNull()
        }
        .toList()
}

fun LyricEngineStyle.defaultBackgroundType(): LyricBackgroundType = when (this) {
    LyricEngineStyle.KARAOKE_FLOW -> LyricBackgroundType.ARTWORK_GLOW
    LyricEngineStyle.KINETIC_CINEMA -> LyricBackgroundType.DARK_CINEMA
    LyricEngineStyle.CINEMATIC_ATMOSPHERE -> LyricBackgroundType.GRADIENT_AURORA
    LyricEngineStyle.DUAL_VOCAL_DUET -> LyricBackgroundType.VIGNETTE_STAGE
    LyricEngineStyle.WAVEFORM_LYRICS -> LyricBackgroundType.DARK_CINEMA
    LyricEngineStyle.TYPOGRAPHY_3D -> LyricBackgroundType.VIGNETTE_STAGE
    LyricEngineStyle.EDITORIAL_MAGAZINE -> LyricBackgroundType.PAPER_EDITORIAL
    LyricEngineStyle.PARTICLE_LIGHT -> LyricBackgroundType.DARK_CINEMA
    LyricEngineStyle.RETRO_FILM_VHS -> LyricBackgroundType.VHS_GRAIN
    else -> LyricBackgroundType.ARTWORK_GLOW
}

fun LyricEngineStyle.recommendedFontFamily(): LyricFontFamily = when (this) {
    LyricEngineStyle.KARAOKE_FLOW -> LyricFontFamily.OUTFIT
    LyricEngineStyle.KINETIC_CINEMA -> LyricFontFamily.BARLOW_CONDENSED
    LyricEngineStyle.CINEMATIC_ATMOSPHERE -> LyricFontFamily.PLUS_JAKARTA_SANS
    LyricEngineStyle.DUAL_VOCAL_DUET -> LyricFontFamily.OUTFIT
    LyricEngineStyle.WAVEFORM_LYRICS -> LyricFontFamily.SPACE_GROTESK
    LyricEngineStyle.TYPOGRAPHY_3D -> LyricFontFamily.SPACE_GROTESK
    LyricEngineStyle.EDITORIAL_MAGAZINE -> LyricFontFamily.MODERN_ANTIQUA
    LyricEngineStyle.PARTICLE_LIGHT -> LyricFontFamily.OUTFIT
    LyricEngineStyle.RETRO_FILM_VHS -> LyricFontFamily.JETBRAINS_MONO
    else -> LyricFontFamily.DEFAULT
}

fun LyricEngineStyle.accentColorPair(): Pair<Long, Long> = when (this) {
    LyricEngineStyle.MODERN -> 0xFF38F2FF to 0xFFFF5282
    LyricEngineStyle.CLASSIC -> 0xFFFFFFFF to 0xFF90CAF9
    LyricEngineStyle.KINETIC -> 0xFFFFD54F to 0xFFFF5252
    LyricEngineStyle.KARAOKE_FLOW -> 0xFF00E5FF to 0xFFFFD54F
    LyricEngineStyle.KINETIC_CINEMA -> 0xFFFF3D57 to 0xFFFFFFFF
    LyricEngineStyle.CINEMATIC_ATMOSPHERE -> 0xFF7C4DFF to 0xFF00E5FF
    LyricEngineStyle.DUAL_VOCAL_DUET -> 0xFF00E5FF to 0xFFFF6E9C
    LyricEngineStyle.WAVEFORM_LYRICS -> 0xFF00E676 to 0xFF18FFFF
    LyricEngineStyle.TYPOGRAPHY_3D -> 0xFFFF9100 to 0xFFFF2E93
    LyricEngineStyle.EDITORIAL_MAGAZINE -> 0xFF1A1714 to 0xFFB85C38
    LyricEngineStyle.PARTICLE_LIGHT -> 0xFFFFD166 to 0xFF06D6A0
    LyricEngineStyle.RETRO_FILM_VHS -> 0xFFFF5E7E to 0xFF5CE1E6
}
