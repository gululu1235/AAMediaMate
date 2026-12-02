package com.gululu.aamediamate.tesla

import android.content.Context
import androidx.core.content.edit
import com.gululu.aamediamate.SettingsManager
import org.json.JSONObject

/** Visual preferences only; running state and pairing credentials are never persisted. */
data class TeslaSettings(
    val showLyrics: Boolean = true,
    val showArtwork: Boolean = true,
    val largeText: Boolean = false,
    val autoScroll: Boolean = true,
    val offsetMs: Int = 0,
    val port: Int = 8765
) {
    internal fun toJson() = JSONObject().apply {
        put("showLyrics", showLyrics)
        put("showArtwork", showArtwork)
        put("largeText", largeText)
        put("autoScroll", autoScroll)
        put("offsetMs", offsetMs)
    }

    companion object {
        internal const val PREFIX = "tesla_"
        internal const val HOME_SHORTCUT_KEY = "tesla_home_shortcut"
        internal val BOOLEAN_KEYS = setOf("tesla_show_lyrics", "tesla_show_artwork", "tesla_large_text", "tesla_auto_scroll")

        internal fun homeShortcutEnabled(context: Context): Boolean =
            context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).getBoolean(HOME_SHORTCUT_KEY, false)

        internal fun setHomeShortcutEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit {
                putBoolean(HOME_SHORTCUT_KEY, enabled)
            }
        }

        /** Reads bounded display preferences without starting any background work. */
        fun read(context: Context): TeslaSettings {
            val prefs = context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE)
            return TeslaSettings(
                prefs.getBoolean("tesla_show_lyrics", true),
                prefs.getBoolean("tesla_show_artwork", true),
                prefs.getBoolean("tesla_large_text", false),
                prefs.getBoolean("tesla_auto_scroll", true),
                prefs.getInt("tesla_offset_ms", 0).coerceIn(-10000, 10000),
                prefs.getInt("tesla_port", 8765).coerceIn(1024, 65535)
            )
        }
    }

    /** Applies visual settings independently of Android Auto playback preferences. */
    fun save(context: Context) {
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit {
            putBoolean("tesla_show_lyrics", showLyrics)
            putBoolean("tesla_show_artwork", showArtwork)
            putBoolean("tesla_large_text", largeText)
            putBoolean("tesla_auto_scroll", autoScroll)
            putInt("tesla_offset_ms", offsetMs.coerceIn(-10000, 10000))
            putInt("tesla_port", port.coerceIn(1024, 65535))
        }
    }

    internal fun effectiveOffset(context: Context) = offsetMs + SettingsManager.getLyricsTimingOffset(context)
}
