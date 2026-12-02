package com.gululu.aamediamate.tesla

import org.junit.Assert.*
import org.junit.Test

class TeslaConnectionProbeTest {
    @Test fun `probe cannot target external servers or DNS names`() {
        for (address in listOf("example.com", "8.8.8.8", "192.168.1.1")) {
            assertThrows(IllegalArgumentException::class.java) { TeslaConnectionProbe.reachable(address, 8765) }
        }
    }
}
