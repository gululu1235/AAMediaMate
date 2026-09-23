package com.gululu.aamediamate.tesla

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.gululu.aamediamate.MainActivity
import com.gululu.aamediamate.R
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.hasNotificationAccess
import com.gululu.aamediamate.diagnostics.DiagnosticLogger
import com.gululu.aamediamate.diagnostics.DiagnosticModule
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Semaphore

/** User-started display service; never starts at boot or creates a playback session. */
class TeslaDisplayService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val servers = mutableListOf<TeslaWebServer>()
    private val viewerSlots = Semaphore(2)
    private val pairing = TeslaPairing(SystemClock::elapsedRealtime)
    private lateinit var repository: TeslaPlaybackRepository
    private lateinit var observer: TeslaSourceObserver
    private var running = false
    private var sessionReleased = false
    private var addresses = emptyList<String>()
    private var discoveredCandidates = emptyList<TeslaNetworkAddresses.Candidate>()
    private var offlineCompatibility = false
    private val virtualAddress = TeslaVirtualAddress()
    private var virtualRequested = false
    private var loopbackReachable: Boolean? = null
    private var virtualReachable: Boolean? = null
    private var listenerGeneration = 0
    private val contacts = mutableMapOf<String, TeslaConnectionStage>()
    private var compatibilityAddresses = emptyList<String>()
    private var unavailableAddresses = emptyList<String>()
    private var port = 8765
    private var tick: Job? = null
    private var sourcePlaying = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeRenewAt = 0L
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (::repository.isInitialized) repository.refreshSettings(key == null || key in LYRIC_KEYS)
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.tesla_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            releaseSession()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == RESET && running) {
            pairing.reset()
            servers.forEach { it.disconnectViewers() }
            updateStatus()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        if (intent?.action != START) { stopSelf(); return START_NOT_STICKY }
        if (!hasNotificationAccess(this)) { fail(getString(R.string.tesla_permission)); return START_NOT_STICKY }
        virtualRequested = intent.getBooleanExtra(VIRTUAL_ADDRESS, false)
        if (virtualRequested && prepare(this) != null) {
            fail(getString(R.string.tesla_vpn_permission)); return START_NOT_STICKY
        }
        sessionReleased = false
        try {
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = PendingIntent.getService(this, 1, Intent(this, TeslaDisplayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.tesla_title))
                .setContentText(getString(R.string.tesla_notification))
                .setContentIntent(open).setOngoing(true)
                .addAction(0, getString(R.string.tesla_stop), stop).build()
            ServiceCompat.startForeground(this, NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            running = true
            offlineCompatibility = intent.getBooleanExtra(COMPATIBILITY, false)
            port = TeslaSettings.read(this).port
            repository = TeslaPlaybackRepository(this, scope) { value -> servers.forEach { it.publish(value) } }
            observer = TeslaSourceObserver(this) { info, known ->
                repository.accept(info, known)
                sourcePlaying = info?.isPlaying == true
                updateWakeLock()
            }
            observer.start()
            SettingsManager.addChangeListener(this, prefsListener)
            updateStatus()
            tick = scope.launch {
                var turns = 0
                try {
                    if (virtualRequested) {
                        if (withContext(Dispatchers.IO) { TeslaVirtualAddress.isAlreadyAssigned() }) {
                            fail(getString(R.string.tesla_vpn_conflict)); return@launch
                        }
                        try {
                            virtualAddress.open(Builder(), open)
                            virtualAddress.observePackets(scope, port)
                            DiagnosticLogger.info(this@TeslaDisplayService, DiagnosticModule.MEDIA,
                                "Tesla local VPN address created", mapOf("address" to TeslaVirtualAddress.ADDRESS))
                        } catch (_: Exception) {
                            fail(getString(R.string.tesla_vpn_failed)); return@launch
                        }
                    }
                    while (isActive) {
                        if (!hasNotificationAccess(this@TeslaDisplayService)) { fail(getString(R.string.tesla_permission)); break }
                        if (turns++ % 3 == 0) {
                            refreshNetwork()
                            observer.refreshControllers()
                        } else if (servers.any { it.clientCount > 0 }) observer.sample()
                        if (virtualRequested) updateStatus()
                        delay(2000)
                    }
                } catch (e: CancellationException) { throw e
                } catch (_: Exception) { fail(getString(R.string.tesla_start_failed)) }
            }
        } catch (_: Exception) { fail(getString(R.string.tesla_start_failed)) }
        return START_NOT_STICKY
    }

    private suspend fun refreshNetwork() {
        // A failed enumeration must not silently replace a working listener set with loopback only.
        val physical = withContext(Dispatchers.IO) { TeslaNetworkAddresses.scan(offlineCompatibility) }
        val discovered = if (virtualAddress.active) listOf(
            TeslaNetworkAddresses.Candidate(TeslaVirtualAddress.ADDRESS, "local-vpn", true)
        ) + physical.filterNot { it.address == TeslaVirtualAddress.ADDRESS } else physical
        if (discovered == discoveredCandidates && servers.isNotEmpty()) return
        discoveredCandidates = discovered
        val generation = ++listenerGeneration
        val old = servers.toList()
        servers.clear()
        withContext(NonCancellable + Dispatchers.IO) { old.forEach { it.stop() } }
        currentCoroutineContext().ensureActive()
        addresses = emptyList()
        compatibilityAddresses = emptyList()
        unavailableAddresses = emptyList()
        contacts.clear()
        loopbackReachable = null
        virtualReachable = null
        pairing.reset()
        val candidates = listOf(TeslaNetworkAddresses.Candidate("127.0.0.1", "lo", false)) + discovered
        var failed = false
        for (candidate in candidates) {
            val address = candidate.address
            val server = TeslaWebServer(address, port, pairing, { repository.content },
                { name -> assets.open("tesla/$name").use { it.readBytes() } }, SystemClock::elapsedRealtime, viewerSlots,
                { handler.post { if (running) updateStatus() } },
                { event ->
                    DiagnosticLogger.info(this, DiagnosticModule.MEDIA, event, mapOf("address" to address, "interface" to candidate.networkInterface))
                    val stage = when (event) {
                        "Tesla TCP connection accepted" -> TeslaConnectionStage.TCP
                        "Tesla page requested" -> TeslaConnectionStage.PAGE
                        "Tesla browser paired" -> TeslaConnectionStage.PAIRED
                        "Tesla event stream opened" -> TeslaConnectionStage.STREAM
                        else -> null
                    }
                    if (stage != null) handler.post {
                        if (running && generation == listenerGeneration) {
                            if (stage.ordinal > (contacts[address]?.ordinal ?: -1)) contacts[address] = stage
                            updateStatus()
                        }
                    }
                }, localPeersOnly = candidate.compatibility)
            try {
                withContext(Dispatchers.IO) { server.start(5000, true) }
                servers.add(server)
                if (address != "127.0.0.1") addresses = addresses + address
                if (candidate.compatibility && address != TeslaVirtualAddress.ADDRESS) compatibilityAddresses = compatibilityAddresses + address
                DiagnosticLogger.info(this, DiagnosticModule.MEDIA, "Tesla local listener started", mapOf("address" to address, "port" to port, "interface" to candidate.networkInterface))
            } catch (e: CancellationException) { server.stop(); throw e
            } catch (_: Exception) {
                server.stop()
                if (candidate.compatibility && address != TeslaVirtualAddress.ADDRESS) unavailableAddresses = unavailableAddresses + address else failed = true
                DiagnosticLogger.warn(this, DiagnosticModule.MEDIA, "Tesla listener bind failed", mapOf("address" to address, "interface" to candidate.networkInterface))
            }
        }
        if (failed) {
            // Do not silently show an address whose listener failed to bind.
            fail(getString(R.string.tesla_port_failed, port))
        } else {
            updateStatus()
            if (virtualRequested) {
                val results = withContext(Dispatchers.IO) {
                    TeslaConnectionProbe.reachable("127.0.0.1", port) to
                        TeslaConnectionProbe.reachable(TeslaVirtualAddress.ADDRESS, port)
                }
                currentCoroutineContext().ensureActive()
                loopbackReachable = results.first
                virtualReachable = results.second
                DiagnosticLogger.info(this, DiagnosticModule.MEDIA, "Tesla local connection self-check",
                    mapOf("loopback" to results.first, "virtual" to results.second,
                        "tunPackets" to virtualAddress.packetCount, "tunSyn" to virtualAddress.synCount))
                updateStatus()
            }
        }
    }

    private fun updateStatus() {
        updateWakeLock()
        mutableStatus.value = TeslaServiceStatus(running, addresses.map { "http://$it:$port" }, port,
            pairing.code, servers.sumOf { it.clientCount }, offlineCompatibility = offlineCompatibility,
            compatibilityAddresses = compatibilityAddresses.map { "http://$it:$port" },
            unavailableAddresses = unavailableAddresses,
            contacts = contacts.mapKeys { "http://${it.key}:$port" },
            virtualAddressEnabled = virtualRequested,
            virtualAddressUrl = addresses.firstOrNull { virtualAddress.active && it == TeslaVirtualAddress.ADDRESS }?.let { "http://$it:$port" },
            loopbackReachable = loopbackReachable, virtualReachable = virtualReachable,
            vpnPackets = virtualAddress.packetCount, vpnRequests = virtualAddress.synCount,
            vpnDiagnosticsFailed = virtualAddress.diagnosticsFailed)
    }

    private fun updateWakeLock() {
        if (!running || !sourcePlaying || servers.none { it.clientCount > 0 }) {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (wakeLock?.isHeld != true || now >= wakeRenewAt) {
            val lock = wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaBridge:TeslaDisplay")
                .apply { setReferenceCounted(false) }.also { wakeLock = it }
            lock.acquire(10 * 60_000L)
            wakeRenewAt = now + 8 * 60_000L
        }
    }

    private fun fail(message: String) {
        DiagnosticLogger.warn(this, DiagnosticModule.MEDIA, "Tesla display stopped after error", mapOf("reason" to message))
        releaseSession(message)
        stopSelf()
    }

    override fun onDestroy() {
        DiagnosticLogger.info(this, DiagnosticModule.MEDIA, "Tesla display service stopped")
        releaseSession(mutableStatus.value.error)
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** VPN can remain system-bound after stopSelf: release resources without waiting for onDestroy. */
    private fun releaseSession(error: String? = null) {
        running = false
        if (!sessionReleased) {
            sessionReleased = true
            ++listenerGeneration
            tick?.cancel()
            tick = null
            if (::observer.isInitialized) observer.close()
            if (::repository.isInitialized) repository.close()
            SettingsManager.removeChangeListener(this, prefsListener)
            updateWakeLock()
            wakeLock = null
            val old = servers.toList()
            servers.clear()
            // A failed listener close must not retain the VPN binding.
            try { old.forEach { runCatching { it.stop() } } }
            finally { runCatching { virtualAddress.close() } }
            pairing.reset()
            addresses = emptyList()
            discoveredCandidates = emptyList()
            compatibilityAddresses = emptyList()
            unavailableAddresses = emptyList()
            contacts.clear()
            virtualRequested = false
            offlineCompatibility = false
            sourcePlaying = false
            loopbackReachable = null
            virtualReachable = null
        }
        mutableStatus.value = TeslaServiceStatus(error = error)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    // The system may deliver revoke from a Binder thread.
    override fun onRevoke() {
        handler.post { if (virtualRequested) fail(getString(R.string.tesla_vpn_revoked)) }
    }

    companion object {
        private const val CHANNEL = "tesla_display"
        private const val NOTIFICATION = 8765
        private const val STOP = "tesla.STOP"
        private const val START = "tesla.START"
        private const val RESET = "tesla.RESET"
        private const val COMPATIBILITY = "tesla.OFFLINE_COMPATIBILITY"
        private const val VIRTUAL_ADDRESS = "tesla.VIRTUAL_ADDRESS"
        private val LYRIC_KEYS = setOf("simplify_chinese", "lyrics_providers", "lyrics_cleanup_rules", "lrc_api_uri", "lrc_api_auth_token", "api_key")
        private val mutableStatus = MutableStateFlow(TeslaServiceStatus())
        /** Live status is process-local and deliberately excluded from backups. */
        val status = mutableStatus.asStateFlow()

        /** Starts only in response to the foreground settings screen. */
        fun start(context: Context, offlineCompatibility: Boolean = false, virtualAddress: Boolean = false) {
            if (status.value.running) return
            mutableStatus.value = TeslaServiceStatus(running = true, offlineCompatibility = offlineCompatibility, virtualAddressEnabled = virtualAddress)
            try { ContextCompat.startForegroundService(context, Intent(context, TeslaDisplayService::class.java).setAction(START)
                .putExtra(COMPATIBILITY, offlineCompatibility).putExtra(VIRTUAL_ADDRESS, virtualAddress)) }
            catch (_: Exception) { mutableStatus.value = TeslaServiceStatus(error = context.getString(R.string.tesla_start_failed)) }
        }
        /** Stops listeners and invalidates the in-memory pairing session. */
        fun stop(context: Context) {
            // stopService alone cannot destroy an active, system-bound VpnService.
            context.startService(Intent(context, TeslaDisplayService::class.java).setAction(STOP))
        }
        /** Invalidates all paired viewers and issues a fresh ten-minute code. */
        fun resetPairing(context: Context) {
            if (status.value.running) context.startService(Intent(context, TeslaDisplayService::class.java).setAction(RESET))
        }

        internal fun localAddresses(): List<String> = TeslaNetworkAddresses.scan(false).map { it.address }
    }
}

/** Settings-screen view of the currently running service. */
data class TeslaServiceStatus(
    val running: Boolean = false,
    val addresses: List<String> = emptyList(),
    val port: Int = 8765,
    val pairingCode: String = "",
    val clients: Int = 0,
    val error: String? = null,
    val offlineCompatibility: Boolean = false,
    val compatibilityAddresses: List<String> = emptyList(),
    val unavailableAddresses: List<String> = emptyList(),
    val contacts: Map<String, TeslaConnectionStage> = emptyMap(),
    val virtualAddressEnabled: Boolean = false,
    val virtualAddressUrl: String? = null,
    val loopbackReachable: Boolean? = null,
    val virtualReachable: Boolean? = null,
    val vpnPackets: Long = 0,
    val vpnRequests: Long = 0,
    val vpnDiagnosticsFailed: Boolean = false
)

/** Furthest observed HTTP stage for a listener; does not identify the browser as a Tesla. */
enum class TeslaConnectionStage { TCP, PAGE, PAIRED, STREAM }
