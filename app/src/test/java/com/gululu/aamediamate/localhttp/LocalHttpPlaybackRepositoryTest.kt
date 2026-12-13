package com.gululu.aamediamate.localhttp

import android.content.Context
import android.graphics.Bitmap
import com.gululu.aamediamate.lyrics.LyricCache
import com.gululu.aamediamate.lyrics.LyricLine
import com.gululu.aamediamate.models.MediaInfo
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LocalHttpPlaybackRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Before fun setup() {
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit().clear().commit()
        mockkObject(LyricCache)
    }
    @After fun teardown() { unmockkObject(LyricCache) }
    private fun info(title: String, playing: Boolean = true) = MediaInfo("music", "Music", title, "Artist", "Album", 180000, 1000, playing, null, null)

    @Test fun `old track lyrics cannot overwrite a new track`() = runTest {
        val oldResponse = CompletableDeferred<List<LyricLine>>()
        coEvery { LyricCache.getOrFetchLyrics(any(), "old", any(), any(), any()) } coAnswers { oldResponse.await() }
        coEvery { LyricCache.getOrFetchLyrics(any(), "new", any(), any(), any()) } returns listOf(LyricLine(1f, "new lyric"))
        val repository = LocalHttpPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            repository.accept(info("old"), true)
            runCurrent()
            val oldTrack = repository.content.trackId
            repository.accept(info("new"), true)
            oldResponse.complete(listOf(LyricLine(0f, "old lyric")))
            advanceUntilIdle()
            assertNotEquals(oldTrack, repository.content.trackId)
            assertEquals("new", JSONObject(repository.content.state).getString("title"))
            assertTrue(repository.content.lyrics.contains("new lyric"))
            assertFalse(repository.content.lyrics.contains("old lyric"))
        } finally { repository.close() }
    }

    @Test fun `pause retains lyrics and source removal clears all media`() = runTest {
        coEvery { LyricCache.getOrFetchLyrics(any(), any(), any(), any(), any()) } returns listOf(LyricLine(0f, "line"))
        val repository = LocalHttpPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            repository.accept(info("song"), true)
            advanceUntilIdle()
            val lyrics = repository.content.lyrics
            assertTrue(lyrics.contains("line"))
            repository.accept(info("song", false), true)
            assertEquals(lyrics, repository.content.lyrics)
            assertFalse(JSONObject(repository.content.state).getBoolean("playing"))
            coVerify(exactly = 1) { LyricCache.getOrFetchLyrics(any(), any(), any(), any(), any()) }
            repository.accept(null, false)
            assertEquals("[]", repository.content.lyrics)
            assertEquals("", repository.content.trackId)
        } finally { repository.close() }
    }

    @Test fun `hidden lyrics do not fetch and visual changes keep track identity`() = runTest {
        LocalHttpSettings(showLyrics = false).save(context)
        val repository = LocalHttpPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            repository.accept(info("song"), true)
            val track = repository.content.trackId
            LocalHttpSettings(showLyrics = false, largeText = true, offsetMs = 500).save(context)
            repository.refreshSettings(false)
            advanceUntilIdle()
            assertEquals(track, repository.content.trackId)
            assertEquals(500, JSONObject(repository.content.state).getInt("effectiveOffsetMs"))
            coVerify(exactly = 0) { LyricCache.getOrFetchLyrics(any(), any(), any(), any(), any()) }
        } finally { repository.close() }
    }

    @Test fun `same artwork bytes and transient missing artwork keep the current revision`() = runTest {
        LocalHttpSettings(showLyrics = false).save(context)
        val repository = LocalHttpPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            // Compress two distinct bitmap instances with identical pixels.
            val first = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            val duplicate = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            repository.accept(info("song").copy(albumArt = first), true)
            advanceUntilIdle()
            val ready = repository.content
            assertNotNull(ready.artwork)

            repository.accept(info("song").copy(albumArt = duplicate), true)
            assertSame(ready.artwork, repository.content.artwork)
            advanceUntilIdle()
            assertEquals(ready.artworkRevision, repository.content.artworkRevision)
            repository.accept(info("song"), true)
            assertSame(ready.artwork, repository.content.artwork)

            repository.accept(info("new song"), true)
            assertNull(repository.content.artwork)
            assertFalse(JSONObject(repository.content.state).getBoolean("artworkLoading"))
        } finally { repository.close() }
    }
}
