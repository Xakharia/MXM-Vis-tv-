package com.example.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

import java.net.URLDecoder
import java.net.URLEncoder

enum class VisualizerCategory(val label: String) {
    SPECTRUM("Spectrum"),
    RADIAL("Radial & Halo"),
    WAVEFORM("Waveform"),
    PARTICLES("Particles"),
    PSYCHEDELIC("Psychedelic"),
    RETRO("Retro 2000s"),
    VIDEO("Video"),
    DEPTH("Depth")
}

enum class VisualizerStyle(
    val index: Int,
    val title: String,
    val category: VisualizerCategory,
    val description: String
) {
    CLASSIC_BARS(0, "Classic Spectrum", VisualizerCategory.SPECTRUM, "64-band segmented LED bars with peak hold"),
    MIRROR_SPECTRUM(1, "Mirror Horizon", VisualizerCategory.SPECTRUM, "Symmetrical center-axis spectrum with glow"),
    LIQUID_CONTOUR(2, "Liquid Contour", VisualizerCategory.SPECTRUM, "Smooth cubic-bezier frequency curve"),
    OSCILLOSCOPE(3, "Neon Oscilloscope", VisualizerCategory.WAVEFORM, "Crisp multi-trace time-domain scope"),
    RIBBON_FLOW(4, "Harmonic Ribbons", VisualizerCategory.WAVEFORM, "Layered sine-modulated silk waves"),
    PARTICLE_CONSTELLATION(5, "Constellation", VisualizerCategory.PARTICLES, "Connected nodes reacting to beat transients"),
    PSYCHEDELIC_PLASMA(6, "Chroma Plasma", VisualizerCategory.PSYCHEDELIC, "Organic interference rings and hue shifts"),
    WINAMP_PEAK(7, "2000s Peak Meter", VisualizerCategory.RETRO, "Retro green-amber-red segmented VU analyzer"),
    CRT_PHOSPHOR(8, "CRT Phosphor XY", VisualizerCategory.RETRO, "Vintage Lissajous phase & scanline scope"),
    PIXEL_MATRIX(9, "Dot Matrix VU", VisualizerCategory.RETRO, "Retro 16x12 hardware LED matrix display"),
    AUTO_MINIMAL(10, "Horizon Pulse", VisualizerCategory.RADIAL, "Clean minimal radial pulse & horizon"),
    STEREO_LED_VERTICAL(11, "Stereo LED (Vertical)", VisualizerCategory.RETRO, "Vertical stereo blue LED meter with top 2 red peak LEDs"),
    STEREO_LED_HORIZONTAL(12, "Stereo LED (Horizontal)", VisualizerCategory.RETRO, "Horizontal stereo blue LED meter with top 2 red peak LEDs"),
    VFD_STEREO_VU(13, "Cyan VFD Stereo VU", VisualizerCategory.RETRO, "Cyan & red backlit VFD stereo VU meters (stacked in portrait, side-by-side in landscape)"),
    GOLD_WATTS_VU(14, "Warm Watts Stereo VU", VisualizerCategory.RETRO, "Vintage golden-amber WATTS/dB stereo meters (stacked in portrait, side-by-side in landscape)"),
    VIDEO_BACKGROUND(15, "Video Background", VisualizerCategory.VIDEO, "Fullscreen seamless looped video background"),
    DEPTH_STAGE(16, "Depth Stage", VisualizerCategory.DEPTH, "OpenGL 3D depth-mapped particle & atmospheric material stage"),
    STEREO_NEON_DOTS(18, "Neon Dots Stereo", VisualizerCategory.RETRO, "Vertical tapered neon dot bars (Cyan Left, Amber Right)"),
    STEREO_VFD_TAPE(19, "Tape Deck VFD", VisualizerCategory.RETRO, "Fluorescent ice-cyan & red -40 to +10 dB twin horizontal peak meter"),
    SAPPHIRE_WISP(22, "Sapphire Wisp", VisualizerCategory.RADIAL, "Symmetrical sapphire wisp energy portal reacting to bass, snare, hi-hat & vocals"),
    BLUE_SHIFT_CAPSULES(23, "Blue Shift Pills", VisualizerCategory.PSYCHEDELIC, "76 static frosted glass pills reacting with color & light to music"),
    ELECTRIC_PLANET(24, "Volt Planet", VisualizerCategory.RADIAL, "Dark obsidian planet limb etched with cycling lightning fissures"),
    CYBER_SANTA(25, "Cyber Santa", VisualizerCategory.PSYCHEDELIC, "Four neon lines reacting independently to kick, snare, hi-hat, and vocal"),
    STAR_TUNNEL(26, "Crimson Star Tunnel", VisualizerCategory.RADIAL, "Endless 5-point metallic red neon star tunnel surging forward on every kick"),
    CRIMSON_STORM(27, "Crimson Storm", VisualizerCategory.PSYCHEDELIC, "Moody cycling storm clouds lit by branching lightning on kicks");

    val isStereoMeter: Boolean
        get() = this == STEREO_LED_VERTICAL ||
            this == STEREO_LED_HORIZONTAL ||
            this == VFD_STEREO_VU ||
            this == GOLD_WATTS_VU ||
            this == STEREO_NEON_DOTS ||
            this == STEREO_VFD_TAPE

    val isVideoBackground: Boolean
        get() = this == VIDEO_BACKGROUND

    val isDepthStage: Boolean
        get() = this == DEPTH_STAGE

    val isDepthFamily: Boolean
        get() = this == DEPTH_STAGE

    val isReactiveStemStyle: Boolean
        get() = this == SAPPHIRE_WISP

    val supportsGlowBlur: Boolean
        get() = !isVideoBackground && !isDepthStage

    val supportsFrequencyTilt: Boolean
        get() = !isVideoBackground && !isDepthStage && !isStereoMeter && !isReactiveStemStyle &&
            this != OSCILLOSCOPE && this != CRT_PHOSPHOR && this != PSYCHEDELIC_PLASMA

    val supportsAnimationSpeed: Boolean
        get() = !isStereoMeter && !isVideoBackground

    val supportsAlbumArtBackdrop: Boolean
        get() = true
}

