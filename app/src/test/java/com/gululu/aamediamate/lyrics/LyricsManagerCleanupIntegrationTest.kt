package com.gululu.aamediamate.lyrics

import android.content.Context
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import com.gululu.aamediamate.data.LyricsProviderConfig
import com.gululu.aamediamate.lyrics.providers.LyricsProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Test

class LyricsManagerCleanupIntegrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = mockk(relaxed = true)
        mockkObject(SettingsManager)
    }

    @After
    fun tearDown() {
        unmockkObject(SettingsManager)
    }

    @Test
    fun `getLyricsLrt cleans artist only for automatic search`() = runTest {
        var capturedTitle = ""
        var capturedArtist = ""

        val provider = object : LyricsProvider {
            override suspend fun getLyricsLrc(
                context: Context,
                title: String,
                artist: String,
                duration: String
            ): String? {
                capturedTitle = title
                capturedArtist = artist
                return "[00:01.00]Line"
            }
        }

        every { SettingsManager.getLyricsCleanupRules(context) } returns listOf(
            LyricsCleanupRule(
                id = "default_lossless_artist",
                name = "Lossless",
                field = LyricsCleanupField.ARTIST,
                pattern = """(?i)\s*[•·-]?\s*Lossless\s*$"""
            )
        )
        every { SettingsManager.getEnabledProvidersInOrder(context) } returns listOf(
            LyricsProviderConfig(
                id = "test",
                name = "Test",
                descriptionRes = 0,
                isEnabled = true,
                priority = 1,
                provider = provider
            )
        )

        val result = LyricsManager.getLyricsLrt(
            context = context,
            title = "Upbeat",
            artist = "Green Day • Lossless",
            duration = "180"
        )

        assertEquals("[00:01.00]Line", result)
        assertEquals("Upbeat", capturedTitle)
        assertEquals("Green Day", capturedArtist)
    }

    @Test
    fun `getLyricsLrt applies per-app SiriusXM extract rule`() = runTest {
        var capturedTitle = ""
        var capturedArtist = ""

        val provider = object : LyricsProvider {
            override suspend fun getLyricsLrc(
                context: Context,
                title: String,
                artist: String,
                duration: String
            ): String? {
                capturedTitle = title
                capturedArtist = artist
                return "[00:01.00]In the arms of the angel"
            }
        }

        every { SettingsManager.getLyricsCleanupRules(context) } returns listOf(
            LyricsCleanupRule(
                id = "default_siriusxm_title",
                name = "SiriusXM",
                field = LyricsCleanupField.TITLE,
                pattern = """^\s*(?<artist>.+?)\s*[•·]\s*(?<title>.+?)(?:\s*\(\d{2,4}\))?\s*$""",
                action = LyricsCleanupAction.EXTRACT,
                packageName = "com.sirius"
            )
        )
        every { SettingsManager.getEnabledProvidersInOrder(context) } returns listOf(
            LyricsProviderConfig(
                id = "test",
                name = "Test",
                descriptionRes = 0,
                isEnabled = true,
                priority = 1,
                provider = provider
            )
        )

        val result = LyricsManager.getLyricsLrt(
            context = context,
            title = "Sarah McLachlan • Angel (98)",
            artist = "90s-2Ks Pop, Hip-Hop/R&B",
            duration = "270000",
            appPackageName = "com.sirius"
        )

        assertEquals("[00:01.00]In the arms of the angel", result)
        assertEquals("Angel", capturedTitle)
        assertEquals("Sarah McLachlan", capturedArtist)
    }
}
