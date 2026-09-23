package com.gululu.aamediamate.tesla

import android.app.PendingIntent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test

class TeslaVirtualAddressTest {
    private fun builder(fd: ParcelFileDescriptor?): VpnService.Builder {
        val builder = mockk<VpnService.Builder>()
        every { builder.setSession(any()) } returns builder
        every { builder.setConfigureIntent(any()) } returns builder
        every { builder.setMtu(any()) } returns builder
        every { builder.addAddress(any<String>(), any()) } returns builder
        every { builder.addRoute(any<String>(), any()) } returns builder
        every { builder.allowFamily(any()) } returns builder
        every { builder.allowBypass() } returns builder
        every { builder.setMetered(any()) } returns builder
        every { builder.establish() } returns fd
        return builder
    }

    @Test fun `only virtual host route is installed and descriptor is released once`() {
        val fd = mockk<ParcelFileDescriptor>(relaxed = true)
        val builder = builder(fd)
        val endpoint = TeslaVirtualAddress()
        assertFalse(endpoint.active)
        endpoint.open(builder, mockk<PendingIntent>())
        assertTrue(endpoint.active)
        verify(exactly = 1) { builder.addAddress(TeslaVirtualAddress.ADDRESS, 32) }
        verify(exactly = 1) { builder.addRoute(TeslaVirtualAddress.ADDRESS, 32) }
        verify(exactly = 1) { builder.addRoute(any<String>(), any()) }
        verify(exactly = 0) { builder.addDnsServer(any<String>()) }
        verify { builder.allowFamily(OsConstants.AF_INET6) }
        endpoint.close(); endpoint.close()
        assertFalse(endpoint.active)
        verify(exactly = 1) { fd.close() }
    }

    @Test fun `revoked permission cannot produce an active endpoint`() {
        val endpoint = TeslaVirtualAddress()
        assertThrows(IllegalStateException::class.java) { endpoint.open(builder(null), mockk<PendingIntent>()) }
        assertFalse(endpoint.active)
        endpoint.close()
    }

    @Test fun `failed close still clears ownership and duplicate open never leaks descriptor`() {
        val fd = mockk<ParcelFileDescriptor>()
        every { fd.close() } throws java.io.IOException("already closed by platform")
        val builder = builder(fd)
        val endpoint = TeslaVirtualAddress()
        endpoint.open(builder, mockk<PendingIntent>())
        assertThrows(IllegalStateException::class.java) { endpoint.open(builder, mockk<PendingIntent>()) }
        verify(exactly = 1) { builder.establish() }
        assertThrows(java.io.IOException::class.java) { endpoint.close() }
        assertFalse(endpoint.active)
        endpoint.close()
    }
}