@Immutable
data class VisualizerVideoItem(
    val id: String,
    val title: String,
    val isBundled: Boolean,
    val rawResName: String? = null,
    val filePath: String? = null,
    val durationMs: Long = 0L
)

val BUNDLED_VISUALIZER_VIDEOS: List<VisualizerVideoItem> = listOf(
    VisualizerVideoItem(
        id = "bundled_storm_blue",
        title = "Blue Storm Loop",
        isBundled = true,
        rawResName = "video_storm_blue",
        durationMs = 7000L
    ),
    VisualizerVideoItem(
        id = "bundled_plasma_red",
        title = "Magma Plasma Loop",
        isBundled = true,
        rawResName = "video_plasma_red",
        durationMs = 6000L
    ),
    VisualizerVideoItem(
        id = "bundled_sapphire_wisp",
        title = "Sapphire Wisp",
        isBundled = true,
        rawResName = "video_sapphire_wisp",
        durationMs = 8000L
    )
)

fun encodeUserVideoItems(items: List<VisualizerVideoItem>): String {
    if (items.isEmpty()) return ""
    return items.joinToString("\n") { item ->
        listOf(
            URLEncoder.encode(item.id, "UTF-8"),
            URLEncoder.encode(item.title, "UTF-8"),
            URLEncoder.encode(item.filePath.orEmpty(), "UTF-8"),
            item.durationMs.toString()
        ).joinToString("|")
    }
}

