package com.example.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.AudioAnalysisFrame
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class TvPairingIntegrationTest {

    private lateinit var context: Context
    private lateinit var tvStore: PairingStore
    private lateinit var mediaCache: RemoteMediaCache
    private lateinit var server: TvHostServer
    private var port: Int = 0
    private val approvalRequested = AtomicBoolean(false)
    private val tvId = "tv-uuid-test-1234"
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tvStore = PairingStore(context)
        tvStore.forgetAllPhones()
        tvStore.forgetRememberedTv()
        mediaCache = RemoteMediaCache(context, tvStore)
        approvalRequested.set(false)
        server = TvHostServer(
            pairingStore = tvStore,
            mediaCache = mediaCache,
            listener = object : TvHostServerListener {
                override fun onPhoneConnected(deviceName: String, deviceId: String) {}
                override fun onPhoneDisconnected() {}
                override fun onStateSnapshot(msg: RemoteMessage.StateSnapshot) {}
                override fun onConfigPatch(msg: RemoteMessage.ConfigPatch) {}
                override fun onTrackReceived(msg: RemoteMessage.Track) {}
                override fun onLyricsReceived(msg: RemoteMessage.Lyrics) {}
                override fun onPositionReceived(msg: RemoteMessage.Position) {}
                override fun onCommandReceived(msg: RemoteMessage.Command) {}
                override fun onQueueReceived(msg: RemoteMessage.Queue) {}
                override fun onVideoLibraryReceived(msg: RemoteMessage.VideoLibrary) {}
                override fun onSpectrumFrame(frame: AudioAnalysisFrame) {}
                override fun onMediaReady(sha256: String, isVideo: Boolean) {}
                override fun onArtworkReady(trackId: String, filePath: String) {}
                override fun onTransferProgress(sha256: String, bytes: Long, total: Long) {}
                override fun onApprovalRequested(request: PendingApprovalRequest) {
                    approvalRequested.set(true)
                }
                override fun onApprovalResolved() {}
                override fun onError(code: RemoteErrorCode, message: String) {}
            },
            tvIdProvider = { tvId }
        )
        port = server.start(18765)
        assertTrue("TV server failed to start", server.isRunning)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    @Test
    fun noCode_secondPhoneTakeover_andSamePhoneReconnect_succeedWithoutApprovalPrompt() {
        val code = tvStore.getOrGeneratePairingCode()

        // 1) Connecting with NO code and NO token succeeds immediately and issues a session token
        val (ws1, ack1) = sendHelloAndKeepOpen(
            RemoteMessage.Hello("Phone A", "1.0", code = null, token = null, deviceId = "phone-a")
        )
        assertTrue("Expected HelloAck without code, got $ack1", ack1 is RemoteMessage.HelloAck)
        val firstAck = ack1 as RemoteMessage.HelloAck
        val issuedToken = firstAck.token
        assertNotNull("Expected issued session token", issuedToken)
        assertEquals(tvId, firstAck.tvId)
        assertFalse("First connection must not request TV approval", approvalRequested.get())

        // 2) Same phone reconnects with saved token WHILE ws1 is STILL OPEN — must NOT trigger approval prompt
        val (ws2, ack2) = sendHelloAndKeepOpen(
            RemoteMessage.Hello("Phone A", "1.0", token = issuedToken, deviceId = "phone-a")
        )
        assertTrue("Expected HelloAck on same-phone reconnect, got $ack2", ack2 is RemoteMessage.HelloAck)
        assertFalse("Same-phone reconnect must not request TV approval", approvalRequested.get())
        assertEquals(tvId, (ack2 as RemoteMessage.HelloAck).tvId)

        // 3) A different second phone connects with NO code and NO token — replaces immediately without approval
        val (ws3, ack3) = sendHelloAndKeepOpen(
            RemoteMessage.Hello("Phone B", "1.0", code = null, token = null, deviceId = "phone-b")
        )
        assertTrue("Expected HelloAck for second phone without code, got $ack3", ack3 is RemoteMessage.HelloAck)
        assertNotNull("Expected issued token for second phone", (ack3 as RemoteMessage.HelloAck).token)
        assertFalse("Second phone must connect without TV approval confirmation", approvalRequested.get())

        // 4) QR round-trip payload still decodes and connects cleanly
        val qrUri = TvQrCodec.encode(tvId, "Living Room TV", "127.0.0.1", port, code)
        val payload = TvQrCodec.decode(qrUri)
        assertNotNull(payload)
        val (ws4, ack4) = sendHelloAndKeepOpen(
            RemoteMessage.Hello("Phone C", "1.0", code = payload!!.pairingCode, deviceId = "phone-c")
        )
        assertTrue("Expected HelloAck from QR pairing, got $ack4", ack4 is RemoteMessage.HelloAck)
        assertFalse("QR connection must not request TV approval", approvalRequested.get())

        ws1.close(1000, "done")
        ws2.close(1000, "done")
        ws3.close(1000, "done")
        ws4.close(1000, "done")
    }

    @Test
    fun phoneRemoteClient_connectsWithoutCode_savesToken_andRefreshesExpiredToken() {
        val connectedLatch = CountDownLatch(1)
        val tokenReconnectLatch = CountDownLatch(1)
        val expiredRefreshLatch = CountDownLatch(1)
        val lastPhase = AtomicReference<ConnectionPhase?>(null)
        var ackCount = 0

        val phoneClient = PhoneRemoteClient(
            context = context,
            pairingStore = tvStore,
            appVersion = "1.0",
            listener = object : PhoneRemoteClientListener {
                override fun onPhaseChanged(phase: ConnectionPhase, tvName: String?) {
                    lastPhase.set(phase)
                }
                override fun onHelloAck(ack: RemoteMessage.HelloAck, host: String, port: Int) {
                    ackCount++
                    when (ackCount) {
                        1 -> connectedLatch.countDown()
                        2 -> tokenReconnectLatch.countDown()
                        else -> expiredRefreshLatch.countDown()
                    }
                }
                override fun onConfigPatchReceived(msg: RemoteMessage.ConfigPatch) {}
                override fun onTrackReceived(msg: RemoteMessage.Track) {}
                override fun onPositionReceived(msg: RemoteMessage.Position) {}
                override fun onCommandReceived(msg: RemoteMessage.Command) {}
                override fun onMediaStatusReceived(msg: RemoteMessage.MediaStatus) {}
                override fun onVideoRequestReceived(msg: RemoteMessage.VideoRequest) {}
                override fun onTransferProgress(sha256: String, bytes: Long, total: Long) {}
                override fun onClockSynced(rttMs: Long, offsetMs: Long) {}
                override fun onError(code: RemoteErrorCode, message: String) {}
            }
        )

        // Connect directly with NO code and NO token
        phoneClient.connect(
            host = "127.0.0.1",
            port = port,
            tvId = "127.0.0.1:$port",
            tvName = "Test TV",
            pairingCode = null,
            token = null
        )
        assertTrue("Initial code-less connect timed out", connectedLatch.await(8, TimeUnit.SECONDS))
        val savedAfterPair = tvStore.getRememberedTv()
        assertNotNull(savedAfterPair)
        assertEquals("Should learn persistent tvId from HelloAck", tvId, savedAfterPair!!.id)
        tvStore.updateRememberedWifiFingerprint("v1|s=192.168.1.0/24|g=192.168.1.1|d=1.1.1.1")

        // Reconnect using saved token and verify remembered TV & wifiFingerprint stay updated
        phoneClient.disconnect(clearReconnect = true)
        phoneClient.connect(
            host = "127.0.0.1",
            port = port,
            tvId = savedAfterPair.id,
            tvName = "Test TV",
            token = savedAfterPair.token
        )
        assertTrue("Token reconnect timed out", tokenReconnectLatch.await(8, TimeUnit.SECONDS))
        val savedAfterReconnect = tvStore.getRememberedTv()
        assertNotNull(savedAfterReconnect)
        assertEquals(savedAfterPair.token, savedAfterReconnect!!.token)
        assertEquals("v1|s=192.168.1.0/24|g=192.168.1.1|d=1.1.1.1", savedAfterReconnect.wifiFingerprint)

        // Forgotten/invalid token should seamlessly reconnect and issue a fresh token
        phoneClient.disconnect(clearReconnect = true)
        phoneClient.connect(
            host = "127.0.0.1",
            port = port,
            tvId = tvId,
            tvName = "Test TV",
            token = "expired-invalid-token"
        )
        assertTrue("Expired token did not auto-refresh cleanly", expiredRefreshLatch.await(8, TimeUnit.SECONDS))
        assertEquals(ConnectionPhase.CONNECTED, lastPhase.get())
        val refreshed = tvStore.getRememberedTv()
        assertNotNull(refreshed)
        assertTrue("Expected fresh token after expired token reconnect", refreshed!!.token != "expired-invalid-token")
        phoneClient.disconnect(clearReconnect = true)
    }

    @Test
    fun autoConnectEligibility_matchesPersistentIdAcrossDhcpAndDnsChanges() {
        val homeFp = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("192.168.1.0/24"),
            gateways = listOf("192.168.1.1"),
            dnsServers = listOf("192.168.1.1")
        )
        val rotatedDnsFp = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("192.168.1.0/24"),
            gateways = listOf("192.168.1.1"),
            dnsServers = listOf("8.8.8.8")
        )
        val otherWifiFp = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("10.0.0.0/24"),
            gateways = listOf("10.0.0.1"),
            dnsServers = listOf("10.0.0.1")
        )

        val rememberedUuid = RememberedTv(
            id = "tv-uuid-999",
            name = "Living Room TV",
            host = "192.168.1.20",
            port = 8765,
            token = "tok",
            autoConnect = true,
            wifiFingerprint = homeFp
        )
        val sameTvNewIp = DiscoveredTv(
            id = "tv-uuid-999",
            name = "Living Room TV",
            host = "192.168.1.99",
            port = 8765
        )
        assertTrue(TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(rememberedUuid, sameTvNewIp, rotatedDnsFp))
        assertTrue(TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(rememberedUuid, sameTvNewIp, null))

        // Legacy endpoint-only saved TV requires matching Wi-Fi fingerprint
        val legacyRemembered = RememberedTv(
            id = "192.168.1.20:8765",
            name = "Legacy TV",
            host = "192.168.1.20",
            port = 8765,
            token = "tok",
            autoConnect = true,
            wifiFingerprint = homeFp
        )
        val sameEndpoint = DiscoveredTv(
            id = "192.168.1.20:8765",
            name = "Legacy TV",
            host = "192.168.1.20",
            port = 8765
        )
        assertTrue(TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(legacyRemembered, sameEndpoint, homeFp))
        assertFalse(TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(legacyRemembered, sameEndpoint, otherWifiFp))
    }

    private fun sendHelloAndAwaitFirst(hello: RemoteMessage.Hello): RemoteMessage {
        val (ws, msg) = sendHelloAndKeepOpen(hello)
        ws.close(1000, "done")
        return msg
    }

    private fun sendHelloAndKeepOpen(hello: RemoteMessage.Hello): Pair<WebSocket, RemoteMessage> {
        val latch = CountDownLatch(1)
        val received = AtomicReference<RemoteMessage?>()
        val req = Request.Builder().url("ws://127.0.0.1:$port/ws").build()
        val ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(RemoteProtocol.encode(hello))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val decoded = RemoteProtocol.decode(text)
                if (decoded is DecodeResult.Ok && received.compareAndSet(null, decoded.message)) {
                    latch.countDown()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                latch.countDown()
            }
        })
        assertTrue("Timed out waiting for TV response", latch.await(8, TimeUnit.SECONDS))
        val msg = received.get()
        assertNotNull("Did not receive any message from TV", msg)
        return ws to msg!!
    }
}
