package com.example.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address

/**
 * Computes a permission-free fingerprint of the active Wi-Fi network using
 * IPv4 subnet prefix, default gateway, and DNS server addresses so the phone
 * recognizes a previously paired TV's Wi-Fi without requesting Location permission.
 */
object TvWifiFingerprint {

    fun current(context: Context): String? = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null

        val linkProps = cm.getLinkProperties(network) ?: return null
        val subnets = linkProps.linkAddresses
            .mapNotNull { la ->
                val addr = la.address
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    ipv4NetworkPrefix(addr.address, la.prefixLength)
                } else {
                    null
                }
            }
            .sorted()

        val gateways = linkProps.routes
            .filter { it.isDefaultRoute }
            .mapNotNull { route ->
                val gw = route.gateway
                if (gw is Inet4Address && !gw.isAnyLocalAddress && !gw.isLoopbackAddress) {
                    gw.hostAddress
                } else {
                    null
                }
            }
            .distinct()
            .sorted()

        val dns = linkProps.dnsServers
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .distinct()
            .sorted()

        if (subnets.isEmpty() && gateways.isEmpty()) return null
        buildFingerprint(subnets, gateways, dns)
    }.getOrNull()

    internal fun buildFingerprint(
        subnets: List<String>,
        gateways: List<String>,
        dnsServers: List<String>
    ): String {
        val s = subnets.sorted().joinToString(",")
        val g = gateways.sorted().joinToString(",")
        val d = dnsServers.sorted().joinToString(",")
        return "v1|s=$s|g=$g|d=$d"
    }

    internal fun matchesRememberedWifi(
        savedFingerprint: String?,
        currentFingerprint: String?
    ): Boolean {
        if (currentFingerprint.isNullOrBlank()) return false
        // Legacy saved pairings without a fingerprint match on Wi-Fi and get backfilled on connect.
        if (savedFingerprint.isNullOrBlank()) return true
        return savedFingerprint == currentFingerprint
    }

    internal fun matchesDiscoveredTv(
        remembered: RememberedTv,
        discovered: DiscoveredTv
    ): Boolean {
        if (remembered.id.isNotBlank() && discovered.id == remembered.id) return true
        return remembered.host == discovered.host && remembered.port == discovered.port
    }

    internal fun hasPersistentId(tv: RememberedTv): Boolean =
        tv.id.isNotBlank() && tv.id != "${tv.host}:${tv.port}"

    internal fun matchesDiscoveredTvForAutoConnect(
        remembered: RememberedTv,
        discovered: DiscoveredTv,
        currentFingerprint: String?
    ): Boolean {
        if (hasPersistentId(remembered) && discovered.id == remembered.id) return true
        if (remembered.host == discovered.host && remembered.port == discovered.port) {
            return matchesRememberedWifi(remembered.wifiFingerprint, currentFingerprint)
        }
        return false
    }

    private fun ipv4NetworkPrefix(bytes: ByteArray, prefixLength: Int): String? {
        if (bytes.size != 4) return null
        val clampedPrefix = prefixLength.coerceIn(0, 32)
        val ipInt = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        val mask = if (clampedPrefix == 0) 0 else (-1 shl (32 - clampedPrefix))
        val net = ipInt and mask
        val a = (net ushr 24) and 0xFF
        val b = (net ushr 16) and 0xFF
        val c = (net ushr 8) and 0xFF
        val d = net and 0xFF
        return "$a.$b.$c.$d/$clampedPrefix"
    }
}
