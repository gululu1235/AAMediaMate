package com.gululu.aamediamate.localhttp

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
class LocalHttpSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun `display settings never refresh Android Auto or enable sharing`() {
        val before = SettingsManager.playbackSettingsSignature(context)
        LocalHttpSettings(showArtwork = false, offsetMs = 400, largeText = true).save(context)
        assertEquals(before, SettingsManager.playbackSettingsSignature(context))
        assertFalse(SettingsManager.affectsPlayback("local_http_large_text"))
        assertFalse(LocalHttpService.status.value.running)
        assertTrue(LocalHttpService.status.value.pairingCode.isEmpty())
    }

    @Test fun `backup restores visual preferences but ignores running state and tokens`() {
        LocalHttpSettings(showArtwork = false, offsetMs = 500).save(context)
        val pairing = LocalHttpPairing({ 0L }, SharedPrefsLocalHttpDeviceStore(context))
        val token = pairing.pair(pairing.code, "Mozilla/5.0 Tesla/2026")!!
        assertTrue(pairing.accepts(token))
        val backup = SettingsManager.exportBackupSettings(context, true)
        assertFalse(backup.has("local_http_enabled"))
        assertFalse(backup.has("local_http_session"))
        assertFalse(backup.toString().contains(token))
        assertFalse(backup.toString().contains("tokenHash"))
        reset()
        SettingsManager.importBackupSettings(context, backup.put("local_http_enabled", true).put("local_http_session", "secret"))
        assertFalse(LocalHttpSettings.read(context).showArtwork)
        assertEquals(500, LocalHttpSettings.read(context).offsetMs)
        assertFalse(LocalHttpService.status.value.running)
        assertFalse(SettingsManager.exportBackupSettings(context, false).has("local_http_session"))
    }

    @Test fun `invalid backup rejects entire import`() {
        try {
            SettingsManager.importBackupSettings(context, JSONObject().put("local_http_show_artwork", false).put("local_http_port", 80))
            fail("Expected validation failure")
        } catch (_: IllegalArgumentException) { }
        assertTrue(LocalHttpSettings.read(context).showArtwork)
    }
}
