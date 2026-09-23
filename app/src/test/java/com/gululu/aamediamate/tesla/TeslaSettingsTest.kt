package com.gululu.aamediamate.tesla

import android.content.Context
import com.gululu.aamediamate.SettingsManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TeslaSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun `display settings never refresh Android Auto or enable sharing`() {
        val before = SettingsManager.playbackSettingsSignature(context)
        TeslaSettings(showArtwork = false, offsetMs = 400, largeText = true).save(context)
        assertEquals(before, SettingsManager.playbackSettingsSignature(context))
        assertFalse(SettingsManager.affectsPlayback("tesla_large_text"))
        assertFalse(TeslaDisplayService.status.value.running)
        assertTrue(TeslaDisplayService.status.value.pairingCode.isEmpty())
    }

    @Test fun `backup restores visual preferences but ignores running state and tokens`() {
        TeslaSettings(showArtwork = false, offsetMs = 500).save(context)
        val backup = SettingsManager.exportBackupSettings(context, false)
        assertFalse(backup.has("tesla_enabled"))
        assertFalse(backup.has("tesla_session"))
        reset()
        SettingsManager.importBackupSettings(context, backup.put("tesla_enabled", true).put("tesla_session", "secret"))
        assertFalse(TeslaSettings.read(context).showArtwork)
        assertEquals(500, TeslaSettings.read(context).offsetMs)
        assertFalse(TeslaDisplayService.status.value.running)
        assertFalse(SettingsManager.exportBackupSettings(context, false).has("tesla_session"))
    }

    @Test fun `invalid backup rejects entire import`() {
        try {
            SettingsManager.importBackupSettings(context, JSONObject().put("tesla_show_artwork", false).put("tesla_port", 80))
            fail("Expected validation failure")
        } catch (_: IllegalArgumentException) { }
        assertTrue(TeslaSettings.read(context).showArtwork)
    }
}
