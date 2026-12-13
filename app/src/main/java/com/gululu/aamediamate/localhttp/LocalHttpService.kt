package com.gululu.aamediamate.localhttp

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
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
class LocalHttpService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val servers = mutableListOf<LocalHttpServer>()
    private val viewerSlots = Semaphore(2)
    private lateinit var pairing: LocalHttpPairing
    private lateinit var repository: LocalHttpPlaybackRepository
    private lateinit var observer: MediaSourceObserver
    private var running = false
    private var sessionReleased = false
    private var addresses = emptyList<String>()
    private var listenerGeneration = 0
    private val contacts = mutableMapOf<String, LocalHttpConnectionStage>()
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
        pairing = LocalHttpPairing(SystemClock::elapsedRealtime, SharedPrefsLocalHttpDeviceStore(this))
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.local_http_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            releaseSession()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == NEW_CODE && running) {
            pairing.refreshCode()
            updateStatus()
            return START_NOT_STICKY
        }
        if (intent?.action == FORGET_DEVICE && running) {
            val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID)
            if (!deviceId.isNullOrEmpty() && pairing.forgetDevice(deviceId)) {
                servers.forEach { it.disconnectRevokedViewers() }
                updateStatus()
            }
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
        if (!hasNotificationAccess(this)) { fail(getString(R.string.local_http_permission)); return START_NOT_STICKY }
        sessionReleased = false
        try {
            pairing.refreshCode()
            ServiceCompat.startForeground(this, NOTIFICATION, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            running = true
            port = LocalHttpSettings.read(this).port
            repository = LocalHttpPlaybackRepository(this, scope) { value -> servers.forEach { it.publish(value) } }
            observer = MediaSourceObserver(this) { info, known ->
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
                    while (isActive) {
                        if (!hasNotificationAccess(this@LocalHttpService)) { fail(getString(R.string.local_http_permission)); break }
                        if (turns++ % 3 == 0) {
                            refreshNetwork()
                            observer.refreshControllers()
                        } else if (servers.any { it.clientCount > 0 }) observer.sample()
                        if (mutableStatus.value.pairingCode != pairing.code) updateStatus()
                        delay(2000)
                    }
                } catch (e: CancellationException) { throw e
                } catch (_: Exception) { fail(getString(R.string.local_http_start_failed)) }
            }
        } catch (_: Exception) { fail(getString(R.string.local_http_start_failed)) }
        return START_NOT_STICKY
    }

    internal suspend fun refreshNetwork() {
        if (servers.isEmpty()) {
            val generation = ++listenerGeneration
            val server = LocalHttpServer("0.0.0.0", port, pairing, { repository.content },
                { name -> assets.open("local_http/$name").use { it.readBytes() } }, SystemClock::elapsedRealtime, viewerSlots,
                { handler.post { if (running) updateStatus() } },
                { event, localAddress ->
                    DiagnosticLogger.info(this, DiagnosticModule.MEDIA, event, mapOf("address" to localAddress))
                    val stage = when (event) {
                        "Local HTTP TCP connection accepted" -> LocalHttpConnectionStage.TCP
                        "Local HTTP page requested" -> LocalHttpConnectionStage.PAGE
                        "Local HTTP browser paired" -> LocalHttpConnectionStage.PAIRED
                        "Local HTTP event stream opened" -> LocalHttpConnectionStage.STREAM
                        else -> null
                    }
                    if (stage != null) handler.post {
                        if (running && generation == listenerGeneration) {
                            if (stage.ordinal > (contacts[localAddress]?.ordinal ?: -1)) contacts[localAddress] = stage
                            updateStatus()
                        }
                    }
                })
            try {
                withContext(Dispatchers.IO) { server.start(5000, true) }
                servers.add(server)
                DiagnosticLogger.info(this, DiagnosticModule.MEDIA, "Local HTTP listener started",
                    mapOf("address" to "0.0.0.0", "port" to port))
            } catch (e: CancellationException) { server.stop(); throw e
            } catch (_: Exception) {
                server.stop()
                fail(getString(R.string.local_http_port_failed, port))
                return
            }
        }

        // Discovery only supplies suggested URLs; it does not restrict access or reset pairing.
        val physical = try { withContext(Dispatchers.IO) { LocalHttpNetworkAddresses.scan() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            DiagnosticLogger.warn(this, DiagnosticModule.MEDIA, "Local HTTP address discovery failed")
            return
        }
        addresses = physical.map { it.address }
        updateStatus()
    }

    internal fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, LocalHttpService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val newCode = PendingIntent.getService(this, 2, Intent(this, LocalHttpService::class.java).setAction(NEW_CODE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val code = if (::pairing.isInitialized) pairing.code else ""
        val clients = servers.sumOf { it.clientCount }
        val text = when {
            code.isNotEmpty() && clients > 0 -> getString(R.string.local_http_notification_connected_code, clients, code)
            code.isNotEmpty() -> getString(R.string.local_http_notification_code, code)
            clients > 0 -> getString(R.string.local_http_notification_connected, clients)
            else -> getString(R.string.local_http_notification_code_expired)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.local_http_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, getString(R.string.local_http_new_code), newCode)
            .addAction(0, getString(R.string.local_http_stop), stop)
            .build()
    }

    private fun updateStatus() {
        updateWakeLock()
        val remembered = if (::pairing.isInitialized) pairing.rememberedDevices() else emptyList()
        val code = if (::pairing.isInitialized) pairing.code else ""
        mutableStatus.value = LocalHttpServiceStatus(running, addresses.map { "http://$it:$port" }, port,
            code, servers.sumOf { it.clientCount },
            contacts = contacts.mapKeys { "http://${it.key}:$port" },
            rememberedDevices = remembered)
        if (running) {
            runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION, buildNotification()) }
        }
    }

    private fun updateWakeLock() {
        if (!running || !sourcePlaying || servers.none { it.clientCount > 0 }) {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (wakeLock?.isHeld != true || now >= wakeRenewAt) {
            val lock = wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MediaBridge:LocalHttp")
                .apply { setReferenceCounted(false) }.also { wakeLock = it }
            lock.acquire(10 * 60_000L)
            wakeRenewAt = now + 8 * 60_000L
        }
    }

    private fun fail(message: String) {
        DiagnosticLogger.warn(this, DiagnosticModule.MEDIA, "Local HTTP display stopped after error", mapOf("reason" to message))
        releaseSession(message)
        stopSelf()
    }

    override fun onDestroy() {
        DiagnosticLogger.info(this, DiagnosticModule.MEDIA, "Local HTTP display service stopped")
        releaseSession(mutableStatus.value.error)
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Release the current sharing session immediately while keeping remembered devices persisted. */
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
            old.forEach { runCatching { it.stop() } }
            if (::pairing.isInitialized) pairing.clearActiveCode()
            addresses = emptyList()
            contacts.clear()
            sourcePlaying = false
        }
        val remembered = if (::pairing.isInitialized) pairing.rememberedDevices() else emptyList()
        mutableStatus.value = LocalHttpServiceStatus(error = error, rememberedDevices = remembered)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "local_http_display"
        private const val NOTIFICATION = 8765
        private const val STOP = "local_http.STOP"
        private const val START = "local_http.START"
        private const val RESET = "local_http.RESET"
        private const val NEW_CODE = "local_http.NEW_CODE"
        private const val FORGET_DEVICE = "local_http.FORGET_DEVICE"
        private const val EXTRA_DEVICE_ID = "device_id"
        private val LYRIC_KEYS = setOf("simplify_chinese", "traditionalize_chinese", "language_pref", "lyrics_providers", "lyrics_cleanup_rules", "lrc_api_uri", "lrc_api_auth_token", "api_key")
        private val mutableStatus = MutableStateFlow(LocalHttpServiceStatus())
        /** Live status is process-local and deliberately excluded from backups. */
        val status = mutableStatus.asStateFlow()

        /** Loads persisted remembered devices into status when the service is stopped. */
        fun syncRememberedDevices(context: Context) {
            if (status.value.running) return
            val devices = SharedPrefsLocalHttpDeviceStore(context).load().sortedByDescending { it.lastSeenAtMs }
            mutableStatus.value = mutableStatus.value.copy(rememberedDevices = devices)
        }

        /** Starts only in response to the foreground settings screen. */
        fun start(context: Context) {
            if (status.value.running) return
            val devices = SharedPrefsLocalHttpDeviceStore(context).load().sortedByDescending { it.lastSeenAtMs }
            mutableStatus.value = LocalHttpServiceStatus(running = true, rememberedDevices = devices)
            try { ContextCompat.startForegroundService(context, Intent(context, LocalHttpService::class.java).setAction(START)) }
            catch (_: Exception) { mutableStatus.value = LocalHttpServiceStatus(error = context.getString(R.string.local_http_start_failed), rememberedDevices = devices) }
        }
        /** Stops listeners while preserving remembered devices for future sessions. */
        fun stop(context: Context) {
            context.startService(Intent(context, LocalHttpService::class.java).setAction(STOP))
        }
        /** Issues a fresh ten-minute pairing code without revoking remembered devices. */
        fun refreshPairingCode(context: Context) {
            if (status.value.running) context.startService(Intent(context, LocalHttpService::class.java).setAction(NEW_CODE))
        }
        /** Forgets a single remembered device and disconnects its active stream if running. */
        fun forgetDevice(context: Context, deviceId: String) {
            if (status.value.running) {
                context.startService(
                    Intent(context, LocalHttpService::class.java)
                        .setAction(FORGET_DEVICE)
                        .putExtra(EXTRA_DEVICE_ID, deviceId)
                )
            } else {
                val store = SharedPrefsLocalHttpDeviceStore(context)
                val remaining = store.load().filterNot { it.id == deviceId }.sortedByDescending { it.lastSeenAtMs }
                store.save(remaining)
                mutableStatus.value = mutableStatus.value.copy(rememberedDevices = remaining)
            }
        }
        /** Invalidates all remembered devices, disconnects active viewers, and issues a fresh code. */
        fun resetPairing(context: Context) {
            if (status.value.running) {
                context.startService(Intent(context, LocalHttpService::class.java).setAction(RESET))
            } else {
                SharedPrefsLocalHttpDeviceStore(context).save(emptyList())
                mutableStatus.value = mutableStatus.value.copy(rememberedDevices = emptyList())
            }
        }

        internal fun localAddresses(): List<String> = LocalHttpNetworkAddresses.scan().map { it.address }
    }
}

/** Settings-screen view of the currently running service. */
data class LocalHttpServiceStatus(
    val running: Boolean = false,
    val addresses: List<String> = emptyList(),
    val port: Int = 8765,
    val pairingCode: String = "",
    val clients: Int = 0,
    val error: String? = null,
    val contacts: Map<String, LocalHttpConnectionStage> = emptyMap(),
    val rememberedDevices: List<RememberedDevice> = emptyList()
)

/** Furthest observed HTTP stage on each local address. */
enum class LocalHttpConnectionStage { TCP, PAGE, PAIRED, STREAM }
