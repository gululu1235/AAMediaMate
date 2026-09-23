package com.gululu.aamediamate.tesla

import org.junit.Assert.*
import org.junit.Test

class TeslaConnectionProbeTest {
    private fun syn() = ByteArray(40).apply {
        this[0] = 0x45; this[3] = 40; this[9] = 6
        this[16] = 100; this[17] = 127; this[18] = 77; this[19] = 1
        this[22] = (8765 shr 8).toByte(); this[23] = 8765.toByte()
        this[32] = 0x50; this[33] = 0x02
    }

    @Test fun `counts only SYN to virtual listener and ignores replies`() {
        assertTrue(TeslaConnectionProbe.isTargetSyn(syn(), 40, 8765))
        assertFalse(TeslaConnectionProbe.isTargetSyn(syn(), 40, 8766))
        assertFalse(TeslaConnectionProbe.isTargetSyn(syn().apply { this[19] = 2 }, 40, 8765))
        assertFalse(TeslaConnectionProbe.isTargetSyn(syn().apply { this[33] = 0x12 }, 40, 8765))
        assertFalse(TeslaConnectionProbe.isTargetSyn(syn().apply { this[9] = 17 }, 40, 8765))
    }

    @Test fun `rejects truncated fragmented and malformed headers without reading payload`() {
        for (size in 0..39) assertFalse(TeslaConnectionProbe.isTargetSyn(syn().copyOf(size), size, 8765))
        for ((at, value) in listOf(0 to 0x65, 0 to 0x44, 0 to 0x4f, 3 to 39, 3 to 41, 6 to 0x20, 7 to 1, 32 to 0x40, 32 to 0xf0)) {
            assertFalse("$at:$value", TeslaConnectionProbe.isTargetSyn(syn().apply { this[at] = value.toByte() }, 40, 8765))
        }
    }

    @Test fun `probe cannot target external servers or DNS names`() {
        for (address in listOf("example.com", "8.8.8.8", "192.168.1.1")) {
            assertThrows(IllegalArgumentException::class.java) { TeslaConnectionProbe.reachable(address, 8765) }
        }
    }
}
