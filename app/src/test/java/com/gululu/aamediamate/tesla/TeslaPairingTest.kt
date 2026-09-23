package com.gululu.aamediamate.tesla

import org.junit.Assert.*
import org.junit.Test

class TeslaPairingTest {
    @Test fun `code is single use and reset revokes existing credentials`() {
        val pairing = TeslaPairing { 1000 }
        assertFalse(pairing.accepts(null))
        val token = pairing.pair(pairing.code)
        assertNotNull(token)
        assertTrue(pairing.accepts(token))
        assertNull(pairing.pair(pairing.code))
        pairing.reset()
        assertFalse(pairing.accepts(token))
        assertNotNull(pairing.pair(pairing.code))
    }

    @Test fun `failed attempts cannot bypass global limit with a correct code`() {
        val pairing = TeslaPairing { 0 }
        repeat(10) { assertNull(pairing.pair("wrong")) }
        assertNull(pairing.pair(pairing.code))
        pairing.reset()
        assertNotNull(pairing.pair(pairing.code))
    }

    @Test fun `both code and session expire on monotonic time`() {
        var now = 0L
        val pairing = TeslaPairing { now }
        now = 600_000
        assertNull(pairing.pair(pairing.code))
        pairing.reset()
        val token = pairing.pair(pairing.code)
        assertTrue(pairing.accepts(token))
        now += 12 * 60 * 60_000L
        assertFalse(pairing.accepts(token))
    }
}
