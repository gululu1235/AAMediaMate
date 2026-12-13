package com.gululu.aamediamate

import android.content.Context
import android.content.res.Configuration
import com.gululu.aamediamate.models.LanguageOption
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SettingsManagerChineseConversionTest {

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
    fun `explicit Traditional Chinese preference converts lyrics to Traditional by default`() {
        SettingsManager.setLanguagePreference(context, LanguageOption.TRADITIONAL_CHINESE)

        assertEquals(ChineseScript.TRADITIONAL, SettingsManager.getEffectiveChineseScript(context))
        assertTrue(SettingsManager.getTraditionalizeEnabled(context))
        assertEquals(
            LyricsChineseConversion.TO_TRADITIONAL,
            SettingsManager.getLyricsChineseConversion(context)
        )
    }

    @Test
    fun `disabling traditionalize in Traditional Chinese keeps original lyrics`() {
        SettingsManager.setLanguagePreference(context, LanguageOption.TRADITIONAL_CHINESE)
        SettingsManager.setTraditionalizeEnabled(context, false)

        assertEquals(
            LyricsChineseConversion.NONE,
            SettingsManager.getLyricsChineseConversion(context)
        )
    }

    @Test
    fun `explicit Simplified Chinese preference converts to Simplified when enabled and preserves when disabled`() {
        SettingsManager.setLanguagePreference(context, LanguageOption.SIMPLIFIED_CHINESE)

        assertEquals(ChineseScript.SIMPLIFIED, SettingsManager.getEffectiveChineseScript(context))
        assertEquals(
            LyricsChineseConversion.TO_SIMPLIFIED,
            SettingsManager.getLyricsChineseConversion(context)
        )

        SettingsManager.setSimplifyEnabled(context, false)
        assertEquals(
            LyricsChineseConversion.NONE,
            SettingsManager.getLyricsChineseConversion(context)
        )
    }

    @Test
    fun `English preference does not force Chinese script conversion`() {
        SettingsManager.setLanguagePreference(context, LanguageOption.ENGLISH)

        assertNull(SettingsManager.getEffectiveChineseScript(context))
        assertEquals(
            LyricsChineseConversion.NONE,
            SettingsManager.getLyricsChineseConversion(context)
        )
    }

    @Test
    fun `system language resolves Traditional and Simplified Chinese locales`() {
        SettingsManager.setLanguagePreference(context, LanguageOption.SYSTEM)

        val twContext = contextWithLocale(Locale.forLanguageTag("zh-TW"))
        assertEquals(ChineseScript.TRADITIONAL, SettingsManager.getEffectiveChineseScript(twContext))
        assertEquals(
            LyricsChineseConversion.TO_TRADITIONAL,
            SettingsManager.getLyricsChineseConversion(twContext)
        )

        val hkContext = contextWithLocale(Locale.forLanguageTag("zh-HK"))
        assertEquals(ChineseScript.TRADITIONAL, SettingsManager.getEffectiveChineseScript(hkContext))

        val cnContext = contextWithLocale(Locale.forLanguageTag("zh-CN"))
        assertEquals(ChineseScript.SIMPLIFIED, SettingsManager.getEffectiveChineseScript(cnContext))
        assertEquals(
            LyricsChineseConversion.TO_SIMPLIFIED,
            SettingsManager.getLyricsChineseConversion(cnContext)
        )

        val enContext = contextWithLocale(Locale.US)
        assertNull(SettingsManager.getEffectiveChineseScript(enContext))
        assertEquals(
            LyricsChineseConversion.NONE,
            SettingsManager.getLyricsChineseConversion(enContext)
        )
    }

    @Test
    fun `resolveChineseScript prioritizes explicit script over region`() {
        assertEquals(ChineseScript.TRADITIONAL, SettingsManager.resolveChineseScript("zh", "", "Hant"))
        assertEquals(ChineseScript.SIMPLIFIED, SettingsManager.resolveChineseScript("zh", "HK", "Hans"))
        assertEquals(ChineseScript.TRADITIONAL, SettingsManager.resolveChineseScript("zh", "MO", ""))
        assertEquals(ChineseScript.SIMPLIFIED, SettingsManager.resolveChineseScript("zh", "SG", ""))
        assertNull(SettingsManager.resolveChineseScript("en", "TW", ""))
    }

    @Test
    fun `traditionalize preference is exported and restored in backup`() {
        SettingsManager.setTraditionalizeEnabled(context, false)

        val backup = SettingsManager.exportBackupSettings(context, includeSecrets = false)
        assertFalse(backup.getBoolean("traditionalize_chinese"))

        SettingsManager.setTraditionalizeEnabled(context, true)
        SettingsManager.importBackupSettings(context, JSONObject().put("traditionalize_chinese", false))
        assertFalse(SettingsManager.getTraditionalizeEnabled(context))
    }

    @Test
    fun `traditionalize and language changes affect playback settings signature`() {
        val initial = SettingsManager.playbackSettingsSignature(context)

        SettingsManager.setTraditionalizeEnabled(context, false)
        val afterTraditionalize = SettingsManager.playbackSettingsSignature(context)
        assertNotEquals(initial, afterTraditionalize)
        assertTrue(SettingsManager.affectsPlayback("traditionalize_chinese"))

        SettingsManager.setLanguagePreference(context, LanguageOption.TRADITIONAL_CHINESE)
        val afterLanguage = SettingsManager.playbackSettingsSignature(context)
        assertNotEquals(afterTraditionalize, afterLanguage)
        assertTrue(SettingsManager.affectsPlayback("language_pref"))
    }

    private fun contextWithLocale(locale: Locale): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
