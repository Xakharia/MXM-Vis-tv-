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

/**
 * Direct LAN PCM audio streaming (16-bit signed little-endian stereo, 44.1 kHz).
 *
 * Allows the phone to stream raw unprotected audio (from AudioPlaybackCapture with
 * MediaProjection consent, or Microphone) directly to the TV, where the TV plays
 * the audio through [AudioTrack] AND runs its own local FFT for ultra-responsive visuals.
 *
 * Note: Android OS blocks AudioPlaybackCapture for DRM / opt-out apps (such as Spotify,
 * Apple Music, Netflix). For those apps, spectrum-only mode (Mode B) or uploaded local
 * files (Mode A) must be used.
 */
object LanAudioStreamConstants {
    const val MAGIC = 0x4D585043 // "MXPC"
    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val PORT_OFFSET = 1
    const val HEADER_TIMEOUT_MS = 4_000
}

class TvAudioStreamServer(
    private val isValidToken: (String) -> Boolean,
    private val onPcmReceived: (ShortArray, Int, Int) -> Unit,
    private val onActiveChanged: (Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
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
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
        onActiveChanged(false)
    }

    private fun handleClient(socket: Socket) {
        var track: AudioTrack? = null
        try {
            socket.soTimeout = LanAudioStreamConstants.HEADER_TIMEOUT_MS
            socket.tcpNoDelay = true
            val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 16 * 1024))
            val magic = input.readInt()
            if (magic != LanAudioStreamConstants.MAGIC) return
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
            socket.soTimeout = 5_000

            val channelMask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(4096)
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
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = audioTrack
            audioTrack.play()
            onActiveChanged(true)

            val rawBuf = ByteArray(4096)
            val shortBuf = ShortArray(rawBuf.size / 2)
            while (running && !socket.isClosed) {
                val frameBytes = input.readInt()
                if (frameBytes <= 0 || frameBytes > 32_768 || frameBytes % 2 != 0) break
                val readBuf = if (frameBytes <= rawBuf.size) rawBuf else ByteArray(frameBytes)
                input.readFully(readBuf, 0, frameBytes)
                audioTrack.write(readBuf, 0, frameBytes, AudioTrack.WRITE_BLOCKING)
                val sampleCount = frameBytes / 2
                val targetShorts = if (sampleCount <= shortBuf.size) shortBuf else ShortArray(sampleCount)
                ByteBuffer.wrap(readBuf, 0, frameBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(targetShorts, 0, sampleCount)
                onPcmReceived(targetShorts, sampleCount, channels)
            }
        } catch (e: Exception) {
            Log.d(TAG, "PCM stream client ended: ${e.message}")
        } finally {
            onActiveChanged(false)
            runCatching { track?.stop(); track?.release() }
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
    private var byteScratch = ByteArray(4096)

    val isConnected: Boolean get() = connected.get()

    fun connect(host: String, port: Int, token: String, sampleRate: Int = LanAudioStreamConstants.SAMPLE_RATE, channels: Int = LanAudioStreamConstants.CHANNELS): Boolean {
        disconnect()
        return runCatching {
            val s = Socket()
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), 3_000)
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 16 * 1024))
            val tokenBytes = token.toByteArray(Charsets.UTF_8)
            out.writeInt(LanAudioStreamConstants.MAGIC)
            out.writeShort(tokenBytes.size)
            out.write(tokenBytes)
            out.writeInt(sampleRate)
            out.writeByte(channels.coerceIn(1, 2))
            out.flush()
            socket = s
            output = out
            connected.set(true)
            true
        }.getOrElse {
            Log.w(TAG, "Failed connecting PCM stream to $host:$port: ${it.message}")
            disconnect()
            false
        }
    }

    @Synchronized
    fun sendPcm(pcm: ShortArray, sampleCount: Int): Boolean {
        if (!connected.get()) return false
        val out = output ?: return false
        val byteLen = sampleCount * 2
        if (byteLen <= 0) return true
        return try {
            if (byteScratch.size < byteLen) {
                byteScratch = ByteArray(byteLen)
            }
            ByteBuffer.wrap(byteScratch, 0, byteLen).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, 0, sampleCount)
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
