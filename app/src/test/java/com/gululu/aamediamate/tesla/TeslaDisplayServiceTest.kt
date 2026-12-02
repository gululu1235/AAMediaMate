package com.gululu.aamediamate.tesla

import android.app.Service
import android.content.Intent
import io.mockk.*
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import org.robolectric.util.ReflectionHelpers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TeslaDisplayServiceTest {
    @Test fun `wildcard listener survives address changes without invalidating pairing`() = runBlocking {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        val service = controller.get()
        mockkObject(TeslaNetworkAddresses)
        try {
            val port = ServerSocket(0).use { it.localPort }
            ReflectionHelpers.setField(service, "port", port)
            ReflectionHelpers.setField(service, "running", true)
            ReflectionHelpers.setField(service, "repository", mockk<TeslaPlaybackRepository>(relaxed = true))
            every { TeslaNetworkAddresses.scan() } returns emptyList()
            service.refreshNetwork()
            val servers = ReflectionHelpers.getField<MutableList<TeslaWebServer>>(service, "servers")
            val server = servers.single()
            assertEquals("0.0.0.0", server.hostname)
            assertTrue(TeslaConnectionProbe.reachable("127.0.0.1", port))
            val pairing = ReflectionHelpers.getField<TeslaPairing>(service, "pairing")
            val token = pairing.pair(pairing.code)!!
            every { TeslaNetworkAddresses.scan() } returns listOf(
                TeslaNetworkAddresses.Candidate("10.123.45.1", "swlan0"))
            service.refreshNetwork()
            assertSame(server, servers.single())
            assertTrue(pairing.accepts(token))
            assertEquals(listOf("http://10.123.45.1:$port"), TeslaDisplayService.status.value.addresses)
            every { TeslaNetworkAddresses.scan() } throws IllegalStateException("Enumeration failed")
            service.refreshNetwork()
            assertSame(server, servers.single())
            assertTrue(pairing.accepts(token))
            assertTrue(TeslaConnectionProbe.reachable("127.0.0.1", port))
            service.onStartCommand(Intent("tesla.STOP"), 0, 2)
            assertFalse(pairing.accepts(token))
            assertFalse(TeslaConnectionProbe.reachable("127.0.0.1", port))
        } finally {
            controller.destroy()
            unmockkObject(TeslaNetworkAddresses)
        }
    }

    @Test fun `occupied wildcard port fails without advertising an active server`() = runBlocking {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        val service = controller.get()
        try {
            ServerSocket(0).use { occupied ->
                ReflectionHelpers.setField(service, "port", occupied.localPort)
                ReflectionHelpers.setField(service, "running", true)
                service.refreshNetwork()
                assertFalse(TeslaDisplayService.status.value.running)
                assertNotNull(TeslaDisplayService.status.value.error)
                assertTrue(ReflectionHelpers.getField<List<TeslaWebServer>>(service, "servers").isEmpty())
            }
        } finally { controller.destroy() }
    }

    @Test fun `stop releases listeners and media observation immediately`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        val service = controller.get()
        val server = mockk<TeslaWebServer>(relaxed = true)
        val observer = mockk<TeslaSourceObserver>(relaxed = true)
        val repository = mockk<TeslaPlaybackRepository>(relaxed = true)
        try {
            ReflectionHelpers.getField<MutableList<TeslaWebServer>>(service, "servers").add(server)
            ReflectionHelpers.setField(service, "observer", observer)
            ReflectionHelpers.setField(service, "repository", repository)
            ReflectionHelpers.setField(service, "running", true)
            ReflectionHelpers.callInstanceMethod<Unit>(service, "updateStatus")
            assertTrue(TeslaDisplayService.status.value.running)

            // STOP releases resources immediately, without waiting for onDestroy.
            service.onStartCommand(Intent("tesla.STOP"), 0, 2)
            assertFalse(TeslaDisplayService.status.value.running)
            assertTrue(TeslaDisplayService.status.value.addresses.isEmpty())
            assertTrue(TeslaDisplayService.status.value.pairingCode.isEmpty())
            verify(exactly = 1) { server.stop(); observer.close(); repository.close() }
            service.onStartCommand(Intent("tesla.STOP"), 0, 3)
            verify(exactly = 1) { server.stop() }
        } finally { controller.destroy() }
    }

    @Test fun `settings stop dispatches cleanup command instead of awaiting service destruction`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        try {
            val service = controller.get()
            TeslaDisplayService.stop(service)
            val command = org.robolectric.Shadows.shadowOf(service.application).nextStartedService
            assertEquals("tesla.STOP", command?.action)
        } finally { controller.destroy() }
    }

    @Test fun `creation and null restart never enable display`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        try {
            assertFalse(TeslaDisplayService.status.value.running)
            assertEquals(Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
            assertFalse(TeslaDisplayService.status.value.running)
            assertTrue(TeslaDisplayService.status.value.addresses.isEmpty())
        } finally { controller.destroy() }
    }

    @Test fun `unrelated service action does not enable sharing`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        try {
            val service = controller.get()
            service.onStartCommand(Intent(android.net.VpnService.SERVICE_INTERFACE), 0, 1)
            assertFalse(TeslaDisplayService.status.value.running)
            assertNull(service.onBind(Intent(android.net.VpnService.SERVICE_INTERFACE)))
            assertNull(service.onBind(Intent("unrelated")))
        } finally { controller.destroy() }
    }

    @Test fun `missing notification access leaves no active sharing session`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        try {
            controller.get().onStartCommand(Intent("tesla.START"), 0, 1)
            assertFalse(TeslaDisplayService.status.value.running)
            assertNotNull(TeslaDisplayService.status.value.error)
            assertTrue(TeslaDisplayService.status.value.pairingCode.isEmpty())
        } finally { controller.destroy() }
    }
}
