package com.gululu.aamediamate.tesla

import android.content.Context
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
class TeslaPlaybackRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Before fun setup() {
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit().clear().commit()
        mockkObject(LyricCache)
    }
    @After fun teardown() { unmockkObject(LyricCache) }
    private fun info(title: String, playing: Boolean = true) = MediaInfo("music", "Music", title, "Artist", "Album", 180000, 1000, playing, null, null)

    @Test fun `old track lyrics cannot overwrite a new track`() = runTest {
        val oldResponse = CompletableDeferred<List<LyricLine>>()
        coEvery { LyricCache.getOrFetchLyrics(any(), "old", any(), any()) } coAnswers { oldResponse.await() }
        coEvery { LyricCache.getOrFetchLyrics(any(), "new", any(), any()) } returns listOf(LyricLine(1f, "new lyric"))
        val repository = TeslaPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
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
        coEvery { LyricCache.getOrFetchLyrics(any(), any(), any(), any()) } returns listOf(LyricLine(0f, "line"))
        val repository = TeslaPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            repository.accept(info("song"), true)
            advanceUntilIdle()
            val lyrics = repository.content.lyrics
            assertTrue(lyrics.contains("line"))
            repository.accept(info("song", false), true)
            assertEquals(lyrics, repository.content.lyrics)
            assertFalse(JSONObject(repository.content.state).getBoolean("playing"))
            coVerify(exactly = 1) { LyricCache.getOrFetchLyrics(any(), any(), any(), any()) }
            repository.accept(null, false)
            assertEquals("[]", repository.content.lyrics)
            assertEquals("", repository.content.trackId)
        } finally { repository.close() }
    }

    @Test fun `hidden lyrics do not fetch and visual changes keep track identity`() = runTest {
        TeslaSettings(showLyrics = false).save(context)
        val repository = TeslaPlaybackRepository(context, this, StandardTestDispatcher(testScheduler)) {}
        try {
            repository.accept(info("song"), true)
            val track = repository.content.trackId
            TeslaSettings(showLyrics = false, largeText = true, offsetMs = 500).save(context)
            repository.refreshSettings(false)
            advanceUntilIdle()
            assertEquals(track, repository.content.trackId)
            assertEquals(500, JSONObject(repository.content.state).getInt("effectiveOffsetMs"))
            coVerify(exactly = 0) { LyricCache.getOrFetchLyrics(any(), any(), any(), any()) }
        } finally { repository.close() }
    }
}
