package com.gululu.aamediamate.localhttp

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.core.graphics.scale
import com.gululu.aamediamate.MediaInformationRetriever
import com.gululu.aamediamate.lyrics.LyricCache
import com.gululu.aamediamate.lyrics.LyricsRepository
import com.gululu.aamediamate.models.MediaInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

internal data class LocalHttpContent(
    val state: String = "{}",
    val trackId: String = "",
    val lyricsRevision: Long = 0,
    val lyrics: String = "[]",
    val artworkRevision: Long = 0,
    val artwork: ByteArray? = null
)

/** Publishes original metadata and complete lyrics; all mutations are confined to the main thread. */
internal class LocalHttpPlaybackRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val onChanged: (String) -> Unit
) {
    @Volatile var content = LocalHttpContent()
        private set
    private val sessionId = UUID.randomUUID().toString()
    private var sequence = 0L
    private var info: MediaInfo? = null
    private var positionKnown = false
    private var trackKey: String? = null
    private var trackId = ""
    private var generation = 0L
    private var lyricJob: Job? = null
    private var artJob: Job? = null
    private var artSource: Bitmap? = null
    private var artworkLoading = false
    private var lyricsStatus = "waiting"
    private var settings = LocalHttpSettings.read(context)
    private val edits = scope.launch {
        LyricsRepository.lyricsUpdatedFlow.collect { key ->
            val current = info
            if (current != null && (key == LyricsRepository.ALL_LYRICS || key == LyricsRepository.keyFor(current.title, current.artist))) loadLyrics()
        }
    }

    init { publish() }

    fun accept(next: MediaInfo?, known: Boolean) {
        val nextKey = next?.let(MediaSourceClock::trackKey)
        val changed = nextKey != trackKey
        info = next
        positionKnown = known
        if (changed) {
            trackKey = nextKey
            trackId = if (next == null) "" else UUID.randomUUID().toString()
            generation++
            lyricJob?.cancel()
            artJob?.cancel()
            artSource = null
            artworkLoading = false
            content = LocalHttpContent(trackId = trackId, lyricsRevision = content.lyricsRevision + 1,
                artworkRevision = content.artworkRevision + 1)
        }
        val bitmap = next?.albumArt
        // Some players briefly omit artwork or send a fresh copy on metadata updates.
        if (bitmap != null && bitmap !== artSource) loadArtwork(bitmap)
        if (changed) loadLyrics()
        publish()
    }

    fun refreshSettings(reloadLyrics: Boolean) {
        val next = LocalHttpSettings.read(context)
        val lyricsChanged = next.showLyrics != settings.showLyrics
        val artChanged = next.showArtwork != settings.showArtwork
        settings = next
        if (reloadLyrics || lyricsChanged) loadLyrics()
        if (artChanged) loadArtwork(info?.albumArt)
        publish()
    }

    private fun loadLyrics() {
        lyricJob?.cancel()
        content = content.copy(lyrics = "[]", lyricsRevision = content.lyricsRevision + 1)
        val source = info
        lyricsStatus = when {
            !settings.showLyrics -> "disabled"
            source == null -> "waiting"
            source.title.isBlank() -> "missing"
            else -> "loading"
        }
        publish()
        if (lyricsStatus != "loading" || source == null) return
        val requestGeneration = generation
        lyricJob = scope.launch {
            try {
                val lines = LyricCache.getOrFetchLyrics(
                    context,
                    source.title,
                    source.artist,
                    source.duration.toString(),
                    source.appPackageName
                )
                ensureActive()
                if (requestGeneration != generation) return@launch
                val json = withContext(workDispatcher) {
                    JSONArray().apply {
                        lines.take(10000).forEach { line ->
                            put(JSONObject().put("timeMs", (line.timeSec * 1000).toLong()).put("text", line.text.take(4000)))
                        }
                    }.toString()
                }
                content = content.copy(lyrics = json, lyricsRevision = content.lyricsRevision + 1)
                lyricsStatus = if (lines.isEmpty()) "missing" else "ready"
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { lyricsStatus = "error" }
            publish()
        }
    }

    private fun loadArtwork(bitmap: Bitmap?) {
        artJob?.cancel()
        artSource = bitmap
        artworkLoading = false
        if (bitmap == null || !settings.showArtwork) {
            if (content.artwork != null) {
                content = content.copy(artwork = null, artworkRevision = content.artworkRevision + 1)
            }
            return
        }
        artworkLoading = content.artwork == null
        val requestGeneration = generation
        artJob = scope.launch {
            val bytes = withContext(workDispatcher) {
                runCatching {
                    val ratio = minOf(1f, 640f / maxOf(bitmap.width, bitmap.height))
                    val scaled = bitmap.scale((bitmap.width * ratio).toInt().coerceAtLeast(1),
                        (bitmap.height * ratio).toInt().coerceAtLeast(1), true)
                    try {
                        ByteArrayOutputStream().use { output ->
                            if (scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)) output.toByteArray() else null
                        }
                    }
                    finally { if (scaled !== bitmap) scaled.recycle() }
                }.getOrNull()
            }
            ensureActive()
            if (requestGeneration == generation) {
                artworkLoading = false
                val previous = content.artwork
                if (bytes != null && (previous == null || !previous.contentEquals(bytes))) {
                    content = content.copy(artwork = bytes, artworkRevision = content.artworkRevision + 1)
                }
                publish()
            }
        }
    }

    private fun publish() {
        val source = info
        val now = SystemClock.elapsedRealtime()
        val json = JSONObject().apply {
            put("protocolVersion", 1); put("sessionId", sessionId); put("sequence", ++sequence)
            put("trackId", trackId); put("title", source?.title.orEmpty()); put("artist", source?.artist.orEmpty())
            put("album", source?.album.orEmpty()); put("durationMs", source?.duration ?: 0)
            put("positionMs", source?.let { MediaInformationRetriever.getEstimatedPositionMs(it, now) } ?: 0)
            put("anchorElapsedMs", now); put("playbackSpeed", source?.playbackSpeed ?: 0f)
            put("playing", source?.isPlaying == true); put("positionKnown", positionKnown)
            put("lyricsStatus", lyricsStatus); put("lyricsRevision", content.lyricsRevision)
            put("artworkRevision", content.artworkRevision); put("hasArtwork", content.artwork != null)
            put("artworkLoading", artworkLoading)
            put("effectiveOffsetMs", settings.effectiveOffset(context)); put("display", settings.toJson())
        }.toString()
        content = content.copy(state = json, trackId = trackId)
        onChanged(json)
    }

    fun close() { generation++; edits.cancel(); lyricJob?.cancel(); artJob?.cancel(); artSource = null; info = null; content = LocalHttpContent() }
}