fun decodeUserVideoItems(raw: String?): List<VisualizerVideoItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lineSequence().mapNotNull { line ->
        val parts = line.split("|")
        if (parts.size < 4) return@mapNotNull null
        val id = runCatching { URLDecoder.decode(parts[0], "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title = runCatching { URLDecoder.decode(parts[1], "UTF-8") }.getOrNull().orEmpty().ifBlank { "Custom Video" }
        val filePath = runCatching { URLDecoder.decode(parts[2], "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val durationMs = parts[3].toLongOrNull() ?: 0L
        VisualizerVideoItem(
            id = id,
            title = title,
            isBundled = false,
            filePath = filePath,
            durationMs = durationMs
        )
    }.toList()
}

enum class VisualizerColorScheme(val label: String) {
    ALBUM_ART("Song Artwork"),
    CYBER_CYAN("Cyber Cyan"),
    NEON_VIOLET("Neon Violet"),
    SUNSET_EMBER("Sunset Ember"),
    EMERALD_MATRIX("Emerald Matrix"),
    RAINBOW_PRISM("Rainbow Prism"),
    MONOCHROME_ICE("Monochrome Ice")
}

enum class ReactiveVisualizerColorMode(val label: String) {
    VIDEO_ORIGINAL("Video Original"),
    ALBUM_ART("Album Art"),
    MANUAL("Manual")
}

enum class AppThemeStyle(val label: String, val subtitle: String) {
    DARK_STUDIO("Dark Studio", "Deep obsidian surface & luminous accents"),
    PURE_OLED("Pure Black OLED", "True #000000 black for zero glow bleed"),
    GLASS("Apple Glass", "Translucent liquid-glass panels & luminous edge reflections"),
    SKEUOMORPHIC("Hardware Rack", "Metallic bezels & recessed DSP meters"),
    FLAT_MINIMAL("Flat Contrast", "Crisp matte high-legibility UI")
}

enum class LyricFontFamily(val label: String) {
    DEFAULT("Default"),
    ROBOTO("Roboto"),
    MODERN_ANTIQUA("Modern Antiqua"),
    OUTFIT("Outfit"),
    PIXEL("Pixel"),
    SPACE_GROTESK("Space Grotesk"),
    BARLOW_CONDENSED("Barlow Condensed"),
    PLUS_JAKARTA_SANS("Plus Jakarta"),
    JETBRAINS_MONO("JetBrains Mono");

    fun next(): LyricFontFamily = entries[(ordinal + 1) % entries.size]
}

enum class LyricFontSize(
    val label: String,
    val listActiveSp: Float,
    val listInactiveSp: Float,
    val fullscreenActiveSp: Float,
    val fullscreenInactiveSp: Float,
    val overlaySp: Float
) {
    NORMAL("Normal", 20f, 15f, 26f, 18f, 16f),
    BIG("Big", 26f, 19f, 32f, 22f, 21f),
    VERY_BIG("Very Big", 32f, 23f, 38f, 26f, 26f);

    fun next(): LyricFontSize = entries[(ordinal + 1) % entries.size]
}

enum class LyricTransitionEffect(val label: String) {
    NORMAL("Normal"),
    SCROLL_UP("Scroll Up"),
    SLIDE_RTL("Slide Right-to-Left"),
    FLOW("Flow");

    fun next(): LyricTransitionEffect = entries[(ordinal + 1) % entries.size]
}

enum class BigLyricAnimation(val label: String) {
    SCROLL_UP("Scroll Up"),
    TOP_ZOOM_SCROLL("Top & Zoom"),
    FLY_IN_OUT("Fly In & Out"),
    ROTATE("Rotate"),
    DISTORTION("Distortion"),
    BOUNCE("Bounce");

    fun next(): BigLyricAnimation = entries[(ordinal + 1) % entries.size]
}

enum class BigLyricColorOption(val label: String, val argbHex: Long?) {
    AUTO("Auto", null),
    WHITE("White", 0xFFFFFFFF),
    CYAN("Cyan", 0xFF00E5FF),
    GOLD("Gold", 0xFFFFD54F),
    ROSE("Rose", 0xFFFF5282),
    EMERALD("Emerald", 0xFF00E676);

    fun next(): BigLyricColorOption = entries[(ordinal + 1) % entries.size]
}

enum class LyricVisualEffect(val label: String) {
    NONE("None"),
    FIRE("Fire"),
    WATER_DROP("Water Drop"),
    FROZEN("Frozen"),
    SMOKE("Smoke"),
    MIST("Mist");

    fun next(): LyricVisualEffect = entries[(ordinal + 1) % entries.size]
}

enum class LyricEngineStyle(
    val label: String,
    val shortLabel: String = label,
    val description: String = "",
    val isExtendedPreset: Boolean = false
) {
    KINETIC(
        label = "Kinetic",
        shortLabel = "Kinetic",
        description = "MXM Cinema: condensed uppercase typography, layered depth, and optional video motion lock.",
        isExtendedPreset = false
    ),
    KARAOKE_FLOW(
        label = "Karaoke Flow",
        shortLabel = "Karaoke",
        description = "Smooth syllable wipe fill bar with vocal glow and next-line anticipation.",
        isExtendedPreset = true
    ),
    KINETIC_CINEMA(
        label = "Kinetic Cinema",
        shortLabel = "Cinema",
        description = "Anamorphic letterbox frame with dramatic beat-cut scale, slide & condensed type.",
        isExtendedPreset = true
    ),
    CINEMATIC_ATMOSPHERE(
        label = "Cinematic Atmosphere",
        shortLabel = "Atmosphere",
        description = "Layered drifting aurora mist, radial spotlight, and soft breathing depth drift.",
        isExtendedPreset = true
    ),
    DUAL_VOCAL_DUET(
        label = "Dual Vocal / Duet",
        shortLabel = "Duet",
        description = "Split left/right alternating vocal lanes using [A]/[B] tags or phrase alternation.",
        isExtendedPreset = true
    ),
    WAVEFORM_LYRICS(
        label = "Waveform Lyrics",
        shortLabel = "Waveform",
        description = "Live audio waveform ribbon driving reactive vertical bounce and stroke glow.",
        isExtendedPreset = true
    ),
    TYPOGRAPHY_3D(
        label = "3D Typography",
        shortLabel = "3D Type",
        description = "Perspective camera tilt with stacked extruded shadow depth and beat punch.",
        isExtendedPreset = true
    ),
    EDITORIAL_MAGAZINE(
        label = "Editorial / Magazine",
        shortLabel = "Editorial",
        description = "Asymmetric serif pull-quote layout, oversized track index, and hairline rules.",
        isExtendedPreset = true
    ),
    PARTICLE_LIGHT(
        label = "Particle & Light",
        shortLabel = "Particles",
        description = "Luminous particle bursts, volumetric light rays, and additive vocal halo.",
        isExtendedPreset = true
    ),
    RETRO_FILM_VHS(
        label = "Retro Film / VHS",
        shortLabel = "VHS Film",
        description = "CRT scanlines, RGB chromatic split, analog jitter, and REC timecode stamp.",
        isExtendedPreset = true
    );

    fun next(): LyricEngineStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        val coreStyles: List<LyricEngineStyle> = listOf(KINETIC)
        val extendedPresets: List<LyricEngineStyle> = entries.filter { it.isExtendedPreset }
    }
}

@Immutable
data class LyricDoubleTapAdvance(
    val engineStyle: LyricEngineStyle,
    val bigLyricAnimation: BigLyricAnimation,
    val modernLyricAnimationStyle: ModernLyricAnimationStyle,
    val feedbackLabel: String
)

enum class CinemaKineticPreset(val label: String) {
    OVERSIZED_CROP_ZOOM("Oversized Crop"),
    CROSS_SLIDE_SPLIT("Cross Slide"),
    LAYERED_DEPTH_DRIFT("Layered Drift"),
    WORD_EMPHASIS_IMPACT("Word Impact"),
    CINEMA_WIDE_TRACK("Wide Sweep"),
    ECHO_DISSOLVE("Echo Dissolve")
}

enum class KineticLyricColorMode(val label: String) {
    ARTWORK_NEON("Artwork Neon"),
    WHITE("White"),
    SLOW_RGB("Slow RGB");

    fun next(): KineticLyricColorMode = entries[(ordinal + 1) % entries.size]
}

enum class StageFxColorMode(val label: String) {
    AUTO("Match Theme"),
    WHITE("Pure White"),
    ELECTRIC_BLUE("Electric Blue"),
    CYAN("Cyan"),
    GOLD("Gold"),
    CRIMSON("Crimson"),
    EMERALD("Emerald"),
    VIOLET("Violet");

    fun next(): StageFxColorMode = entries[(ordinal + 1) % entries.size]

    fun resolveColor(themePrimary: Color): Color = when (this) {
        AUTO -> themePrimary
        WHITE -> Color(0xFFF5F8FF)
        ELECTRIC_BLUE -> Color(0xFF4C9BFF)
        CYAN -> Color(0xFF00E5FF)
        GOLD -> Color(0xFFFFC947)
        CRIMSON -> Color(0xFFFF466E)
        EMERALD -> Color(0xFF2EFF9E)
        VIOLET -> Color(0xFFB36BFF)
    }

    companion object {
        fun fromStoredName(raw: String?): StageFxColorMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

/**
 * Mutually exclusive global atmospheric overlay across all visualizers.
 * The user can enable either [SMOKE] or [GLITTER] (or [OFF]), never both simultaneously.
 */
enum class StageAtmosphereMode(val label: String) {
    OFF("Off"),
    SMOKE("Smoke"),
    GLITTER("Glitter");

    fun next(): StageAtmosphereMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): StageAtmosphereMode =
            entries.firstOrNull { it.name == raw } ?: GLITTER
    }
}

enum class GlitterColorMode(val label: String) {
    GOLD("Gold"),
    SILVER("Silver"),
    ALBUM_ART("Album Colors");

    fun next(): GlitterColorMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): GlitterColorMode =
            entries.firstOrNull { it.name == raw } ?: GOLD
    }
}

