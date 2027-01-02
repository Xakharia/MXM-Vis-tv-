package com.example.remote

import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.MaterialPhysicsConfig
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.ReactiveVisualizerColorMode
import com.example.model.RefillAudioDriver
import com.example.model.RenderEngineMode
import com.example.model.GlitterColorMode
import com.example.model.GlitterDirection
import com.example.model.SandBassPulseMode
import com.example.model.StageAtmosphereMode
import com.example.model.StageFxColorMode
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel

/**
 * Full serializable snapshot of all visual, depth/3D, shader, video, and lyric settings
 * shared between phone controller and Android TV host.
 *
 * Excludes device-local chrome (themeStyle, customAccentHex), phone file paths (userVideos),
 * audio input source, and permissions. All enums are serialized by name and unknown enum
 * names are safely ignored on decode.
 */
data class SyncedConfig(
    val renderEngineMode: String = RenderEngineMode.OPENGL.name,
    val styleIndex: Int = 0,
    val colorScheme: String = VisualizerColorScheme.ALBUM_ART.name,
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
    val depthMaterial: String = DepthMaterial.SAND.name,
    val depthMaterialOpacity: Float = 0.78f,
    val sandMatchArtworkColor: Boolean = true,
    val sandSpeed: Float = 1.0f,
    val sandBassPulseEnabled: Boolean = false,
    val sandBassPulseMode: String = SandBassPulseMode.RIPPLE.name,
    val sandBassPulseStrength: Float = 1.0f,
    val fireOrigin: String = FireOrigin.SIDES_AND_TOP.name,
    val smokeDensity: Float = 0.30f,
    val tiltEnabled: Boolean = false,
    val stereo3dDepthEnabled: Boolean = false,
    val playerMenuGlassEnabled: Boolean = true,
    val unfocusedMenuBlurEnabled: Boolean = true,
    val unfocusedMenuBlurDp: Float = 8f,
    val glassEffectEnabled: Boolean = true,
    val glassOpacity: Float = 0.65f,
    val menuAnimationsEnabled: Boolean = true,
    val sandAmount: Float = 1.0f,
    val sandWeight: Float = 1.0f,
    val sandThickness: Float = 1.0f,
    val sandRefillSpeed: Float = 1.0f,
    val sandRefillAudioDriver: String = RefillAudioDriver.NONE.name,
    val sandOpacity: Float = 0.78f,
    val fireAmount: Float = 0.55f,
    val fireWeight: Float = 1.0f,
    val fireThickness: Float = 1.0f,
    val fireRefillSpeed: Float = 1.0f,
    val fireRefillAudioDriver: String = RefillAudioDriver.NONE.name,
    val fireOpacity: Float = 0.45f,
    val smokeAmount: Float = 0.30f,
    val smokeWeight: Float = 1.0f,
    val smokeThickness: Float = 1.0f,
    val smokeRefillSpeed: Float = 1.0f,
    val smokeRefillAudioDriver: String = RefillAudioDriver.NONE.name,
    val smokeOpacity: Float = 0.30f,
    val globalAtmosphereMode: String = StageAtmosphereMode.GLITTER.name,
    val globalSmokeEnabled: Boolean = false,
    val glitterColorMode: String = GlitterColorMode.GOLD.name,
    val glitterIntensity: Float = 1.0f,
    val glitterSize: Float = 1.0f,
    val glitterSpeed: Float = 1.0f,
    val glitterDirection: String = GlitterDirection.UP.name,
    val globalLightningEnabled: Boolean = true,
    val globalLightningIntensity: Float = 1.0f,
    val globalLightningColorMode: String = StageFxColorMode.AUTO.name,
    val globalStrobeEnabled: Boolean = true,
    val globalStrobeIntensity: Float = 1.0f,
    val globalStrobeColorMode: String = StageFxColorMode.AUTO.name,
    val showTrackOverlay: Boolean = true,
    val showLyricsOverlay: Boolean = true,
    val lyricEngineStyle: String = LyricEngineStyle.KINETIC.name,
    val modernLyricAnimationStyle: String = ModernLyricAnimationStyle.CINEMATIC.name,
    val modernLyricWordMode: String = ModernLyricWordMode.WORD_BY_WORD.name,
    val modernLyricWordZoomEnabled: Boolean = true,
    val modernLyricNeonStyle: String = ModernLyricNeonStyle.SMOOTH.name,
    val modernLyricIntensity: Float = 1.0f,
    val modernLyricSpeed: Float = 1.0f,
    val modernLyricAnimationsEnabled: Boolean = true,
    val modernLyricOffsetX: Float = 0f,
    val modernLyricOffsetY: Float = 0f,
    val modernLyricDragEnabled: Boolean = true,
    val modernLyricDoubleTapStyleEnabled: Boolean = true,
    val wordZoomLevel: String = WordZoomLevel.ZOOM_2X.name,
    val wordGapScale: Float = 1.0f,
    val cinemaIntensity: Float = 1.0f,
    val cinemaSpeed: Float = 1.0f,
    val cinemaScale: Float = 1.0f,
    val cinemaSpacing: Float = 1.0f,
    val cinemaOpacity: Float = 0.95f,
    val cinemaMatchVideoMotion: Boolean = true,
    val cinemaColorMode: String = KineticLyricColorMode.ARTWORK_NEON.name,
    val classicWordMode: String = ModernLyricWordMode.LINE_BY_LINE.name,
    val lyricFontSize: String = LyricFontSize.NORMAL.name,
    val lyricFontFamily: String = LyricFontFamily.DEFAULT.name,
    val lyricTransitionEffect: String = LyricTransitionEffect.FLOW.name,
    val bigLyricAnimation: String = BigLyricAnimation.SCROLL_UP.name,
    val bigLyricColor: String = BigLyricColorOption.AUTO.name,
    val bigLyricTransparencyPercent: Int = 20,
    val lyricVisualEffect: String = LyricVisualEffect.NONE.name,
    val lyricCharPreZoomEnabled: Boolean = true,
    val bigLyricOffsetX: Float = 0f,
    val bigLyricOffsetY: Float = 0f,
    val favoriteStyleIndices: List<Int> = emptyList(),
    val favoritesOnlyMode: Boolean = false,
    val selectedVideoId: String = "bundled_storm_blue",
    val videoBrightness: Float = 0.80f,
    val videoBassBoostEnabled: Boolean = true,
    val videoBassBoostIntensity: Float = 0.55f,
    val reactiveBassEnabled: Boolean = true,
    val reactiveSnareEnabled: Boolean = false,
    val reactiveHiHatEnabled: Boolean = true,
    val reactiveVocalsEnabled: Boolean = false,
    val reactiveColorMode: String = ReactiveVisualizerColorMode.ALBUM_ART.name,
    val reactiveManualColorHex: Long = 0xFF38F2FF,
    val lyricSyncOffsetMs: Long = 0L,
    val remoteLatencyMs: Int = 0,
    val tvPerformanceProfile: String = TvPerformanceProfile.NORMAL.name
)

