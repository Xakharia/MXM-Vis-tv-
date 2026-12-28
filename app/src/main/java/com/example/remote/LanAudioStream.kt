package com.example.remote

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Direct LAN PCM audio streaming (16-bit signed little-endian mono or stereo).
 *
 * Allows the phone to stream raw unprotected audio (from the built-in local player,
 * AudioPlaybackCapture with MediaProjection consent, or Microphone) directly to the TV,
 * where the TV plays the audio through [AudioTrack] AND runs its own local FFT.
 *
 * Note: Android OS blocks AudioPlaybackCapture for DRM / opt-out apps (such as Spotify,
 * Apple Music, Netflix). For those apps, spectrum-only mode (Phone Only), Mic fallback,
 * or uploaded local files (TV Plays) must be used.
 */
object LanAudioStreamConstants {
    const val MAGIC = 0x4D585043    // "MXPC" (legacy, always plays audio on TV)
    const val MAGIC_V2 = 0x4D585041 // "MXPA" (includes 1-byte playAudio flag)
    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val PORT_OFFSET = 1
    const val HEADER_TIMEOUT_MS = 4_000
    const val STREAM_READ_TIMEOUT_MS = 10_000
    const val MIN_TRACK_BUFFER_BYTES = 32_768
}

/**
 * Helper utilities for PCM chunk normalization before streaming or playback.
 */
object LanAudioPcmUtils {
    /**
     * Converts mono PCM samples to interleaved stereo by duplicating each sample,
     * or returns the original array untouched when channel counts already match.
     */
    fun matchChannelCount(pcm: ShortArray, sampleCount: Int, srcChannels: Int, dstChannels: Int): Pair<ShortArray, Int> {
        val safeCount = sampleCount.coerceIn(0, pcm.size)
        if (srcChannels == dstChannels) return pcm to safeCount
        return if (srcChannels == 1 && dstChannels == 2) {
            val out = ShortArray(safeCount * 2)
            for (i in 0 until safeCount) {
                val s = pcm[i]
                out[i * 2] = s
                out[i * 2 + 1] = s
            }
            out to (safeCount * 2)
        } else if (srcChannels == 2 && dstChannels == 1) {
            val frames = safeCount / 2
            val out = ShortArray(frames)
            for (i in 0 until frames) {
                val avg = (pcm[i * 2].toInt() + pcm[i * 2 + 1].toInt()) / 2
                out[i] = avg.toShort()
            }
            out to frames
        } else {
            pcm to safeCount
        }
    }
}

