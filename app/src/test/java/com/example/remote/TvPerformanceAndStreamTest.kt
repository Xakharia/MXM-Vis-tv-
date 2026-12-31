package com.example.remote

import com.example.model.AudioAnalysisFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPerformanceAndStreamTest {

    @Test
    fun computeScaledDimensionsRespectsAllThreeProfiles() {
        // 4K TV under SLOW -> 540p (960x540)
        assertEquals(
            960 to 540,
            TvPerformanceProfile.computeScaledDimensions(3840, 2160, TvPerformanceProfile.SLOW)
        )
        // 4K TV under NORMAL -> 1080p (1920x1080)
        assertEquals(
            1920 to 1080,
            TvPerformanceProfile.computeScaledDimensions(3840, 2160, TvPerformanceProfile.NORMAL)
        )
        // 4K TV under HIGH_END -> native 4K (3840x2160)
        assertEquals(
            3840 to 2160,
            TvPerformanceProfile.computeScaledDimensions(3840, 2160, TvPerformanceProfile.HIGH_END)
        )
        // 1080p TV under NORMAL stays 1080p
        assertEquals(
            1920 to 1080,
            TvPerformanceProfile.computeScaledDimensions(1920, 1080, TvPerformanceProfile.NORMAL)
        )
    }

    @Test
    fun profileFlagsDisableHeavyEffectsOnSlowTv() {
        assertEquals(30, TvPerformanceProfile.SLOW.maxFps)
        assertFalse(TvPerformanceProfile.SLOW.smokeEnabled)
        assertFalse(TvPerformanceProfile.SLOW.tiltEnabled)
        assertEquals(0, TvPerformanceProfile.SLOW.bloomPasses)
        assertFalse(TvPerformanceProfile.SLOW.depth3dEnabled)
        assertFalse(TvPerformanceProfile.SLOW.blurEnabled)
        assertFalse(TvPerformanceProfile.SLOW.glassEnabled)
        assertFalse(TvPerformanceProfile.SLOW.animationsEnabled)

        val slowApplied = TvPerformanceProfile.SLOW.applyToConfig(
            com.example.model.VisualizerConfig(
                styleIndex = com.example.model.VisualizerStyle.DEPTH_STAGE.index,
                renderEngineMode = com.example.model.RenderEngineMode.SURFACE_HARDWARE_2D,
                targetFps = 60,
                transparency = 0.5f,
                glassOpacity = 0.6f,
                glowBlur = 0.4f,
                globalSmokeEnabled = true,
                tiltEnabled = true,
                stereo3dDepthEnabled = true,
                lyricVisualEffect = com.example.model.LyricVisualEffect.FIRE,
                unfocusedMenuBlurEnabled = true,
                glassEffectEnabled = true,
                playerMenuGlassEnabled = true,
                menuAnimationsEnabled = true
            ),
            enableWhenNotSlow = true
        )
        assertEquals(30, slowApplied.targetFps)
        assertEquals(com.example.model.VisualizerStyle.CLASSIC_BARS.index, slowApplied.styleIndex)
        assertEquals(com.example.model.RenderEngineMode.STANDARD, slowApplied.renderEngineMode)
        assertEquals(1.0f, slowApplied.transparency, 0.001f)
        assertEquals(1.0f, slowApplied.glassOpacity, 0.001f)
        assertEquals(0f, slowApplied.glowBlur, 0.001f)
        assertFalse(slowApplied.globalSmokeEnabled)
        assertFalse(slowApplied.tiltEnabled)
        assertFalse(slowApplied.stereo3dDepthEnabled)
        assertEquals(com.example.model.LyricVisualEffect.NONE, slowApplied.lyricVisualEffect)
        assertFalse(slowApplied.unfocusedMenuBlurEnabled)
        assertFalse(slowApplied.glassEffectEnabled)
        assertFalse(slowApplied.playerMenuGlassEnabled)
        assertFalse(slowApplied.menuAnimationsEnabled)
        assertEquals(TvRenderResolution.P540, TvRenderResolution.fromStoredName(null))
        assertEquals(TvRenderResolution.P540, TvHostUiState().tvRenderResolution)

        val slowGlApplied = TvPerformanceProfile.SLOW.applyToConfig(
            com.example.model.VisualizerConfig(renderEngineMode = com.example.model.RenderEngineMode.SURFACE_OPENGL)
        )
        assertEquals(com.example.model.RenderEngineMode.OPENGL, slowGlApplied.renderEngineMode)

        assertEquals(60, TvPerformanceProfile.NORMAL.maxFps)
        assertTrue(TvPerformanceProfile.NORMAL.smokeEnabled)
        assertTrue(TvPerformanceProfile.NORMAL.tiltEnabled)
        assertEquals(1, TvPerformanceProfile.NORMAL.bloomPasses)
        assertTrue(TvPerformanceProfile.NORMAL.blurEnabled)
        assertTrue(TvPerformanceProfile.NORMAL.glassEnabled)
        assertTrue(TvPerformanceProfile.NORMAL.animationsEnabled)

        assertEquals(120, TvPerformanceProfile.HIGH_END.maxFps)
        assertTrue(TvPerformanceProfile.HIGH_END.smokeEnabled)
        assertTrue(TvPerformanceProfile.HIGH_END.tiltEnabled)
        assertEquals(2, TvPerformanceProfile.HIGH_END.bloomPasses)
        assertTrue(TvPerformanceProfile.HIGH_END.blurEnabled)
        assertTrue(TvPerformanceProfile.HIGH_END.glassEnabled)
        assertTrue(TvPerformanceProfile.HIGH_END.animationsEnabled)

        val normalRestored = TvPerformanceProfile.NORMAL.applyToConfig(slowApplied, enableWhenNotSlow = true)
        assertTrue(normalRestored.unfocusedMenuBlurEnabled)
        assertTrue(normalRestored.glassEffectEnabled)
        assertTrue(normalRestored.playerMenuGlassEnabled)
        assertTrue(normalRestored.menuAnimationsEnabled)
    }

    @Test
    fun recommendFromMetricsClassifiesHardwareAccurately() {
        assertEquals(
            TvPerformanceProfile.SLOW,
            TvPerformanceProfile.recommendFromMetrics(
                totalRamMb = 1536,
                cpuCores = 4,
                glesMajor = 3,
                avgFrameMs = 8f,
                gpuRenderer = "Mali-G31"
            )
        )
        assertEquals(
            TvPerformanceProfile.NORMAL,
            TvPerformanceProfile.recommendFromMetrics(
                totalRamMb = 3072,
                cpuCores = 4,
                glesMajor = 3,
                avgFrameMs = 9f,
                gpuRenderer = "Mali-G52"
            )
        )
        assertEquals(
            TvPerformanceProfile.HIGH_END,
            TvPerformanceProfile.recommendFromMetrics(
                totalRamMb = 4096,
                cpuCores = 4,
                glesMajor = 3,
                avgFrameMs = 4.2f,
                gpuRenderer = "NVIDIA Tegra X1"
            )
        )
    }

    @Test
    fun syncedConfigRoundTripsTvPerformanceProfile() {
        val base = SyncedConfig()
        val patched = SyncedConfigCodec.applyPatch(base, mapOf("tvPerformanceProfile" to "SLOW"))
        assertEquals("SLOW", patched.tvPerformanceProfile)
        assertEquals("SLOW", SyncedConfigCodec.toMap(patched)["tvPerformanceProfile"])

        val fallback = SyncedConfigCodec.applyPatch(base, mapOf("tvPerformanceProfile" to "BOGUS"))
        assertEquals(TvPerformanceProfile.NORMAL.name, fallback.tvPerformanceProfile)
    }

    @Test
    fun spectrumBufferIgnoresCrossDeviceUptimeSkewWhenClockOffsetIsZero() {
        val buffer = RemoteSpectrumBuffer()
        // Phone uptime is 9 hours ahead of TV uptime (e.g., 32,400,000 ms vs 10,000 ms)
        val frame = AudioAnalysisFrame(
            timestampMs = 32_400_000L,
            rms = 0.42f,
            bass = 0.65f
        )
        buffer.push(frame, receivedLocalMs = 10_000L)
        // Must deliver promptly on TV receipt time instead of stalling for 9 hours
        val due = buffer.pollDue(nowLocalMs = 10_040L, clockOffsetMs = 0L, latencyMs = 0)
        assertNotNull(due)
        assertEquals(0.42f, due!!.rms, 0.001f)
    }

    @Test
    fun lanAudioPcmUtilsNormalizesChannelsCleanly() {
        val mono = shortArrayOf(100, -200, 300)
        val (asStereo, stereoCount) = LanAudioPcmUtils.matchChannelCount(mono, mono.size, srcChannels = 1, dstChannels = 2)
        assertEquals(6, stereoCount)
        assertEquals(100.toShort(), asStereo[0])
        assertEquals(100.toShort(), asStereo[1])
        assertEquals((-200).toShort(), asStereo[2])
        assertEquals((-200).toShort(), asStereo[3])

        val stereo = shortArrayOf(100, 200, -400, -200)
        val (asMono, monoCount) = LanAudioPcmUtils.matchChannelCount(stereo, stereo.size, srcChannels = 2, dstChannels = 1)
        assertEquals(2, monoCount)
        assertEquals(150.toShort(), asMono[0])
        assertEquals((-300).toShort(), asMono[1])

        val (same, sameCount) = LanAudioPcmUtils.matchChannelCount(stereo, stereo.size, srcChannels = 2, dstChannels = 2)
        assertEquals(4, sameCount)
        assertTrue(same === stereo)
    }

    @Test
    fun allThreeAudioModesExistWithExpectedNames() {
        assertEquals(
            listOf(AudioMode.TV_PLAYS, AudioMode.PHONE_PLAYS, AudioMode.STREAM_PCM),
            AudioMode.entries
        )
        assertTrue(LanAudioStreamConstants.MIN_TRACK_BUFFER_BYTES >= 16_384)
    }

    @Test
    fun spectrumBufferStaysActiveAcrossContinuousStream() {
        val buffer = RemoteSpectrumBuffer()
        var t = 1_000L
        var delivered = 0
        repeat(300) { idx ->
            buffer.push(
                AudioAnalysisFrame(timestampMs = t + 50_000L, rms = 0.3f, bass = (idx % 10) / 10f),
                receivedLocalMs = t
            )
            val due = buffer.pollDue(nowLocalMs = t + 16L, clockOffsetMs = 0L, latencyMs = 0)
            if (due != null) delivered++
            assertFalse("Buffer must stay active during continuous stream at t=$t", buffer.isIdle(t + 16L))
            t += 33L
        }
        assertEquals(300, delivered)
        assertTrue("Buffer must become idle after timeout", buffer.isIdle(t + RemoteConstants.REMOTE_IDLE_TIMEOUT_MS + 100L))
    }

    @Test
    fun renderResolutionAndEngineRecommendationsWorkForAllTvModes() {
        // Explicit resolution override takes precedence over profile cap
        assertEquals(
            960 to 540,
            TvPerformanceProfile.computeScaledDimensions(1920, 1080, TvPerformanceProfile.NORMAL, TvRenderResolution.P540)
        )
        assertEquals(
            1280 to 720,
            TvPerformanceProfile.computeScaledDimensions(3840, 2160, TvPerformanceProfile.HIGH_END, TvRenderResolution.P720)
        )
        assertEquals(
            3840 to 2160,
            TvPerformanceProfile.computeScaledDimensions(3840, 2160, TvPerformanceProfile.SLOW, TvRenderResolution.NATIVE)
        )

        // Software GPU recommends CPU fallback
        assertEquals(
            com.example.model.RenderEngineMode.SURFACE_SOFTWARE_2D,
            TvPerformanceProfile.recommendEngineFromMetrics(
                glesMajor = 3,
                glFrameMs = 20f,
                canvasFrameMs = 10f,
                isSoftwareGpu = true,
                profile = TvPerformanceProfile.SLOW
            )
        )
        // Slow GL with faster 2D recommends Direct Hardware 2D
        assertEquals(
            com.example.model.RenderEngineMode.SURFACE_HARDWARE_2D,
            TvPerformanceProfile.recommendEngineFromMetrics(
                glesMajor = 2,
                glFrameMs = 22f,
                canvasFrameMs = 6f,
                isSoftwareGpu = false,
                profile = TvPerformanceProfile.SLOW
            )
        )
        // Fast GL recommends Direct OpenGL ES
        assertEquals(
            com.example.model.RenderEngineMode.SURFACE_OPENGL,
            TvPerformanceProfile.recommendEngineFromMetrics(
                glesMajor = 3,
                glFrameMs = 4.5f,
                canvasFrameMs = 8.0f,
                isSoftwareGpu = false,
                profile = TvPerformanceProfile.NORMAL
            )
        )

        // Routing preserves all 5 engine choices and falls back cleanly on GL failure
        val baseCfg = com.example.model.VisualizerConfig(styleIndex = 0)
        for (mode in com.example.model.RenderEngineMode.entries) {
            assertEquals(
                mode,
                com.example.ui.visualizer.GlEngineRouting.resolveEffectiveEngine(
                    baseCfg.copy(renderEngineMode = mode),
                    glStartupFailed = false
                )
            )
        }
        assertEquals(
            com.example.model.RenderEngineMode.SURFACE_HARDWARE_2D,
            com.example.ui.visualizer.GlEngineRouting.resolveEffectiveEngine(
                baseCfg.copy(renderEngineMode = com.example.model.RenderEngineMode.SURFACE_OPENGL),
                glStartupFailed = true
            )
        )
        assertEquals(
            com.example.model.RenderEngineMode.STANDARD,
            com.example.ui.visualizer.GlEngineRouting.resolveEffectiveEngine(
                baseCfg.copy(renderEngineMode = com.example.model.RenderEngineMode.OPENGL),
                glStartupFailed = true
            )
        )
    }

    @Test
    fun spectrumStreamCodecRoundTripsStereoDrumsAndSupportsLegacyPackets() {
        val frame = AudioAnalysisFrame(
            timestampMs = 123456L,
            spectrum = FloatArray(64) { i -> (i / 64f) * 0.5f },
            waveform = FloatArray(48) { 0.1f },
            bass = 0.7f,
            mid = 0.4f,
            treble = 0.3f,
            rms = 0.5f,
            beatIntensity = 0.8f,
            leftLevel = 0.65f,
            rightLevel = 0.25f,
            isTrueStereo = true,
            kick = 0.81f,
            snare = 0.42f,
            hat = 0.33f,
            kickCount = 12,
            snareCount = 7,
            hatCount = 29,
            leftKick = 0.90f,
            leftSnare = 0.15f,
            leftHat = 0.05f,
            rightKick = 0.10f,
            rightSnare = 0.62f,
            rightHat = 0.88f
        )
        val encoded = SpectrumStreamCodec.encode(frame)
        assertEquals(SpectrumStreamCodec.FRAME_BYTE_SIZE, encoded.size)
        val decoded = SpectrumStreamCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(0.90f, decoded!!.leftKick, 0.001f)
        assertEquals(0.15f, decoded.leftSnare, 0.001f)
        assertEquals(0.05f, decoded.leftHat, 0.001f)
        assertEquals(0.10f, decoded.rightKick, 0.001f)
        assertEquals(0.62f, decoded.rightSnare, 0.001f)
        assertEquals(0.88f, decoded.rightHat, 0.001f)

        // Legacy 484-byte packet falls back to mono kick/snare/hat on both L and R
        val legacyBytes = encoded.copyOf(SpectrumStreamCodec.LEGACY_FRAME_BYTE_SIZE)
        val legacyDecoded = SpectrumStreamCodec.decode(legacyBytes)
        assertNotNull(legacyDecoded)
        assertEquals(0.81f, legacyDecoded!!.leftKick, 0.001f)
        assertEquals(0.81f, legacyDecoded.rightKick, 0.001f)
        assertEquals(0.42f, legacyDecoded.leftSnare, 0.001f)
        assertEquals(0.42f, legacyDecoded.rightSnare, 0.001f)
        assertEquals(0.33f, legacyDecoded.leftHat, 0.001f)
        assertEquals(0.33f, legacyDecoded.rightHat, 0.001f)
    }

    @Test
    fun fftProcessorSeparatesLeftAndRightStereoDrumChannels() {
        val sampleRate = 48_000
        val frames = 1024
        val processor = com.example.audio.FftProcessor(fftSize = frames, sampleRate = sampleRate)
        val pcm = ShortArray(frames * 2)
        // Left channel: loud 70 Hz kick pulse; Right channel: loud 9 kHz hi-hat burst
        for (i in 0 until frames) {
            val t = i.toDouble() / sampleRate.toDouble()
            val leftSample = (kotlin.math.sin(2.0 * Math.PI * 70.0 * t) * 28000.0).toInt().toShort()
            val rightSample = (kotlin.math.sin(2.0 * Math.PI * 9000.0 * t) * 28000.0).toInt().toShort()
            pcm[i * 2] = leftSample
            pcm[i * 2 + 1] = rightSample
        }
        val silence = ShortArray(frames * 2)
        // Warm up baseline on silence, then push stereo hit frames
        processor.processInterleavedPcm16(silence, silence.size, channels = 2, nowMs = 0L)
        var last = processor.processInterleavedPcm16(pcm, pcm.size, channels = 2, nowMs = 20L)
        last = processor.processInterleavedPcm16(pcm, pcm.size, channels = 2, nowMs = 40L)
        assertTrue("Expected left kick > right kick (L=${last.leftKick}, R=${last.rightKick})", last.leftKick > last.rightKick)
        assertTrue("Expected right hat > left hat (L=${last.leftHat}, R=${last.rightHat})", last.rightHat > last.leftHat)
    }

    @Test
    fun stageFpsMeterCountsActualFramesAndResetsWhenDisabled() {
        val meter = com.example.ui.visualizer.StageFpsMeter
        meter.resetForTest()
        meter.isEnabled = false
        meter.recordFrame(0L)
        meter.recordFrame(600_000_000L)
        assertEquals(0, meter.currentFps.value)

        meter.isEnabled = true
        var t = 1_000_000_000L
        // 30 frames across 500 ms -> ~60 FPS
        repeat(31) {
            meter.recordFrame(t)
            t += 16_666_667L
        }
        assertTrue("Expected ~60 FPS, got ${meter.currentFps.value}", meter.currentFps.value in 55..65)

        meter.isEnabled = false
        assertEquals(0, meter.currentFps.value)
        meter.resetForTest()
    }

    @Test
    fun tvAnalysisModeAndSilentPcmHeaderSupportBothChoices() {
        assertEquals(
            listOf(TvAnalysisMode.PHONE_FFT, TvAnalysisMode.TV_PCM),
            TvAnalysisMode.entries
        )
        assertEquals(TvAnalysisMode.PHONE_FFT, TvAnalysisMode.fromStoredName(null))
        assertEquals(TvAnalysisMode.PHONE_FFT, TvAnalysisMode.fromStoredName("UNKNOWN"))
        assertEquals(TvAnalysisMode.TV_PCM, TvAnalysisMode.fromStoredName("TV_PCM"))
        assertEquals(
            RemoteCommandAction.SET_TV_ANALYSIS_MODE,
            RemoteCommandAction.fromWire("SET_TV_ANALYSIS_MODE")
        )
        assertTrue(
            "V2 silent-analysis magic header must differ from legacy playback magic",
            LanAudioStreamConstants.MAGIC_V2 != LanAudioStreamConstants.MAGIC
        )
    }
}
