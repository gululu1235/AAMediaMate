package com.gululu.aamediamate.lyrics

import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCleanupManagerTest {

    @Test
    fun `applyRules cleans artist and title by field`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "artist",
                name = "Lossless",
                field = LyricsCleanupField.ARTIST,
                pattern = """(?i)\s*[•·-]?\s*Lossless\s*$"""
            ),
            LyricsCleanupRule(
                id = "title",
                name = "Live",
                field = LyricsCleanupField.TITLE,
                pattern = """\s*\(Live\)$"""
            )
        )

        val (title, artist) = LyricsCleanupManager.applyRules(
            title = "Upbeat (Live)",
            artist = "Green Day • Lossless",
            rules = rules
        )

        assertEquals("Upbeat", title)
        assertEquals("Green Day", artist)
    }

    @Test
    fun `applyRules ignores disabled and invalid rules`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "disabled",
                name = "Disabled",
                field = LyricsCleanupField.ARTIST,
                pattern = """Lossless""",
                isEnabled = false
            ),
            LyricsCleanupRule(
                id = "invalid",
                name = "Invalid",
                field = LyricsCleanupField.ARTIST,
                pattern = """[unclosed"""
            )
        )

        val (title, artist) = LyricsCleanupManager.applyRules(
            title = "Song",
            artist = "Artist Lossless",
            rules = rules
        )

        assertEquals("Song", title)
        assertEquals("Artist Lossless", artist)
    }

    @Test
    fun `extract rule splits SiriusXM title into artist and title only for matching app`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "default_siriusxm_title",
                name = "SiriusXM",
                field = LyricsCleanupField.TITLE,
                action = LyricsCleanupAction.EXTRACT,
                pattern = """^\s*(?<artist>.+?)\s*[•·]\s*(?<title>.+?)(?:\s*\(\d{2,4}\))?\s*$""",
                packageName = "com.sirius"
            )
        )

        val cases = listOf(
            "Sarah McLachlan • Angel (98)" to ("Angel" to "Sarah McLachlan"),
            "Seal • Crazy (91)" to ("Crazy" to "Seal"),
            "Flo Rida/T-Pain • Low (08)" to ("Low" to "Flo Rida/T-Pain"),
            "Queen • Bohemian Rhapsody (1975)" to ("Bohemian Rhapsody" to "Queen"),
            "Artist • Song (Remix) (98)" to ("Song (Remix)" to "Artist"),
            "Artist • Song" to ("Song" to "Artist")
        )

        cases.forEach { (rawTitle, expected) ->
            val result = LyricsCleanupManager.applyRules(
                title = rawTitle,
                artist = "90s-2Ks Pop, Hip-Hop/R&B",
                rules = rules,
                packageName = "com.sirius"
            )
            assertEquals("Failed for $rawTitle", expected, result)
        }

        // Unmatched regular SiriusXM metadata stays untouched.
        assertEquals(
            "Angel" to "Sarah McLachlan",
            LyricsCleanupManager.applyRules(
                title = "Angel",
                artist = "Sarah McLachlan",
                rules = rules,
                packageName = "com.sirius"
            )
        )

        // Other apps do not trigger com.sirius-scoped rules.
        assertEquals(
            "Sarah McLachlan • Angel (98)" to "90s-2Ks Pop, Hip-Hop/R&B",
            LyricsCleanupManager.applyRules(
                title = "Sarah McLachlan • Angel (98)",
                artist = "90s-2Ks Pop, Hip-Hop/R&B",
                rules = rules,
                packageName = "com.spotify.music"
            )
        )
    }

    @Test
    fun `extract rule chains with subsequent remove rules`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "extract",
                name = "Extract",
                field = LyricsCleanupField.TITLE,
                action = LyricsCleanupAction.EXTRACT,
                pattern = """^\s*(?<artist>.+?)\s*-\s*(?<title>.+?)\s*$""",
                packageName = "com.example.radio"
            ),
            LyricsCleanupRule(
                id = "strip_suffix",
                name = "Strip Official Video",
                field = LyricsCleanupField.TITLE,
                action = LyricsCleanupAction.REMOVE,
                pattern = """(?i)\s*\(Official Video\)\s*$"""
            )
        )

        val result = LyricsCleanupManager.applyRules(
            title = "Coldplay - Yellow (Official Video)",
            artist = "Radio Station",
            rules = rules,
            packageName = "com.example.radio"
        )

        assertEquals("Yellow" to "Coldplay", result)
    }

    @Test
    fun `hasExtractNamedGroup validates title and artist capture groups`() {
        assertTrue(LyricsCleanupManager.hasExtractNamedGroup("""(?<artist>.+) - (?<title>.+)"""))
        assertTrue(LyricsCleanupManager.hasExtractNamedGroup("""(?<title>.+)"""))
        assertTrue(LyricsCleanupManager.hasExtractNamedGroup("""(?<artist>.+)"""))
        assertFalse(LyricsCleanupManager.hasExtractNamedGroup("""(?<other>.+)"""))
        assertFalse(LyricsCleanupManager.hasExtractNamedGroup("""(.+) - (.+)"""))
    }
}