enum class GlitterDirection(val label: String, val dirX: Float, val dirY: Float) {
    UP("Up", 0f, 1f),
    DOWN("Down", 0f, -1f),
    LEFT("Left", -1f, 0f),
    RIGHT("Right", 1f, 0f),
    UP_RIGHT("Up-Right", 0.7071f, 0.7071f),
    DOWN_LEFT("Down-Left", -0.7071f, -0.7071f),
    SWIRL("Swirl", 0f, 0f);

    fun next(): GlitterDirection = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): GlitterDirection =
            entries.firstOrNull { it.name == raw } ?: UP
    }
}

@Immutable
data class VideoMotionFrame(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val zoom: Float = 0f,
    val energy: Float = 0f,
    val isTracking: Boolean = false
)

enum class ModernLyricAnimationStyle(val label: String, val subtitle: String) {
    CINEMATIC("Cinematic", "3D depth tilt & smooth vertical scroll"),
    FLOW("Flow", "Fluid lateral wave-glide & luminous gradient"),
    PIXELATE("Pixelate", "Outgoing lyric shrinks, pixelates & fades out"),
    MINIMAL("Minimal", "Crisp fade cross-dissolve with zero tilt or drift");

    fun next(): ModernLyricAnimationStyle = entries[(ordinal + 1) % entries.size]
}

