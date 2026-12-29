package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Lightweight real-time BPM estimator using median inter-onset intervals (IOI) from kick/beat hits.
 * Predicts a phase-locked beat pulse so visualizers react consistently even during quiet or busy bars.
 */
class BpmEstimator(
    private val minBpm: Float = 60f,
    private val maxBpm: Float = 200f
) {
    private val onsetTimesMs = LongArray(MAX_ONSETS)
    private var onsetHead = 0
    private var onsetCount = 0

    private var smoothedBpm: Float = 0f
    private var phase: Float = 0f
    private var lastFrameMs: Long = -1L
    private var lastOnsetMs: Long = -10_000L

    val currentBpm: Float get() = smoothedBpm
    val currentPhase: Float get() = phase

    fun reset() {
        onsetHead = 0
        onsetCount = 0
        smoothedBpm = 0f
        phase = 0f
        lastFrameMs = -1L
        lastOnsetMs = -10_000L
    }

    /**
     * Advances the phase-locked BPM oscillator and optionally incorporates a new onset timestamp.
     * Returns a triple of `(estimatedBpm, bpmPhase [0..1), bpmPulse [0..1])`.
     */
    fun update(nowMs: Long, isOnset: Boolean, signalEnergy: Float): BpmSnapshot {
        val dtMs = if (lastFrameMs >= 0L && nowMs >= lastFrameMs) {
            (nowMs - lastFrameMs).coerceIn(0L, 250L)
        } else {
            16L
        }
        lastFrameMs = nowMs

        if (nowMs < lastOnsetMs) {
            // Clock jumped backwards (seek/reset)
            reset()
            lastFrameMs = nowMs
        }

        // Decay confidence gently after extended silence
        if (signalEnergy < 0.008f && (nowMs - lastOnsetMs) > 6_000L) {
            smoothedBpm = if (smoothedBpm > 0f) (smoothedBpm * 0.992f).takeIf { it >= minBpm } ?: 0f else 0f
        }

        if (isOnset && (nowMs - lastOnsetMs) >= MIN_ONSET_GAP_MS) {
            lastOnsetMs = nowMs
            recordOnset(nowMs)
            val candidate = estimateFromIntervals()
            if (candidate != null) {
                smoothedBpm = if (smoothedBpm <= 0f) {
                    candidate
                } else {
                    // Reject wild octave jumps unless very close to half/double
                    val ratio = candidate / smoothedBpm
                    val normalized = when {
                        ratio > 1.85f && ratio < 2.15f -> candidate * 0.5f
                        ratio > 0.46f && ratio < 0.54f -> candidate * 2.0f
                        else -> candidate
                    }.coerceIn(minBpm, maxBpm)
                    smoothedBpm * 0.82f + normalized * 0.18f
                }
            }
            // Gently pull oscillator phase toward beat boundary on detected kick
            if (smoothedBpm >= minBpm) {
                val dist = if (phase > 0.5f) phase - 1f else phase
                phase = (phase - dist * 0.45f).mod(1f)
            }
        }

        if (smoothedBpm >= minBpm) {
            val beatsPerSec = smoothedBpm / 60f
            phase = (phase + (dtMs / 1000f) * beatsPerSec).mod(1f)
            val expPulse = exp((-phase * 4.8f).toDouble()).toFloat()
            val smoothCos = (0.5f + 0.5f * cos((phase * 2.0 * PI))).toFloat()
            val pulse = (expPulse * 0.78f + smoothCos * smoothCos * 0.22f).coerceIn(0f, 1f)
            return BpmSnapshot(
                estimatedBpm = smoothedBpm.roundToInt().toFloat(),
                bpmPhase = phase,
                bpmPulse = if (signalEnergy > 0.008f || (nowMs - lastOnsetMs) < 3_000L) pulse else pulse * 0.2f
            )
        }

        return BpmSnapshot(estimatedBpm = 0f, bpmPhase = 0f, bpmPulse = 0f)
    }

    private fun recordOnset(nowMs: Long) {
        onsetTimesMs[onsetHead] = nowMs
        onsetHead = (onsetHead + 1) % MAX_ONSETS
        if (onsetCount < MAX_ONSETS) onsetCount++
    }

    private fun estimateFromIntervals(): Float? {
        if (onsetCount < 3) return null
        val intervals = FloatArray(onsetCount - 1)
        var validCount = 0
        // Traverse chronologically from oldest to newest
        val start = if (onsetCount < MAX_ONSETS) 0 else onsetHead
        var prev = onsetTimesMs[start]
        for (i in 1 until onsetCount) {
            val cur = onsetTimesMs[(start + i) % MAX_ONSETS]
            val delta = (cur - prev).toFloat()
            prev = cur
            if (delta in 240f..1100f) {
                intervals[validCount++] = delta
            }
        }
        if (validCount < 2) return null
        intervals.sort(0, validCount)
        val medianMs = intervals[validCount / 2]
        val rawBpm = 60_000f / medianMs
        val folded = when {
            rawBpm < minBpm -> rawBpm * 2f
            rawBpm > maxBpm -> rawBpm * 0.5f
            else -> rawBpm
        }
        return folded.takeIf { it in minBpm..maxBpm }
    }

    data class BpmSnapshot(
        val estimatedBpm: Float,
        val bpmPhase: Float,
        val bpmPulse: Float
    )

    private companion object {
        const val MAX_ONSETS = 12
        const val MIN_ONSET_GAP_MS = 220L
    }
}
