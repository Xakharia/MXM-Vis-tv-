package com.example.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.example.model.AudioAnalysisFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

interface PhoneRemoteClientListener {
    fun onPhaseChanged(phase: ConnectionPhase, tvName: String?)
    fun onHelloAck(ack: RemoteMessage.HelloAck, host: String, port: Int)
    fun onConfigPatchReceived(msg: RemoteMessage.ConfigPatch)
    fun onTrackReceived(msg: RemoteMessage.Track)
    fun onPositionReceived(msg: RemoteMessage.Position)
    fun onCommandReceived(msg: RemoteMessage.Command)
    fun onMediaStatusReceived(msg: RemoteMessage.MediaStatus)
    fun onVideoRequestReceived(msg: RemoteMessage.VideoRequest)
    fun onTransferProgress(sha256: String, bytes: Long, total: Long)
    fun onClockSynced(rttMs: Long, offsetMs: Long)
    fun onError(code: RemoteErrorCode, message: String)
}

/**
 * OkHttp WebSocket + streaming HTTP client running on the phone controller.
 * Features:
 *  - Auto-reconnect backoff (1, 2, 4, 8, 15s)
 *  - 5s ping heartbeat & 15s link timeout
 *  - Clock offset & RTT estimation via `elapsedRealtime()`
 *  - Resumable streaming `PUT /media/{sha256}` from disk/URI (never holds full file in memory)
 *  - Cancellation of superseded video uploads
 */