class TvAudioStreamServer(
    private val isValidToken: (String) -> Boolean,
    private val onPcmReceived: (ShortArray, Int, Int) -> Unit,
    private val onActiveChanged: (Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val activeClientGen = AtomicInteger(0)
    @Volatile private var activeClientSocket: Socket? = null
    @Volatile private var running = false
    @Volatile var boundPort: Int = 0
        private set

    fun start(port: Int): Int {
        if (running) return boundPort
        return runCatching {
            val ss = ServerSocket(port)
            serverSocket = ss
            boundPort = ss.localPort
            running = true
            acceptJob = scope.launch {
                while (isActive && running) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
            Log.i(TAG, "TV PCM audio stream listening on port $boundPort")
            boundPort
        }.getOrElse {
            Log.w(TAG, "Failed to bind TV PCM stream port $port: ${it.message}")
            0
        }
    }

    fun stop() {
        running = false
        acceptJob?.cancel()
        activeClientGen.incrementAndGet()
        runCatching { activeClientSocket?.close() }
        activeClientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
        onActiveChanged(false)
    }

    private fun handleClient(socket: Socket) {
        var track: AudioTrack? = null
        var myGen = -1
        try {
            socket.soTimeout = LanAudioStreamConstants.HEADER_TIMEOUT_MS
            socket.tcpNoDelay = true
            socket.receiveBufferSize = 64 * 1024
            val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 32 * 1024))
            val magic = input.readInt()
            if (magic != LanAudioStreamConstants.MAGIC && magic != LanAudioStreamConstants.MAGIC_V2) return
            val tokenLen = input.readUnsignedShort()
            if (tokenLen !in 1..256) return
            val tokenBytes = ByteArray(tokenLen)
            input.readFully(tokenBytes)
            val token = String(tokenBytes, Charsets.UTF_8)
            if (!isValidToken(token)) {
                Log.w(TAG, "Rejected unauthorized PCM stream client")
                return
            }
            val sampleRate = input.readInt().coerceIn(8_000, 96_000)
            val channels = input.readUnsignedByte().coerceIn(1, 2)
            val playAudio = if (magic == LanAudioStreamConstants.MAGIC_V2) {
                input.readUnsignedByte() != 0
            } else {
                true
            }
            socket.soTimeout = LanAudioStreamConstants.STREAM_READ_TIMEOUT_MS

            // Claim active client slot and close any superseded socket so AudioTracks don't overlap
            myGen = activeClientGen.incrementAndGet()
            val prevSocket = activeClientSocket
            activeClientSocket = socket
            if (prevSocket != null && prevSocket !== socket) {
                runCatching { prevSocket.close() }
            }

            if (playAudio) {
                val channelMask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                    .coerceAtLeast(4096)
                val trackBufBytes = (minBuf * 6).coerceAtLeast(LanAudioStreamConstants.MIN_TRACK_BUFFER_BYTES)
                val audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build()
                    )
                    .setBufferSizeInBytes(trackBufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track = audioTrack
                audioTrack.play()
                Log.i(TAG, "TV PCM stream active (playback): ${sampleRate}Hz, ${channels}ch, buf=${trackBufBytes}B, gen=$myGen")
            } else {
                Log.i(TAG, "TV PCM stream active (analyze-only, muted): ${sampleRate}Hz, ${channels}ch, gen=$myGen")
            }
            if (activeClientGen.get() == myGen) {
                onActiveChanged(true)
            }

            val rawBuf = ByteArray(8192)
            val shortBuf = ShortArray(rawBuf.size / 2)
            while (running && !socket.isClosed && activeClientGen.get() == myGen) {
                val frameBytes = input.readInt()
                if (frameBytes <= 0 || frameBytes > 65_536 || frameBytes % 2 != 0) break
                val readBuf = if (frameBytes <= rawBuf.size) rawBuf else ByteArray(frameBytes)
                input.readFully(readBuf, 0, frameBytes)
                if (playAudio) {
                    track?.write(readBuf, 0, frameBytes, AudioTrack.WRITE_BLOCKING)
                }
                val sampleCount = frameBytes / 2
                val targetShorts = if (sampleCount <= shortBuf.size) shortBuf else ShortArray(sampleCount)
                ByteBuffer.wrap(readBuf, 0, frameBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(targetShorts, 0, sampleCount)
                if (activeClientGen.get() == myGen) {
                    onPcmReceived(targetShorts, sampleCount, channels)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "PCM stream client ended: ${e.message}")
        } finally {
            if (myGen > 0 && activeClientGen.get() == myGen) {
                activeClientSocket = null
                onActiveChanged(false)
            }
            runCatching { track?.pause(); track?.flush(); track?.stop(); track?.release() }
            runCatching { socket.close() }
        }
    }

    companion object {
        private const val TAG = "TvAudioStreamServer"
    }
}

class PhoneAudioStreamSender {
    private val connected = AtomicBoolean(false)
    @Volatile private var socket: Socket? = null
    @Volatile private var output: DataOutputStream? = null
    @Volatile var connectedSampleRate: Int = LanAudioStreamConstants.SAMPLE_RATE
        private set
    @Volatile var connectedChannels: Int = LanAudioStreamConstants.CHANNELS
        private set
    @Volatile var connectedPlayAudio: Boolean = true
        private set
    private var byteScratch = ByteArray(8192)

    val isConnected: Boolean get() = connected.get()

    fun connect(
        host: String,
        port: Int,
        token: String,
        sampleRate: Int = LanAudioStreamConstants.SAMPLE_RATE,
        channels: Int = LanAudioStreamConstants.CHANNELS,
        playAudio: Boolean = true
    ): Boolean {
        disconnect()
        val safeRate = sampleRate.coerceIn(8_000, 96_000)
        val safeCh = channels.coerceIn(1, 2)
        return runCatching {
            val s = Socket()
            s.tcpNoDelay = true
            s.sendBufferSize = 64 * 1024
            s.connect(InetSocketAddress(host, port), 3_000)
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 32 * 1024))
            val tokenBytes = token.toByteArray(Charsets.UTF_8)
            out.writeInt(LanAudioStreamConstants.MAGIC_V2)
            out.writeShort(tokenBytes.size)
            out.write(tokenBytes)
            out.writeInt(safeRate)
            out.writeByte(safeCh)
            out.writeByte(if (playAudio) 1 else 0)
            out.flush()
            socket = s
            output = out
            connectedSampleRate = safeRate
            connectedChannels = safeCh
            connectedPlayAudio = playAudio
            connected.set(true)
            true
        }.getOrElse {
            Log.w(TAG, "Failed connecting PCM stream to $host:$port: ${it.message}")
            disconnect()
            false
        }
    }

    @Synchronized
    fun sendPcm(pcm: ShortArray, sampleCount: Int, channels: Int = connectedChannels): Boolean {
        if (!connected.get()) return false
        val out = output ?: return false
        val (normalized, normCount) = LanAudioPcmUtils.matchChannelCount(
            pcm = pcm,
            sampleCount = sampleCount,
            srcChannels = channels.coerceIn(1, 2),
            dstChannels = connectedChannels
        )
        val byteLen = normCount * 2
        if (byteLen <= 0) return true
        return try {
            if (byteScratch.size < byteLen) {
                byteScratch = ByteArray(byteLen)
            }
            ByteBuffer.wrap(byteScratch, 0, byteLen).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(normalized, 0, normCount)
            out.writeInt(byteLen)
            out.write(byteScratch, 0, byteLen)
            out.flush()
            true
        } catch (e: Exception) {
            Log.d(TAG, "PCM send stopped: ${e.message}")
            disconnect()
            false
        }
    }

    @Synchronized
    fun disconnect() {
        connected.set(false)
        runCatching { output?.close() }
        runCatching { socket?.close() }
        output = null
        socket = null
    }

    companion object {
        private const val TAG = "PhoneAudioStreamSender"
    }
}