enum class ModernLyricWordMode(val label: String) {
    WORD_BY_WORD("Word by Word"),
    LINE_BY_LINE("Line by Line");

    fun next(): ModernLyricWordMode = entries[(ordinal + 1) % entries.size]
}

enum class ModernLyricNeonStyle(val label: String) {
    SMOOTH("Smooth Neon"),
    FLICKER("Flickering Neon");

    fun next(): ModernLyricNeonStyle = entries[(ordinal + 1) % entries.size]
}

enum class WordZoomLevel(
    val label: String,
    val multiplier: Float,
    val activeScale: Float,
    val bridgeScale: Float,
    val inactiveScale: Float
) {
    ZOOM_2X("2x", 2f, activeScale = 1.56f, bridgeScale = 0.94f, inactiveScale = 0.78f),
    ZOOM_3X("3x", 3f, activeScale = 1.86f, bridgeScale = 0.86f, inactiveScale = 0.62f),
    ZOOM_4X("4x", 4f, activeScale = 2.16f, bridgeScale = 0.80f, inactiveScale = 0.54f);

    fun next(): WordZoomLevel = entries[(ordinal + 1) % entries.size]
}

enum class DepthMaterial(val label: String) {
    SAND("Sand"),
    FIRE("Fire"),
    SMOKE("Smoke"),
    NONE("None");

    fun next(): DepthMaterial = entries[(ordinal + 1) % entries.size]
}

enum class FireOrigin(val label: String) {
    SIDES("Sides"),
    TOP("Top"),
    SIDES_AND_TOP("Sides & Top")
}

enum class RefillAudioDriver(val label: String) {
    NONE("Steady"),
    BASS("Bass"),
    HIHAT("Hi-Hat"),
    SNARE("Snare");

    fun next(): RefillAudioDriver = entries[(ordinal + 1) % entries.size]
}

