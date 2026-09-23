package com.gululu.aamediamate.tesla

import org.junit.Assert.*
import org.junit.Test

class TeslaNetworkAddressesTest {
    @Test fun `ordinary mode keeps LAN addresses and excludes cellular CLAT and shared space`() {
        assertNotNull(TeslaNetworkAddresses.classify("ap0", "10.234.145.84", false, false))
        assertNotNull(TeslaNetworkAddresses.classify("wlan0", "192.168.1.134", false, false))
        assertNull(TeslaNetworkAddresses.classify("v4-rmnet_data0", "192.0.0.8", true, false))
        assertNull(TeslaNetworkAddresses.classify("rmnet_data0", "100.99.1.2", true, false))
    }

    @Test fun `compatibility discovers actual CLAT and CGNAT across generic interface types`() {
        for (name in listOf("v4-rmnet_data0", "clat4", "v4-wlan0")) {
            assertEquals(true, TeslaNetworkAddresses.classify(name, "192.0.0.8", true, true)?.compatibility)
        }
        for (name in listOf("rmnet_data0", "ccmni0", "pdp0", "wwan0", "wlan0")) {
            for (ip in listOf("100.64.0.0", "100.99.9.9", "100.127.255.255")) {
                assertEquals(true, TeslaNetworkAddresses.classify(name, ip, true, true)?.compatibility)
            }
        }
    }

    @Test fun `never opens a public or VPN address as a compatibility listener`() {
        for (ip in listOf("8.8.8.8", "100.63.255.255", "100.128.0.1", "192.0.0.9", "0.0.0.0", "127.0.0.1", "224.0.0.1", "192.0.0.999")) {
            assertNull(ip, TeslaNetworkAddresses.classify("rmnet0", ip, true, true))
        }
        for (name in listOf("tun0", "wg0", "ppp0")) {
            assertNull(name, TeslaNetworkAddresses.classify(name, "100.99.1.2", true, true))
        }
    }

    @Test fun `extra interface accepts private hotspot peers but rejects carrier peers and hostnames`() {
        for (ip in listOf("192.168.43.2", "10.234.145.20", "172.16.0.2", "127.0.0.1", "192.0.0.8", "::ffff:192.168.1.2")) {
            assertTrue(ip, TeslaNetworkAddresses.localPeer(ip, "192.0.0.8"))
        }
        for (ip in listOf("8.8.8.8", "100.99.1.2", "172.32.0.1", "localhost", "192.168.1.999", "::1")) {
            assertFalse(ip, TeslaNetworkAddresses.localPeer(ip, "192.0.0.8"))
        }
    }
}
