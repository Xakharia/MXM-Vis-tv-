package com.example.ui.lyrics

import com.example.model.AudioAnalysisFrame
import com.example.model.LyricLine
import com.example.model.SongSection
import com.example.model.SongStructureSnapshot
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin real-time song structure detector used by Adaptive Mode.
 * Combines multiple independent signals—normalized song progress, rolling audio energy &
 * bass/mid deltas, beat/onset tempo estimate (BPM), vocal activity (mid energy + active lyric
 * sounding), lyric timestamp density, and repeated-line chorus matching.
 *
 * BPM alone NEVER determines a section.
 */
class SongStructureAnalyzer {

    private val energyHistory = FloatArray(HISTORY_SIZE)
    private val bassHistory = FloatArray(HISTORY_SIZE)
    private val midHistory = FloatArray(HISTORY_SIZE)
    private var historyIndex = 0
    private var historyCount = 0

    private val beatTimestampsMs = LongArray(16)
    private var beatWriteIdx = 0
    private var beatCount = 0
    private var lastBeatMs = -10_000L
    private var estimatedBpm = 120

    private var smoothedSection: SongSection = SongSection.VERSE
    private var candidateSection: SongSection = SongSection.VERSE
    private var candidateHoldCount = 0
    private var lastTrackKey: String = ""

    fun reset() {
        energyHistory.fill(0f)
        bassHistory.fill(0f)
        midHistory.fill(0f)
        historyIndex = 0
        historyCount = 0
        beatTimestampsMs.fill(0L)
        beatWriteIdx = 0
        beatCount = 0
        lastBeatMs = -10_000L
        estimatedBpm = 120
        smoothedSection = SongSection.VERSE
        candidateSection = SongSection.VERSE
        candidateHoldCount = 0
        lastTrackKey = ""
    }

    fun analyze(
        trackKey: String,
        frame: AudioAnalysisFrame,
        positionMs: Long,
        durationMs: Long,
        lines: List<LyricLine>,
        activeLineIndex: Int,
        nowMs: Long = positionMs
    ): SongStructureSnapshot {
        if (trackKey != lastTrackKey) {
            reset()
            lastTrackKey = trackKey
        }

        val energy = (frame.rms * 0.55f + frame.bass * 0.30f + frame.mid * 0.15f).coerceIn(0f, 1.5f)
        val bass = frame.bass.coerceIn(0f, 1.5f)
        val mid = frame.mid.coerceIn(0f, 1.5f)

        energyHistory[historyIndex] = energy
        bassHistory[historyIndex] = bass
        midHistory[historyIndex] = mid
        historyIndex = (historyIndex + 1) % HISTORY_SIZE
        if (historyCount < HISTORY_SIZE) historyCount++

        updateBeatEstimator(frame, nowMs)

        val avgEnergy = averageOf(energyHistory, historyCount).coerceAtLeast(0.05f)
        val avgBass = averageOf(bassHistory, historyCount).coerceAtLeast(0.04f)
        val energyTrend = computeRecentTrend(energyHistory, historyCount)
        val energyRatio = (energy / avgEnergy).coerceIn(0f, 3f)
        val bassRatio = (bass / avgBass).coerceIn(0f, 3f)

        val progress = if (durationMs > 5_000L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            -1f
        }

        val activeLine = lines.getOrNull(activeLineIndex)
        val hasActiveLyric = activeLine != null && activeLine.text.isNotBlank()
        val vocalActivity = (
            (if (hasActiveLyric) 0.55f else 0.08f) +
                (mid / (energy + 0.12f)).coerceIn(0f, 1f) * 0.45f
            ).coerceIn(0f, 1f)

        val isChorusRepeat = activeLineIndex >= 0 && isRepeatedLyricLine(lines, activeLineIndex)
        val upcomingChorusRepeat = activeLineIndex >= 0 &&
            (isRepeatedLyricLine(lines, activeLineIndex + 1) || isRepeatedLyricLine(lines, activeLineIndex + 2))
        val lyricDensity = computeLocalLyricDensity(lines, positionMs)

        val (rawSection, confidence) = classifySection(
            progress = progress,
            energy = energy,
            energyRatio = energyRatio,
            bassRatio = bassRatio,
            energyTrend = energyTrend,
            vocalActivity = vocalActivity,
            lyricDensity = lyricDensity,
            isChorusRepeat = isChorusRepeat,
            upcomingChorusRepeat = upcomingChorusRepeat,
            hasBeatActivity = beatCount >= 3 || frame.beatIntensity > 0.35f,
            hasLyrics = lines.isNotEmpty()
        )

        if (rawSection == smoothedSection) {
            candidateSection = rawSection
            candidateHoldCount = 0
        } else {
            if (rawSection == candidateSection) {
                candidateHoldCount++
                val requiredHold = when (rawSection) {
                    SongSection.DROP -> 2
                    SongSection.CHORUS -> 3
                    else -> 4
                }
                if (candidateHoldCount >= requiredHold) {
                    smoothedSection = rawSection
                    candidateHoldCount = 0
                }
            } else {
                candidateSection = rawSection
                candidateHoldCount = 1
            }
        }

        return SongStructureSnapshot(
            section = smoothedSection,
            confidence = confidence.coerceIn(0.1f, 1f),
            estimatedBpm = estimatedBpm,
            vocalActivity = vocalActivity,
            energyLevel = energy.coerceIn(0f, 1f),
            isChorusRepeat = isChorusRepeat
        )
    }