class PhoneRemoteClient(
    private val context: Context,
    private val pairingStore: PairingStore,
    private val appVersion: String,
    private val listener: PhoneRemoteClientListener
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.SECONDS) // manual ping/pong for RTT + clock offset
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var currentHost: String? = null
    @Volatile private var currentPort: Int = RemoteConstants.DEFAULT_PORT
    @Volatile private var currentToken: String? = null
    @Volatile private var pendingPairingCode: String? = null
    @Volatile private var currentTvId: String = ""
    @Volatile private var currentTvName: String = "MXM Vis TV"
    @Volatile private var manualDisconnect: Boolean = true
    @Volatile private var lastPongElapsedMs: Long = 0L
    @Volatile private var activePingSentMs: Long = 0L
    @Volatile private var activeUploadJob: Job? = null
    @Volatile private var activeVideoUploadJob: Job? = null
    @Volatile private var activeArtworkUploadJob: Job? = null
    @Volatile private var reconnectAttempt: Int = 0
    @Volatile private var usedSavedTokenForAttempt: Boolean = false
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    fun isConnected(): Boolean = webSocket != null && lastPongElapsedMs > 0L

    fun connect(
        host: String,
        port: Int,
        tvId: String = "$host:$port",
        tvName: String = "MXM Vis TV",
        pairingCode: String? = null,
        token: String? = null
    ) {
        manualDisconnect = false
        currentHost = host.trim()
        currentPort = port
        currentTvId = tvId
        currentTvName = tvName
        pendingPairingCode = pairingCode?.trim()?.takeIf { it.isNotEmpty() }
        currentToken = token?.takeIf { it.isNotBlank() }
        usedSavedTokenForAttempt = pendingPairingCode == null && !currentToken.isNullOrBlank()
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(isReconnect = false)
    }

    fun disconnect(clearReconnect: Boolean = true) {
        if (clearReconnect) {
            manualDisconnect = true
            pendingPairingCode = null
            usedSavedTokenForAttempt = false
        }
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        activeUploadJob?.cancel()
        activeVideoUploadJob?.cancel()
        val old = webSocket
        webSocket = null
        lastPongElapsedMs = 0L
        runCatching { old?.close(1000, "Disconnected by user") }
        if (clearReconnect) {
            listener.onPhaseChanged(ConnectionPhase.DISCONNECTED, null)
        }
    }

    fun cancelActiveTransfers() {
        activeUploadJob?.cancel()
        activeVideoUploadJob?.cancel()
    }

    fun sendMessage(msg: RemoteMessage): Boolean {
        val ws = webSocket ?: return false
        return ws.send(RemoteProtocol.encode(msg))
    }

    fun sendSpectrumFrame(frame: AudioAnalysisFrame, elapsedTimestampMs: Long): Boolean {
        val ws = webSocket ?: return false
        // Avoid TCP/WebSocket send-queue bloat that causes multi-second visualizer stalls on Wi-Fi
        if (ws.queueSize() > MAX_SPECTRUM_QUEUE_BYTES) return false
        val encoded = SpectrumStreamCodec.encode(frame, elapsedTimestampMs)
        return ws.send(encoded.toByteString())
    }

    private fun openSocket(isReconnect: Boolean) {
        val host = currentHost ?: return
        val port = currentPort
        val old = webSocket
        webSocket = null
        runCatching { old?.cancel() }

        listener.onPhaseChanged(
            if (isReconnect) ConnectionPhase.RECONNECTING else ConnectionPhase.CONNECTING,
            currentTvName
        )

        val url = "ws://$host:$port/ws"
        val req = Request.Builder().url(url).build()
        webSocket = okHttp.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                lastPongElapsedMs = SystemClock.elapsedRealtime()
                reconnectAttempt = 0
                val hello = RemoteMessage.Hello(
                    deviceName = pairingStore.getPhoneDisplayName(),
                    appVersion = appVersion,
                    code = pendingPairingCode,
                    token = currentToken,
                    deviceId = pairingStore.getOrCreateDeviceId()
                )
                webSocket.send(RemoteProtocol.encode(hello))
                startHeartbeat()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                lastPongElapsedMs = SystemClock.elapsedRealtime()
                when (val decoded = RemoteProtocol.decode(text)) {
                    is DecodeResult.VersionMismatch -> {
                        listener.onError(RemoteErrorCode.VERSION_MISMATCH, "Update the app on the phone or on the TV")
                        disconnect(clearReconnect = true)
                    }
                    is DecodeResult.Invalid -> {
                        Log.w(TAG, "Invalid TV message: ${decoded.reason}")
                    }
                    is DecodeResult.Ok -> handleIncomingMessage(decoded.message)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (this@PhoneRemoteClient.webSocket !== webSocket) return
                this@PhoneRemoteClient.webSocket = null
                heartbeatJob?.cancel()
                val detail = t.message?.takeIf { it.isNotBlank() }
                    ?: response?.message?.takeIf { it.isNotBlank() }
                    ?: "Could not reach TV at $host:$port"
                Log.w(TAG, "WebSocket failure ($host:$port): $detail", t)
                if (!manualDisconnect) {
                    listener.onError(RemoteErrorCode.TV_UNREACHABLE, detail)
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (this@PhoneRemoteClient.webSocket !== webSocket) return
                this@PhoneRemoteClient.webSocket = null
                heartbeatJob?.cancel()
                if (!manualDisconnect && code != 1000) {
                    val detail = reason.takeIf { it.isNotBlank() } ?: "TV closed connection (code $code)"
                    listener.onError(RemoteErrorCode.TV_UNREACHABLE, detail)
                    scheduleReconnect()
                }
            }
        })
    }

    private fun handleIncomingMessage(msg: RemoteMessage) {
        when (msg) {
            is RemoteMessage.HelloAck -> {
                val issued = msg.token?.takeIf { it.isNotBlank() }
                val effectiveToken = issued ?: currentToken
                val resolvedTvId = msg.tvId.takeIf { it.isNotBlank() } ?: currentTvId
                if (resolvedTvId.isNotBlank()) currentTvId = resolvedTvId
                if (!effectiveToken.isNullOrBlank()) {
                    currentToken = effectiveToken
                    pendingPairingCode = null
                    usedSavedTokenForAttempt = false
                    val host = currentHost ?: return
                    val existing = pairingStore.getRememberedTv()
                    pairingStore.saveRememberedTv(
                        RememberedTv(
                            id = currentTvId.ifBlank { existing?.id ?: "$host:$currentPort" },
                            name = msg.tvName,
                            host = host,
                            port = currentPort,
                            token = effectiveToken,
                            autoConnect = existing?.autoConnect ?: true,
                            wifiFingerprint = existing?.wifiFingerprint
                        )
                    )
                }
                currentTvName = msg.tvName
                listener.onPhaseChanged(ConnectionPhase.CONNECTED, msg.tvName)
                listener.onHelloAck(msg, currentHost.orEmpty(), currentPort)
                sendPing()
            }
            is RemoteMessage.Pong -> {
                val now = SystemClock.elapsedRealtime()
                val rtt = (now - msg.t).coerceAtLeast(0L)
                val offset = msg.serverTime - (msg.t + rtt / 2L)
                listener.onClockSynced(rtt, offset)
            }
            is RemoteMessage.ConfigPatch -> listener.onConfigPatchReceived(msg)
            is RemoteMessage.Track -> listener.onTrackReceived(msg)
            is RemoteMessage.Position -> listener.onPositionReceived(msg)
            is RemoteMessage.Command -> listener.onCommandReceived(msg)
            is RemoteMessage.MediaStatus -> listener.onMediaStatusReceived(msg)
            is RemoteMessage.VideoRequest -> listener.onVideoRequestReceived(msg)
            is RemoteMessage.TransferProgress -> listener.onTransferProgress(msg.sha256, msg.bytes, msg.total)
            is RemoteMessage.ErrorMsg -> {
                val errCode = RemoteErrorCode.entries.firstOrNull { it.name == msg.code } ?: RemoteErrorCode.UNKNOWN
                val displayMessage = if (errCode == RemoteErrorCode.WRONG_CODE && usedSavedTokenForAttempt) {
                    "Saved pairing expired — enter the 6-digit code on TV or scan QR"
                } else {
                    msg.message
                }
                if (errCode == RemoteErrorCode.WRONG_CODE && usedSavedTokenForAttempt) {
                    currentToken = null
                }
                listener.onError(errCode, displayMessage)
                if (errCode == RemoteErrorCode.WRONG_CODE || errCode == RemoteErrorCode.APPROVAL_DENIED || errCode == RemoteErrorCode.VERSION_MISMATCH) {
                    manualDisconnect = true
                    usedSavedTokenForAttempt = false
                    listener.onPhaseChanged(
                        if (errCode == RemoteErrorCode.WRONG_CODE) ConnectionPhase.PAIRING_REQUIRED else ConnectionPhase.DISCONNECTED,
                        currentTvName
                    )
                }
            }
            else -> Unit
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && webSocket != null) {
                delay(RemoteConstants.PING_INTERVAL_MS)
                val now = SystemClock.elapsedRealtime()
                if (now - lastPongElapsedMs > RemoteConstants.LINK_TIMEOUT_MS) {
                    Log.w(TAG, "TV link timed out; reconnecting")
                    val stale = webSocket
                    webSocket = null
                    runCatching { stale?.cancel() }
                    if (!manualDisconnect) scheduleReconnect()
                    return@launch
                }
                sendPing()
            }
        }
    }

    private fun sendPing() {
        val now = SystemClock.elapsedRealtime()
        activePingSentMs = now
        sendMessage(RemoteMessage.Ping(now))
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        val delayMs = RemoteConstants.RECONNECT_BACKOFF_MS[
            reconnectAttempt.coerceAtMost(RemoteConstants.RECONNECT_BACKOFF_MS.lastIndex)
        ]
        reconnectAttempt++
        listener.onPhaseChanged(
            if (reconnectAttempt >= RemoteConstants.RECONNECT_BACKOFF_MS.size) ConnectionPhase.OFFLINE
            else ConnectionPhase.RECONNECTING,
            currentTvName
        )
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!manualDisconnect) {
                openSocket(isReconnect = true)
            }
        }
    }

    // ---- HTTP Uploads (streaming & resumable) ----
    fun uploadArtwork(trackId: String, bitmap: Bitmap, onResult: (Boolean) -> Unit = {}) {
        val host = currentHost ?: run {
            onResult(false)
            return
        }
        val token = currentToken ?: run {
            onResult(false)
            return
        }
        activeArtworkUploadJob?.cancel()
        activeArtworkUploadJob = scope.launch {
            val jpeg = encodeArtworkJpeg(bitmap)
            if (jpeg == null || jpeg.size > RemoteConstants.MAX_ARTWORK_BYTES) {
                Log.w(TAG, "Artwork encode failed or exceeded limit (${jpeg?.size ?: 0} bytes) for $trackId")
                onResult(false)
                return@launch
            }
            val url = "http://$host:$currentPort/art/$trackId"
            var uploaded = false
            for (attempt in 0..1) {
                if (!isActive) return@launch
                val body = object : RequestBody() {
                    override fun contentType() = "image/jpeg".toMediaType()
                    override fun contentLength() = jpeg.size.toLong()
                    override fun writeTo(sink: BufferedSink) {
                        sink.write(jpeg)
                    }
                }
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .put(body)
                    .build()
                val ok = runCatching {
                    httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
                }.getOrDefault(false)
                if (ok) {
                    uploaded = true
                    break
                }
                if (attempt == 0) {
                    delay(350L)
                }
            }
            if (isActive) {
                onResult(uploaded)
            }
        }
    }

    fun uploadVideoFile(sha256: String, file: File) {
        activeVideoUploadJob?.cancel()
        activeVideoUploadJob = scope.launch {
            uploadStream(
                sha256 = sha256,
                totalSize = file.length(),
                isVideo = true,
                label = file.nameWithoutExtension
            ) { startByte ->
                val fis = FileInputStream(file)
                if (startByte > 0L) fis.skip(startByte)
                fis
            }
        }
    }

    fun uploadAudioUri(sha256: String, uri: Uri, totalSize: Long, title: String) {
        activeUploadJob?.cancel()
        activeUploadJob = scope.launch {
            uploadStream(
                sha256 = sha256,
                totalSize = totalSize,
                isVideo = false,
                label = title
            ) { startByte ->
                val stream = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Cannot open audio file")
                if (startByte > 0L) stream.skip(startByte)
                stream
            }
        }
    }

    private suspend fun uploadStream(
        sha256: String,
        totalSize: Long,
        isVideo: Boolean,
        label: String,
        openStream: (Long) -> java.io.InputStream
    ) {
        val host = currentHost ?: return
        val token = currentToken ?: return
        val kindParam = if (isVideo) "?kind=video" else "?kind=audio"
        val url = "http://$host:$currentPort/media/$sha256$kindParam"
        try {
            // Check TV cache state first for resume offset
            var startByte = 0L
            val headReq = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .head()
                .build()
            httpClient.newCall(headReq).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        listener.onTransferProgress(sha256, totalSize, totalSize)
                        return
                    }
                    206 -> {
                        startByte = resp.header("X-Media-Bytes")?.toLongOrNull() ?: 0L
                    }
                }
            }
            if (startByte >= totalSize && totalSize > 0L) {
                listener.onTransferProgress(sha256, totalSize, totalSize)
                return
            }

            val remaining = (totalSize - startByte).coerceAtLeast(0L)
            val endByte = (totalSize - 1L).coerceAtLeast(startByte)
            val body = object : RequestBody() {
                override fun contentType() = (if (isVideo) "video/mp4" else "application/octet-stream").toMediaType()
                override fun contentLength() = if (totalSize > 0L) remaining else -1L
                override fun writeTo(sink: BufferedSink) {
                    openStream(startByte).use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var sent = startByte
                        var lastUiMs = 0L
                        while (true) {
                            if (!scope.isActive) throw CancellationException("Transfer canceled")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            sent += read
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastUiMs >= 150L) {
                                lastUiMs = now
                                listener.onTransferProgress(sha256, sent, totalSize.coerceAtLeast(sent))
                            }
                        }
                    }
                }
            }

            val putBuilder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
            if (startByte > 0L && totalSize > 0L) {
                putBuilder.header("Content-Range", "bytes $startByte-$endByte/$totalSize")
            }
            httpClient.newCall(putBuilder.put(body).build()).execute().use { resp ->
                if (resp.code == 507) {
                    listener.onError(RemoteErrorCode.STORAGE_FULL, "TV storage cache is full")
                } else if (!resp.isSuccessful) {
                    listener.onError(RemoteErrorCode.UNKNOWN, "Upload failed (${resp.code}) for $label")
                } else {
                    listener.onTransferProgress(sha256, totalSize, totalSize)
                }
            }
        } catch (_: CancellationException) {
            Log.d(TAG, "Upload canceled for $sha256")
        } catch (e: Exception) {
            Log.w(TAG, "Upload error for $sha256: ${e.message}")
            listener.onError(RemoteErrorCode.TV_UNREACHABLE, "Transfer interrupted: ${e.message}")
        }
    }

    private fun encodeArtworkJpeg(bitmap: Bitmap): ByteArray? {
        return runCatching {
            val longest = max(bitmap.width, bitmap.height)
            var scaled = if (longest > RemoteConstants.MAX_ARTWORK_DIM_PX && longest > 0) {
                val ratio = RemoteConstants.MAX_ARTWORK_DIM_PX.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                    (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            var quality = 85
            var result: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                result = out.toByteArray()
                quality -= 10
            } while (result.size > RemoteConstants.TARGET_ARTWORK_BYTES && quality >= 25)
            // Fallback downscale if still over the transfer limit
            if (result.size > RemoteConstants.MAX_ARTWORK_BYTES && max(scaled.width, scaled.height) > 512) {
                val ratio = 512f / max(scaled.width, scaled.height).toFloat()
                scaled = Bitmap.createScaledBitmap(
                    scaled,
                    (scaled.width * ratio).roundToInt().coerceAtLeast(1),
                    (scaled.height * ratio).roundToInt().coerceAtLeast(1),
                    true
                )
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 60, out)
                result = out.toByteArray()
            }
            result
        }.getOrNull()
    }

    companion object {
        private const val TAG = "PhoneRemoteClient"
        private const val MAX_SPECTRUM_QUEUE_BYTES = 16_384L
    }
}
