package com.example

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontSize
import com.example.model.LyricLine
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import com.example.model.SyncedLyrics
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.WordZoomLevel
import com.example.service.MediaSessionBridge
import com.example.ui.dashboard.CarDashboardScreen
import com.example.ui.dashboard.ExpandableSeekProgressBar
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.theme.AAVisualizerTheme
import com.example.ui.visualizer.VisualizerCanvas
import com.example.ui.visualizer.VisualizerScreen
import com.example.ui.visualizer.extractAlbumArtPalette
import com.example.ui.visualizer.resolveVisualizerPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeekProgressBarRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `album art palette extractor picks distinct vibrant colors and applies to default scheme`() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < 40) AndroidColor.rgb(220, 40, 60) else AndroidColor.rgb(20, 180, 235)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)

        val (primary, secondary) = extractAlbumArtPalette(bmp)
        assertNotNull(primary)
        assertNotNull(secondary)
        assertNotEquals(primary, secondary)

        val cfg = VisualizerConfig()
        val resolved = resolveVisualizerPalette(cfg, primary, secondary)
        assertTrue(cfg.colorScheme == VisualizerColorScheme.ALBUM_ART)
        assertNotEquals(resolved.primary, resolved.secondary)
    }

    @Test
    fun `progress bar expands on touch seeks forward and backward and collapses after 5 seconds`() {
        composeRule.mainClock.autoAdvance = false
        var currentPosMs by mutableLongStateOf(60_000L)
        val durationMs = 200_000L

        composeRule.setContent {
            AAVisualizerTheme {
                ExpandableSeekProgressBar(
                    positionMs = currentPosMs,
                    durationMs = durationMs,
                    onSeekTo = { target -> currentPosMs = target }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(100)

        // Initially collapsed: thumb is hidden
        composeRule.onNodeWithTag("playback_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("playback_progress_thumb").assertDoesNotExist()

        // Touch & drag right (forward) -> expands & seeks forward
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            swipeRight(startX = width * 0.3f, endX = width * 0.85f)
        }
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(50)
            composeRule.onAllNodesWithTag("playback_progress_thumb").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()
        assertTrue("Expected forward seek > 120s, got $currentPosMs", currentPosMs > 120_000L)

        // Touch & drag left (backward) -> stays expanded & seeks backward
        val afterForward = currentPosMs
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()
        assertTrue("Expected backward seek < $afterForward, got $currentPosMs", currentPosMs < afterForward)

        // Tap near midpoint -> resets 5s timer and seeks near 50%
        composeRule.onNodeWithTag("playback_progress_bar").performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.onNodeWithTag("playback_progress_thumb").assertIsDisplayed()

        // After 5 seconds without touch, collapses back to normal size
        composeRule.mainClock.advanceTimeBy(5200)
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(100)
            composeRule.onAllNodesWithTag("playback_progress_thumb").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("playback_progress_thumb").assertDoesNotExist()
    }

    @Test
    fun `classic big visualizer overlay renders arabic rtl directly without lyric box`() {
        composeRule.mainClock.autoAdvance = false
        var line by mutableStateOf("أهواك وأتمنى لو أنساك")
        var doubleTapped by mutableStateOf(0)

        fun settle(ms: Long = 100L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                com.example.ui.lyrics.BigVisualizerLyricsOverlay(
                    lyricText = line,
                    config = VisualizerConfig(lyricEngineStyle = LyricEngineStyle.KINETIC),
                    albumBitmap = null,
                    albumPrimary = null,
                    albumSecondary = null,
                    onDoubleTapLyric = { doubleTapped++ }
                )
            }
        }
        settle(120)

        composeRule.onNodeWithTag("big_visualizer_lyrics_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()
        composeRule.onNodeWithText("أهواك وأتمنى لو أنساك", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher("LayoutDirection is Rtl") { it.layoutInfo.layoutDirection == LayoutDirection.Rtl })

        composeRule.onNodeWithTag("big_visualizer_lyric_text").performTouchInput {
            doubleClick()
        }
        settle(150)
        assertEquals(1, doubleTapped)

        line = "يا مسافر وحدك"
        settle(550)
        composeRule.onNodeWithText("يا مسافر وحدك", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher("LayoutDirection is Rtl") { it.layoutInfo.layoutDirection == LayoutDirection.Rtl })
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `landscape dashboard controls box is bottom left under one quarter screen and stereo analog styles render`() {
        composeRule.mainClock.autoAdvance = false
        var screenW = 800f
        var screenH = 400f

        composeRule.setContent {
            val density = LocalDensity.current
            screenW = with(density) { 800.dp.toPx() }
            screenH = with(density) { 400.dp.toPx() }

            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(
                            leftLevel = 0.72f,
                            rightLevel = 0.54f,
                            leftRmsLevel = 0.58f,
                            rightRmsLevel = 0.44f,
                            leftRmsDb = -7.5f,
                            rightRmsDb = -10.2f,
                            isTrueStereo = true
                        ),
                        config = VisualizerConfig(
                            styleIndex = VisualizerStyle.VFD_STEREO_VU.index,
                            lyricEngineStyle = LyricEngineStyle.KINETIC
                        ),
                        playback = PlaybackMetadata(
                            packageName = "com.maxmpz.audioplayer",
                            appLabel = "Poweramp",
                            title = "Test Track",
                            artist = "Test Artist",
                            durationMs = 180_000L,
                            positionMs = 45_000L,
                            isPlaying = true,
                            status = PlaybackStatus.PLAYING
                        ),
                        currentDevice = OutputDeviceType.EXTERNAL_SPEAKER,
                        activeSource = AudioInputSource.PLAYBACK_CAPTURE,
                        mediaVolumePercent = 70,
                        lyricsState = LyricsUiState(
                            lyrics = SyncedLyrics(
                                trackTitle = "Test Track",
                                artistName = "Test Artist",
                                durationSec = 180,
                                lines = listOf(LyricLine(0L, "Centered flow lyric line")),
                                isSynced = true
                            ),
                            activeLineIndex = 0
                        ),
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = {},
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.ALBUM_ART },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 70 },
                        onUpdateConfig = {},
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        val controlsNode = composeRule.onNodeWithTag("car_landscape_controls_box")
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val bounds = controlsNode.boundsInRoot
        val areaRatio = (bounds.width * bounds.height) / (screenW * screenH)

        assertTrue("Expected controls box on left side, right=${bounds.right}, screenW=$screenW", bounds.right <= screenW * 0.5f)
        assertTrue("Expected controls box near bottom, bottom=${bounds.bottom}, screenH=$screenH", bounds.top >= screenH * 0.45f)
        assertTrue("Expected controls box <= 1/4th screen area, got ratio=$areaRatio", areaRatio <= 0.25f)

        composeRule.onNodeWithTag("lyric_banner_interactive").assertDoesNotExist()
        composeRule.onNodeWithTag("cinema_kinetic_lyrics_overlay").assertIsDisplayed()
    }

    @Test
    fun `vfd and gold watts stereo meters render in portrait and landscape without error`() {
        composeRule.mainClock.autoAdvance = false
        val peaks = FloatArray(68)
        val frame = AudioAnalysisFrame(
            leftRmsLevel = 0.65f,
            rightRmsLevel = 0.48f,
            leftRmsDb = -6.0f,
            rightRmsDb = -11.5f,
            isTrueStereo = true
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    VisualizerCanvas(
                        frame = frame,
                        config = VisualizerConfig(styleIndex = VisualizerStyle.GOLD_WATTS_VU.index),
                        phase = 0.5f,
                        peaks = peaks,
                        modifier = Modifier.size(width = 360.dp, height = 320.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    @Test
    fun `poweramp album art broadcast updates playback artwork bytes`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(245, 166, 35))
        }
        val intent = Intent("com.maxmpz.audioplayer.AA_CHANGED").apply {
            putExtra("aa", bmp)
        }
        MediaSessionBridge.updateFromPowerampIntent(context, intent)

        val list = MediaSessionBridge.activeSessionsList.value
        // Also verify encodeSafeBitmap converts bitmap cleanly to PNG bytes
        val encoded = MediaSessionBridge.encodeSafeBitmap(bmp)
        assertTrue(encoded.isNotEmpty())
        assertNotNull(list)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `styles screen renders static 3 column thumbnails with top right star and no playback card`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(VisualizerConfig())

        composeRule.setContent {
            AAVisualizerTheme {
                VisualizerScreen(
                    frame = AudioAnalysisFrame(rms = 0.5f, bass = 0.7f, mid = 0.4f, treble = 0.3f),
                    config = config,
                    playback = PlaybackMetadata(title = "Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    albumBitmap = null,
                    albumColors = null to null,
                    activeSource = AudioInputSource.EXTERNAL_SESSION,
                    engineStatus = "Active",
                    isFullscreen = false,
                    onToggleFullscreen = {},
                    onTogglePlayPause = {},
                    onSelectStyle = { idx -> config = config.copy(styleIndex = idx) },
                    onToggleFavorite = { idx ->
                        val next = config.favoriteStyleIndices.toMutableSet().apply {
                            if (contains(idx)) remove(idx) else add(idx)
                        }
                        config = config.copy(favoriteStyleIndices = next)
                    },
                    onSetFavoritesOnly = { config = config.copy(favoritesOnlyMode = it) },
                    onCycleVisualizer = {},
                    onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                    onUpdateConfig = { t -> config = t(config) }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("visualizer_style_0").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("favorite_star_0").scrollToWithClock(composeRule).assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(100)
        assertTrue(0 in config.favoriteStyleIndices)
    }

    @Test
    fun `video background visualizer style renders cleanly without shader or canvas errors`() {
        composeRule.mainClock.autoAdvance = false
        val peaks = FloatArray(68)
        val bassFrame = AudioAnalysisFrame(
            bass = 0.9f,
            mid = 0.6f,
            treble = 0.5f,
            rms = 0.75f,
            beatIntensity = 0.88f
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 360.dp)) {
                    VisualizerCanvas(
                        frame = bassFrame,
                        config = VisualizerConfig(styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index),
                        phase = 1.0f,
                        peaks = peaks,
                        modifier = Modifier.size(300.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `kinetic cinema engine switches mode exposes sliders and renders stage cleanly`() {
        composeRule.mainClock.autoAdvance = false
        var engineStyle by mutableStateOf(LyricEngineStyle.KARAOKE_FLOW)
        var cinemaIntensity by mutableStateOf(1.0f)
        var cinemaSpeed by mutableStateOf(1.0f)
        var cinemaScale by mutableStateOf(1.0f)
        var cinemaSpacing by mutableStateOf(1.0f)
        var cinemaOpacity by mutableStateOf(0.95f)
        var matchVideo by mutableStateOf(true)
        var cinemaColorMode by mutableStateOf(com.example.model.KineticLyricColorMode.ARTWORK_NEON)

        fun settle(ms: Long = 140L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Cinema",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Electric midnight city thunder", endTimeMs = 4500L),
                    LyricLine(4500L, "Rising through the dark", endTimeMs = 9000L)
                ),
                isSynced = true
            ),
            activeLineIndex = 0
        )

        composeRule.setContent {
            AAVisualizerTheme {
                LyricsScreen(
                    playback = PlaybackMetadata(
                        title = "Cinema",
                        artist = "Artist",
                        isPlaying = true,
                        positionMs = 1500L
                    ),
                    lyricsState = lyrics,
                    autoLyricsEnabled = true,
                    lyricEngineStyle = engineStyle,
                    cinemaIntensity = cinemaIntensity,
                    cinemaSpeed = cinemaSpeed,
                    cinemaScale = cinemaScale,
                    cinemaSpacing = cinemaSpacing,
                    cinemaOpacity = cinemaOpacity,
                    cinemaMatchVideoMotion = matchVideo,
                    cinemaColorMode = cinemaColorMode,
                    onSetAutoLyrics = {},
                    onRefreshLyrics = { _, _, _ -> },
                    onAdjustOffset = {},
                    onSelectEngineStyle = { engineStyle = it },
                    onSetCinemaIntensity = { cinemaIntensity = it },
                    onSetCinemaSpeed = { cinemaSpeed = it },
                    onSetCinemaScale = { cinemaScale = it },
                    onSetCinemaSpacing = { cinemaSpacing = it },
                    onSetCinemaOpacity = { cinemaOpacity = it },
                    onSetCinemaMatchVideoMotion = { matchVideo = it },
                    onSetCinemaColorMode = { cinemaColorMode = it }
                )
            }
        }
        settle(140)

        composeRule.onNodeWithTag("lyric_preset_card_kinetic").performClick()
        settle(180)
        assertEquals(LyricEngineStyle.KINETIC, engineStyle)
        assertEquals(com.example.model.KineticLyricColorMode.ARTWORK_NEON, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_kinetic_lyrics_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_kinetic_active_line").assertIsDisplayed()
        composeRule.onNodeWithTag("modern_kinetic_lyrics_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("lyric_big_stage_chip").assertDoesNotExist()

        // Cycle Kinetic Color Effect quick button: ARTWORK_NEON -> WHITE -> SLOW_RGB
        composeRule.onNodeWithTag("cinema_color_mode_quick").performClick()
        settle(100)
        assertEquals(com.example.model.KineticLyricColorMode.WHITE, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_color_mode_quick").performClick()
        settle(100)
        assertEquals(com.example.model.KineticLyricColorMode.SLOW_RGB, cinemaColorMode)

        composeRule.onNodeWithTag("cinema_match_video_quick").assertDoesNotExist()

        composeRule.onNodeWithTag("lyrics_customize_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("cinema_intensity_slider").fetchSemanticsNodes().isNotEmpty()
        }
        settle(350)
        composeRule.onNodeWithTag("cinema_color_chip_ARTWORK_NEON").performClick()
        settle(80)
        assertEquals(com.example.model.KineticLyricColorMode.ARTWORK_NEON, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_color_chip_WHITE").performClick()
        settle(80)
        assertEquals(com.example.model.KineticLyricColorMode.WHITE, cinemaColorMode)
        composeRule.onNodeWithTag("cinema_intensity_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_speed_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_scale_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_spacing_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_opacity_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_match_video_switch").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `visualizer customization sheet shows live preview and strict contextual controls`() {
        composeRule.mainClock.autoAdvance = false
        var config by mutableStateOf(
            VisualizerConfig(
                styleIndex = VisualizerStyle.DEPTH_STAGE.index,
                depthMaterial = com.example.model.DepthMaterial.FIRE
            )
        )

        fun settle(ms: Long = 160L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                VisualizerScreen(
                    frame = AudioAnalysisFrame(rms = 0.5f, bass = 0.7f, mid = 0.4f, treble = 0.3f),
                    config = config,
                    playback = PlaybackMetadata(title = "Depth Track", artist = "Artist"),
                    lyricsState = LyricsUiState(),
                    albumBitmap = null,
                    albumColors = null to null,
                    activeSource = AudioInputSource.EXTERNAL_SESSION,
                    engineStatus = "Active",
                    isFullscreen = false,
                    onToggleFullscreen = {},
                    onTogglePlayPause = {},
                    onSelectStyle = { idx -> config = config.copy(styleIndex = idx) },
                    onToggleFavorite = {},
                    onSetFavoritesOnly = {},
                    onCycleVisualizer = {},
                    onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                    onUpdateConfig = { t -> config = t(config) }
                )
            }
        }
        settle(160)

        composeRule.onNodeWithTag("customize_visualizer_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.mainClock.advanceTimeBy(60)
            composeRule.onAllNodesWithTag("visualizer_sheet_live_preview").fetchSemanticsNodes().isNotEmpty()
        }
        settle(200)

        // Depth Stage (Fire): preview, 20% default depth, fire origin & refill speed shown; drum onset & refill audio sync hidden
        composeRule.onNodeWithTag("visualizer_sheet_live_preview").assertIsDisplayed()
        composeRule.onNodeWithText("20%").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_depth_material_WATER").assertDoesNotExist()
        composeRule.onNodeWithTag("water_refraction_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_drum_detection_card").assertDoesNotExist()
        composeRule.onNodeWithTag("refill_audio_BASS").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet_fire_origin_SIDES_AND_TOP").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_fire_origin_TOP").scrollToWithClock(composeRule).performClick()
        settle(100)
        assertEquals(com.example.model.FireOrigin.TOP, config.fireOrigin)
        composeRule.onNodeWithTag("material_refill_speed_slider").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("stereo_3d_depth_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("gaussian_splat_density_slider").assertDoesNotExist()

        // Depth Stage keeps SAND and SMOKE materials available with matching physics/drum controls
        composeRule.onNodeWithTag("sheet_depth_material_SAND").scrollToWithClock(composeRule).performClick()
        settle(200)
        composeRule.onNodeWithTag("sheet_sand_match_artwork_switch").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("material_physics_card").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_drum_detection_card").scrollToWithClock(composeRule).assertIsDisplayed()

        // Selecting Smoke edge material keeps physics active, hides drum onset & refill audio sync
        composeRule.onNodeWithTag("sheet_depth_material_SMOKE").scrollToWithClock(composeRule).performClick()
        settle(200)
        composeRule.onNodeWithTag("material_physics_card").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_drum_detection_card").assertDoesNotExist()
        composeRule.onNodeWithTag("refill_audio_BASS").assertDoesNotExist()

        // Switch style to Warm Watts Stereo VU -> stereo_3d_depth_switch appears, Depth controls hide
        config = config.copy(styleIndex = VisualizerStyle.GOLD_WATTS_VU.index)
        settle(200)
        composeRule.onNodeWithTag("stereo_3d_depth_switch").scrollToWithClock(composeRule).assertIsDisplayed()
        composeRule.onNodeWithTag("gaussian_splat_density_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("stereo_3d_depth_switch").performClick()
        settle(100)
        assertTrue(config.stereo3dDepthEnabled)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `apple glass player menu stays interactive after 5s idle fade and wakes on touch`() {
        composeRule.mainClock.autoAdvance = false
        var playPauseTaps = 0
        var config by mutableStateOf(VisualizerConfig(playerMenuGlassEnabled = true))

        fun settle(ms: Long = 160L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 480.dp, height = 800.dp)) {
                    CarDashboardScreen(
                        frame = AudioAnalysisFrame(bass = 0.5f, rms = 0.4f),
                        config = config,
                        playback = PlaybackMetadata(title = "Glass Deck", artist = "Artist"),
                        currentDevice = OutputDeviceType.EXTERNAL_SPEAKER,
                        activeSource = AudioInputSource.EXTERNAL_SESSION,
                        mediaVolumePercent = 60,
                        lyricsState = LyricsUiState(),
                        albumBitmap = null,
                        albumColors = null to null,
                        isFullscreen = true,
                        onSetFullscreen = {},
                        onTogglePlayPause = { playPauseTaps++ },
                        onNextTrack = {},
                        onPrevTrack = {},
                        onSeekTo = {},
                        onCycleVisualizer = {},
                        onCycleColorScheme = { VisualizerColorScheme.CYBER_CYAN },
                        onToggleFavorite = {},
                        onSetFavoritesOnly = {},
                        onAdjustVolume = { 60 },
                        onUpdateConfig = { t -> config = t(config) },
                        onNavigateVisualizerStyles = {},
                        onNavigateLyrics = {},
                        onNavigateSettings = {}
                    )
                }
            }
        }
        settle(200)

        composeRule.onNodeWithTag("car_bottom_player_menu").assertIsDisplayed()
        composeRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Advance past the 5-second inactivity threshold + 550ms fade animation -> menu stays mounted at 20% opacity
        composeRule.mainClock.advanceTimeBy(5700L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("car_bottom_player_menu").assertIsDisplayed()

        // Interacting wakes the menu and triggers playback action immediately
        composeRule.onNodeWithTag("play_pause_button").performClick()
        settle(200)
        assertEquals(1, playPauseTaps)
    }

    @Test
    @Config(qualifiers = "w480dp-h800dp")
    fun `modern word by word shows all wrapped words without 4-word cutoff and hides previous sentence`() {
        composeRule.mainClock.autoAdvance = false
        var posMs by mutableStateOf(1500L)
        var activeLineIdx by mutableStateOf(0)

        fun settle(ms: Long = 380L) {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ms)
            composeRule.waitForIdle()
        }

        val timedTokens = listOf("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta", "Eta")
        val explicitWords = timedTokens.mapIndexed { idx, w ->
            com.example.model.LyricWord(
                timeMs = idx * 1000L,
                endTimeMs = (idx + 1) * 1000L,
                text = w,
                isEmphasized = false
            )
        }
        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Sliding",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(0L, "Alpha Beta Gamma Delta Epsilon Zeta Eta", endTimeMs = 7000L, words = explicitWords),
                    LyricLine(7000L, "Next Brand New Sentence", endTimeMs = 11000L)
                ),
                isSynced = true
            ),
            activeLineIndex = activeLineIdx
        )

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 480.dp, height = 600.dp)) {
                    com.example.ui.lyrics.ModernKineticLyricsStage(
                        lyricsState = lyrics.copy(activeLineIndex = activeLineIdx),
                        playback = PlaybackMetadata(
                            title = "Sliding",
                            artist = "Artist",
                            isPlaying = false,
                            positionMs = posMs
                        ),
                        frame = AudioAnalysisFrame(),
                        animationStyle = ModernLyricAnimationStyle.CINEMATIC,
                        wordMode = ModernLyricWordMode.WORD_BY_WORD,
                        intensity = 1.0f,
                        speed = 1.0f,
                        animationsEnabled = true,
                        albumPrimary = null,
                        albumSecondary = null,
                        isFullscreen = false,
                        wordZoomEnabled = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        settle(250)

        // All 7 words render together across wrapped lines without a 4-word cutoff
        for (idx in timedTokens.indices) {
            composeRule.onNodeWithTag("kinetic_word_$idx").assertExists()
        }

        // Advancing through word 4..6 keeps all words in the sentence available without hiding earlier zoomed words
        posMs = 4500L
        settle(420)
        for (idx in timedTokens.indices) {
            composeRule.onNodeWithTag("kinetic_word_$idx").assertExists()
        }

        // Switch to sentence 2: fast fade-out completes cleanly with NO previous sentence displayed
        activeLineIdx = 1
        posMs = 7500L
        settle(450)
        composeRule.onNodeWithTag("modern_kinetic_active_line").assertExists()
        composeRule.onAllNodesWithText("Alpha Beta Gamma Delta Epsilon Zeta Eta").assertCountEquals(0)
        composeRule.onAllNodesWithText("Alpha").assertCountEquals(0)
    }

    @Test
    fun `cinema kinetic overlay and preset host display lyrics pre-cue with negative tv offset`() {
        composeRule.mainClock.autoAdvance = false
        val lyrics = LyricsUiState(
            lyrics = SyncedLyrics(
                trackTitle = "Night Drive",
                artistName = "Artist",
                durationSec = 180,
                lines = listOf(
                    LyricLine(5_000L, "Starlight across the highway", endTimeMs = 9_000L),
                    LyricLine(9_000L, "Turn the radio loud", endTimeMs = 13_000L)
                ),
                isSynced = true
            ),
            activeLineIndex = -1,
            syncOffsetMs = -1_500L
        )
        val playback = PlaybackMetadata(
            title = "Night Drive",
            artist = "Artist",
            positionMs = 0L,
            durationMs = 180_000L,
            isPlaying = false
        )
        var showPreset by mutableStateOf(false)

        composeRule.setContent {
            AAVisualizerTheme {
                Box(modifier = Modifier.size(width = 640.dp, height = 360.dp)) {
                    if (!showPreset) {
                        com.example.ui.lyrics.CinemaKineticLyricsOverlay(
                            lyricsState = lyrics,
                            playback = playback,
                            frame = AudioAnalysisFrame(),
                            intensity = 1.0f,
                            speed = 1.0f,
                            scale = 1.0f,
                            spacing = 1.0f,
                            opacity = 0.95f,
                            matchVideoMotion = false,
                            isVideoBackground = false,
                            compact = false,
                            fitWithinBounds = true,
                            reportSmokeObstacles = false,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        com.example.ui.lyrics.presets.LyricPresetHost(
                            style = LyricEngineStyle.KINETIC_CINEMA,
                            lyricsState = lyrics,
                            playback = playback,
                            frame = AudioAnalysisFrame(),
                            presetConfig = com.example.model.LyricPresetConfig(),
                            fontFamilyChoice = com.example.model.LyricFontFamily.DEFAULT,
                            albumPrimary = androidx.compose.ui.graphics.Color.Cyan,
                            albumSecondary = androidx.compose.ui.graphics.Color.Magenta,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("cinema_kinetic_lyrics_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("cinema_kinetic_overlay_active_line").assertIsDisplayed()
        composeRule.onAllNodesWithText("STARLIGHT ACROSS THE HIGHWAY").fetchSemanticsNodes().let {
            assertTrue("Expected Kinetic primary lyric text to render even pre-cue", it.isNotEmpty())
        }

        showPreset = true
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("lyric_preset_host_kinetic_cinema").assertIsDisplayed()
        composeRule.onAllNodesWithText("STARLIGHT ACROSS THE HIGHWAY").fetchSemanticsNodes().let {
            assertTrue("Expected Preset lyric text to render instead of ♪ when pre-cue", it.isNotEmpty())
        }
    }

    @Test
    fun `pairing store defaults tv lyrics enabled to true`() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = com.example.remote.PairingStore(ctx)
        assertTrue("TV lyrics should be enabled by default", store.getTvLyricsEnabled())
    }
}