fun VisualizerConfig.toSyncedConfig(
    lyricSyncOffsetMs: Long = 0L,
    remoteLatencyMs: Int = 0,
    tvPerformanceProfile: String = TvPerformanceProfile.NORMAL.name
): SyncedConfig = SyncedConfig(
    renderEngineMode = renderEngineMode.name,
    styleIndex = styleIndex,
    colorScheme = colorScheme.name,
    backgroundHex = backgroundHex,
    useOledBlackBg = useOledBlackBg,
    showAlbumArtBg = showAlbumArtBg,
    albumArtVisibility = albumArtVisibility,
    intensity = intensity,
    sensitivity = sensitivity,
    drumSensitivity = drumSensitivity,
    autoSensitivityEnabled = autoSensitivityEnabled,
    frequencyTilt = frequencyTilt,
    animationSpeed = animationSpeed,
    targetFps = targetFps,
    glowBlur = glowBlur,
    brightness = brightness,
    transparency = transparency,
    depthStrength = depthStrength,
    depthTiltSensitivity = depthTiltSensitivity,
    depthMovementAmount = depthMovementAmount,
    depthMovementSpeed = depthMovementSpeed,
    depthMaterial = depthMaterial.name,
    depthMaterialOpacity = depthMaterialOpacity,
    sandMatchArtworkColor = sandMatchArtworkColor,
    sandSpeed = sandSpeed,
    sandBassPulseEnabled = sandBassPulseEnabled,
    sandBassPulseMode = sandBassPulseMode.name,
    sandBassPulseStrength = sandBassPulseStrength,
    fireOrigin = fireOrigin.name,
    smokeDensity = smokeDensity,
    tiltEnabled = tiltEnabled,
    stereo3dDepthEnabled = stereo3dDepthEnabled,
    playerMenuGlassEnabled = playerMenuGlassEnabled,
    unfocusedMenuBlurEnabled = unfocusedMenuBlurEnabled,
    unfocusedMenuBlurDp = unfocusedMenuBlurDp,
    glassEffectEnabled = glassEffectEnabled,
    glassOpacity = glassOpacity,
    menuAnimationsEnabled = menuAnimationsEnabled,
    sandAmount = sandPhysics.amount,
    sandWeight = sandPhysics.weight,
    sandThickness = sandPhysics.thickness,
    sandRefillSpeed = sandPhysics.refillSpeed,
    sandRefillAudioDriver = sandPhysics.refillAudioDriver.name,
    sandOpacity = sandPhysics.opacity,
    fireAmount = firePhysics.amount,
    fireWeight = firePhysics.weight,
    fireThickness = firePhysics.thickness,
    fireRefillSpeed = firePhysics.refillSpeed,
    fireRefillAudioDriver = firePhysics.refillAudioDriver.name,
    fireOpacity = firePhysics.opacity,
    smokeAmount = smokePhysics.amount,
    smokeWeight = smokePhysics.weight,
    smokeThickness = smokePhysics.thickness,
    smokeRefillSpeed = smokePhysics.refillSpeed,
    smokeRefillAudioDriver = smokePhysics.refillAudioDriver.name,
    smokeOpacity = smokePhysics.opacity,
    globalAtmosphereMode = effectiveAtmosphereMode.name,
    globalSmokeEnabled = isSmokeActive,
    glitterColorMode = glitterColorMode.name,
    glitterIntensity = glitterIntensity,
    glitterSize = glitterSize,
    glitterSpeed = glitterSpeed,
    glitterDirection = glitterDirection.name,
    globalLightningEnabled = globalLightningEnabled,
    globalLightningIntensity = globalLightningIntensity,
    globalLightningColorMode = globalLightningColorMode.name,
    globalStrobeEnabled = globalStrobeEnabled,
    globalStrobeIntensity = globalStrobeIntensity,
    globalStrobeColorMode = globalStrobeColorMode.name,
    showTrackOverlay = showTrackOverlay,
    showLyricsOverlay = showLyricsOverlay,
    lyricEngineStyle = lyricEngineStyle.name,
    modernLyricAnimationStyle = modernLyricAnimationStyle.name,
    modernLyricWordMode = modernLyricWordMode.name,
    modernLyricWordZoomEnabled = modernLyricWordZoomEnabled,
    modernLyricNeonStyle = modernLyricNeonStyle.name,
    modernLyricIntensity = modernLyricIntensity,
    modernLyricSpeed = modernLyricSpeed,
    modernLyricAnimationsEnabled = modernLyricAnimationsEnabled,
    modernLyricOffsetX = modernLyricOffsetX,
    modernLyricOffsetY = modernLyricOffsetY,
    modernLyricDragEnabled = modernLyricDragEnabled,
    modernLyricDoubleTapStyleEnabled = modernLyricDoubleTapStyleEnabled,
    wordZoomLevel = wordZoomLevel.name,
    wordGapScale = wordGapScale,
    cinemaIntensity = cinemaIntensity,
    cinemaSpeed = cinemaSpeed,
    cinemaScale = cinemaScale,
    cinemaSpacing = cinemaSpacing,
    cinemaOpacity = cinemaOpacity,
    cinemaMatchVideoMotion = cinemaMatchVideoMotion,
    cinemaColorMode = cinemaColorMode.name,
    classicWordMode = classicWordMode.name,
    lyricFontSize = lyricFontSize.name,
    lyricFontFamily = lyricFontFamily.name,
    lyricTransitionEffect = lyricTransitionEffect.name,
    bigLyricAnimation = bigLyricAnimation.name,
    bigLyricColor = bigLyricColor.name,
    bigLyricTransparencyPercent = bigLyricTransparencyPercent,
    lyricVisualEffect = lyricVisualEffect.name,
    lyricCharPreZoomEnabled = lyricCharPreZoomEnabled,
    bigLyricOffsetX = bigLyricOffsetX,
    bigLyricOffsetY = bigLyricOffsetY,
    favoriteStyleIndices = favoriteStyleIndices.sorted(),
    favoritesOnlyMode = favoritesOnlyMode,
    selectedVideoId = selectedVideoId,
    videoBrightness = videoBrightness,
    videoBassBoostEnabled = videoBassBoostEnabled,
    videoBassBoostIntensity = videoBassBoostIntensity,
    reactiveBassEnabled = reactiveBassEnabled,
    reactiveSnareEnabled = reactiveSnareEnabled,
    reactiveHiHatEnabled = reactiveHiHatEnabled,
    reactiveVocalsEnabled = reactiveVocalsEnabled,
    reactiveColorMode = reactiveColorMode.name,
    reactiveManualColorHex = reactiveManualColorHex,
    lyricSyncOffsetMs = lyricSyncOffsetMs,
    remoteLatencyMs = remoteLatencyMs,
    tvPerformanceProfile = tvPerformanceProfile
)

