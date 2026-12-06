package com.gululu.aamediamate.localhttp

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import io.mockk.*
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import org.robolectric.util.ReflectionHelpers
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LocalHttpServiceTest {
    @Before fun clearDevices() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(SharedPrefsLocalHttpDeviceStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test fun `wildcard listener survives address changes and stop keeps remembered devices across restart`() = runBlocking {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        val service = controller.get()
        mockkObject(LocalHttpNetworkAddresses)
        try {
            val port = ServerSocket(0).use { it.localPort }
            ReflectionHelpers.setField(service, "port", port)
            ReflectionHelpers.setField(service, "running", true)
            ReflectionHelpers.setField(service, "repository", mockk<LocalHttpPlaybackRepository>(relaxed = true))
            every { LocalHttpNetworkAddresses.scan() } returns emptyList()
            service.refreshNetwork()
            val servers = ReflectionHelpers.getField<MutableList<LocalHttpServer>>(service, "servers")
            val server = servers.single()
            assertEquals("0.0.0.0", server.hostname)
            assertTrue(LocalHttpConnectionProbe.reachable("127.0.0.1", port))
            val pairing = ReflectionHelpers.getField<LocalHttpPairing>(service, "pairing")
            val token = pairing.pair(pairing.code, "Mozilla/5.0 Tesla/2026")!!
            every { LocalHttpNetworkAddresses.scan() } returns listOf(
                LocalHttpNetworkAddresses.Candidate("10.123.45.1", "swlan0"))
            service.refreshNetwork()
            assertSame(server, servers.single())
            assertTrue(pairing.accepts(token))
            assertEquals(listOf("http://10.123.45.1:$port"), LocalHttpService.status.value.addresses)
            every { LocalHttpNetworkAddresses.scan() } throws IllegalStateException("Enumeration failed")
            service.refreshNetwork()
            assertSame(server, servers.single())
            assertTrue(pairing.accepts(token))
            assertTrue(LocalHttpConnectionProbe.reachable("127.0.0.1", port))

            // Stopping closes the listener and clears the active code, but keeps remembered devices.
            service.onStartCommand(Intent("local_http.STOP"), 0, 2)
            assertFalse(LocalHttpConnectionProbe.reachable("127.0.0.1", port))
            assertEquals("", LocalHttpService.status.value.pairingCode)
            assertEquals(1, LocalHttpService.status.value.rememberedDevices.size)

            // A brand-new service instance still accepts the remembered device token.
            val restarted = Robolectric.buildService(LocalHttpService::class.java).create()
            try {
                val restartedPairing = ReflectionHelpers.getField<LocalHttpPairing>(restarted.get(), "pairing")
                assertTrue(restartedPairing.accepts(token))
                assertEquals(6, restartedPairing.code.length)
            } finally {
                restarted.destroy()
            }
        } finally {
            controller.destroy()
            unmockkObject(LocalHttpNetworkAddresses)
        }
    }

    @Test fun `notification displays pairing code and updates on refresh and pairing`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        val service = controller.get()
        try {
            ReflectionHelpers.setField(service, "running", true)
            val pairing = ReflectionHelpers.getField<LocalHttpPairing>(service, "pairing")
            val firstCode = pairing.code
            val initialNotification = service.buildNotification()
            val initialText = initialNotification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertTrue("Notification should contain pairing code $firstCode, was: $initialText", initialText.contains(firstCode))
            assertEquals(2, initialNotification.actions.size)

            // After pairing succeeds, single-use code is consumed and notification reflects that.
            val token = pairing.pair(firstCode, "Mozilla/5.0 Tesla/2026")!!
            assertTrue(pairing.accepts(token))
            val consumedText = service.buildNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertFalse(consumedText.contains(firstCode))

            // Requesting a new code updates notification without forgetting the paired device.
            service.onStartCommand(Intent("local_http.NEW_CODE"), 0, 2)
            val refreshedCode = pairing.code
            assertEquals(6, refreshedCode.length)
            assertTrue(pairing.accepts(token))
            val refreshedText = service.buildNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertTrue("Notification should contain refreshed code $refreshedCode, was: $refreshedText", refreshedText.contains(refreshedCode))
        } finally { controller.destroy() }
    }

    @Test fun `forgetting one device disconnects only revoked viewers while reset forgets all`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        val service = controller.get()
        val server = mockk<LocalHttpServer>(relaxed = true)
        try {
            ReflectionHelpers.getField<MutableList<LocalHttpServer>>(service, "servers").add(server)
            ReflectionHelpers.setField(service, "running", true)
            val pairing = ReflectionHelpers.getField<LocalHttpPairing>(service, "pairing")
            val tokenA = pairing.pair(pairing.code, "Mozilla/5.0 Tesla/2026")!!
            pairing.refreshCode()
            val tokenB = pairing.pair(pairing.code, "Mozilla/5.0 Chrome/130.0")!!
            val deviceA = pairing.rememberedDevices().first { it.name == "Tesla Browser" }

            service.onStartCommand(Intent("local_http.FORGET_DEVICE").putExtra("device_id", deviceA.id), 0, 2)
            assertFalse(pairing.accepts(tokenA))
            assertTrue(pairing.accepts(tokenB))
            verify(exactly = 1) { server.disconnectRevokedViewers() }

            service.onStartCommand(Intent("local_http.RESET"), 0, 3)
            assertFalse(pairing.accepts(tokenB))
            assertTrue(LocalHttpService.status.value.rememberedDevices.isEmpty())
            verify(exactly = 1) { server.disconnectViewers() }
        } finally { controller.destroy() }
    }

    @Test fun `occupied wildcard port fails without advertising an active server`() = runBlocking {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        val service = controller.get()
        try {
            ServerSocket(0).use { occupied ->
                ReflectionHelpers.setField(service, "port", occupied.localPort)
                ReflectionHelpers.setField(service, "running", true)
                service.refreshNetwork()
                assertFalse(LocalHttpService.status.value.running)
                assertNotNull(LocalHttpService.status.value.error)
                assertTrue(ReflectionHelpers.getField<List<LocalHttpServer>>(service, "servers").isEmpty())
            }
        } finally { controller.destroy() }
    }

    @Test fun `stop releases listeners and media observation immediately`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        val service = controller.get()
        val server = mockk<LocalHttpServer>(relaxed = true)
        val observer = mockk<MediaSourceObserver>(relaxed = true)
        val repository = mockk<LocalHttpPlaybackRepository>(relaxed = true)
        try {
            ReflectionHelpers.getField<MutableList<LocalHttpServer>>(service, "servers").add(server)
            ReflectionHelpers.setField(service, "observer", observer)
            ReflectionHelpers.setField(service, "repository", repository)
            ReflectionHelpers.setField(service, "running", true)
            ReflectionHelpers.callInstanceMethod<Unit>(service, "updateStatus")
            assertTrue(LocalHttpService.status.value.running)

            // STOP releases resources immediately, without waiting for onDestroy.
            service.onStartCommand(Intent("local_http.STOP"), 0, 2)
            assertFalse(LocalHttpService.status.value.running)
            assertTrue(LocalHttpService.status.value.addresses.isEmpty())
            assertTrue(LocalHttpService.status.value.pairingCode.isEmpty())
            verify(exactly = 1) { server.stop(); observer.close(); repository.close() }
            service.onStartCommand(Intent("local_http.STOP"), 0, 3)
            verify(exactly = 1) { server.stop() }
        } finally { controller.destroy() }
    }

    @Test fun `settings stop dispatches cleanup command instead of awaiting service destruction`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        try {
            val service = controller.get()
            LocalHttpService.stop(service)
            val command = org.robolectric.Shadows.shadowOf(service.application).nextStartedService
            assertEquals("local_http.STOP", command?.action)
        } finally { controller.destroy() }
    }

    @Test fun `creation and null restart never enable display`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        try {
            assertFalse(LocalHttpService.status.value.running)
            assertEquals(Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
            assertFalse(LocalHttpService.status.value.running)
            assertTrue(LocalHttpService.status.value.addresses.isEmpty())
        } finally { controller.destroy() }
    }

    @Test fun `unrelated service action does not enable sharing`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        try {
            val service = controller.get()
            service.onStartCommand(Intent(android.net.VpnService.SERVICE_INTERFACE), 0, 1)
            assertFalse(LocalHttpService.status.value.running)
            assertNull(service.onBind(Intent(android.net.VpnService.SERVICE_INTERFACE)))
            assertNull(service.onBind(Intent("unrelated")))
        } finally { controller.destroy() }
    }

    @Test fun `missing notification access leaves no active sharing session`() {
        val controller = Robolectric.buildService(LocalHttpService::class.java).create()
        try {
            controller.get().onStartCommand(Intent("local_http.START"), 0, 1)
            assertFalse(LocalHttpService.status.value.running)
            assertNotNull(LocalHttpService.status.value.error)
            assertTrue(LocalHttpService.status.value.pairingCode.isEmpty())
        } finally { controller.destroy() }
    }
}