    private fun updateBeatEstimator(frame: AudioAnalysisFrame, nowMs: Long) {
        if (!frame.isBeat && frame.beatIntensity < 0.85f) return
        val delta = nowMs - lastBeatMs
        if (delta < 280L) return
        lastBeatMs = nowMs
        if (delta in 300L..1200L) {
            beatTimestampsMs[beatWriteIdx] = delta
            beatWriteIdx = (beatWriteIdx + 1) % beatTimestampsMs.size
            if (beatCount < beatTimestampsMs.size) beatCount++
            if (beatCount >= 3) {
                val sorted = beatTimestampsMs.copyOf(beatCount).sorted()
                val medianMs = sorted[sorted.size / 2].coerceIn(300L, 1000L)
                val bpm = (60_000f / medianMs).roundToInt().coerceIn(60, 190)
                estimatedBpm = ((estimatedBpm * 3) + bpm) / 4
            }
        }
    }

    private fun averageOf(arr: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        var sum = 0f
        for (i in 0 until count) sum += arr[i]
        return sum / count
    }

    private fun computeRecentTrend(arr: FloatArray, count: Int): Float {
        if (count < 8) return 0f
        val window = minOf(6, count / 2)
        var recent = 0f
        var older = 0f
        for (i in 0 until window) {
            val rIdx = (historyIndex - 1 - i + HISTORY_SIZE) % HISTORY_SIZE
            val oIdx = (historyIndex - 1 - window - i + HISTORY_SIZE) % HISTORY_SIZE
            recent += arr[rIdx]
            older += arr[oIdx]
        }
        return (recent - older) / window.toFloat()
    }

    companion object {
        private const val HISTORY_SIZE = 32

        /**
         * Pure classification function exposed for deterministic unit testing.
         * Explicitly requires multiple corroborating signals (never BPM alone).
         */
        internal fun classifySection(
            progress: Float,
            energy: Float,
            energyRatio: Float,
            bassRatio: Float,
            energyTrend: Float,
            vocalActivity: Float,
            lyricDensity: Float,
            isChorusRepeat: Boolean,
            upcomingChorusRepeat: Boolean,
            hasBeatActivity: Boolean,
            hasLyrics: Boolean
        ): Pair<SongSection, Float> {
            // 1. Outro: late song with fading/low energy
            if (progress in 0.87f..1.0f && energyRatio < 1.08f && !isChorusRepeat) {
                return SongSection.OUTRO to 0.86f
            }

            // 2. Intro: early song before sustained chorus/drop
            if (progress in 0f..0.11f && !isChorusRepeat && energyRatio < 1.25f) {
                return SongSection.INTRO to 0.84f
            }

            // 3. Drop: abrupt bass + overall energy spike with reduced vocal focus
            if (bassRatio >= 1.32f && energyRatio >= 1.28f && energy >= 0.34f && hasBeatActivity && vocalActivity < 0.62f) {
                return SongSection.DROP to 0.90f
            }

            // 4. Chorus: repeated lyric hook OR sustained high energy + active vocals + beat density
            if (isChorusRepeat && (energyRatio >= 0.82f || vocalActivity >= 0.48f)) {
                return SongSection.CHORUS to 0.92f
            }
            if (energyRatio >= 1.22f && energy >= 0.36f && vocalActivity >= 0.60f && hasBeatActivity && (!hasLyrics || lyricDensity >= 0.25f)) {
                return SongSection.CHORUS to 0.78f
            }

            // 5. Pre-Chorus: building energy + rising tension right before a repeated hook
            if (upcomingChorusRepeat && energyTrend >= 0.015f) {
                return SongSection.PRE_CHORUS to 0.82f
            }
            if (energyTrend >= 0.045f && vocalActivity >= 0.45f && progress !in 0f..0.10f) {
                return SongSection.PRE_CHORUS to 0.72f
            }

            // 6. Bridge: mid-late song contrast with calmer/sparse energy and non-repeating lyrics
            if (progress in 0.56f..0.86f && !isChorusRepeat && energyRatio <= 0.88f && energy < 0.36f) {
                return SongSection.BRIDGE to 0.76f
            }

            // 7. Verse: steady narrative baseline (never switched by BPM alone)
            return SongSection.VERSE to if (hasLyrics && vocalActivity >= 0.40f) 0.74f else 0.55f
        }

        internal fun normalizeLyricText(text: String): String =
            text.lowercase()
                .replace(Regex("\\[.*?]|\\(.*?\\)"), "")
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()

        internal fun isRepeatedLyricLine(lines: List<LyricLine>, index: Int): Boolean {
            if (index !in lines.indices) return false
            val target = normalizeLyricText(lines[index].text)
            if (target.length < 8) return false
            for (i in lines.indices) {
                if (abs(i - index) < 2) continue
                val other = normalizeLyricText(lines[i].text)
                if (other.length < 8) continue
                if (other == target) return true
                if (target.length >= 14 && other.length >= 14) {
                    val shorter = minOf(target.length, other.length)
                    val common = target.commonPrefixWith(other).length
                    if (common >= shorter * 0.78f) return true
                }
            }
            return false
        }

        internal fun computeLocalLyricDensity(lines: List<LyricLine>, positionMs: Long): Float {
            if (lines.isEmpty()) return 0f
            val windowMs = 10_000L
            val count = lines.count { it.timeMs in (positionMs - windowMs / 2)..(positionMs + windowMs / 2) }
            return (count / 6f).coerceIn(0f, 1.5f)
        }
    }
}
