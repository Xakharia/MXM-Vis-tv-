package com.example.remote

import android.os.SystemClock
import android.util.Log
import com.example.model.AudioAnalysisFrame
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.head
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.readAvailable
import io.ktor.websocket.CloseReason
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

interface TvHostServerListener {
    fun onPhoneConnected(deviceName: String, deviceId: String)
    fun onPhoneDisconnected()
    fun onStateSnapshot(msg: RemoteMessage.StateSnapshot)
    fun onConfigPatch(msg: RemoteMessage.ConfigPatch)
    fun onTrackReceived(msg: RemoteMessage.Track)
    fun onLyricsReceived(msg: RemoteMessage.Lyrics)
    fun onPositionReceived(msg: RemoteMessage.Position)
    fun onCommandReceived(msg: RemoteMessage.Command)
    fun onQueueReceived(msg: RemoteMessage.Queue)
    fun onVideoLibraryReceived(msg: RemoteMessage.VideoLibrary)
    fun onSpectrumFrame(frame: AudioAnalysisFrame)
    fun onMediaReady(sha256: String, isVideo: Boolean)
    fun onArtworkReady(trackId: String, filePath: String)
    fun onTransferProgress(sha256: String, bytes: Long, total: Long)
    fun onApprovalRequested(request: PendingApprovalRequest)
    fun onApprovalResolved()
    fun onError(code: RemoteErrorCode, message: String)
}

/**
 * Local Ktor CIO + WebSockets server running on the Android TV host.
 *
 * Endpoints:
 *  - `WS /ws` (control, sync, lyrics, queue, video library, binary spectrum stream)
 *  - `HEAD /media/{sha256}` (cache state + partial length)
 *  - `PUT /media/{sha256}` (streaming resumable upload with `Content-Range`)
 *  - `PUT /art/{trackId}` (artwork JPEG upload capped at 500 KB)
 */
