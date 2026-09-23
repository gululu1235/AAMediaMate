package com.gululu.aamediamate.tesla

import android.app.PendingIntent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.system.Os
import android.system.ErrnoException
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicLong
import java.io.Closeable
import java.net.NetworkInterface
import java.util.Collections

/** A local address on a TUN interface, not a connection to a remote VPN gateway. */
internal class TeslaVirtualAddress : Closeable {
    private var descriptor: ParcelFileDescriptor? = null
    private var diagnostics: Job? = null
    private val packets = AtomicLong()
    private val requests = AtomicLong()
    val packetCount: Long get() = packets.get()
    val synCount: Long get() = requests.get()
    @Volatile var diagnosticsFailed = false
        private set
    val active: Boolean get() = descriptor != null

    fun open(builder: VpnService.Builder, configure: PendingIntent) {
        check(descriptor == null)
        descriptor = builder.setSession("MediaBridge Tesla local address")
            .setConfigureIntent(configure).setMtu(1500)
            .addAddress(ADDRESS, 32).addRoute(ADDRESS, 32)
            // No default route, DNS server, proxy, or Internet endpoint. IPv6 keeps its normal route.
            .allowFamily(OsConstants.AF_INET6).allowBypass().setMetered(false)
            .establish() ?: error("VPN authorization was revoked")
    }

    fun observePackets(scope: CoroutineScope, port: Int) {
        check(active)
        diagnostics?.cancel()
        packets.set(0); requests.set(0); diagnosticsFailed = false
        diagnostics = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(32768)
            try {
                while (isActive) {
                    val count = synchronized(this@TeslaVirtualAddress) {
                        val fd = descriptor ?: return@launch
                        try { Os.read(fd.fileDescriptor, buffer, 0, buffer.size) }
                        catch (e: ErrnoException) {
                            if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) 0 else throw e
                        }
                    }
                    if (count > 0) {
                        packets.incrementAndGet()
                        if (TeslaConnectionProbe.isTargetSyn(buffer, count, port)) requests.incrementAndGet()
                    } else delay(200)
                    yield()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { diagnosticsFailed = true }
        }
    }

    @Synchronized override fun close() {
        diagnostics?.cancel()
        diagnostics = null
        val old = descriptor
        descriptor = null
        old?.close()
    }

    companion object {
        // RFC 6598 shared space: outside RFC 1918, without hijacking a public Internet host.
        const val ADDRESS = "100.127.77.1"

        fun isAlreadyAssigned(): Boolean = Collections.list(NetworkInterface.getNetworkInterfaces()).any { network ->
            network.isUp && Collections.list(network.inetAddresses).any { it.hostAddress == ADDRESS }
        }
    }
}
