package com.example.ui.visualizer

import com.example.model.AudioAnalysisFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerUpdatesTest {

    @Test
    fun winampPeakLayout_landscape_artIsOneThirdAndNeverCollidesWithMeter() {
        val layout = computeWinampPeakLayout(width = 1920f, height = 1080f)
        assertTrue(!layout.isPortrait)
        assertTrue("Art right (${layout.artRight}) must stay left of meter left (${layout.meterLeft})", layout.artRight < layout.meterLeft)
        val artRatio = layout.artRight / 1920f
        assertTrue("Art zone should be roughly 1/3 width, was $artRatio", artRatio in 0.30f..0.34f)
        val meterRatio = (layout.meterRight - layout.meterLeft) / 1920f
        assertTrue("Meter zone should be roughly 2/3 width, was $meterRatio", meterRatio in 0.60f..0.67f)
    }

    @Test
    fun winampPeakLayout_portrait_artIsOneThirdAndNeverCollidesWithMeter() {
        val layout = computeWinampPeakLayout(width = 1080f, height = 2400f)
        assertTrue(layout.isPortrait)
        assertTrue("Art bottom (${layout.artBottom}) must stay above meter top (${layout.meterTop})", layout.artBottom < layout.meterTop)
        val artRatio = layout.artBottom / 2400f
        assertTrue("Art zone should be roughly 1/3 height, was $artRatio", artRatio in 0.30f..0.34f)
        val meterRatio = (layout.meterBottom - layout.meterTop) / 2400f
        assertTrue("Meter zone should be roughly 2/3 height, was $meterRatio", meterRatio in 0.56f..0.63f)
    }

    @Test
    fun crtKickRingState_expandsOutwardFromSmallToLargeOnBeat() {
        val state = CrtKickRingState()
        // Baseline silent frame
        state.step(kick = 0f, kickCount = 0, dtSec = 1f / 60f)
        assertEquals(0f, state.alphas[0], 0.0001f)

        // Trigger a kick beat
        state.step(kick = 0.9f, kickCount = 1, dtSec = 1f / 60f)
        val rStart = state.radii[0]
        val aStart = state.alphas[0]
        assertTrue("Ring should start small and visible, r=$rStart a=$aStart", rStart in 0.02f..0.12f && aStart > 0.5f)

        // Advance ~0.12s: ring must expand outward and fade down
        var rMid = rStart
        var aMid = aStart
        repeat(7) {
            state.step(kick = 0.2f, kickCount = 1, dtSec = 1f / 60f)
            rMid = state.radii[0]
            aMid = state.alphas[0]
        }
        assertTrue("Ring must expand outward ($rStart -> $rMid)", rMid > rStart + 0.15f)
        assertTrue("Ring must fade as it expands ($aStart -> $aMid)", aMid < aStart)

        // Advance past duration: ring expires cleanly
        repeat(25) {
            state.step(kick = 0f, kickCount = 1, dtSec = 1f / 60f)
        }
        assertEquals(0f, state.alphas[0], 0.0001f)
    }

    @Test
    fun stereoMeterBallistics_fastReleaseDropsFasterOnVolumeDrop() {
        val normal = StereoMeterBallistics()
        val fast = StereoMeterBallistics()
        val loud = AudioAnalysisFrame(leftLevel = 0.95f, rightLevel = 0.95f, leftDb = -1f, rightDb = -1f)
        val quiet = AudioAnalysisFrame(leftLevel = 0f, rightLevel = 0f, leftDb = -60f, rightDb = -60f)

        // Pump both up to full
        repeat(10) {
            normal.stepPeak(loud, intensity = 1f, dtSec = 1f / 60f, fastRelease = false)
            fast.stepPeak(loud, intensity = 1f, dtSec = 1f / 60f, fastRelease = true)
        }
        // Drop to silence for 2 frames (~33ms)
        val n1 = normal.stepPeak(quiet, intensity = 1f, dtSec = 1f / 60f, fastRelease = false)
        val f1 = fast.stepPeak(quiet, intensity = 1f, dtSec = 1f / 60f, fastRelease = true)
        assertTrue("fastRelease LED (${f1.left}) should drop faster than normal (${n1.left})", f1.left < n1.left)

        // Advance 6 more frames (~100ms total): fast peak hold must also fall ahead of normal
        var nPeak = n1.leftPeak
        var fPeak = f1.leftPeak
        repeat(6) {
            nPeak = normal.stepPeak(quiet, intensity = 1f, dtSec = 1f / 60f, fastRelease = false).leftPeak
            fPeak = fast.stepPeak(quiet, intensity = 1f, dtSec = 1f / 60f, fastRelease = true).leftPeak
        }
        assertTrue("fastRelease peak hold ($fPeak) should drop faster than normal ($nPeak)", fPeak < nPeak)
    }

    @Test
    fun orbitCenterArtRect_isCenteredInViewport() {
        val rect = computeOrbitCenterArtRect(width = 1920f, height = 1080f, artworkAspect = 1f)
        assertEquals(960f, rect.center.x, 1.5f)
        assertEquals(540f, rect.center.y, 1.5f)
        assertTrue(rect.width > 100f && rect.height > 100f)
        assertTrue(rect.width < 1920f * 0.5f && rect.height < 1080f * 0.6f)
    }
}
