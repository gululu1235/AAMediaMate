package com.gululu.aamediamate.localhttp

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.gululu.aamediamate.MediaBridgeSessionManager
import com.gululu.aamediamate.MediaInformationRetriever
import com.gululu.aamediamate.MediaNotificationListener
import com.gululu.aamediamate.models.MediaInfo
import kotlin.math.abs

/** Observes original sessions without creating a session or applying Android Auto filters. Main-thread owned. */
internal class MediaSourceObserver(
    private val context: Context,
    private val decorateArtwork: Boolean = false,
    private val onChanged: (MediaInfo?, Boolean) -> Unit
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaNotificationListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private var selected: MediaController? = null
    private var registered = false
    private var closed = false
    private val clock = MediaSourceClock()
    private var metadataAt = 0L
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { refreshControllers() }

    fun start() { refreshControllers() }

    fun refreshControllers() {
        if (closed) return
        try {
            if (!registered) {
                manager.addOnActiveSessionsChangedListener(listener, component, handler)
                registered = true
            }
            val controllers = manager.getActiveSessions(component).filter { it.packageName != context.packageName }
            callbacks.keys.filter { old -> controllers.none { it.sessionToken == old.sessionToken } }.toList().forEach {
                runCatching { it.unregisterCallback(callbacks.remove(it)!!) }
            }
            controllers.filter { candidate -> callbacks.keys.none { it.sessionToken == candidate.sessionToken } }.forEach { controller ->
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        if (controller.sessionToken == selected?.sessionToken) metadataAt = SystemClock.elapsedRealtime()
                        sample()
                    }
                    override fun onPlaybackStateChanged(state: PlaybackState?) { sample() }
                    override fun onSessionDestroyed() { refreshControllers() }
                }
                controller.registerCallback(callback, handler)
                callbacks[controller] = callback
            }
            sample()
        } catch (_: SecurityException) {
            unregister()
            selected = null
            clock.clear()
            onChanged(null, false)
        }
    }

    fun sample() {
        if (closed) return
        val controllers = callbacks.keys.toList()
        val current = controllers.firstOrNull { it.sessionToken == selected?.sessionToken }
        val next = selectPreferredSource(controllers, current,
            isPlaying = { it.playbackState?.state == PlaybackState.STATE_PLAYING }, hasMedia = { it.metadata != null })
        if (next?.sessionToken != selected?.sessionToken) {
            clock.clear()
            metadataAt = 0
        }
        selected = next
        val info = next?.let {
            runCatching { MediaInformationRetriever.buildMediaInfoFromController(context, it, decorateArtwork) }.getOrNull()
        }
        val positionKnown = next?.playbackState?.position?.let { it >= 0 } == true
        onChanged(info?.let { clock.normalize(it, metadataAt) }, positionKnown)
    }

    fun close() {
        closed = true
        unregister()
        selected = null
        clock.clear()
    }

    private fun unregister() {
        if (registered) runCatching { manager.removeOnActiveSessionsChangedListener(listener) }
        registered = false
        callbacks.forEach { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        callbacks.clear()
    }

    companion object {
        internal fun <T> selectPreferredSource(candidates: List<T>, current: T?, isPlaying: (T) -> Boolean, hasMedia: (T) -> Boolean): T? {
            val retained = current?.takeIf { it in candidates }
            return retained?.takeIf(isPlaying) ?: candidates.firstOrNull(isPlaying)
                ?: retained ?: candidates.firstOrNull(hasMedia)
        }
    }
}

/** Keeps an old track's carried position from jumping a new track to its final lyric. */
internal class MediaSourceClock {
    private var previous: MediaInfo? = null
    private var correctionAt: Long? = null
    private var correctedKey: String? = null
    private var correctedStateAt = 0L

    fun normalize(info: MediaInfo, metadataAt: Long): MediaInfo {
        val now = info.retrievedAtElapsedRealtimeMs
        val key = trackKey(info)
        if (correctedKey != key) correctionAt = null
        val projected = correctionAt?.let { ((now - it).coerceAtLeast(0) * info.playbackSpeed).toLong() } ?: 0
        val stale = MediaBridgeSessionManager.shouldTreatPositionAsStaleAfterMediaChange(previous, info, metadataAt, now)
        if (stale && correctionAt == null) {
            correctionAt = now
            correctedKey = key
            correctedStateAt = info.playbackStateUpdateTimeMs
        } else if (correctionAt != null && (!info.isPlaying || abs(info.position - projected) <= 5000 || info.position <= 10000 ||
                    (info.playbackStateUpdateTimeMs > correctedStateAt && info.playbackStateUpdateTimeMs >= metadataAt))) {
            correctionAt = null
        }
        return info.copy(position = correctionAt?.let { ((now - it).coerceAtLeast(0) * info.playbackSpeed).toLong() } ?: info.position)
            .also { previous = it }
    }

    fun clear() { previous = null; correctionAt = null; correctedKey = null; correctedStateAt = 0L }

    companion object {
        fun trackKey(info: MediaInfo): String = listOf(info.appPackageName, info.mediaId.orEmpty(), info.title, info.artist).joinToString("\u0000")
    }
}
