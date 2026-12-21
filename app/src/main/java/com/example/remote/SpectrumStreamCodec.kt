package com.example.remote

import com.example.model.AudioAnalysisFrame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import kotlin.math.roundToInt

/**
 * Compact little-endian binary codec for [AudioAnalysisFrame] (Audio Mode B).
 *
 * Encodes all 27 fields using 16-bit quantized spectrum & waveform samples plus float32 scalars
 * (~472 bytes/frame -> ~28 KB/s at 60 FPS, comfortably below the 50 KB/s target).
 */
object SpectrumStreamCodec {
    private const val MAGIC_0: Byte = 0x4D // 'M'
    private const val MAGIC_1: Byte = 0x58 // 'X'
    private const val STREAM_VERSION: Byte = 1
    private const val SPECTRUM_LEN = 64
    private const val WAVEFORM_LEN = 128

    // Header: 2 magic + 1 ver + 1 flags + 8 timestampMs + 12 counters = 24 bytes
    // Scalars: 19 floats * 4 = 76 bytes
    // Spectrum: 64 * 2 (uint16 0..65535 -> 0f..1.5f) = 128 bytes
    // Waveform: 128 * 2 (int16 -32767..32767 -> -1f..1f) = 256 bytes
    // Total: 484 bytes/frame
    const val FRAME_BYTE_SIZE = 24 + 76 + (SPECTRUM_LEN * 2) + (WAVEFORM_LEN * 2)

    fun encode(frame: AudioAnalysisFrame, elapsedTimestampMs: Long = frame.timestampMs): ByteArray {
        val buf = ByteBuffer.allocate(FRAME_BYTE_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC_0)
        buf.put(MAGIC_1)
        buf.put(STREAM_VERSION)
        var flags = 0
        if (frame.isBeat) flags = flags or 0x01
        if (frame.isTrueStereo) flags = flags or 0x02
        buf.put(flags.toByte())
        buf.putLong(elapsedTimestampMs)
        buf.putInt(frame.kickCount)
        buf.putInt(frame.snareCount)
        buf.putInt(frame.hatCount)

        buf.putFloat(frame.bass)
        buf.putFloat(frame.mid)
        buf.putFloat(frame.treble)
        buf.putFloat(frame.rms)
        buf.putFloat(frame.beatIntensity)
        buf.putFloat(frame.peakDb)
        buf.putFloat(frame.leftDb)
        buf.putFloat(frame.rightDb)
        buf.putFloat(frame.leftLevel)
        buf.putFloat(frame.rightLevel)
        buf.putFloat(frame.rmsDb)
        buf.putFloat(frame.leftRmsDb)
        buf.putFloat(frame.rightRmsDb)
        buf.putFloat(frame.leftRmsLevel)
        buf.putFloat(frame.rightRmsLevel)
        buf.putFloat(frame.kick)
        buf.putFloat(frame.snare)
        buf.putFloat(frame.hat)
        buf.putFloat(frame.vocal)

        for (i in 0 until SPECTRUM_LEN) {
            val v = frame.spectrum.getOrElse(i) { 0f }.coerceIn(0f, 1.5f)
            val q = ((v / 1.5f) * 65535f).roundToInt().coerceIn(0, 65535)
            buf.putShort(q.toShort())
        }
        for (i in 0 until WAVEFORM_LEN) {
            val v = frame.waveform.getOrElse(i) { 0f }.coerceIn(-1f, 1f)
            val q = (v * 32767f).roundToInt().coerceIn(-32767, 32767)
            buf.putShort(q.toShort())
        }
        return buf.array()
    }

    fun decode(bytes: ByteArray): AudioAnalysisFrame? {
        if (bytes.size < FRAME_BYTE_SIZE) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.get() != MAGIC_0 || buf.get() != MAGIC_1) return null
        if (buf.get() != STREAM_VERSION) return null
        val flags = buf.get().toInt() and 0xFF
        val isBeat = (flags and 0x01) != 0
        val isTrueStereo = (flags and 0x02) != 0
        val ts = buf.getLong()
        val kickCount = buf.getInt()
        val snareCount = buf.getInt()
        val hatCount = buf.getInt()

