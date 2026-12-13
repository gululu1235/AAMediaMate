package com.gululu.aamediamate

import android.content.Context
import androidx.core.content.edit
import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SettingsManagerLyricsCleanupTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `getLyricsCleanupRules seeds default Lossless and SiriusXM rules on first read`() {
        val rules = SettingsManager.getLyricsCleanupRules(context)

        assertEquals(2, rules.size)
        assertEquals("Lossless", rules[0].name)
        assertEquals(LyricsCleanupField.ARTIST, rules[0].field)
        assertEquals(LyricsCleanupAction.REMOVE, rules[0].action)
        assertNull(rules[0].packageName)
        assertEquals(true, rules[0].isEnabled)

        assertEquals("SiriusXM", rules[1].name)
        assertEquals(LyricsCleanupField.TITLE, rules[1].field)
        assertEquals(LyricsCleanupAction.EXTRACT, rules[1].action)
        assertEquals("com.sirius", rules[1].packageName)
        assertEquals(true, rules[1].isEnabled)
    }

    @Test
    fun `saveLyricsCleanupRules preserves order, action, and app scope`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "artist",
                name = "Artist suffix",
                field = LyricsCleanupField.ARTIST,
                pattern = """\s*Suffix$""",
                isEnabled = true
            ),
            LyricsCleanupRule(
                id = "title_extract",
                name = "SiriusXM",
                field = LyricsCleanupField.TITLE,
                pattern = """^\s*(?<artist>.+?)\s*[•·]\s*(?<title>.+?)\s*$""",
                isEnabled = false,
                action = LyricsCleanupAction.EXTRACT,
                packageName = "com.sirius"
            )
        )

        SettingsManager.saveLyricsCleanupRules(context, rules)

        val restored = SettingsManager.getLyricsCleanupRules(context)

        assertEquals(rules, restored)
    }

    @Test
    fun `legacy saved cleanup rules without action or packageName default to global REMOVE`() {
        val legacyJson = JSONArray().put(
            JSONObject()
                .put("id", "legacy")
                .put("name", "Legacy")
                .put("field", "ARTIST")
                .put("pattern", """\s*Lossless$""")
                .put("isEnabled", true)
        )
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit(commit = true) {
            putString("lyrics_cleanup_rules", legacyJson.toString())
        }

        val restored = SettingsManager.getLyricsCleanupRules(context)
        assertEquals(1, restored.size)
        assertEquals(LyricsCleanupAction.REMOVE, restored[0].action)
        assertNull(restored[0].packageName)
    }

    @Test
    fun `backup export and import preserve action and packageName on cleanup rules`() {
        val rules = listOf(
            LyricsCleanupRule(
                id = "sirius",
                name = "SiriusXM",
                field = LyricsCleanupField.TITLE,
                pattern = """^\s*(?<artist>.+?)\s*[•·]\s*(?<title>.+?)\s*$""",
                isEnabled = true,
                action = LyricsCleanupAction.EXTRACT,
                packageName = "com.sirius"
            )
        )
        SettingsManager.saveLyricsCleanupRules(context, rules)

        val backup = SettingsManager.exportBackupSettings(context, includeSecrets = false)
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit(commit = true) { clear() }

        SettingsManager.importBackupSettings(context, backup)
        assertEquals(rules, SettingsManager.getLyricsCleanupRules(context))
    }
}
