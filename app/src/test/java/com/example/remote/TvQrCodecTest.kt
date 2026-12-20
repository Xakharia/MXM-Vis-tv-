package com.example.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvQrCodecTest {

    @Test
    fun qrRoundTripPreservesFieldsAndSpecialCharacters() {
        val encoded = TvQrCodec.encode(
            tvId = "tv-abc-123",
            tvName = "Living Room & OLED TV",
            host = "192.168.1.42",
            port = 8765,
            pairingCode = "482910"
        )
        val decoded = TvQrCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("tv-abc-123", decoded!!.tvId)
        assertEquals("Living Room & OLED TV", decoded.tvName)
        assertEquals("192.168.1.42", decoded.host)
        assertEquals(8765, decoded.port)
        assertEquals("482910", decoded.pairingCode)
    }

    @Test
    fun qrDecodeRejectsInvalidPayloads() {
        assertNull(TvQrCodec.decode("https://example.com"))
        assertNull(TvQrCodec.decode("mxmviz://pair?v=999&host=192.168.1.10&port=8765&code=123456"))
        assertNull(TvQrCodec.decode("mxmviz://pair?v=1&host=0.0.0.0&port=8765&code=123456"))
        assertNull(TvQrCodec.decode("mxmviz://pair?v=1&host=192.168.1.10&port=99999&code=123456"))
        assertNull(TvQrCodec.decode("mxmviz://pair?v=1&host=192.168.1.10&port=8765&code=1234"))
        assertNull(TvQrCodec.decode("mxmviz://pair?v=1&host=192.168.1.10&port=8765&code=12ab56"))
    }

    @Test
    fun wifiFingerprintIsOrderIndependent() {
        val fpA = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("192.168.1.0/24"),
            gateways = listOf("192.168.1.1"),
            dnsServers = listOf("8.8.8.8", "1.1.1.1")
        )
        val fpB = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("192.168.1.0/24"),
            gateways = listOf("192.168.1.1"),
            dnsServers = listOf("1.1.1.1", "8.8.8.8")
        )
        assertEquals(fpA, fpB)
    }

    @Test
    fun wifiFingerprintMatchingHandlesSameDifferentOfflineAndLegacy() {
        val homeFp = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("192.168.1.0/24"),
            gateways = listOf("192.168.1.1"),
            dnsServers = listOf("192.168.1.1")
        )
        val cafeFp = TvWifiFingerprint.buildFingerprint(
            subnets = listOf("10.0.0.0/24"),
            gateways = listOf("10.0.0.1"),
            dnsServers = listOf("8.8.8.8")
        )

        assertTrue(TvWifiFingerprint.matchesRememberedWifi(homeFp, homeFp))
        assertFalse(TvWifiFingerprint.matchesRememberedWifi(homeFp, cafeFp))
        assertFalse(TvWifiFingerprint.matchesRememberedWifi(homeFp, null))
        assertTrue(TvWifiFingerprint.matchesRememberedWifi(null, homeFp))
        assertFalse(TvWifiFingerprint.matchesRememberedWifi(null, null))
    }

    @Test
    fun discoveredTvMatchesByPersistentIdEvenWhenIpChanges() {
        val saved = RememberedTv(
            id = "tv-persistent-id",
            name = "Bedroom TV",
            host = "192.168.1.20",
            port = 8765,
            token = "tok"
        )
        val reassignedIp = DiscoveredTv(
            id = "tv-persistent-id",
            name = "Bedroom TV",
            host = "192.168.1.88",
            port = 8765
        )
        val sameEndpointNsd = DiscoveredTv(
            id = "192.168.1.20:8765",
            name = "Bedroom TV",
            host = "192.168.1.20",
            port = 8765,
            source = "NSD"
        )
        val otherTv = DiscoveredTv(
            id = "tv-other-id",
            name = "Kitchen TV",
            host = "192.168.1.55",
            port = 8765
        )

        assertTrue(TvWifiFingerprint.matchesDiscoveredTv(saved, reassignedIp))
        assertTrue(TvWifiFingerprint.matchesDiscoveredTv(saved, sameEndpointNsd))
        assertFalse(TvWifiFingerprint.matchesDiscoveredTv(saved, otherTv))
    }
}
