package com.gululu.aamediamate.tesla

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
class TeslaDisplayService : Service() {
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
    private var listenerGeneration = 0
    private val contacts = mutableMapOf<String, TeslaConnectionStage>()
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
                    while (isActive) {
                        if (!hasNotificationAccess(this@TeslaDisplayService)) { fail(getString(R.string.tesla_permission)); break }
                        if (turns++ % 3 == 0) {
                            refreshNetwork()
                            observer.refreshControllers()
                        } else if (servers.any { it.clientCount > 0 }) observer.sample()
                        delay(2000)
                    }
                } catch (e: CancellationException) { throw e
                } catch (_: Exception) { fail(getString(R.string.tesla_start_failed)) }
            }
        } catch (_: Exception) { fail(getString(R.string.tesla_start_failed)) }
        return START_NOT_STICKY
    }

    internal suspend fun refreshNetwork() {
        if (servers.isEmpty()) {
            val generation = ++listenerGeneration
            val server = TeslaWebServer("0.0.0.0", port, pairing, { repository.content },
                { name -> assets.open("tesla/$name").use { it.readBytes() } }, SystemClock::elapsedRealtime, viewerSlots,
                { handler.post { if (running) updateStatus() } },
                { event, localAddress ->
                    DiagnosticLogger.info(this, DiagnosticModule.MEDIA, event, mapOf("address" to localAddress))
                    val stage = when (event) {
                        "Local HTTP TCP connection accepted" -> TeslaConnectionStage.TCP
                        "Local HTTP page requested" -> TeslaConnectionStage.PAGE
                        "Local HTTP browser paired" -> TeslaConnectionStage.PAIRED
                        "Local HTTP event stream opened" -> TeslaConnectionStage.STREAM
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
                fail(getString(R.string.tesla_port_failed, port))
                return
            }
        }

        // Discovery only supplies suggested URLs; it does not restrict access or reset pairing.
        val physical = try { withContext(Dispatchers.IO) { TeslaNetworkAddresses.scan() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            DiagnosticLogger.warn(this, DiagnosticModule.MEDIA, "Local HTTP address discovery failed")
            return
        }
        addresses = physical.map { it.address }
        updateStatus()
    }

    private fun updateStatus() {
        updateWakeLock()
        mutableStatus.value = TeslaServiceStatus(running, addresses.map { "http://$it:$port" }, port,
            pairing.code, servers.sumOf { it.clientCount },
            contacts = contacts.mapKeys { "http://${it.key}:$port" })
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

    /** Release the current sharing session immediately and invalidate all paired viewers. */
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
            pairing.reset()
            addresses = emptyList()
            contacts.clear()
            sourcePlaying = false
        }
        mutableStatus.value = TeslaServiceStatus(error = error)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "tesla_display"
        private const val NOTIFICATION = 8765
        private const val STOP = "tesla.STOP"
        private const val START = "tesla.START"
        private const val RESET = "tesla.RESET"
        private val LYRIC_KEYS = setOf("simplify_chinese", "lyrics_providers", "lyrics_cleanup_rules", "lrc_api_uri", "lrc_api_auth_token", "api_key")
        private val mutableStatus = MutableStateFlow(TeslaServiceStatus())
        /** Live status is process-local and deliberately excluded from backups. */
        val status = mutableStatus.asStateFlow()

        /** Starts only in response to the foreground settings screen. */
        fun start(context: Context) {
            if (status.value.running) return
            mutableStatus.value = TeslaServiceStatus(running = true)
            try { ContextCompat.startForegroundService(context, Intent(context, TeslaDisplayService::class.java).setAction(START)) }
            catch (_: Exception) { mutableStatus.value = TeslaServiceStatus(error = context.getString(R.string.tesla_start_failed)) }
        }
        /** Stops listeners and invalidates the in-memory pairing session. */
        fun stop(context: Context) {
            context.startService(Intent(context, TeslaDisplayService::class.java).setAction(STOP))
        }
        /** Invalidates all paired viewers and issues a fresh ten-minute code. */
        fun resetPairing(context: Context) {
            if (status.value.running) context.startService(Intent(context, TeslaDisplayService::class.java).setAction(RESET))
        }

        internal fun localAddresses(): List<String> = TeslaNetworkAddresses.scan().map { it.address }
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
    val contacts: Map<String, TeslaConnectionStage> = emptyMap()
)

/** Furthest observed HTTP stage on each local address. */
enum class TeslaConnectionStage { TCP, PAGE, PAIRED, STREAM }
