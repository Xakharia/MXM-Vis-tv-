package com.example.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Dual-layer local Wi-Fi discovery so phone & TV find each other effortlessly
 * on home routers (with or without internet) AND phone hotspots:
 *  1) Android NSD / mDNS (`_mxmviz._tcp.`)
 *  2) Lightweight UDP LAN broadcast beacon on port 8766
 */
class RemoteDiscovery(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdManager: NsdManager? = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var beaconBroadcastJob: Job? = null
    private var beaconListenJob: Job? = null
    private var pruneJob: Job? = null

    private val discoveredMap = LinkedHashMap<String, DiscoveredTv>()
    private val _discoveredTvs = MutableStateFlow<List<DiscoveredTv>>(emptyList())
    val discoveredTvs: StateFlow<List<DiscoveredTv>> = _discoveredTvs.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    // ---- TV Host Advertising ----
    fun startAdvertising(tvId: String, tvName: String, port: Int) {
        stopAdvertising()
        acquireMulticastLock()

        val serviceName = "${RemoteConstants.NSD_SERVICE_PREFIX} ($tvName)"
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = RemoteConstants.NSD_SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.d(TAG, "NSD registered: ${serviceInfo.serviceName}")
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            nsdManager?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }

        // UDP beacon every 2s so phone hotspots / routers blocking mDNS still find the TV instantly
        beaconBroadcastJob = scope.launch {
            val payload = JSONObject().apply {
                put("v", RemoteConstants.PROTOCOL_VERSION)
                put("id", tvId)
                put("name", tvName)
                put("port", port)
            }.toString().toByteArray(Charsets.UTF_8)

            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (isActive) {
                    val targets = resolveBroadcastAddresses()
                    for (addr in targets) {
                        runCatching {
                            val packet = DatagramPacket(payload, payload.size, addr, RemoteConstants.LAN_BEACON_PORT)
                            socket.send(packet)
                        }
                    }
                    delay(2_000L)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Beacon broadcast stopped: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }
    }

    fun stopAdvertising() {
        beaconBroadcastJob?.cancel()
        beaconBroadcastJob = null
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
        releaseMulticastLock()
    }

    // ---- Phone Controller Discovery ----
    fun startScanning() {
        if (_isScanning.value) return
        _isScanning.value = true
        acquireMulticastLock()

        // 1) NSD browser
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_mxmviz")) return
                resolveNsdService(service)
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                val targetName = extractTvName(service.serviceName)
                synchronized(discoveredMap) {
                    discoveredMap.entries.removeAll { it.value.name == targetName && it.value.source == "NSD" }
                    _discoveredTvs.value = discoveredMap.values.toList()
                }
            }
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "NSD start discovery failed: $errorCode")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            nsdManager?.discoverServices(
                RemoteConstants.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        }

        // 2) UDP LAN beacon listener
        beaconListenJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(java.net.InetSocketAddress(RemoteConstants.LAN_BEACON_PORT))
                    soTimeout = 1500
                }
                val buf = ByteArray(1024)
                while (isActive) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val received = runCatching {
                        socket.receive(pkt)
                        true
                    }.getOrDefault(false)
                    if (!received) continue
                    val jsonStr = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: continue
                    if (obj.optInt("v", 0) != RemoteConstants.PROTOCOL_VERSION) continue
                    val host = pkt.address?.hostAddress ?: continue
                    val port = obj.optInt("port", RemoteConstants.DEFAULT_PORT)
                    val id = obj.optString("id", host).ifBlank { host }
                    val name = obj.optString("name", "MXM Vis TV").ifBlank { "MXM Vis TV" }
                    upsertDiscovered(
                        DiscoveredTv(
                            id = id,
                            name = name,
                            host = host,
                            port = port,
                            source = "Wi-Fi",
                            lastSeenMs = SystemClock.elapsedRealtime()
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Beacon listen stopped: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }

        // Periodically drop stale entries not seen in 10 seconds
        pruneJob = scope.launch {
            while (isActive) {
                delay(4_000L)
                val now = SystemClock.elapsedRealtime()
                synchronized(discoveredMap) {
                    val changed = discoveredMap.entries.removeAll { now - it.value.lastSeenMs > 10_000L }
                    if (changed) {
                        _discoveredTvs.value = discoveredMap.values.toList()
                    }
                }
            }
        }
    }

    fun stopScanning() {
        _isScanning.value = false
        beaconListenJob?.cancel()
        beaconListenJob = null
        pruneJob?.cancel()
        pruneJob = null
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        releaseMulticastLock()
    }

    @Suppress("DEPRECATION")
    private fun resolveNsdService(service: NsdServiceInfo) {
        runCatching {
            nsdManager?.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress ?: return
                        val port = serviceInfo.port.takeIf { it > 0 } ?: RemoteConstants.DEFAULT_PORT
                        val name = extractTvName(serviceInfo.serviceName)
                        upsertDiscovered(
                            DiscoveredTv(
                                id = "${host}:${port}",
                                name = name,
                                host = host,
                                port = port,
                                source = "NSD",
                                lastSeenMs = SystemClock.elapsedRealtime()
                            )
                        )
                    }
                }
            )
        }
    }

    private fun upsertDiscovered(tv: DiscoveredTv) {
        synchronized(discoveredMap) {
            // Merge by endpoint so NSD + UDP beacon show as a single clean entry,
            // while preserving the persistent UUID id from the UDP beacon.
            val existing = discoveredMap[tv.endpointKey]
            val merged = if (existing != null && tv.id == tv.endpointKey && existing.id != existing.endpointKey) {
                tv.copy(
                    id = existing.id,
                    name = tv.name.ifBlank { existing.name },
                    source = existing.source
                )
            } else {
                tv
            }
            discoveredMap[tv.endpointKey] = merged
            _discoveredTvs.value = discoveredMap.values.toList()
        }
    }

    private fun extractTvName(serviceName: String): String {
        val raw = serviceName.trim()
        val match = Regex("""MXM Vis TV\s*\((.+)\)""").find(raw)
        return match?.groupValues?.getOrNull(1)?.trim().takeUnless { it.isNullOrBlank() } ?: raw
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("mxm_vis_mdns")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }

    companion object {
        private const val TAG = "RemoteDiscovery"

        fun getLocalIpv4Address(): String {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "0.0.0.0"
                val candidates = mutableListOf<String>()
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (addr in intf.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                                return ip
                            }
                            candidates.add(ip)
                        }
                    }
                }
                candidates.firstOrNull() ?: "0.0.0.0"
            }.getOrDefault("0.0.0.0")
        }

        private fun resolveBroadcastAddresses(): List<InetAddress> {
            val out = LinkedHashSet<InetAddress>()
            runCatching { out.add(InetAddress.getByName("255.255.255.255")) }
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (ia in intf.interfaceAddresses) {
                        ia.broadcast?.let { out.add(it) }
                    }
                }
            }
            return out.toList()
        }
    }
}
