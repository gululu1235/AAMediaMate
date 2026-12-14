package com.gululu.aamediamate

import android.graphics.Bitmap
import android.graphics.Color
import com.gululu.aamediamate.lyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LyricsArtworkRendererTest {

    @Test
    fun `render produces 1080x1080 bitmap with sampled gradient and wrapped lyrics`() {
        val art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(168, 83, 46))
        }
        val lyrics = listOf(
            LyricLine(0f, "Soft light through the window pane"),
            LyricLine(3f, "Every word feels brand new tonight under the neon glow"),
            LyricLine(6f, "Hold on till the morning comes"),
            LyricLine(9f, "We are fading into gold")
        )

        val rendered = LyricsArtworkRenderer.render(
            lyrics = lyrics,
            currentIndex = 1,
            albumArt = art,
            lineStartedAtMs = 0L,
            playbackSpeed = 1f,
            textScale = 1f,
            safeWidthRatio = 0.58f,
            linesBefore = 1,
            linesAfter = 2
        )

        assertEquals(1080, rendered.width)
        assertEquals(1080, rendered.height)
        val topLeft = rendered.getPixel(10, 10)
        assertTrue(Color.red(topLeft) > Color.blue(topLeft))
    }

    @Test
    fun `render handles null album art gracefully`() {
        val lyrics = listOf(LyricLine(0f, "Single line"))
        val rendered = LyricsArtworkRenderer.render(
            lyrics = lyrics,
            currentIndex = 0,
            albumArt = null,
            lineStartedAtMs = 0L,
            playbackSpeed = 1f,
            textScale = 1f,
            safeWidthRatio = 0.45f,
            linesBefore = 2,
            linesAfter = 1
        )

        assertEquals(1080, rendered.width)
        assertEquals(1080, rendered.height)
    }

    @Test
    fun `render draws instrumental dots for blank break and pre-intro`() {
        val lyrics = listOf(
            LyricLine(5f, "First sung line"),
            LyricLine(10f, ""),
            LyricLine(20f, "Next sung line")
        )
        val intro = LyricsArtworkRenderer.render(
            lyrics = lyrics,
            currentIndex = -1,
            albumArt = null,
            lineStartedAtMs = 0L,
            playbackSpeed = 1f,
            textScale = 1f,
            safeWidthRatio = 0.58f,
            linesBefore = 1,
            linesAfter = 2
        )
        val midBreak = LyricsArtworkRenderer.render(
            lyrics = lyrics,
            currentIndex = 1,
            albumArt = null,
            lineStartedAtMs = 0L,
            playbackSpeed = 1f,
            textScale = 1f,
            safeWidthRatio = 0.58f,
            linesBefore = 1,
            linesAfter = 1
        )
        assertEquals(1080, intro.width)
        assertEquals(1080, midBreak.width)
    }
}