enum class SandBassPulseMode(val label: String, val description: String) {
    RIPPLE("Ripple", "Bass hits radiate outward ripples across the sand."),
    WAVE("Wave", "Bass hits sweep sideways across the image in waves."),
    SWIRL("Swirl", "Bass hits spin sand outward with a playful hop.")
}

@Immutable
data class MaterialPhysicsConfig(
    val amount: Float = 1.0f,
    val weight: Float = 1.0f,
    val thickness: Float = 1.0f,
    val refillSpeed: Float = 1.0f,
    val refillAudioDriver: RefillAudioDriver = RefillAudioDriver.NONE,
    val opacity: Float = 0.78f
)

enum class RenderEngineMode(val label: String, val subtitle: String) {
    OPENGL("OpenGL ES", "GPU-accelerated shaders, real bloom & smooth 3D meters (Recommended)"),
    STANDARD("Standard Canvas", "Classic Compose 2D Canvas rendering"),
    SURFACE_OPENGL("Direct OpenGL ES", "SurfaceView HWC plane — skips UI copy, fastest for shaders on TV"),
    SURFACE_HARDWARE_2D("Direct 2D (Hardware)", "Dedicated SurfaceView hardware 2D — bypasses Compose on Slow TV"),
    SURFACE_SOFTWARE_2D("Direct 2D (Software)", "CPU SurfaceView fallback for buggy TV GPU drivers"),
    FILAMENT("Filament 3D", "Google Filament PBR 3D engine with live HDR geometry & lighting");

    val isOpenGl: Boolean
        get() = this == OPENGL || this == SURFACE_OPENGL

    val isFilament: Boolean
        get() = this == FILAMENT

    val usesDirectSurface: Boolean
        get() = this == SURFACE_OPENGL || this == SURFACE_HARDWARE_2D || this == SURFACE_SOFTWARE_2D || this == FILAMENT
}

enum class TvVideoPlaybackMode(val label: String, val shortLabel: String) {
    LOOP_SINGLE("Loop Current Video", "Loop 1"),
    LOOP_PLAYLIST("Loop Playlist", "Loop All"),
    ROTATE_30S("Change Every 30s", "30s Auto");

    fun next(): TvVideoPlaybackMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): TvVideoPlaybackMode =
            entries.firstOrNull { it.name == raw } ?: LOOP_SINGLE
    }
}

val ALLOWED_FPS_OPTIONS = listOf(30, 60)

