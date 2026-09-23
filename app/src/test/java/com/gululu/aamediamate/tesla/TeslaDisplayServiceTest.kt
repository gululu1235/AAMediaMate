package com.gululu.aamediamate.tesla

import android.app.Service
import android.content.Intent
import android.os.ParcelFileDescriptor
import io.mockk.*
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
    @Test fun `stop releases VPN and listeners before Android destroys bound service`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        val service = controller.get()
        val descriptor = mockk<ParcelFileDescriptor>(relaxed = true)
        val server = mockk<TeslaWebServer>(relaxed = true)
        val observer = mockk<TeslaSourceObserver>(relaxed = true)
        val repository = mockk<TeslaPlaybackRepository>(relaxed = true)
        try {
            val endpoint = ReflectionHelpers.getField<TeslaVirtualAddress>(service, "virtualAddress")
            ReflectionHelpers.setField(endpoint, "descriptor", descriptor)
            ReflectionHelpers.getField<MutableList<TeslaWebServer>>(service, "servers").add(server)
            ReflectionHelpers.setField(service, "observer", observer)
            ReflectionHelpers.setField(service, "repository", repository)
            ReflectionHelpers.setField(service, "running", true)
            ReflectionHelpers.setField(service, "virtualRequested", true)
            ReflectionHelpers.callInstanceMethod<Unit>(service, "updateStatus")
            assertTrue(TeslaDisplayService.status.value.running)

            // A system VPN binding can defer onDestroy indefinitely. STOP must work on its own.
            service.onStartCommand(Intent("tesla.STOP"), 0, 2)
            assertFalse(TeslaDisplayService.status.value.running)
            assertFalse(endpoint.active)
            assertTrue(TeslaDisplayService.status.value.addresses.isEmpty())
            assertTrue(TeslaDisplayService.status.value.pairingCode.isEmpty())
            verify(exactly = 1) { descriptor.close(); server.stop(); observer.close(); repository.close() }
            service.onStartCommand(Intent("tesla.STOP"), 0, 3)
            verify(exactly = 1) { descriptor.close(); server.stop() }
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
            assertFalse(TeslaDisplayService.status.value.virtualAddressEnabled)
            assertNull(TeslaDisplayService.status.value.virtualAddressUrl)
        } finally { controller.destroy() }
    }

    @Test fun `system VPN restart without explicit start action does not enable sharing`() {
        val controller = Robolectric.buildService(TeslaDisplayService::class.java).create()
        try {
            val service = controller.get()
            service.onStartCommand(Intent(android.net.VpnService.SERVICE_INTERFACE), 0, 1)
            assertFalse(TeslaDisplayService.status.value.running)
            assertFalse(TeslaDisplayService.status.value.virtualAddressEnabled)
            assertNotNull(service.onBind(Intent(android.net.VpnService.SERVICE_INTERFACE)))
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
