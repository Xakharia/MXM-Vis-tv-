package com.example.remote

import com.example.model.AudioAnalysisFrame
import com.example.model.DepthMaterial
import com.example.model.LyricLine
import com.example.model.LyricWord
import com.example.model.RenderEngineMode
import com.example.model.SyncedLyrics
import com.example.model.VisualizerConfig
import com.example.model.WordZoomLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteProtocolTest {

    @Test
    fun jsonRoundTrip_allPrimaryMessages() {
        val sampleLyrics = SyncedLyrics(
            trackTitle = "سلام",
            artistName = "Test Artist",
            durationSec = 215,
            isSynced = true,
            lines = listOf(
                LyricLine(
                    timeMs = 1000L,
                    text = "سلام دنیا مرحبا بالعالم",
                    endTimeMs = 4000L,
                    words = listOf(
                        LyricWord(1000L, 2000L, "سلام"),
                        LyricWord(2000L, 4000L, "دنیا")
                    )
                )
            )
        )
        val cfg = VisualizerConfig(
            renderEngineMode = RenderEngineMode.OPENGL,
            styleIndex = 5,
            depthMaterial = DepthMaterial.SAND,
            albumArtVisibility = 0.65f,
            drumSensitivity = 1.45f,
            wordZoomLevel = WordZoomLevel.ZOOM_3X,
            selectedVideoId = "bundled_sapphire_wisp"
        ).toSyncedConfig(lyricSyncOffsetMs = -250L, remoteLatencyMs = 75)

        val messages = listOf(
            RemoteMessage.Hello("Pixel 9", "1.0", code = "123456", deviceId = "phone-1"),
            RemoteMessage.HelloAck("Living Room TV", token = "tok_abc", maxFps = 60, freeStorageMb = 2048L, cachedMediaHashes = listOf("aaa", "bbb")),
            RemoteMessage.StateSnapshot(rev = 7L, origin = "phone-1", config = cfg, audioMode = AudioMode.PHONE_PLAYS, isPlaying = true, positionMs = 12345L),
            RemoteMessage.ConfigPatch(rev = 8L, origin = "phone-1", fields = mapOf("styleIndex" to 12, "drumSensitivity" to 1.8), originIsPhone = true),
            RemoteMessage.Track("t1", "Song Title", "Artist Name", "Album", 240_000L, hasArt = true),
            RemoteMessage.Lyrics("t1", sampleLyrics),
            RemoteMessage.Lyrics("t2", null),
            RemoteMessage.Position("t1", 55_000L, isPlaying = true, sentAt = 999_000L),
            RemoteMessage.Command(RemoteCommandAction.SEEK, "42000"),
            RemoteMessage.Queue(listOf(RemoteQueueItem("t1", "sha1", 4096L, "Song", "Artist", "Album", 180_000L))),
            RemoteMessage.MediaStatus("sha1", MediaCacheState.PARTIAL, 2048L),
            RemoteMessage.VideoLibrary(listOf(RemoteVideoItem("user_1", "Neon", 15_000L, "vsha", 5_000_000L))),
            RemoteMessage.VideoRequest("user_1"),
            RemoteMessage.TransferProgress("vsha", 1024L, 5000L),
            RemoteMessage.Ping(1234L),
            RemoteMessage.Pong(1234L, serverTime = 1250L),
            RemoteMessage.ErrorMsg(RemoteErrorCode.STORAGE_FULL.name, "Cache full")
        )

        for (msg in messages) {
            val encoded = RemoteProtocol.encode(msg)
            val decoded = RemoteProtocol.decode(encoded)
            assertTrue("Failed to decode $encoded -> $decoded", decoded is DecodeResult.Ok)
            val ok = (decoded as DecodeResult.Ok).message
            assertEquals(msg::class, ok::class)
            if (msg is RemoteMessage.Lyrics) {
                val out = ok as RemoteMessage.Lyrics
                assertEquals(msg.trackId, out.trackId)
                assertEquals(msg.lyrics?.lines?.firstOrNull()?.text, out.lyrics?.lines?.firstOrNull()?.text)
            }
            if (msg is RemoteMessage.StateSnapshot) {
                val out = ok as RemoteMessage.StateSnapshot
                assertEquals(msg.config.renderEngineMode, out.config.renderEngineMode)
                assertEquals(msg.config.depthMaterial, out.config.depthMaterial)
                assertEquals(msg.config.selectedVideoId, out.config.selectedVideoId)
                assertEquals(msg.config.remoteLatencyMs, out.config.remoteLatencyMs)
                assertEquals(msg.config.lyricSyncOffsetMs, out.config.lyricSyncOffsetMs)
            }
        }
    }

    @Test
    fun decode_wrongVersionReturnsVersionMismatch() {
        val bad = """{"v": 99, "type": "ping", "t": 1}"""
        val res = RemoteProtocol.decode(bad)
        assertTrue(res is DecodeResult.VersionMismatch)
        assertEquals(99, (res as DecodeResult.VersionMismatch).receivedVersion)
    }

    @Test
    fun decode_unknownMessageTypeIgnored() {
        val unknown = """{"v": 1, "type": "future_feature", "foo": "bar"}"""
        val res = RemoteProtocol.decode(unknown)
        assertTrue(res is DecodeResult.Ok)
        assertTrue((res as DecodeResult.Ok).message is RemoteMessage.Unknown)
    }

    @Test
    fun syncedConfig_diffPatchAndUnknownEnumSafety() {
        val base = VisualizerConfig().toSyncedConfig()
        val modified = base.copy(
            styleIndex = 9,
            renderEngineMode = "STANDARD",
            drumSensitivity = 1.75f,
            albumArtVisibility = 0.42f,
            wordZoomLevel = "ZOOM_3X",
            selectedVideoId = "bundled_radial_fume"
        )
        val diff = SyncedConfigCodec.diff(base, modified)
        assertEquals(6, diff.size)

        val applied = SyncedConfigCodec.applyPatch(base, diff)
        assertEquals(modified.styleIndex, applied.styleIndex)
        assertEquals(modified.renderEngineMode, applied.renderEngineMode)
        assertEquals(modified.drumSensitivity, applied.drumSensitivity, 0.001f)
        assertEquals(modified.albumArtVisibility, applied.albumArtVisibility, 0.001f)
        assertEquals(modified.selectedVideoId, applied.selectedVideoId)

        // Unknown enum name safely ignored when applying back to VisualizerConfig
        val withUnknownEnum = applied.copy(
            renderEngineMode = "FUTURE_ENGINE_XYZ",
            depthMaterial = "UNKNOWN_PLASMA",
            wordZoomLevel = "MEGA_FUTURE"
        )
        val original = VisualizerConfig()
        val safeResult = original.applySyncedConfig(withUnknownEnum)
        assertEquals(original.renderEngineMode, safeResult.renderEngineMode)
        assertEquals(original.depthMaterial, safeResult.depthMaterial)
        assertEquals(original.wordZoomLevel, safeResult.wordZoomLevel)
    }

    @Test
    fun lamportSync_conflictTieBreakEchoAndReconnect() {
        val tvState = LamportSyncState(localOriginId = "tv-1", isLocalPhone = false)
        val localRev = tvState.nextLocalRev(listOf("styleIndex"))
        assertEquals(1L, localRev)

        // Echo from self must be dropped
        val echo = tvState.acceptRemotePatch("tv-1", 10L, mapOf("styleIndex" to 99), originIsPhone = false)
        assertTrue(echo.isEmpty())

        // Tie at rev 1: phone wins over TV
        val tieFromPhone = tvState.acceptRemotePatch("phone-1", 1L, mapOf("styleIndex" to 4), originIsPhone = true)
        assertEquals(4, tieFromPhone["styleIndex"])

        // Stale patch from TV at rev 1 loses to phone's rev 1
        val staleTv = tvState.acceptRemotePatch("tv-2", 1L, mapOf("styleIndex" to 8), originIsPhone = false)
        assertTrue(staleTv.isEmpty())

        // Higher rev wins
        val newer = tvState.acceptRemotePatch("tv-2", 5L, mapOf("styleIndex" to 11), originIsPhone = false)
        assertEquals(11, newer["styleIndex"])

        // Reconnect snapshot resets baseline
        tvState.resetForSnapshot(snapshotRev = 20L, keys = listOf("styleIndex"), fromPhone = true)
        val lowerAfterSnap = tvState.acceptRemotePatch("tv-2", 19L, mapOf("styleIndex" to 2), originIsPhone = false)
        assertTrue(lowerAfterSnap.isEmpty())
    }

    @Test
    fun spectrumStreamCodec_roundTripAndBandwidth() {
        val spectrum = FloatArray(64) { i -> (i / 63f) * 1.2f }
        val waveform = FloatArray(128) { i -> ((i / 127f) * 2f) - 1f }
        val original = AudioAnalysisFrame(
            spectrum = spectrum,
            waveform = waveform,
            bass = 0.72f,
            mid = 0.55f,
            treble = 0.31f,
            rms = 0.64f,
            beatIntensity = 0.88f,
            isBeat = true,
            peakDb = -3.2f,
            leftDb = -4.0f,
            rightDb = -5.1f,
            leftLevel = 0.81f,
            rightLevel = 0.77f,
            rmsDb = -10.5f,
            leftRmsDb = -11.0f,
            rightRmsDb = -10.0f,
            leftRmsLevel = 0.45f,
            rightRmsLevel = 0.48f,
            isTrueStereo = true,
            kick = 0.9f,
            snare = 0.4f,
            hat = 0.6f,
            vocal = 0.52f,
            kickCount = 12,
            snareCount = 7,
            hatCount = 29,
            timestampMs = 123_456L
        )
        val encoded = SpectrumStreamCodec.encode(original, elapsedTimestampMs = 123_456L)
        // Must stay under 50 KB/s at 60 FPS
        val bytesPerSec = encoded.size * 60
        assertTrue("Expected < 50 KB/s, got $bytesPerSec B/s", bytesPerSec < 50 * 1024)

        val decoded = SpectrumStreamCodec.decode(encoded)
        assertNotNull(decoded)
        decoded!!
        assertEquals(original.timestampMs, decoded.timestampMs)
        assertEquals(original.isBeat, decoded.isBeat)
        assertEquals(original.isTrueStereo, decoded.isTrueStereo)
        assertEquals(original.kickCount, decoded.kickCount)
        assertEquals(original.snareCount, decoded.snareCount)
        assertEquals(original.hatCount, decoded.hatCount)
        assertEquals(original.bass, decoded.bass, 0.0001f)
        assertEquals(original.vocal, decoded.vocal, 0.0001f)
        assertEquals(original.spectrum[32], decoded.spectrum[32], 0.001f)
        assertEquals(original.waveform[64], decoded.waveform[64], 0.001f)
    }

    @Test
    fun spectrumBuffer_latencyAndIdleTimeout() {
        val buf = RemoteSpectrumBuffer()
        val f1 = AudioAnalysisFrame(bass = 0.5f, timestampMs = 1000L)
        buf.push(f1, receivedLocalMs = 1000L)

        // With +200ms latency, not due at 1100ms
        assertNull(buf.pollDue(nowLocalMs = 1100L, clockOffsetMs = 0L, latencyMs = 200))
        // Due at 1200ms
        val polled = buf.pollDue(nowLocalMs = 1200L, clockOffsetMs = 0L, latencyMs = 200)
        assertNotNull(polled)
        assertEquals(0.5f, polled!!.bass, 0.001f)

        // Not idle at 2000ms, idle after 3s at 4001ms
        assertFalse(buf.isIdle(2000L))
        assertTrue(buf.isIdle(4001L))
    }
}