@Immutable
data class VisualizerConfig(
    val renderEngineMode: RenderEngineMode = RenderEngineMode.OPENGL,
    val styleIndex: Int = 0,
    val colorScheme: VisualizerColorScheme = VisualizerColorScheme.ALBUM_ART,
    val backgroundHex: Long = 0xFF070911,
    val useOledBlackBg: Boolean = false,
    val showAlbumArtBg: Boolean = true,
    val albumArtVisibility: Float = 0.80f,
    val intensity: Float = 1.0f,
    val sensitivity: Float = 1.1f,
    val drumSensitivity: Float = 1.0f,
    val autoSensitivityEnabled: Boolean = true,
    val frequencyTilt: Float = 0.0f,
    val animationSpeed: Float = 1.0f,
    val targetFps: Int = 60,
    val glowBlur: Float = 0.19f,
    val brightness: Float = 0.80f,
    val transparency: Float = 0.9f,
    val depthStrength: Float = 0.20f,
    val depthTiltSensitivity: Float = 1.0f,
    val depthMovementAmount: Float = 1.0f,
    val depthMovementSpeed: Float = 1.0f,
    val depthMaterial: DepthMaterial = DepthMaterial.SAND,
    val depthMaterialOpacity: Float = 0.78f,
    val sandMatchArtworkColor: Boolean = true,
    val sandSpeed: Float = 1.0f,
    val sandBassPulseEnabled: Boolean = false,
    val sandBassPulseMode: SandBassPulseMode = SandBassPulseMode.RIPPLE,
    val sandBassPulseStrength: Float = 1.0f,
    val fireOrigin: FireOrigin = FireOrigin.SIDES_AND_TOP,
    val smokeDensity: Float = 0.30f,
    val tiltEnabled: Boolean = false,
    val stereo3dDepthEnabled: Boolean = false,
    val playerMenuGlassEnabled: Boolean = true,
    val unfocusedMenuBlurEnabled: Boolean = true,
    val unfocusedMenuBlurDp: Float = 8f,
    val glassEffectEnabled: Boolean = true,
    val glassOpacity: Float = 0.65f,
    val menuAnimationsEnabled: Boolean = true,
    val sandPhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 1.0f, opacity = 0.78f),
    val firePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 0.55f, opacity = 0.45f),
    val smokePhysics: MaterialPhysicsConfig = MaterialPhysicsConfig(amount = 0.30f, opacity = 0.30f),
    val globalAtmosphereMode: StageAtmosphereMode = StageAtmosphereMode.GLITTER,
    val globalSmokeEnabled: Boolean = false,
    val glitterColorMode: GlitterColorMode = GlitterColorMode.GOLD,
    val glitterIntensity: Float = 1.0f,
    val glitterSize: Float = 1.0f,
    val glitterSpeed: Float = 1.0f,
    val glitterDirection: GlitterDirection = GlitterDirection.UP,
    val globalLightningEnabled: Boolean = true,
    val globalLightningIntensity: Float = 1.0f,
    val globalLightningColorMode: StageFxColorMode = StageFxColorMode.AUTO,
    val globalStrobeEnabled: Boolean = true,
    val globalStrobeIntensity: Float = 1.0f,
    val globalStrobeColorMode: StageFxColorMode = StageFxColorMode.AUTO,
    val showTrackOverlay: Boolean = true,
    val showLyricsOverlay: Boolean = true,
    val lyricEngineStyle: LyricEngineStyle = LyricEngineStyle.KINETIC,
    val modernLyricAnimationStyle: ModernLyricAnimationStyle = ModernLyricAnimationStyle.CINEMATIC,
    val modernLyricWordMode: ModernLyricWordMode = ModernLyricWordMode.WORD_BY_WORD,
    val modernLyricWordZoomEnabled: Boolean = true,
    val modernLyricNeonStyle: ModernLyricNeonStyle = ModernLyricNeonStyle.SMOOTH,
    val modernLyricIntensity: Float = 1.0f,
    val modernLyricSpeed: Float = 1.0f,
    val modernLyricAnimationsEnabled: Boolean = true,
    val modernLyricOffsetX: Float = 0f,
    val modernLyricOffsetY: Float = 0f,
    val modernLyricDragEnabled: Boolean = true,
    val modernLyricDoubleTapStyleEnabled: Boolean = true,
    val wordZoomLevel: WordZoomLevel = WordZoomLevel.ZOOM_2X,
    val wordGapScale: Float = 1.0f,
    val cinemaIntensity: Float = 1.0f,
    val cinemaSpeed: Float = 1.0f,
    val cinemaScale: Float = 1.0f,
    val cinemaSpacing: Float = 1.0f,
    val cinemaOpacity: Float = 0.95f,
    val cinemaMatchVideoMotion: Boolean = true,
    val cinemaColorMode: KineticLyricColorMode = KineticLyricColorMode.ARTWORK_NEON,
    val classicWordMode: ModernLyricWordMode = ModernLyricWordMode.LINE_BY_LINE,
    val lyricFontSize: LyricFontSize = LyricFontSize.NORMAL,
    val lyricFontFamily: LyricFontFamily = LyricFontFamily.DEFAULT,
    val lyricTransitionEffect: LyricTransitionEffect = LyricTransitionEffect.FLOW,
    val bigLyricAnimation: BigLyricAnimation = BigLyricAnimation.SCROLL_UP,
    val bigLyricColor: BigLyricColorOption = BigLyricColorOption.AUTO,
    val bigLyricTransparencyPercent: Int = 20,
    val lyricVisualEffect: LyricVisualEffect = LyricVisualEffect.NONE,
    val lyricCharPreZoomEnabled: Boolean = true,
    val bigLyricOffsetX: Float = 0f,
    val bigLyricOffsetY: Float = 0f,
    val themeStyle: AppThemeStyle = AppThemeStyle.DARK_STUDIO,
    val customAccentHex: Long = 0xFF00E5FF,
    val favoriteStyleIndices: Set<Int> = emptySet(),
    val favoritesOnlyMode: Boolean = false,
    val selectedVideoId: String = "bundled_storm_blue",
    val userVideos: List<VisualizerVideoItem> = emptyList(),
    val videoBrightness: Float = 0.80f,
    val videoBassBoostEnabled: Boolean = true,
    val videoBassBoostIntensity: Float = 0.55f,
    val reactiveBassEnabled: Boolean = true,
    val reactiveSnareEnabled: Boolean = false,
    val reactiveHiHatEnabled: Boolean = true,
    val reactiveVocalsEnabled: Boolean = false,
    val reactiveColorMode: ReactiveVisualizerColorMode = ReactiveVisualizerColorMode.ALBUM_ART,
    val reactiveManualColorHex: Long = 0xFF38F2FF,
    val lyricPresetConfig: LyricPresetConfig = LyricPresetConfig(),
    val savedLyricConfigs: List<SavedLyricConfiguration> = emptyList()
) {
    val activeStyle: VisualizerStyle
        get() = VisualizerStyle.entries.firstOrNull { it.index == styleIndex } ?: VisualizerStyle.CLASSIC_BARS

    val effectiveAlbumArtVisibility: Float
        get() = if (!showAlbumArtBg) 0f else albumArtVisibility.coerceIn(0f, 1f)

    /**
     * Resolves the single active global atmosphere effect, guaranteeing Smoke and Glitter
     * are strictly mutually exclusive even if a caller toggled [globalSmokeEnabled] directly.
     */
    val effectiveAtmosphereMode: StageAtmosphereMode
        get() = when {
            globalSmokeEnabled -> StageAtmosphereMode.SMOKE
            globalAtmosphereMode == StageAtmosphereMode.GLITTER -> StageAtmosphereMode.GLITTER
            else -> StageAtmosphereMode.OFF
        }

    val isSmokeActive: Boolean
        get() = effectiveAtmosphereMode == StageAtmosphereMode.SMOKE

    val isGlitterActive: Boolean
        get() = effectiveAtmosphereMode == StageAtmosphereMode.GLITTER

    fun withAtmosphereMode(mode: StageAtmosphereMode): VisualizerConfig = copy(
        globalAtmosphereMode = mode,
        globalSmokeEnabled = mode == StageAtmosphereMode.SMOKE
    )

    fun displayableStyles(): List<VisualizerStyle> {
        val validIndices = VisualizerStyle.entries.map { it.index }.toSet()
        val favs = favoriteStyleIndices.filter { it in validIndices }
        return if (favoritesOnlyMode && favs.isNotEmpty()) {
            VisualizerStyle.entries.filter { it.index in favs }
        } else {
            VisualizerStyle.entries
        }
    }

    fun allAvailableVideos(): List<VisualizerVideoItem> = BUNDLED_VISUALIZER_VIDEOS + userVideos

    fun activeVideo(): VisualizerVideoItem =
        allAvailableVideos().firstOrNull { it.id == selectedVideoId } ?: BUNDLED_VISUALIZER_VIDEOS.first()

    fun physicsFor(material: DepthMaterial): MaterialPhysicsConfig = when (material) {
        DepthMaterial.SAND -> sandPhysics
        DepthMaterial.FIRE -> firePhysics
        DepthMaterial.SMOKE -> smokePhysics
        DepthMaterial.NONE -> MaterialPhysicsConfig()
    }

    fun withMaterialPhysics(
        material: DepthMaterial,
        transform: (MaterialPhysicsConfig) -> MaterialPhysicsConfig
    ): VisualizerConfig = when (material) {
        DepthMaterial.SAND -> copy(sandPhysics = transform(sandPhysics))
        DepthMaterial.FIRE -> copy(firePhysics = transform(firePhysics))
        DepthMaterial.SMOKE -> copy(smokePhysics = transform(smokePhysics))
        DepthMaterial.NONE -> this
    }

    /**
     * Cycles through Kinetic and the recent lyric preset styles on double-tap.
     */
    fun advanceLyricModeOrStyleOnDoubleTap(): LyricDoubleTapAdvance {
        val nextPreset = lyricEngineStyle.next()
        return LyricDoubleTapAdvance(
            engineStyle = nextPreset,
            bigLyricAnimation = bigLyricAnimation,
            modernLyricAnimationStyle = modernLyricAnimationStyle,
            feedbackLabel = nextPreset.label
        )
    }
}
