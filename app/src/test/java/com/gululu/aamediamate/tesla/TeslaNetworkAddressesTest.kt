package com.gululu.aamediamate.tesla

import org.junit.Assert.*
import org.junit.Test

class TeslaNetworkAddressesTest {
    @Test fun `ordinary mode keeps LAN addresses and excludes cellular CLAT and shared space`() {
        assertNotNull(TeslaNetworkAddresses.classify("ap0", "10.234.145.84", false))
        assertNotNull(TeslaNetworkAddresses.classify("wlan0", "192.168.1.134", false))
        assertNull(TeslaNetworkAddresses.classify("v4-rmnet_data0", "192.0.0.8", true))
        assertNull(TeslaNetworkAddresses.classify("rmnet_data0", "100.99.1.2", true))
    }

}