        val bass = buf.getFloat()
        val mid = buf.getFloat()
        val treble = buf.getFloat()
        val rms = buf.getFloat()
        val beatIntensity = buf.getFloat()
        val peakDb = buf.getFloat()
        val leftDb = buf.getFloat()
        val rightDb = buf.getFloat()
        val leftLevel = buf.getFloat()
        val rightLevel = buf.getFloat()
        val rmsDb = buf.getFloat()
        val leftRmsDb = buf.getFloat()
        val rightRmsDb = buf.getFloat()
        val leftRmsLevel = buf.getFloat()
        val rightRmsLevel = buf.getFloat()
        val kick = buf.getFloat()
        val snare = buf.getFloat()
        val hat = buf.getFloat()
        val vocal = buf.getFloat()

        val spectrum = FloatArray(SPECTRUM_LEN)
        for (i in 0 until SPECTRUM_LEN) {
            val u = buf.getShort().toInt() and 0xFFFF
            spectrum[i] = (u / 65535f) * 1.5f
        }
        val waveform = FloatArray(WAVEFORM_LEN)
        for (i in 0 until WAVEFORM_LEN) {
            val s = buf.getShort().toInt()
            waveform[i] = s / 32767f
        }

        return AudioAnalysisFrame(
            spectrum = spectrum,
            waveform = waveform,
            bass = bass,
            mid = mid,
            treble = treble,
            rms = rms,
            beatIntensity = beatIntensity,
            isBeat = isBeat,
            peakDb = peakDb,
            leftDb = leftDb,
            rightDb = rightDb,
            leftLevel = leftLevel,
            rightLevel = rightLevel,
            rmsDb = rmsDb,
            leftRmsDb = leftRmsDb,
            rightRmsDb = rightRmsDb,
            leftRmsLevel = leftRmsLevel,
            rightRmsLevel = rightRmsLevel,
            isTrueStereo = isTrueStereo,
            kick = kick,
            snare = snare,
            hat = hat,
            vocal = vocal,
            kickCount = kickCount,
            snareCount = snareCount,
            hatCount = hatCount,
            timestampMs = ts
        )
    }
}

/**
 * Latency-compensated ring buffer for incoming Mode B [AudioAnalysisFrame] packets.
 * Releases frames at `frame.timestampMs + clockOffsetMs + latencyMs` and tracks
 * idle state after [RemoteConstants.REMOTE_IDLE_TIMEOUT_MS] without frames.
 */
class RemoteSpectrumBuffer {
    private data class QueuedFrame(
        val frame: AudioAnalysisFrame,
        val receivedLocalMs: Long
    )

    private val queue = ArrayDeque<QueuedFrame>()
    private var lastReceivedLocalMs: Long = 0L

    @Synchronized
    fun push(frame: AudioAnalysisFrame, receivedLocalMs: Long) {
        lastReceivedLocalMs = receivedLocalMs
        queue.addLast(QueuedFrame(frame, receivedLocalMs))
        while (queue.size > 90) {
            queue.removeFirst()
        }
    }

    @Synchronized
    fun pollDue(nowLocalMs: Long, clockOffsetMs: Long, latencyMs: Int): AudioAnalysisFrame? {
        // Use TV receipt time when no explicit clockOffsetMs is supplied so phone/TV uptime
        // differences can never stall incoming live spectrum frames.
        val positiveDelayMs = latencyMs.coerceIn(0, 500).toLong()
        var latestDue: AudioAnalysisFrame? = null
        while (queue.isNotEmpty()) {
            val head = queue.peekFirst() ?: break
            val displayAt = if (clockOffsetMs == 0L) {
                head.receivedLocalMs + positiveDelayMs
            } else {
                head.frame.timestampMs + clockOffsetMs + latencyMs.toLong()
            }
            if (displayAt <= nowLocalMs) {
                latestDue = queue.removeFirst().frame
            } else {
                break
            }
        }
        // Fallback if timestamps skew heavily and buffer backs up
        if (latestDue == null && queue.size > 20) {
            latestDue = queue.removeFirst().frame
        }
        return latestDue
    }

    @Synchronized
    fun isIdle(nowLocalMs: Long): Boolean {
        if (lastReceivedLocalMs == 0L) return true
        return (nowLocalMs - lastReceivedLocalMs) > RemoteConstants.REMOTE_IDLE_TIMEOUT_MS
    }

    @Synchronized
    fun clear() {
        queue.clear()
        lastReceivedLocalMs = 0L
    }
}