class TvHostServer(
    private val pairingStore: PairingStore,
    private val mediaCache: RemoteMediaCache,
    private val listener: TvHostServerListener,
    private val maxFpsProvider: () -> Int = { 60 },
    private val tvProfileProvider: () -> TvPerformanceProfile = { TvPerformanceProfile.NORMAL },
    private val tvDiagnosticsProvider: () -> String = { "" },
    private val pcmStreamPortProvider: () -> Int = { 0 },
    private val tvIdProvider: () -> String = { "" }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: EmbeddedServer<*, *>? = null
    private val activeSession = AtomicReference<DefaultWebSocketSession?>(null)
    private val activePhoneId = AtomicReference<String?>(null)
    private val activePhoneToken = AtomicReference<String?>(null)
    private val pendingApprovals = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    @Volatile var boundPort: Int = RemoteConstants.DEFAULT_PORT
        private set
    @Volatile var isRunning: Boolean = false
        private set

    fun start(preferredPort: Int = RemoteConstants.DEFAULT_PORT): Int {
        if (isRunning) return boundPort
        val port = findFreePort(preferredPort)
        boundPort = port
        val engine = embeddedServer(CIO, host = "0.0.0.0", port = port) {
            install(WebSockets) {
                maxFrameSize = 512L * 1024L
            }
            routing {
                webSocket("/ws") {
                    handleWebSocketClient(this)
                }
                head("/media/{sha256}") {
                    val token = extractToken(call.request.header(HttpHeaders.Authorization), call.request.queryParameters["token"])
                    if (!pairingStore.isValidToken(token)) {
                        call.respond(HttpStatusCode.Unauthorized)
                        return@head
                    }
                    val sha = call.parameters["sha256"].orEmpty()
                    val (state, bytes) = mediaCache.statusOf(sha)
                    call.response.header("X-Media-State", state.wireName)
                    call.response.header("X-Media-Bytes", bytes.toString())
                    when (state) {
                        MediaCacheState.READY -> call.respond(HttpStatusCode.OK)
                        MediaCacheState.PARTIAL -> call.respond(HttpStatusCode.PartialContent)
                        MediaCacheState.MISSING -> call.respond(HttpStatusCode.NotFound)
                    }
                }
                put("/media/{sha256}") {
                    val token = extractToken(call.request.header(HttpHeaders.Authorization), call.request.queryParameters["token"])
                    if (!pairingStore.isValidToken(token)) {
                        call.respond(HttpStatusCode.Unauthorized, "Unauthorized")
                        return@put
                    }
                    val sha = call.parameters["sha256"].orEmpty().lowercase()
                    val isVideo = call.request.queryParameters["kind"] == "video"
                    val contentRange = call.request.header(HttpHeaders.ContentRange)
                    val contentLen = call.request.header(HttpHeaders.ContentLength)?.toLongOrNull() ?: 0L
                    val (startByte, totalBytes) = parseContentRange(contentRange, contentLen)

                    val needed = (totalBytes - startByte).coerceAtLeast(contentLen)
                    if (!mediaCache.ensureSpace(needed)) {
                        sendMessage(RemoteMessage.ErrorMsg(RemoteErrorCode.STORAGE_FULL.name, "TV storage cache is full"))
                        listener.onError(RemoteErrorCode.STORAGE_FULL, "TV storage cache is full")
                        call.respond(HttpStatusCode.InsufficientStorage, "STORAGE_FULL")
                        return@put
                    }

                    val part = mediaCache.partialFile(sha)
                    var written = startByte
                    var lastProgressMs = 0L
                    try {
                        val channel = call.receiveChannel()
                        RandomAccessFile(part, "rw").use { raf ->
                            raf.seek(startByte)
                            val buffer = ByteArray(16 * 1024)
                            while (!channel.isClosedForRead) {
                                val read = channel.readAvailable(buffer, 0, buffer.size)
                                if (read <= 0) break
                                raf.write(buffer, 0, read)
                                written += read
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastProgressMs >= 150L) {
                                    lastProgressMs = now
                                    val expected = totalBytes.coerceAtLeast(written)
                                    sendMessage(RemoteMessage.TransferProgress(sha, written, expected))
                                    listener.onTransferProgress(sha, written, expected)
                                }
                            }
                        }
                        val expectedTotal = if (totalBytes > 0L) totalBytes else written
                        if (written >= expectedTotal) {
                            val actualSha = RemoteMediaCache.sha256OfFile(part)
                            if (sha.length == 64 && !actualSha.equals(sha, ignoreCase = true)) {
                                part.delete()
                                call.respond(HttpStatusCode.BadRequest, "SHA256_MISMATCH")
                                return@put
                            }
                            mediaCache.finalizeUpload(sha, isVideo = isVideo)
                            sendMessage(RemoteMessage.MediaStatus(sha, MediaCacheState.READY, written))
                            sendMessage(RemoteMessage.TransferProgress(sha, written, expectedTotal))
                            listener.onTransferProgress(sha, written, expectedTotal)
                            listener.onMediaReady(sha, isVideo)
                            call.respond(HttpStatusCode.OK, "READY")
                        } else {
                            sendMessage(RemoteMessage.MediaStatus(sha, MediaCacheState.PARTIAL, written))
                            call.respond(HttpStatusCode.PartialContent, "PARTIAL:$written")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Media upload failed: ${e.message}")
                        sendMessage(RemoteMessage.MediaStatus(sha, MediaCacheState.PARTIAL, part.length()))
                        call.respond(HttpStatusCode.InternalServerError, e.message ?: "Upload failed")
                    }
                }
                put("/art/{trackId}") {
                    val token = extractToken(call.request.header(HttpHeaders.Authorization), call.request.queryParameters["token"])
                    if (!pairingStore.isValidToken(token)) {
                        call.respond(HttpStatusCode.Unauthorized, "Unauthorized")
                        return@put
                    }
                    val trackId = call.parameters["trackId"].orEmpty()
                    val len = call.request.header(HttpHeaders.ContentLength)?.toIntOrNull() ?: 0
                    if (len > RemoteConstants.MAX_ARTWORK_BYTES) {
                        call.respond(HttpStatusCode.PayloadTooLarge, "Artwork exceeds 500 KB")
                        return@put
                    }
                    val channel = call.receiveChannel()
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    while (!channel.isClosedForRead) {
                        val r = channel.readAvailable(buf, 0, buf.size)
                        if (r <= 0) break
                        if (out.size() + r > RemoteConstants.MAX_ARTWORK_BYTES) {
                            call.respond(HttpStatusCode.PayloadTooLarge, "Artwork exceeds 500 KB")
                            return@put
                        }
                        out.write(buf, 0, r)
                    }
                    val file = mediaCache.putArtwork(trackId, out.toByteArray())
                    if (file != null) {
                        listener.onArtworkReady(trackId, file.absolutePath)
                        call.respond(HttpStatusCode.OK, "OK")
                    } else {
                        call.respond(HttpStatusCode.BadRequest, "Invalid artwork")
                    }
                }
            }
        }
        server = engine
        try {
            engine.start(wait = false)
            isRunning = true
            Log.i(TAG, "TV Host Server started on port $port")
        } catch (t: Throwable) {
            isRunning = false
            server = null
            Log.e(TAG, "Failed to start TV Host Server on port $port", t)
            listener.onError(RemoteErrorCode.TV_UNREACHABLE, "TV server failed to start: ${t.message ?: t::class.simpleName}")
        }
        return port
    }

    fun stop() {
        isRunning = false
        pendingApprovals.values.forEach { it.complete(false) }
        pendingApprovals.clear()
        val old = activeSession.getAndSet(null)
        activePhoneId.set(null)
        activePhoneToken.set(null)
        scope.launch {
            runCatching { old?.close(CloseReason(CloseReason.Codes.GOING_AWAY, "TV host stopped")) }
        }
        runCatching { server?.stop(200, 500) }
        server = null
    }

    fun resolveApproval(requestId: String, allow: Boolean) {
        pendingApprovals.remove(requestId)?.complete(allow)
        listener.onApprovalResolved()
    }

    fun disconnectActivePhone() {
        val old = activeSession.getAndSet(null)
        activePhoneId.set(null)
        activePhoneToken.set(null)
        scope.launch {
            runCatching { old?.close(CloseReason(CloseReason.Codes.NORMAL, "Forgotten by TV")) }
        }
        listener.onPhoneDisconnected()
    }

    fun sendMessage(msg: RemoteMessage) {
        val session = activeSession.get() ?: return
        val json = RemoteProtocol.encode(msg)
        scope.launch {
            runCatching { session.send(Frame.Text(json)) }
        }
    }

    private suspend fun handleWebSocketClient(session: DefaultWebSocketSession) {
        var authenticated = false
        var phoneName = "Phone"
        var phoneId = ""
        try {
            for (frame in session.incoming) {
                when (frame) {
                    is Frame.Binary -> {
                        if (!authenticated) continue
                        SpectrumStreamCodec.decode(frame.readBytes())?.let(listener::onSpectrumFrame)
                    }
                    is Frame.Text -> {
                        val rawText = frame.readText()
                        if (rawText.toByteArray(Charsets.UTF_8).size > RemoteConstants.MAX_LYRICS_BYTES + 16_384) {
                            session.send(Frame.Text(RemoteProtocol.encode(
                                RemoteMessage.ErrorMsg(RemoteErrorCode.OVERSIZED_PAYLOAD.name, "Payload exceeds limit")
                            )))
                            continue
                        }
                        when (val decoded = RemoteProtocol.decode(rawText)) {
                            is DecodeResult.VersionMismatch -> {
                                session.send(Frame.Text(RemoteProtocol.encode(
                                    RemoteMessage.ErrorMsg(
                                        RemoteErrorCode.VERSION_MISMATCH.name,
                                        "Update the app on the phone or on the TV"
                                    )
                                )))
                                session.close(CloseReason(CloseReason.Codes.PROTOCOL_ERROR, "Version mismatch"))
                                return
                            }
                            is DecodeResult.Invalid -> {
                                Log.w(TAG, "Ignoring invalid message: ${decoded.reason}")
                            }
                            is DecodeResult.Ok -> {
                                val msg = decoded.message
                                if (!authenticated) {
                                    if (msg !is RemoteMessage.Hello) {
                                        session.send(Frame.Text(RemoteProtocol.encode(
                                            RemoteMessage.ErrorMsg(RemoteErrorCode.UNAUTHORIZED.name, "Expected hello")
                                        )))
                                        session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized"))
                                        return
                                    }
                                    val expectedCode = pairingStore.getOrGeneratePairingCode()
                                    val tokenValid = pairingStore.isValidToken(msg.token)
                                    val codeValid = !msg.code.isNullOrBlank() && msg.code.trim() == expectedCode
                                    if (!tokenValid && !codeValid) {
                                        session.send(Frame.Text(RemoteProtocol.encode(
                                            RemoteMessage.ErrorMsg(RemoteErrorCode.WRONG_CODE.name, "Wrong pairing code")
                                        )))
                                        session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Wrong code"))
                                        return
                                    }

                                    // If another phone is currently connected, ask the TV user to approve.
                                    // Same-phone reconnects (matching deviceId or valid active token) replace stale sockets immediately.
                                    val incomingId = msg.deviceId.ifBlank { msg.deviceName }
                                    val existing = activeSession.get()
                                    val isSamePhone = (!msg.deviceId.isBlank() && msg.deviceId == activePhoneId.get()) ||
                                        (tokenValid && !msg.token.isNullOrBlank() && msg.token == activePhoneToken.get())
                                    var closeReason: String? = null
                                    if (existing != null && existing !== session) {
                                        if (isSamePhone) {
                                            Log.i(TAG, "Replacing stale session for same phone: $incomingId")
                                            closeReason = "Reconnected"
                                        } else {
                                            val reqId = UUID.randomUUID().toString()
                                            val deferred = CompletableDeferred<Boolean>()
                                            pendingApprovals[reqId] = deferred
                                            listener.onApprovalRequested(PendingApprovalRequest(reqId, msg.deviceName))
                                            val approved = withTimeoutOrNull(30_000L) { deferred.await() } ?: false
                                            pendingApprovals.remove(reqId)
                                            listener.onApprovalResolved()
                                            if (!approved) {
                                                session.send(Frame.Text(RemoteProtocol.encode(
                                                    RemoteMessage.ErrorMsg(RemoteErrorCode.APPROVAL_DENIED.name, "Connection denied on TV")
                                                )))
                                                session.close(CloseReason(CloseReason.Codes.NORMAL, "Denied"))
                                                return
                                            }
                                            closeReason = "Replaced by new phone"
                                        }
                                    }

                                    val issuedToken = if (!tokenValid) pairingStore.issueNewToken() else null
                                    val sessionToken = issuedToken ?: msg.token
                                    activeSession.set(session)
                                    activePhoneId.set(msg.deviceId.takeIf { it.isNotBlank() })
                                    activePhoneToken.set(sessionToken)
                                    authenticated = true
                                    phoneName = msg.deviceName
                                    phoneId = incomingId
                                    if (existing != null && existing !== session && closeReason != null) {
                                        val reasonToClose = closeReason
                                        scope.launch {
                                            runCatching { existing.close(CloseReason(CloseReason.Codes.NORMAL, reasonToClose)) }
                                        }
                                    }

                                    val ack = RemoteMessage.HelloAck(
                                        tvName = pairingStore.getTvDisplayName(),
                                        token = issuedToken,
                                        maxFps = maxFpsProvider(),
                                        freeStorageMb = mediaCache.freeStorageMb(),
                                        cachedMediaHashes = mediaCache.listReadyHashes(),
                                        tvProfile = tvProfileProvider().name,
                                        tvDiagnosticsSummary = tvDiagnosticsProvider(),
                                        pcmStreamPort = pcmStreamPortProvider(),
                                        tvId = tvIdProvider()
                                    )
                                    session.send(Frame.Text(RemoteProtocol.encode(ack)))
                                    listener.onPhoneConnected(phoneName, phoneId)
                                } else {
                                    handleAuthenticatedMessage(session, msg)
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "WebSocket client closed: ${t.message}")
            if (!authenticated && t !is java.io.EOFException && t !is kotlinx.coroutines.CancellationException) {
                listener.onError(RemoteErrorCode.UNKNOWN, "Pairing connection error: ${t.message ?: t::class.simpleName}")
            }
        } finally {
            if (activeSession.compareAndSet(session, null)) {
                activePhoneId.set(null)
                activePhoneToken.set(null)
                listener.onPhoneDisconnected()
            }
        }
    }

    private suspend fun handleAuthenticatedMessage(
        session: DefaultWebSocketSession,
        msg: RemoteMessage
    ) {
        when (msg) {
            is RemoteMessage.Ping -> {
                session.send(Frame.Text(RemoteProtocol.encode(
                    RemoteMessage.Pong(t = msg.t, serverTime = SystemClock.elapsedRealtime())
                )))
            }
            is RemoteMessage.StateSnapshot -> listener.onStateSnapshot(msg)
            is RemoteMessage.ConfigPatch -> listener.onConfigPatch(msg)
            is RemoteMessage.Track -> listener.onTrackReceived(msg)
            is RemoteMessage.Lyrics -> listener.onLyricsReceived(msg)
            is RemoteMessage.Position -> listener.onPositionReceived(msg)
            is RemoteMessage.Command -> listener.onCommandReceived(msg)
            is RemoteMessage.Queue -> {
                listener.onQueueReceived(msg)
                // Reply with cache status for every queued item so phone knows what to upload
                for (item in msg.items) {
                    val (state, bytes) = mediaCache.statusOf(item.sha256)
                    session.send(Frame.Text(RemoteProtocol.encode(
                        RemoteMessage.MediaStatus(item.sha256, state, bytes)
                    )))
                }
            }
            is RemoteMessage.VideoLibrary -> listener.onVideoLibraryReceived(msg)
            is RemoteMessage.ErrorMsg -> {
                val code = RemoteErrorCode.entries.firstOrNull { it.name == msg.code } ?: RemoteErrorCode.UNKNOWN
                listener.onError(code, msg.message)
            }
            else -> Unit
        }
    }

    private fun extractToken(authHeader: String?, queryToken: String?): String? {
        if (!queryToken.isNullOrBlank()) return queryToken
        if (authHeader != null && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return authHeader.substring(7).trim()
        }
        return null
    }

    private fun parseContentRange(header: String?, contentLength: Long): Pair<Long, Long> {
        if (header.isNullOrBlank()) return 0L to contentLength
        // Format: bytes start-end/total
        val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE).find(header)
            ?: return 0L to contentLength
        val start = match.groupValues[1].toLongOrNull() ?: 0L
        val total = match.groupValues[3].toLongOrNull() ?: (start + contentLength)
        return start to total
    }

    private fun findFreePort(preferred: Int): Int {
        for (port in preferred..(preferred + 20)) {
            val free = runCatching {
                ServerSocket(port).use { true }
            }.getOrDefault(false)
            if (free) return port
        }
        return runCatching { ServerSocket(0).use { it.localPort } }.getOrDefault(preferred)
    }

    companion object {
        private const val TAG = "TvHostServer"
    }
}
