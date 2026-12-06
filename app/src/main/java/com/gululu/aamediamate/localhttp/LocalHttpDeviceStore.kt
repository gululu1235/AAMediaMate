package com.gululu.aamediamate.localhttp

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Metadata for a browser that has paired with the local HTTP service. */
data class RememberedDevice(
    val id: String,
    val name: String,
    val tokenHash: String,
    val pairedAtMs: Long,
    val lastSeenAtMs: Long
)

/** Storage abstraction for remembered browser credentials (hashes only, never raw tokens). */
internal interface LocalHttpDeviceStore {
    fun load(): List<RememberedDevice>
    fun save(devices: List<RememberedDevice>)
}

/** Pure in-memory store for JVM unit tests. */
internal class InMemoryLocalHttpDeviceStore(initial: List<RememberedDevice> = emptyList()) : LocalHttpDeviceStore {
    private var devices = initial.toList()
    override fun load(): List<RememberedDevice> = devices
    override fun save(devices: List<RememberedDevice>) { this.devices = devices.toList() }
}

/**
 * Persists remembered device token hashes in a dedicated preferences file excluded from
 * both manual JSON backups and Android Auto Backup.
 */
internal class SharedPrefsLocalHttpDeviceStore(context: Context) : LocalHttpDeviceStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): List<RememberedDevice> {
        val raw = prefs.getString(KEY_DEVICES, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<RememberedDevice>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id", "").takeIf { it.isNotBlank() } ?: continue
            val tokenHash = item.optString("tokenHash", "").takeIf { it.length == 64 } ?: continue
            val name = item.optString("name", "").ifBlank { "Browser" }
            val pairedAt = item.optLong("pairedAtMs", 0L)
            val lastSeen = item.optLong("lastSeenAtMs", pairedAt)
            result.add(RememberedDevice(id, name, tokenHash, pairedAt, lastSeen))
        }
        return result
    }

    override fun save(devices: List<RememberedDevice>) {
        val array = JSONArray()
        devices.forEach { device ->
            array.put(
                JSONObject()
                    .put("id", device.id)
                    .put("name", device.name)
                    .put("tokenHash", device.tokenHash)
                    .put("pairedAtMs", device.pairedAtMs)
                    .put("lastSeenAtMs", device.lastSeenAtMs)
            )
        }
        prefs.edit { putString(KEY_DEVICES, array.toString()) }
    }

    companion object {
        internal const val PREFS_NAME = "local_http_devices"
        private const val KEY_DEVICES = "devices"

        fun sha256Hex(value: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        /** Extracts a concise, safe device label from an HTTP User-Agent header. */
        fun describeDevice(userAgent: String?): String {
            val ua = userAgent.orEmpty().replace(Regex("[\\r\\n\\t\\p{Cntrl}]"), " ").trim()
            if (ua.isEmpty()) return "Browser"
            if (ua.contains("Tesla", ignoreCase = true)) return "Tesla Browser"

            val browser = when {
                ua.contains("Edg/", ignoreCase = true) || ua.contains("Edge/", ignoreCase = true) -> "Edge"
                ua.contains("Firefox/", ignoreCase = true) || ua.contains("FxiOS/", ignoreCase = true) -> "Firefox"
                ua.contains("OPR/", ignoreCase = true) || ua.contains("Opera", ignoreCase = true) -> "Opera"
                ua.contains("Chrome/", ignoreCase = true) || ua.contains("CriOS/", ignoreCase = true) -> "Chrome"
                ua.contains("Safari/", ignoreCase = true) -> "Safari"
                else -> "Browser"
            }
            val os = when {
                ua.contains("Android", ignoreCase = true) -> "Android"
                ua.contains("iPad", ignoreCase = true) -> "iPad"
                ua.contains("iPhone", ignoreCase = true) -> "iPhone"
                ua.contains("CrOS", ignoreCase = true) -> "ChromeOS"
                ua.contains("Windows", ignoreCase = true) -> "Windows"
                ua.contains("Macintosh", ignoreCase = true) || ua.contains("Mac OS X", ignoreCase = true) -> "macOS"
                ua.contains("Linux", ignoreCase = true) -> "Linux"
                else -> null
            }
            return (if (os != null) "$browser · $os" else browser).take(48)
        }
    }
}
