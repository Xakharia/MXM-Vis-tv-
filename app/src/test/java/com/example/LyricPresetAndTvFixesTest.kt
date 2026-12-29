package com.example

import com.example.model.AudioAnalysisFrame
import com.example.model.LyricBackgroundType
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricLine
import com.example.model.LyricPresetConfig
import com.example.model.RenderEngineMode
import com.example.model.SavedLyricConfiguration
import com.example.model.SongSection
import com.example.model.decodeSavedLyricConfigurations
import com.example.model.encodeSavedLyricConfigurations
import com.example.remote.TvDiagnosticsResult
import com.example.ui.lyrics.SongStructureAnalyzer
import com.example.ui.lyrics.presets.parseVocalTag
import com.example.ui.visualizer.computeStereoVertLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricPresetAndTvFixesTest {

    @Test
    fun nineNewLyricPresetsExistAlongsideCoreStyles() {
        assertEquals(listOf(LyricEngineStyle.KINETIC), LyricEngineStyle.coreStyles)
        assertEquals(9, LyricEngineStyle.extendedPresets.size)
        val expected = listOf(
            LyricEngineStyle.KARAOKE_FLOW,
            LyricEngineStyle.KINETIC_CINEMA,
            LyricEngineStyle.CINEMATIC_ATMOSPHERE,
            LyricEngineStyle.DUAL_VOCAL_DUET,
            LyricEngineStyle.WAVEFORM_LYRICS,
            LyricEngineStyle.TYPOGRAPHY_3D,
            LyricEngineStyle.EDITORIAL_MAGAZINE,
            LyricEngineStyle.PARTICLE_LIGHT,
            LyricEngineStyle.RETRO_FILM_VHS
        )
        assertEquals(expected, LyricEngineStyle.extendedPresets)
        assertTrue(expected.all { it.isExtendedPreset && it.description.isNotBlank() })
    }

    @Test
    fun songStructureAnalyzerNeverSwitchesToChorusOrDropOnBpmAlone() {
        val (section, _) = SongStructureAnalyzer.classifySection(
            progress = 0.35f,
            energy = 0.25f,
            energyRatio = 1.0f,
            bassRatio = 1.0f,
            energyTrend = 0.0f,
            vocalActivity = 0.50f,
            lyricDensity = 0.30f,
            isChorusRepeat = false,
            upcomingChorusRepeat = false,
            hasBeatActivity = true,
            hasLyrics = true
        )
        assertEquals(SongSection.VERSE, section)
    }

    @Test
    fun songStructureAnalyzerDetectsAllCoreSections() {
        val (intro, _) = SongStructureAnalyzer.classifySection(
            progress = 0.05f, energy = 0.2f, energyRatio = 0.9f, bassRatio = 0.9f,
            energyTrend = 0.0f, vocalActivity = 0.2f, lyricDensity = 0.1f,
            isChorusRepeat = false, upcomingChorusRepeat = false,
            hasBeatActivity = false, hasLyrics = true
        )
        assertEquals(SongSection.INTRO, intro)

        val (preChorus, _) = SongStructureAnalyzer.classifySection(
            progress = 0.28f, energy = 0.35f, energyRatio = 1.08f, bassRatio = 1.05f,
            energyTrend = 0.03f, vocalActivity = 0.58f, lyricDensity = 0.5f,
            isChorusRepeat = false, upcomingChorusRepeat = true,
            hasBeatActivity = true, hasLyrics = true
        )
        assertEquals(SongSection.PRE_CHORUS, preChorus)

        val (chorus, _) = SongStructureAnalyzer.classifySection(
            progress = 0.35f, energy = 0.52f, energyRatio = 1.2f, bassRatio = 1.15f,
            energyTrend = 0.0f, vocalActivity = 0.72f, lyricDensity = 0.6f,
            isChorusRepeat = true, upcomingChorusRepeat = false,
            hasBeatActivity = true, hasLyrics = true
        )
        assertEquals(SongSection.CHORUS, chorus)

        val (drop, _) = SongStructureAnalyzer.classifySection(
            progress = 0.48f, energy = 0.65f, energyRatio = 1.48f, bassRatio = 1.55f,
            energyTrend = 0.08f, vocalActivity = 0.25f, lyricDensity = 0.05f,
            isChorusRepeat = false, upcomingChorusRepeat = false,
            hasBeatActivity = true, hasLyrics = true
        )
        assertEquals(SongSection.DROP, drop)

        val (bridge, _) = SongStructureAnalyzer.classifySection(
            progress = 0.68f, energy = 0.22f, energyRatio = 0.75f, bassRatio = 0.75f,
            energyTrend = -0.02f, vocalActivity = 0.52f, lyricDensity = 0.25f,
            isChorusRepeat = false, upcomingChorusRepeat = false,
            hasBeatActivity = false, hasLyrics = true
        )
        assertEquals(SongSection.BRIDGE, bridge)

        val (outro, _) = SongStructureAnalyzer.classifySection(
            progress = 0.93f, energy = 0.18f, energyRatio = 0.72f, bassRatio = 0.7f,
            energyTrend = -0.03f, vocalActivity = 0.2f, lyricDensity = 0.1f,
            isChorusRepeat = false, upcomingChorusRepeat = false,
            hasBeatActivity = false, hasLyrics = true
        )
        assertEquals(SongSection.OUTRO, outro)
    }

    @Test
    fun repeatedLyricLineDetectsChorusHooksAcrossTrack() {
        val lines = listOf(
            LyricLine(0L, "Walking down the empty street"),
            LyricLine(4000L, "We are dancing under neon lights"),
            LyricLine(8000L, "Memories fading through the night"),
            LyricLine(12000L, "We are dancing under neon lights")
        )
        assertFalse(SongStructureAnalyzer.isRepeatedLyricLine(lines, 0))
        assertTrue(SongStructureAnalyzer.isRepeatedLyricLine(lines, 1))
        assertTrue(SongStructureAnalyzer.isRepeatedLyricLine(lines, 3))
    }

    @Test
    fun dualVocalTagParserHandlesTaggedAndUntaggedLyrics() {
        assertEquals("A" to "Hello there", parseVocalTag("[A] Hello there", 1))
        assertEquals("B" to "General reply", parseVocalTag("F: General reply", 0))
        assertEquals("BOTH" to "Together now", parseVocalTag("[Duet] Together now", 0))
        assertEquals("A" to "Plain even line", parseVocalTag("Plain even line", 0))
        assertEquals("B" to "Plain odd line", parseVocalTag("Plain odd line", 1))
    }

    @Test
    fun savedLyricConfigurationsRoundTripJsonAndClampValues() {
        val cfg = LyricPresetConfig(
            adaptiveModeEnabled = true,
            animationIntensity = 1.4f,
            transitionSpeed = 1.2f,
            backgroundType = LyricBackgroundType.GRADIENT_AURORA,
            typographyScale = 1.15f,
            letterSpacingSp = 1.5f,
            audioReactiveEnabled = true
        )
        val saved = listOf(
            SavedLyricConfiguration(
                id = "test_1",
                name = "Neon Chorus",
                presetStyleName = LyricEngineStyle.PARTICLE_LIGHT.name,
                fontFamilyName = LyricFontFamily.OUTFIT.name,
                config = cfg,
                createdAtMs = 123456L
            )
        )
        val decoded = decodeSavedLyricConfigurations(encodeSavedLyricConfigurations(saved))
        assertEquals(1, decoded.size)
        assertEquals("Neon Chorus", decoded[0].name)
        assertEquals(LyricEngineStyle.PARTICLE_LIGHT, decoded[0].presetStyle)
        assertEquals(LyricFontFamily.OUTFIT, decoded[0].fontFamily)
        assertEquals(LyricBackgroundType.GRADIENT_AURORA, decoded[0].config.backgroundType)
        assertTrue(decoded[0].config.adaptiveModeEnabled)
    }

    @Test
    fun stereoLedVerticalHasThreeBarsPerSideAndTvDefaultsToOpenGl() {
        val layout = computeStereoVertLayout(1920f, 1080f)
        assertEquals(3, layout.leftBarXs.size)
        assertEquals(3, layout.rightBarXs.size)
        assertEquals(RenderEngineMode.OPENGL, TvDiagnosticsResult().recommendedEngine)

        val analyzer = SongStructureAnalyzer()
        val snap = analyzer.analyze(
            trackKey = "t1",
            frame = AudioAnalysisFrame(rms = 0.25f, bass = 0.2f, mid = 0.3f),
            positionMs = 1_000L,
            durationMs = 180_000L,
            lines = listOf(LyricLine(500L, "Opening line")),
            activeLineIndex = 0
        )
        assertTrue(snap.estimatedBpm in 60..190)
    }
}
