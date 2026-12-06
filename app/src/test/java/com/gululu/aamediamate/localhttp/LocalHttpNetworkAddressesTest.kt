package com.gululu.aamediamate.localhttp

import org.junit.Assert.*
import org.junit.Test

class LocalHttpNetworkAddressesTest {
    @Test fun `ordinary mode keeps LAN addresses and excludes cellular CLAT and shared space`() {
        assertNotNull(LocalHttpNetworkAddresses.classify("ap0", "10.234.145.84", false))
        assertNotNull(LocalHttpNetworkAddresses.classify("wlan0", "192.168.1.134", false))
        assertNull(LocalHttpNetworkAddresses.classify("v4-rmnet_data0", "192.0.0.8", true))
        assertNull(LocalHttpNetworkAddresses.classify("rmnet_data0", "100.99.1.2", true))
    }

}
