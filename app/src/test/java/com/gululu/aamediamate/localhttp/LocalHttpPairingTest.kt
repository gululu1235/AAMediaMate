package com.gululu.aamediamate.localhttp

import org.junit.Assert.*
import org.junit.Test

class LocalHttpPairingTest {
    @Test fun `code is single use and reset revokes existing credentials`() {
        val pairing = LocalHttpPairing({ 1000 })
        assertFalse(pairing.accepts(null))
        val firstCode = pairing.code
        assertEquals(6, firstCode.length)
        val token = pairing.pair(firstCode, "Mozilla/5.0 (X11; Linux x86_64) Tesla/2026")
        assertNotNull(token)
        assertEquals("", pairing.code)
        assertTrue(pairing.accepts(token))
        assertEquals("Tesla Browser", pairing.rememberedDevices().single().name)
        assertNull(pairing.pair(firstCode))
        pairing.reset()
        assertFalse(pairing.accepts(token))
        assertTrue(pairing.rememberedDevices().isEmpty())
        assertNotNull(pairing.pair(pairing.code))
    }

    @Test fun `refreshing code allows pairing multiple devices and forgetting one keeps others`() {
        val store = InMemoryLocalHttpDeviceStore()
        var wall = 1000L
        val pairing = LocalHttpPairing({ 0L }, store, { wall })

        val tokenA = pairing.pair(pairing.code, "Mozilla/5.0 (X11; Linux x86_64) Tesla/2026")!!
        wall += 5000L
        val secondCode = pairing.refreshCode()
        assertEquals(6, secondCode.length)
        val tokenB = pairing.pair(secondCode, "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Chrome/130.0")!!

        assertTrue(pairing.accepts(tokenA))
        assertTrue(pairing.accepts(tokenB))
        assertEquals(2, pairing.rememberedDevices().size)
        // Stored entries contain only SHA-256 hashes, never raw tokens.
        assertTrue(store.load().none { it.tokenHash == tokenA || it.tokenHash == tokenB })

        val teslaId = pairing.rememberedDevices().first { it.name == "Tesla Browser" }.id
        assertTrue(pairing.forgetDevice(teslaId))
        assertFalse(pairing.accepts(tokenA))
        assertTrue(pairing.accepts(tokenB))
        assertEquals(1, pairing.rememberedDevices().size)
    }

    @Test fun `remembered devices survive service restart via store while codes expire`() {
        val store = InMemoryLocalHttpDeviceStore()
        var now = 0L
        val firstSession = LocalHttpPairing({ now }, store)
        val token = firstSession.pair(firstSession.code, "Mozilla/5.0 (Linux; Android 15) Chrome/131.0")!!

        // Code expires after 10 minutes; device token stays valid.
        now = 600_000L
        assertEquals("", firstSession.code)
        assertNull(firstSession.pair("123456"))
        assertTrue(firstSession.accepts(token))

        // Clearing active code on stop preserves remembered devices for the next service start.
        firstSession.clearActiveCode()
        assertEquals("", firstSession.code)

        val restartedSession = LocalHttpPairing({ now + 1000L }, store)
        assertEquals(6, restartedSession.code.length)
        assertTrue(restartedSession.accepts(token))
        assertEquals("Chrome · Android", restartedSession.rememberedDevices().single().name)
    }

    @Test fun `failed attempts cannot bypass global limit with a correct code`() {
        val pairing = LocalHttpPairing({ 0 })
        val realCode = pairing.code
        repeat(10) { assertNull(pairing.pair("wrong")) }
        assertEquals("", pairing.code)
        assertNull(pairing.pair(realCode))
        pairing.refreshCode()
        assertNotNull(pairing.pair(pairing.code))
    }

    @Test fun `device description parses common browsers safely`() {
        assertEquals("Tesla Browser", SharedPrefsLocalHttpDeviceStore.describeDevice("Mozilla/5.0 (X11; GNU/Linux) AppleWebKit/537.36 Tesla/2025.14"))
        assertEquals("Safari · iPhone", SharedPrefsLocalHttpDeviceStore.describeDevice("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0) Safari/604.1"))
        assertEquals("Edge · Windows", SharedPrefsLocalHttpDeviceStore.describeDevice("Mozilla/5.0 (Windows NT 10.0) Chrome/130.0 Edg/130.0"))
        assertEquals("Browser", SharedPrefsLocalHttpDeviceStore.describeDevice(null))
    }
}