private inline fun <reified E : Enum<E>> safeEnum(name: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: fallback

fun VisualizerConfig.applySyncedConfig(synced: SyncedConfig): VisualizerConfig {
    val validIndices = VisualizerStyle.entries.map { it.index }.toSet()
    val validFps = if (synced.targetFps in ALLOWED_FPS_OPTIONS) synced.targetFps else targetFps
    return copy(
        renderEngineMode = safeEnum(synced.renderEngineMode, renderEngineMode),
        styleIndex = if (synced.styleIndex in validIndices) synced.styleIndex else VisualizerStyle.CLASSIC_BARS.index,
        colorScheme = safeEnum(synced.colorScheme, colorScheme),
        backgroundHex = synced.backgroundHex,
        useOledBlackBg = synced.useOledBlackBg,
        showAlbumArtBg = synced.showAlbumArtBg,
        albumArtVisibility = synced.albumArtVisibility.coerceIn(0f, 1f),
        intensity = synced.intensity.coerceIn(0.2f, 2.5f),
        sensitivity = synced.sensitivity.coerceIn(0.2f, 3.0f),
        drumSensitivity = synced.drumSensitivity.coerceIn(0.3f, 2.5f),
        autoSensitivityEnabled = synced.autoSensitivityEnabled,
        frequencyTilt = synced.frequencyTilt.coerceIn(-1f, 1f),
        animationSpeed = synced.animationSpeed.coerceIn(0.2f, 2.5f),
        targetFps = validFps,
        glowBlur = synced.glowBlur.coerceIn(0f, 1f),
        brightness = synced.brightness.coerceIn(0.2f, 1.0f),
        transparency = synced.transparency.coerceIn(0.1f, 1.0f),
        depthStrength = synced.depthStrength.coerceIn(0f, 2.0f),
        depthTiltSensitivity = synced.depthTiltSensitivity.coerceIn(0.2f, 2.5f),
        depthMovementAmount = synced.depthMovementAmount.coerceIn(0f, 2.0f),
        depthMovementSpeed = synced.depthMovementSpeed.coerceIn(0.2f, 2.5f),
        depthMaterial = safeEnum(synced.depthMaterial, depthMaterial),
        depthMaterialOpacity = synced.depthMaterialOpacity.coerceIn(0f, 1f),
        sandMatchArtworkColor = synced.sandMatchArtworkColor,
        sandSpeed = synced.sandSpeed.coerceIn(0f, 2f),
        sandBassPulseEnabled = synced.sandBassPulseEnabled,
        sandBassPulseMode = safeEnum(synced.sandBassPulseMode, sandBassPulseMode),
        sandBassPulseStrength = synced.sandBassPulseStrength.coerceIn(0.2f, 2f),
        fireOrigin = safeEnum(synced.fireOrigin, fireOrigin),
        smokeDensity = synced.smokeDensity.coerceIn(0f, 1.5f),
        tiltEnabled = synced.tiltEnabled,
        stereo3dDepthEnabled = synced.stereo3dDepthEnabled,
        playerMenuGlassEnabled = synced.playerMenuGlassEnabled,
        unfocusedMenuBlurEnabled = synced.unfocusedMenuBlurEnabled,
        unfocusedMenuBlurDp = synced.unfocusedMenuBlurDp.coerceIn(0f, 20f),
        glassEffectEnabled = synced.glassEffectEnabled,
        glassOpacity = synced.glassOpacity.coerceIn(0.25f, 1.0f),
        menuAnimationsEnabled = synced.menuAnimationsEnabled,
        sandPhysics = MaterialPhysicsConfig(
            amount = synced.sandAmount.coerceIn(0.1f, 1.5f),
            weight = synced.sandWeight.coerceIn(0.2f, 2.5f),
            thickness = synced.sandThickness.coerceIn(0.2f, 2.0f),
            refillSpeed = synced.sandRefillSpeed.coerceIn(0f, 2.5f),
            refillAudioDriver = safeEnum(synced.sandRefillAudioDriver, sandPhysics.refillAudioDriver),
            opacity = synced.sandOpacity.coerceIn(0f, 1f)
        ),
        firePhysics = MaterialPhysicsConfig(
            amount = synced.fireAmount.coerceIn(0.1f, 1.5f),
            weight = synced.fireWeight.coerceIn(0.2f, 2.5f),
            thickness = synced.fireThickness.coerceIn(0.2f, 2.0f),
            refillSpeed = synced.fireRefillSpeed.coerceIn(0f, 2.5f),
            refillAudioDriver = safeEnum(synced.fireRefillAudioDriver, firePhysics.refillAudioDriver),
            opacity = synced.fireOpacity.coerceIn(0f, 1f)
        ),
        smokePhysics = MaterialPhysicsConfig(
            amount = synced.smokeAmount.coerceIn(0.1f, 1.5f),
            weight = synced.smokeWeight.coerceIn(0.2f, 2.5f),
            thickness = synced.smokeThickness.coerceIn(0.2f, 2.0f),
            refillSpeed = synced.smokeRefillSpeed.coerceIn(0f, 2.5f),
            refillAudioDriver = safeEnum(synced.smokeRefillAudioDriver, smokePhysics.refillAudioDriver),
            opacity = synced.smokeOpacity.coerceIn(0f, 1f)
        ),
        globalAtmosphereMode = run {
            val parsed = safeEnum(synced.globalAtmosphereMode, globalAtmosphereMode)
            when {
                synced.globalSmokeEnabled -> StageAtmosphereMode.SMOKE
                parsed == StageAtmosphereMode.SMOKE -> StageAtmosphereMode.OFF
                else -> parsed
            }
        },
        globalSmokeEnabled = synced.globalSmokeEnabled,
        glitterColorMode = safeEnum(synced.glitterColorMode, glitterColorMode),
        glitterIntensity = synced.glitterIntensity.coerceIn(0.1f, 2.0f),
        glitterSize = synced.glitterSize.coerceIn(0.4f, 2.2f),
        glitterSpeed = synced.glitterSpeed.coerceIn(0.2f, 2.5f),
        glitterDirection = safeEnum(synced.glitterDirection, glitterDirection),
        globalLightningEnabled = synced.globalLightningEnabled,
        globalLightningIntensity = synced.globalLightningIntensity.coerceIn(0.1f, 2.0f),
        globalLightningColorMode = safeEnum(synced.globalLightningColorMode, globalLightningColorMode),
        globalStrobeEnabled = synced.globalStrobeEnabled,
        globalStrobeIntensity = synced.globalStrobeIntensity.coerceIn(0.1f, 2.0f),
        globalStrobeColorMode = safeEnum(synced.globalStrobeColorMode, globalStrobeColorMode),
        showTrackOverlay = synced.showTrackOverlay,
        showLyricsOverlay = synced.showLyricsOverlay,
        lyricEngineStyle = safeEnum(synced.lyricEngineStyle, lyricEngineStyle),
        modernLyricAnimationStyle = safeEnum(synced.modernLyricAnimationStyle, modernLyricAnimationStyle),
        modernLyricWordMode = safeEnum(synced.modernLyricWordMode, modernLyricWordMode),
        modernLyricWordZoomEnabled = synced.modernLyricWordZoomEnabled,
        modernLyricNeonStyle = safeEnum(synced.modernLyricNeonStyle, modernLyricNeonStyle),
        modernLyricIntensity = synced.modernLyricIntensity.coerceIn(0.2f, 1.5f),
        modernLyricSpeed = synced.modernLyricSpeed.coerceIn(0.5f, 1.8f),
        modernLyricAnimationsEnabled = synced.modernLyricAnimationsEnabled,
        modernLyricOffsetX = synced.modernLyricOffsetX.coerceIn(-0.42f, 0.42f),
        modernLyricOffsetY = synced.modernLyricOffsetY.coerceIn(-0.42f, 0.42f),
        modernLyricDragEnabled = synced.modernLyricDragEnabled,
        modernLyricDoubleTapStyleEnabled = synced.modernLyricDoubleTapStyleEnabled,
        wordZoomLevel = safeEnum(synced.wordZoomLevel, wordZoomLevel),
        wordGapScale = synced.wordGapScale.coerceIn(0.5f, 2.5f),
        cinemaIntensity = synced.cinemaIntensity.coerceIn(0.2f, 1.5f),
        cinemaSpeed = synced.cinemaSpeed.coerceIn(0.5f, 1.8f),
        cinemaScale = synced.cinemaScale.coerceIn(0.6f, 1.6f),
        cinemaSpacing = synced.cinemaSpacing.coerceIn(0.6f, 1.6f),
        cinemaOpacity = synced.cinemaOpacity.coerceIn(0.35f, 1.0f),
        cinemaMatchVideoMotion = synced.cinemaMatchVideoMotion,
        cinemaColorMode = safeEnum(synced.cinemaColorMode, cinemaColorMode),
        classicWordMode = safeEnum(synced.classicWordMode, classicWordMode),
        lyricFontSize = safeEnum(synced.lyricFontSize, lyricFontSize),
        lyricFontFamily = safeEnum(synced.lyricFontFamily, lyricFontFamily),
        lyricTransitionEffect = safeEnum(synced.lyricTransitionEffect, lyricTransitionEffect),
        bigLyricAnimation = safeEnum(synced.bigLyricAnimation, bigLyricAnimation),
        bigLyricColor = safeEnum(synced.bigLyricColor, bigLyricColor),
        bigLyricTransparencyPercent = synced.bigLyricTransparencyPercent.coerceIn(0, 85),
        lyricVisualEffect = safeEnum(synced.lyricVisualEffect, lyricVisualEffect),
        lyricCharPreZoomEnabled = synced.lyricCharPreZoomEnabled,
        bigLyricOffsetX = synced.bigLyricOffsetX.coerceIn(-0.42f, 0.42f),
        bigLyricOffsetY = synced.bigLyricOffsetY.coerceIn(-0.42f, 0.42f),
        favoriteStyleIndices = synced.favoriteStyleIndices.filter { it in validIndices }.toSet(),
        favoritesOnlyMode = synced.favoritesOnlyMode,
        selectedVideoId = synced.selectedVideoId.ifBlank { selectedVideoId },
        videoBrightness = synced.videoBrightness.coerceIn(0.2f, 1.0f),
        videoBassBoostEnabled = synced.videoBassBoostEnabled,
        videoBassBoostIntensity = synced.videoBassBoostIntensity.coerceIn(0f, 1f),
        reactiveBassEnabled = synced.reactiveBassEnabled,
        reactiveSnareEnabled = synced.reactiveSnareEnabled,
        reactiveHiHatEnabled = synced.reactiveHiHatEnabled,
        reactiveVocalsEnabled = synced.reactiveVocalsEnabled,
        reactiveColorMode = safeEnum(synced.reactiveColorMode, reactiveColorMode),
        reactiveManualColorHex = synced.reactiveManualColorHex
    )
}

object SyncedConfigCodec {
    fun toMap(cfg: SyncedConfig): LinkedHashMap<String, Any?> = linkedMapOf(
        "renderEngineMode" to cfg.renderEngineMode,
        "styleIndex" to cfg.styleIndex,
        "colorScheme" to cfg.colorScheme,
        "backgroundHex" to cfg.backgroundHex,
        "useOledBlackBg" to cfg.useOledBlackBg,
        "showAlbumArtBg" to cfg.showAlbumArtBg,
        "albumArtVisibility" to cfg.albumArtVisibility,
        "intensity" to cfg.intensity,
        "sensitivity" to cfg.sensitivity,
        "drumSensitivity" to cfg.drumSensitivity,
        "autoSensitivityEnabled" to cfg.autoSensitivityEnabled,
        "frequencyTilt" to cfg.frequencyTilt,
        "animationSpeed" to cfg.animationSpeed,
        "targetFps" to cfg.targetFps,
        "glowBlur" to cfg.glowBlur,
        "brightness" to cfg.brightness,
        "transparency" to cfg.transparency,
        "depthStrength" to cfg.depthStrength,
        "depthTiltSensitivity" to cfg.depthTiltSensitivity,
        "depthMovementAmount" to cfg.depthMovementAmount,
        "depthMovementSpeed" to cfg.depthMovementSpeed,
        "depthMaterial" to cfg.depthMaterial,
        "depthMaterialOpacity" to cfg.depthMaterialOpacity,
        "sandMatchArtworkColor" to cfg.sandMatchArtworkColor,
        "sandSpeed" to cfg.sandSpeed,
        "sandBassPulseEnabled" to cfg.sandBassPulseEnabled,
        "sandBassPulseMode" to cfg.sandBassPulseMode,
        "sandBassPulseStrength" to cfg.sandBassPulseStrength,
        "fireOrigin" to cfg.fireOrigin,
        "smokeDensity" to cfg.smokeDensity,
        "tiltEnabled" to cfg.tiltEnabled,
        "stereo3dDepthEnabled" to cfg.stereo3dDepthEnabled,
        "playerMenuGlassEnabled" to cfg.playerMenuGlassEnabled,
        "unfocusedMenuBlurEnabled" to cfg.unfocusedMenuBlurEnabled,
        "unfocusedMenuBlurDp" to cfg.unfocusedMenuBlurDp,
        "glassEffectEnabled" to cfg.glassEffectEnabled,
        "glassOpacity" to cfg.glassOpacity,
        "menuAnimationsEnabled" to cfg.menuAnimationsEnabled,
        "sandAmount" to cfg.sandAmount,
        "sandWeight" to cfg.sandWeight,
        "sandThickness" to cfg.sandThickness,
        "sandRefillSpeed" to cfg.sandRefillSpeed,
        "sandRefillAudioDriver" to cfg.sandRefillAudioDriver,
        "sandOpacity" to cfg.sandOpacity,
        "fireAmount" to cfg.fireAmount,
        "fireWeight" to cfg.fireWeight,
        "fireThickness" to cfg.fireThickness,
        "fireRefillSpeed" to cfg.fireRefillSpeed,
        "fireRefillAudioDriver" to cfg.fireRefillAudioDriver,
        "fireOpacity" to cfg.fireOpacity,
        "smokeAmount" to cfg.smokeAmount,
        "smokeWeight" to cfg.smokeWeight,
        "smokeThickness" to cfg.smokeThickness,
        "smokeRefillSpeed" to cfg.smokeRefillSpeed,
        "smokeRefillAudioDriver" to cfg.smokeRefillAudioDriver,
        "smokeOpacity" to cfg.smokeOpacity,
        "globalAtmosphereMode" to cfg.globalAtmosphereMode,
        "globalSmokeEnabled" to cfg.globalSmokeEnabled,
        "glitterColorMode" to cfg.glitterColorMode,
        "glitterIntensity" to cfg.glitterIntensity,
        "glitterSize" to cfg.glitterSize,
        "glitterSpeed" to cfg.glitterSpeed,
        "glitterDirection" to cfg.glitterDirection,
        "globalLightningEnabled" to cfg.globalLightningEnabled,
        "globalLightningIntensity" to cfg.globalLightningIntensity,
        "globalLightningColorMode" to cfg.globalLightningColorMode,
        "globalStrobeEnabled" to cfg.globalStrobeEnabled,
        "globalStrobeIntensity" to cfg.globalStrobeIntensity,
        "globalStrobeColorMode" to cfg.globalStrobeColorMode,
        "showTrackOverlay" to cfg.showTrackOverlay,
        "showLyricsOverlay" to cfg.showLyricsOverlay,
        "lyricEngineStyle" to cfg.lyricEngineStyle,
        "modernLyricAnimationStyle" to cfg.modernLyricAnimationStyle,
        "modernLyricWordMode" to cfg.modernLyricWordMode,
        "modernLyricWordZoomEnabled" to cfg.modernLyricWordZoomEnabled,
        "modernLyricNeonStyle" to cfg.modernLyricNeonStyle,
        "modernLyricIntensity" to cfg.modernLyricIntensity,
        "modernLyricSpeed" to cfg.modernLyricSpeed,
        "modernLyricAnimationsEnabled" to cfg.modernLyricAnimationsEnabled,
        "modernLyricOffsetX" to cfg.modernLyricOffsetX,
        "modernLyricOffsetY" to cfg.modernLyricOffsetY,
        "modernLyricDragEnabled" to cfg.modernLyricDragEnabled,
        "modernLyricDoubleTapStyleEnabled" to cfg.modernLyricDoubleTapStyleEnabled,
        "wordZoomLevel" to cfg.wordZoomLevel,
        "wordGapScale" to cfg.wordGapScale,
        "cinemaIntensity" to cfg.cinemaIntensity,
        "cinemaSpeed" to cfg.cinemaSpeed,
        "cinemaScale" to cfg.cinemaScale,
        "cinemaSpacing" to cfg.cinemaSpacing,
        "cinemaOpacity" to cfg.cinemaOpacity,
        "cinemaMatchVideoMotion" to cfg.cinemaMatchVideoMotion,
        "cinemaColorMode" to cfg.cinemaColorMode,
        "classicWordMode" to cfg.classicWordMode,
        "lyricFontSize" to cfg.lyricFontSize,
        "lyricFontFamily" to cfg.lyricFontFamily,
        "lyricTransitionEffect" to cfg.lyricTransitionEffect,
        "bigLyricAnimation" to cfg.bigLyricAnimation,
        "bigLyricColor" to cfg.bigLyricColor,
        "bigLyricTransparencyPercent" to cfg.bigLyricTransparencyPercent,
        "lyricVisualEffect" to cfg.lyricVisualEffect,
        "lyricCharPreZoomEnabled" to cfg.lyricCharPreZoomEnabled,
        "bigLyricOffsetX" to cfg.bigLyricOffsetX,
        "bigLyricOffsetY" to cfg.bigLyricOffsetY,
        "favoriteStyleIndices" to cfg.favoriteStyleIndices,
        "favoritesOnlyMode" to cfg.favoritesOnlyMode,
        "selectedVideoId" to cfg.selectedVideoId,
        "videoBrightness" to cfg.videoBrightness,
        "videoBassBoostEnabled" to cfg.videoBassBoostEnabled,
        "videoBassBoostIntensity" to cfg.videoBassBoostIntensity,
        "reactiveBassEnabled" to cfg.reactiveBassEnabled,
        "reactiveSnareEnabled" to cfg.reactiveSnareEnabled,
        "reactiveHiHatEnabled" to cfg.reactiveHiHatEnabled,
        "reactiveVocalsEnabled" to cfg.reactiveVocalsEnabled,
        "reactiveColorMode" to cfg.reactiveColorMode,
        "reactiveManualColorHex" to cfg.reactiveManualColorHex,
        "lyricSyncOffsetMs" to cfg.lyricSyncOffsetMs,
        "remoteLatencyMs" to cfg.remoteLatencyMs,
        "tvPerformanceProfile" to cfg.tvPerformanceProfile
    )

    fun diff(old: SyncedConfig, new: SyncedConfig): Map<String, Any?> {
        val oldMap = toMap(old)
        val newMap = toMap(new)
        val changed = linkedMapOf<String, Any?>()
        for ((k, newVal) in newMap) {
            if (oldMap[k] != newVal) {
                changed[k] = newVal
            }
        }
        return changed
    }

    private fun Any?.asInt(fallback: Int): Int = when (this) {
        is Number -> this.toInt()
        is String -> this.toIntOrNull() ?: fallback
        else -> fallback
    }

    private fun Any?.asLong(fallback: Long): Long = when (this) {
        is Number -> this.toLong()
        is String -> this.toLongOrNull() ?: fallback
        else -> fallback
    }

    private fun Any?.asFloat(fallback: Float): Float = when (this) {
        is Number -> this.toFloat()
        is String -> this.toFloatOrNull() ?: fallback
        else -> fallback
    }

    private fun Any?.asBoolean(fallback: Boolean): Boolean = when (this) {
        is Boolean -> this
        is String -> this.toBooleanStrictOrNull() ?: fallback
        else -> fallback
    }

    private fun Any?.asString(fallback: String): String = (this as? String) ?: fallback

    private fun Any?.asIntList(fallback: List<Int>): List<Int> = when (this) {
        is List<*> -> this.mapNotNull {
            when (it) {
                is Number -> it.toInt()
                is String -> it.toIntOrNull()
                else -> null
            }
        }.sorted()
        else -> fallback
    }

    fun applyPatch(base: SyncedConfig, patch: Map<String, Any?>): SyncedConfig {
        if (patch.isEmpty()) return base
        var c = base
        for ((key, v) in patch) {
            c = when (key) {
                "renderEngineMode" -> c.copy(renderEngineMode = v.asString(c.renderEngineMode))
                "styleIndex" -> c.copy(styleIndex = v.asInt(c.styleIndex))
                "colorScheme" -> c.copy(colorScheme = v.asString(c.colorScheme))
                "backgroundHex" -> c.copy(backgroundHex = v.asLong(c.backgroundHex))
                "useOledBlackBg" -> c.copy(useOledBlackBg = v.asBoolean(c.useOledBlackBg))
                "showAlbumArtBg" -> c.copy(showAlbumArtBg = v.asBoolean(c.showAlbumArtBg))
                "albumArtVisibility" -> c.copy(albumArtVisibility = v.asFloat(c.albumArtVisibility))
                "intensity" -> c.copy(intensity = v.asFloat(c.intensity))
                "sensitivity" -> c.copy(sensitivity = v.asFloat(c.sensitivity))
                "drumSensitivity" -> c.copy(drumSensitivity = v.asFloat(c.drumSensitivity))
                "autoSensitivityEnabled" -> c.copy(autoSensitivityEnabled = v.asBoolean(c.autoSensitivityEnabled))
                "frequencyTilt" -> c.copy(frequencyTilt = v.asFloat(c.frequencyTilt))
                "animationSpeed" -> c.copy(animationSpeed = v.asFloat(c.animationSpeed))
                "targetFps" -> c.copy(targetFps = v.asInt(c.targetFps))
                "glowBlur" -> c.copy(glowBlur = v.asFloat(c.glowBlur))
                "brightness" -> c.copy(brightness = v.asFloat(c.brightness))
                "transparency" -> c.copy(transparency = v.asFloat(c.transparency))
                "depthStrength" -> c.copy(depthStrength = v.asFloat(c.depthStrength))
                "depthTiltSensitivity" -> c.copy(depthTiltSensitivity = v.asFloat(c.depthTiltSensitivity))
                "depthMovementAmount" -> c.copy(depthMovementAmount = v.asFloat(c.depthMovementAmount))
                "depthMovementSpeed" -> c.copy(depthMovementSpeed = v.asFloat(c.depthMovementSpeed))
                "depthMaterial" -> c.copy(depthMaterial = v.asString(c.depthMaterial))
                "depthMaterialOpacity" -> c.copy(depthMaterialOpacity = v.asFloat(c.depthMaterialOpacity))
                "sandMatchArtworkColor" -> c.copy(sandMatchArtworkColor = v.asBoolean(c.sandMatchArtworkColor))
                "sandSpeed" -> c.copy(sandSpeed = v.asFloat(c.sandSpeed))
                "sandBassPulseEnabled" -> c.copy(sandBassPulseEnabled = v.asBoolean(c.sandBassPulseEnabled))
                "sandBassPulseMode" -> c.copy(sandBassPulseMode = v.asString(c.sandBassPulseMode))
                "sandBassPulseStrength" -> c.copy(sandBassPulseStrength = v.asFloat(c.sandBassPulseStrength))
                "fireOrigin" -> c.copy(fireOrigin = v.asString(c.fireOrigin))
                "smokeDensity" -> c.copy(smokeDensity = v.asFloat(c.smokeDensity))
                "tiltEnabled" -> c.copy(tiltEnabled = v.asBoolean(c.tiltEnabled))
                "stereo3dDepthEnabled" -> c.copy(stereo3dDepthEnabled = v.asBoolean(c.stereo3dDepthEnabled))
                "playerMenuGlassEnabled" -> c.copy(playerMenuGlassEnabled = v.asBoolean(c.playerMenuGlassEnabled))
                "unfocusedMenuBlurEnabled" -> c.copy(unfocusedMenuBlurEnabled = v.asBoolean(c.unfocusedMenuBlurEnabled))
                "unfocusedMenuBlurDp" -> c.copy(unfocusedMenuBlurDp = v.asFloat(c.unfocusedMenuBlurDp).coerceIn(0f, 20f))
                "glassEffectEnabled" -> c.copy(glassEffectEnabled = v.asBoolean(c.glassEffectEnabled))
                "glassOpacity" -> c.copy(glassOpacity = v.asFloat(c.glassOpacity).coerceIn(0.25f, 1.0f))
                "menuAnimationsEnabled" -> c.copy(menuAnimationsEnabled = v.asBoolean(c.menuAnimationsEnabled))
                "sandAmount" -> c.copy(sandAmount = v.asFloat(c.sandAmount))
                "sandWeight" -> c.copy(sandWeight = v.asFloat(c.sandWeight))
                "sandThickness" -> c.copy(sandThickness = v.asFloat(c.sandThickness))
                "sandRefillSpeed" -> c.copy(sandRefillSpeed = v.asFloat(c.sandRefillSpeed))
                "sandRefillAudioDriver" -> c.copy(sandRefillAudioDriver = v.asString(c.sandRefillAudioDriver))
                "sandOpacity" -> c.copy(sandOpacity = v.asFloat(c.sandOpacity))
                "fireAmount" -> c.copy(fireAmount = v.asFloat(c.fireAmount))
                "fireWeight" -> c.copy(fireWeight = v.asFloat(c.fireWeight))
                "fireThickness" -> c.copy(fireThickness = v.asFloat(c.fireThickness))
                "fireRefillSpeed" -> c.copy(fireRefillSpeed = v.asFloat(c.fireRefillSpeed))
                "fireRefillAudioDriver" -> c.copy(fireRefillAudioDriver = v.asString(c.fireRefillAudioDriver))
                "fireOpacity" -> c.copy(fireOpacity = v.asFloat(c.fireOpacity))
                "smokeAmount" -> c.copy(smokeAmount = v.asFloat(c.smokeAmount))
                "smokeWeight" -> c.copy(smokeWeight = v.asFloat(c.smokeWeight))
                "smokeThickness" -> c.copy(smokeThickness = v.asFloat(c.smokeThickness))
                "smokeRefillSpeed" -> c.copy(smokeRefillSpeed = v.asFloat(c.smokeRefillSpeed))
                "smokeRefillAudioDriver" -> c.copy(smokeRefillAudioDriver = v.asString(c.smokeRefillAudioDriver))
                "smokeOpacity" -> c.copy(smokeOpacity = v.asFloat(c.smokeOpacity))
                "globalAtmosphereMode" -> {
                    val modeStr = v.asString(c.globalAtmosphereMode)
                    c.copy(
                        globalAtmosphereMode = modeStr,
                        globalSmokeEnabled = modeStr == StageAtmosphereMode.SMOKE.name
                    )
                }
                "globalSmokeEnabled" -> {
                    val smokeOn = v.asBoolean(c.globalSmokeEnabled)
                    c.copy(
                        globalSmokeEnabled = smokeOn,
                        globalAtmosphereMode = when {
                            smokeOn -> StageAtmosphereMode.SMOKE.name
                            c.globalAtmosphereMode == StageAtmosphereMode.SMOKE.name -> StageAtmosphereMode.OFF.name
                            else -> c.globalAtmosphereMode
                        }
                    )
                }
                "glitterColorMode" -> c.copy(glitterColorMode = v.asString(c.glitterColorMode))
                "glitterIntensity" -> c.copy(glitterIntensity = v.asFloat(c.glitterIntensity))
                "glitterSize" -> c.copy(glitterSize = v.asFloat(c.glitterSize))
                "glitterSpeed" -> c.copy(glitterSpeed = v.asFloat(c.glitterSpeed))
                "glitterDirection" -> c.copy(glitterDirection = v.asString(c.glitterDirection))
                "globalLightningEnabled" -> c.copy(globalLightningEnabled = v.asBoolean(c.globalLightningEnabled))
                "globalLightningIntensity" -> c.copy(globalLightningIntensity = v.asFloat(c.globalLightningIntensity))
                "globalLightningColorMode" -> c.copy(globalLightningColorMode = v.asString(c.globalLightningColorMode))
                "globalStrobeEnabled" -> c.copy(globalStrobeEnabled = v.asBoolean(c.globalStrobeEnabled))
                "globalStrobeIntensity" -> c.copy(globalStrobeIntensity = v.asFloat(c.globalStrobeIntensity))
                "globalStrobeColorMode" -> c.copy(globalStrobeColorMode = v.asString(c.globalStrobeColorMode))
                "showTrackOverlay" -> c.copy(showTrackOverlay = v.asBoolean(c.showTrackOverlay))
                "showLyricsOverlay" -> c.copy(showLyricsOverlay = v.asBoolean(c.showLyricsOverlay))
                "lyricEngineStyle" -> c.copy(lyricEngineStyle = v.asString(c.lyricEngineStyle))
                "modernLyricAnimationStyle" -> c.copy(modernLyricAnimationStyle = v.asString(c.modernLyricAnimationStyle))
                "modernLyricWordMode" -> c.copy(modernLyricWordMode = v.asString(c.modernLyricWordMode))
                "modernLyricWordZoomEnabled" -> c.copy(modernLyricWordZoomEnabled = v.asBoolean(c.modernLyricWordZoomEnabled))
                "modernLyricNeonStyle" -> c.copy(modernLyricNeonStyle = v.asString(c.modernLyricNeonStyle))
                "modernLyricIntensity" -> c.copy(modernLyricIntensity = v.asFloat(c.modernLyricIntensity))
                "modernLyricSpeed" -> c.copy(modernLyricSpeed = v.asFloat(c.modernLyricSpeed))
                "modernLyricAnimationsEnabled" -> c.copy(modernLyricAnimationsEnabled = v.asBoolean(c.modernLyricAnimationsEnabled))
                "modernLyricOffsetX" -> c.copy(modernLyricOffsetX = v.asFloat(c.modernLyricOffsetX))
                "modernLyricOffsetY" -> c.copy(modernLyricOffsetY = v.asFloat(c.modernLyricOffsetY))
                "modernLyricDragEnabled" -> c.copy(modernLyricDragEnabled = v.asBoolean(c.modernLyricDragEnabled))
                "modernLyricDoubleTapStyleEnabled" -> c.copy(modernLyricDoubleTapStyleEnabled = v.asBoolean(c.modernLyricDoubleTapStyleEnabled))
                "wordZoomLevel" -> c.copy(wordZoomLevel = v.asString(c.wordZoomLevel))
                "wordGapScale" -> c.copy(wordGapScale = v.asFloat(c.wordGapScale))
                "cinemaIntensity" -> c.copy(cinemaIntensity = v.asFloat(c.cinemaIntensity))
                "cinemaSpeed" -> c.copy(cinemaSpeed = v.asFloat(c.cinemaSpeed))
                "cinemaScale" -> c.copy(cinemaScale = v.asFloat(c.cinemaScale))
                "cinemaSpacing" -> c.copy(cinemaSpacing = v.asFloat(c.cinemaSpacing))
                "cinemaOpacity" -> c.copy(cinemaOpacity = v.asFloat(c.cinemaOpacity))
                "cinemaMatchVideoMotion" -> c.copy(cinemaMatchVideoMotion = v.asBoolean(c.cinemaMatchVideoMotion))
                "cinemaColorMode" -> c.copy(cinemaColorMode = v.asString(c.cinemaColorMode))
                "classicWordMode" -> c.copy(classicWordMode = v.asString(c.classicWordMode))
                "lyricFontSize" -> c.copy(lyricFontSize = v.asString(c.lyricFontSize))
                "lyricFontFamily" -> c.copy(lyricFontFamily = v.asString(c.lyricFontFamily))
                "lyricTransitionEffect" -> c.copy(lyricTransitionEffect = v.asString(c.lyricTransitionEffect))
                "bigLyricAnimation" -> c.copy(bigLyricAnimation = v.asString(c.bigLyricAnimation))
                "bigLyricColor" -> c.copy(bigLyricColor = v.asString(c.bigLyricColor))
                "bigLyricTransparencyPercent" -> c.copy(bigLyricTransparencyPercent = v.asInt(c.bigLyricTransparencyPercent))
                "lyricVisualEffect" -> c.copy(lyricVisualEffect = v.asString(c.lyricVisualEffect))
                "lyricCharPreZoomEnabled" -> c.copy(lyricCharPreZoomEnabled = v.asBoolean(c.lyricCharPreZoomEnabled))
                "bigLyricOffsetX" -> c.copy(bigLyricOffsetX = v.asFloat(c.bigLyricOffsetX))
                "bigLyricOffsetY" -> c.copy(bigLyricOffsetY = v.asFloat(c.bigLyricOffsetY))
                "favoriteStyleIndices" -> c.copy(favoriteStyleIndices = v.asIntList(c.favoriteStyleIndices))
                "favoritesOnlyMode" -> c.copy(favoritesOnlyMode = v.asBoolean(c.favoritesOnlyMode))
                "selectedVideoId" -> c.copy(selectedVideoId = v.asString(c.selectedVideoId))
                "videoBrightness" -> c.copy(videoBrightness = v.asFloat(c.videoBrightness))
                "videoBassBoostEnabled" -> c.copy(videoBassBoostEnabled = v.asBoolean(c.videoBassBoostEnabled))
                "videoBassBoostIntensity" -> c.copy(videoBassBoostIntensity = v.asFloat(c.videoBassBoostIntensity))
                "reactiveBassEnabled" -> c.copy(reactiveBassEnabled = v.asBoolean(c.reactiveBassEnabled))
                "reactiveSnareEnabled" -> c.copy(reactiveSnareEnabled = v.asBoolean(c.reactiveSnareEnabled))
                "reactiveHiHatEnabled" -> c.copy(reactiveHiHatEnabled = v.asBoolean(c.reactiveHiHatEnabled))
                "reactiveVocalsEnabled" -> c.copy(reactiveVocalsEnabled = v.asBoolean(c.reactiveVocalsEnabled))
                "reactiveColorMode" -> c.copy(reactiveColorMode = v.asString(c.reactiveColorMode))
                "reactiveManualColorHex" -> c.copy(reactiveManualColorHex = v.asLong(c.reactiveManualColorHex))
                "lyricSyncOffsetMs" -> c.copy(lyricSyncOffsetMs = v.asLong(c.lyricSyncOffsetMs).coerceIn(-15_000L, 15_000L))
                "remoteLatencyMs" -> c.copy(remoteLatencyMs = v.asInt(c.remoteLatencyMs).coerceIn(-500, 500))
                "tvPerformanceProfile" -> c.copy(tvPerformanceProfile = TvPerformanceProfile.fromStoredName(v.asString(c.tvPerformanceProfile)).name)
                else -> c
            }
        }
        return c
    }

    fun fromMap(map: Map<String, Any?>, base: SyncedConfig = SyncedConfig()): SyncedConfig =
        applyPatch(base, map)
}

/**
 * Lamport clock + per-field conflict resolution.
 * Highest [rev] wins per field; on a tie, phone wins (`isPhoneOrigin == true`).
 */
class LamportSyncState(
    val localOriginId: String,
    private val isLocalPhone: Boolean
) {
    private var clock: Long = 0L
    private val fieldRevs = HashMap<String, Long>()
    private val fieldFromPhone = HashMap<String, Boolean>()

    @Synchronized
    fun nextLocalRev(changedKeys: Collection<String>): Long {
        clock += 1L
        val rev = clock
        for (key in changedKeys) {
            fieldRevs[key] = rev
            fieldFromPhone[key] = isLocalPhone
        }
        return rev
    }

    @Synchronized
    fun currentClock(): Long = clock

    @Synchronized
    fun resetForSnapshot(snapshotRev: Long, keys: Collection<String>, fromPhone: Boolean) {
        clock = maxOf(clock, snapshotRev)
        for (k in keys) {
            fieldRevs[k] = clock
            fieldFromPhone[k] = fromPhone
        }
    }

    /**
     * Filters an incoming remote patch map to only the fields that win conflict resolution.
     * Ignores patches whose [origin] equals [localOriginId] (echo prevention).
     */
    @Synchronized
    fun acceptRemotePatch(
        origin: String,
        remoteRev: Long,
        patch: Map<String, Any?>,
        originIsPhone: Boolean
    ): Map<String, Any?> {
        if (origin == localOriginId) return emptyMap()
        clock = maxOf(clock, remoteRev) + 1L
        val accepted = linkedMapOf<String, Any?>()
        for ((key, value) in patch) {
            val localRev = fieldRevs[key] ?: -1L
            val localWasPhone = fieldFromPhone[key] ?: false
            val wins = when {
                remoteRev > localRev -> true
                remoteRev < localRev -> false
                originIsPhone && !localWasPhone -> true
                !originIsPhone && localWasPhone -> false
                else -> true
            }
            if (wins) {
                fieldRevs[key] = remoteRev
                fieldFromPhone[key] = originIsPhone
                accepted[key] = value
            }
        }
        return accepted
    }
}
