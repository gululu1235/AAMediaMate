package com.gululu.aamediamate.localhttp

import android.content.Context
import androidx.core.content.edit
import com.gululu.aamediamate.SettingsManager
import org.json.JSONObject

/** Visual preferences only; running state and pairing credentials are never persisted. */
data class LocalHttpSettings(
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
        internal const val PREFIX = "local_http_"
        internal const val HOME_SHORTCUT_KEY = "local_http_home_shortcut"
        internal val BOOLEAN_KEYS = setOf("local_http_show_lyrics", "local_http_show_artwork", "local_http_large_text", "local_http_auto_scroll")

        internal fun homeShortcutEnabled(context: Context): Boolean =
            context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).getBoolean(HOME_SHORTCUT_KEY, false)

        internal fun setHomeShortcutEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit {
                putBoolean(HOME_SHORTCUT_KEY, enabled)
            }
        }

        /** Reads bounded display preferences without starting any background work. */
        fun read(context: Context): LocalHttpSettings {
            val prefs = context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE)
            return LocalHttpSettings(
                prefs.getBoolean("local_http_show_lyrics", true),
                prefs.getBoolean("local_http_show_artwork", true),
                prefs.getBoolean("local_http_large_text", false),
                prefs.getBoolean("local_http_auto_scroll", true),
                prefs.getInt("local_http_offset_ms", 0).coerceIn(-10000, 10000),
                prefs.getInt("local_http_port", 8765).coerceIn(1024, 65535)
            )
        }
    }

    /** Applies visual settings independently of Android Auto playback preferences. */
    fun save(context: Context) {
        context.getSharedPreferences("media_bridge_settings", Context.MODE_PRIVATE).edit {
            putBoolean("local_http_show_lyrics", showLyrics)
            putBoolean("local_http_show_artwork", showArtwork)
            putBoolean("local_http_large_text", largeText)
            putBoolean("local_http_auto_scroll", autoScroll)
            putInt("local_http_offset_ms", offsetMs.coerceIn(-10000, 10000))
            putInt("local_http_port", port.coerceIn(1024, 65535))
        }
    }

    internal fun effectiveOffset(context: Context) = offsetMs + SettingsManager.getLyricsTimingOffset(context)
}
