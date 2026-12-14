package com.gululu.aamediamate

import android.content.Context
import androidx.core.content.edit
import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import com.gululu.aamediamate.models.LanguageOption
import com.gululu.aamediamate.models.BridgedApp
import com.gululu.aamediamate.data.LyricsProviderConfig
import com.gululu.aamediamate.data.LyricsProviderRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

enum class ChineseScript {
    SIMPLIFIED,
    TRADITIONAL
}

enum class LyricsChineseConversion {
    NONE,
    TO_SIMPLIFIED,
    TO_TRADITIONAL
}

object SettingsManager {
    private const val PREFS_NAME = "media_bridge_settings"
    private const val KEY_LYRICS_ENABLED = "lyrics_enabled"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_SIMPLIFY = "simplify_chinese"
    private const val KEY_TRADITIONALIZE = "traditionalize_chinese"
    private const val KEY_IGNORE_NATIVE_AUTO_APPS = "ignore_native_auto_apps"
    private val TRADITIONAL_CHINESE_REGIONS = setOf("TW", "HK", "MO")
    private const val KEY_LRC_API_URI = "lrc_api_uri"
    private const val KEY_LRC_API_AUTH_TOKEN = "lrc_api_auth_token"
    private const val KEY_LANGUAGE = "language_pref"
    private const val KEY_BRIDGED_APPS = "bridged_apps"
    private const val KEY_LYRICS_PROVIDERS = "lyrics_providers"
    private const val KEY_LYRICS_CLEANUP_RULES = "lyrics_cleanup_rules"
    private const val KEY_COMBINE_APP_ICON_AND_ALBUM_ART = "combine_app_icon_and_album_art"
    private const val KEY_SHOW_ALBUM_NAME = "show_album_name"
    private const val KEY_SHOW_NEXT_LYRIC_LINE = "show_next_lyric_line"
    private const val KEY_LYRICS_ARTWORK_MODE = "lyrics_artwork_mode"
    private const val KEY_LYRICS_ARTWORK_TEXT_SCALE = "lyrics_artwork_text_scale"
    private const val KEY_LYRICS_ARTWORK_SAFE_WIDTH = "lyrics_artwork_safe_width"
    private const val KEY_LYRICS_ARTWORK_LINES_BEFORE = "lyrics_artwork_lines_before"
    private const val KEY_LYRICS_ARTWORK_LINES_AFTER = "lyrics_artwork_lines_after"
    private const val KEY_SHOW_SOURCE_APP = "show_source_app"
    private const val KEY_LYRICS_TIMING_OFFSET = "lyrics_timing_offset"

    private fun getPrefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun exportBackupSettings(context: Context, includeSecrets: Boolean): JSONObject {
        val prefs = getPrefs(context)

        return JSONObject().apply {
            put(KEY_LYRICS_ENABLED, getLyricsEnabled(context))
            put(KEY_SIMPLIFY, getSimplifyEnabled(context))
            put(KEY_TRADITIONALIZE, getTraditionalizeEnabled(context))
            put(KEY_IGNORE_NATIVE_AUTO_APPS, getIgnoreNativeAutoApps(context))
            put(KEY_LRC_API_URI, getLrcApiBaseUri(context))
            put(KEY_LANGUAGE, getLanguagePreference(context))
            put(KEY_BRIDGED_APPS, prefs.getJSONArrayString(KEY_BRIDGED_APPS))
            put(KEY_LYRICS_PROVIDERS, prefs.getJSONArrayString(KEY_LYRICS_PROVIDERS))
            put(KEY_LYRICS_CLEANUP_RULES, lyricsCleanupRulesToJson(getLyricsCleanupRules(context)))
            put(KEY_COMBINE_APP_ICON_AND_ALBUM_ART, getCombineAppIconAndAlbumArt(context))
            put(KEY_SHOW_ALBUM_NAME, getShowAlbumName(context))
            put(KEY_SHOW_NEXT_LYRIC_LINE, getShowNextLyricLine(context))
            put(KEY_LYRICS_ARTWORK_MODE, getLyricsArtworkMode(context))
            put(KEY_LYRICS_ARTWORK_TEXT_SCALE, getLyricsArtworkTextScale(context).toDouble())
            put(KEY_LYRICS_ARTWORK_SAFE_WIDTH, getLyricsArtworkSafeWidth(context).toDouble())
            put(KEY_LYRICS_ARTWORK_LINES_BEFORE, getLyricsArtworkLinesBefore(context))
            put(KEY_LYRICS_ARTWORK_LINES_AFTER, getLyricsArtworkLinesAfter(context))
            put(KEY_SHOW_SOURCE_APP, getShowSourceApp(context))
            put(KEY_LYRICS_TIMING_OFFSET, getLyricsTimingOffset(context))
            (com.gululu.aamediamate.localhttp.LocalHttpSettings.BOOLEAN_KEYS + setOf("local_http_offset_ms", "local_http_port"))
                .forEach { key -> prefs.all[key]?.let { put(key, it) } }

            if (includeSecrets) {
                put(KEY_API_KEY, getApiKey(context))
                put(KEY_LRC_API_AUTH_TOKEN, getLrcApiAuthToken(context))
            }
        }
    }

    fun importBackupSettings(context: Context, source: JSONObject) {
        val settings = validateBackupSettings(source)
        val editor = getPrefs(context).edit()
        editor.apply {
            com.gululu.aamediamate.localhttp.LocalHttpSettings.BOOLEAN_KEYS.forEach { key ->
                settings.optBooleanOrNull(key)?.let { putBoolean(key, it) }
            }
            listOf("local_http_offset_ms", "local_http_port").forEach { key ->
                settings.optIntOrNull(key)?.let { putInt(key, it) }
            }
            settings.optBooleanOrNull(KEY_LYRICS_ENABLED)?.let { putBoolean(KEY_LYRICS_ENABLED, it) }
            settings.optBooleanOrNull(KEY_SIMPLIFY)?.let { putBoolean(KEY_SIMPLIFY, it) }
            settings.optBooleanOrNull(KEY_TRADITIONALIZE)?.let { putBoolean(KEY_TRADITIONALIZE, it) }
            settings.optBooleanOrNull(KEY_IGNORE_NATIVE_AUTO_APPS)?.let { putBoolean(KEY_IGNORE_NATIVE_AUTO_APPS, it) }
            settings.optStringOrNull(KEY_LRC_API_URI)?.let { putString(KEY_LRC_API_URI, it) }
            settings.optStringOrNull(KEY_LANGUAGE)?.let { putString(KEY_LANGUAGE, it) }
            settings.optJSONArrayStringOrNull(KEY_BRIDGED_APPS)?.let { putString(KEY_BRIDGED_APPS, it) }
            settings.optJSONArrayStringOrNull(KEY_LYRICS_PROVIDERS)?.let { putString(KEY_LYRICS_PROVIDERS, it) }
            settings.optJSONArrayStringOrNull(KEY_LYRICS_CLEANUP_RULES)?.let { putString(KEY_LYRICS_CLEANUP_RULES, it) }
            settings.optBooleanOrNull(KEY_COMBINE_APP_ICON_AND_ALBUM_ART)?.let {
                putBoolean(KEY_COMBINE_APP_ICON_AND_ALBUM_ART, it)
            }
            settings.optBooleanOrNull(KEY_SHOW_ALBUM_NAME)?.let { putBoolean(KEY_SHOW_ALBUM_NAME, it) }
            settings.optBooleanOrNull(KEY_SHOW_NEXT_LYRIC_LINE)?.let { putBoolean(KEY_SHOW_NEXT_LYRIC_LINE, it) }
            settings.optBooleanOrNull(KEY_LYRICS_ARTWORK_MODE)?.let { putBoolean(KEY_LYRICS_ARTWORK_MODE, it) }
            settings.optFloatOrNull(KEY_LYRICS_ARTWORK_TEXT_SCALE)?.let {
                putFloat(KEY_LYRICS_ARTWORK_TEXT_SCALE, it)
            }
            settings.optFloatOrNull(KEY_LYRICS_ARTWORK_SAFE_WIDTH)?.let {
                putFloat(KEY_LYRICS_ARTWORK_SAFE_WIDTH, it)
            }
            settings.optIntOrNull(KEY_LYRICS_ARTWORK_LINES_BEFORE)?.let {
                putInt(KEY_LYRICS_ARTWORK_LINES_BEFORE, it)
            }
            settings.optIntOrNull(KEY_LYRICS_ARTWORK_LINES_AFTER)?.let {
                putInt(KEY_LYRICS_ARTWORK_LINES_AFTER, it)
            }
            settings.optBooleanOrNull(KEY_SHOW_SOURCE_APP)?.let { putBoolean(KEY_SHOW_SOURCE_APP, it) }
            settings.optIntOrNull(KEY_LYRICS_TIMING_OFFSET)?.let { putInt(KEY_LYRICS_TIMING_OFFSET, it) }
            settings.optStringOrNull(KEY_API_KEY)?.let { putString(KEY_API_KEY, it) }
            settings.optStringOrNull(KEY_LRC_API_AUTH_TOKEN)?.let { putString(KEY_LRC_API_AUTH_TOKEN, it) }
        }
        check(editor.commit()) { "Could not save imported settings" }
    }

    internal fun backupSnapshot(context: Context): JSONObject = JSONObject(getPrefs(context).all)

    internal fun restoreBackupSnapshot(context: Context, snapshot: JSONObject) {
        val editor = getPrefs(context).edit().clear()
        snapshot.keys().forEach { key ->
            when (val value = snapshot.get(key)) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is String -> editor.putString(key, value)
                else -> throw IllegalArgumentException("Invalid preference snapshot")
            }
        }
        check(editor.commit()) { "Could not roll back settings" }
    }

    /** Rejects malformed imported settings before touching persistent data. */
    fun validateBackupSettings(settings: JSONObject): JSONObject =
        com.gululu.aamediamate.backup.BackupSettingsValidator.validate(settings)

    fun addChangeListener(context: Context, listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        getPrefs(context).registerOnSharedPreferenceChangeListener(listener)
    }

    fun removeChangeListener(context: Context, listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        getPrefs(context).unregisterOnSharedPreferenceChangeListener(listener)
    }

    internal fun affectsPlayback(key: String?): Boolean =
        key?.startsWith(com.gululu.aamediamate.localhttp.LocalHttpSettings.PREFIX) != true

    internal fun playbackSettingsSignature(context: Context): String {
        val settings = getPrefs(context).all.toSortedMap().filterKeys { it != KEY_BRIDGED_APPS && affectsPlayback(it) }
        val apps = getBridgedApps(context).sortedBy { it.packageName }.map {
            listOf(it.packageName, it.lyricsEnabled, it.headUnitControlEnabled, it.swapRewindFastForward)
        }
        return settings.toString() + apps.toString()
    }

    private fun safeArray(text: String): JSONArray = runCatching { JSONArray(text) }.getOrDefault(JSONArray())

    fun getCombineAppIconAndAlbumArt(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_COMBINE_APP_ICON_AND_ALBUM_ART, true)

    fun setCombineAppIconAndAlbumArt(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_COMBINE_APP_ICON_AND_ALBUM_ART, enabled) }
    }

    fun getShowAlbumName(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_SHOW_ALBUM_NAME, true)

    fun setShowAlbumName(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_SHOW_ALBUM_NAME, enabled) }
    }

    fun getShowNextLyricLine(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_SHOW_NEXT_LYRIC_LINE, false)

    fun setShowNextLyricLine(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_SHOW_NEXT_LYRIC_LINE, enabled) }
    }

    fun getLyricsArtworkMode(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_LYRICS_ARTWORK_MODE, false)

    fun setLyricsArtworkMode(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_LYRICS_ARTWORK_MODE, enabled) }
    }

    fun getLyricsArtworkTextScale(context: Context): Float =
        getPrefs(context).getFloat(KEY_LYRICS_ARTWORK_TEXT_SCALE, 1f)

    fun setLyricsArtworkTextScale(context: Context, value: Float) {
        getPrefs(context).edit() { putFloat(KEY_LYRICS_ARTWORK_TEXT_SCALE, value) }
    }

    fun getLyricsArtworkSafeWidth(context: Context): Float =
        getPrefs(context).getFloat(KEY_LYRICS_ARTWORK_SAFE_WIDTH, 0.58f)

    fun setLyricsArtworkSafeWidth(context: Context, value: Float) {
        getPrefs(context).edit() { putFloat(KEY_LYRICS_ARTWORK_SAFE_WIDTH, value) }
    }

    fun getLyricsArtworkLinesBefore(context: Context): Int =
        getPrefs(context).getInt(KEY_LYRICS_ARTWORK_LINES_BEFORE, 2)

    fun setLyricsArtworkLinesBefore(context: Context, value: Int) {
        getPrefs(context).edit() { putInt(KEY_LYRICS_ARTWORK_LINES_BEFORE, value) }
    }

    fun getLyricsArtworkLinesAfter(context: Context): Int =
        getPrefs(context).getInt(KEY_LYRICS_ARTWORK_LINES_AFTER, 2)

    fun setLyricsArtworkLinesAfter(context: Context, value: Int) {
        getPrefs(context).edit() { putInt(KEY_LYRICS_ARTWORK_LINES_AFTER, value) }
    }

    fun getShowSourceApp(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_SHOW_SOURCE_APP, true)

    fun setShowSourceApp(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_SHOW_SOURCE_APP, enabled) }
    }

    fun getLyricsTimingOffset(context: Context): Int =
        getPrefs(context).getInt(KEY_LYRICS_TIMING_OFFSET, 0)

    fun setLyricsTimingOffset(context: Context, offsetMs: Int) {
        getPrefs(context).edit() { putInt(KEY_LYRICS_TIMING_OFFSET, offsetMs) }
    }

    fun getLyricsEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_LYRICS_ENABLED, false)

    fun setLyricsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_LYRICS_ENABLED, enabled) }
    }

    fun getApiKey(context: Context): String =
        getPrefs(context).getString(KEY_API_KEY, "") ?: ""

    fun setApiKey(context: Context, key: String) {
        getPrefs(context).edit() { putString(KEY_API_KEY, key) }
    }

    fun getLrcApiBaseUri(context: Context): String =
        getPrefs(context).getString(KEY_LRC_API_URI, "") ?: ""

    fun setLrcApiBaseUri(context: Context, uri: String) {
        getPrefs(context).edit() { putString(KEY_LRC_API_URI, uri) }
    }

    fun getLrcApiAuthToken(context: Context): String =
        getPrefs(context).getString(KEY_LRC_API_AUTH_TOKEN, "") ?: ""

    fun setLrcApiAuthToken(context: Context, token: String) {
        getPrefs(context).edit() { putString(KEY_LRC_API_AUTH_TOKEN, token) }
    }

    fun getSimplifyEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_SIMPLIFY, true)

    fun setSimplifyEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_SIMPLIFY, enabled) }
    }

    /** Returns whether Simplified-to-Traditional lyrics conversion is enabled for Traditional Chinese UI. */
    fun getTraditionalizeEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_TRADITIONALIZE, true)

    /** Sets whether Simplified-to-Traditional lyrics conversion is enabled for Traditional Chinese UI. */
    fun setTraditionalizeEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_TRADITIONALIZE, enabled) }
    }

    /** Resolves whether the app's effective language uses Simplified or Traditional Chinese. */
    fun getEffectiveChineseScript(context: Context): ChineseScript? {
        val languagePref = getLanguagePreference(context)
        if (languagePref.isNotBlank() && languagePref != "_") {
            val parts = languagePref.split("_")
            return resolveChineseScript(
                language = parts.getOrNull(0).orEmpty(),
                country = parts.getOrNull(1).orEmpty(),
                script = ""
            )
        }

        val locales = context.resources?.configuration?.locales
        val locale = locales?.takeUnless { it.isEmpty }?.get(0) ?: Locale.getDefault()
        return resolveChineseScript(
            language = locale.language.orEmpty(),
            country = locale.country.orEmpty(),
            script = locale.script.orEmpty()
        )
    }

    /** Returns the active Chinese script conversion mode for parsed lyrics. */
    fun getLyricsChineseConversion(context: Context): LyricsChineseConversion =
        when (getEffectiveChineseScript(context)) {
            ChineseScript.SIMPLIFIED ->
                if (getSimplifyEnabled(context)) LyricsChineseConversion.TO_SIMPLIFIED else LyricsChineseConversion.NONE
            ChineseScript.TRADITIONAL ->
                if (getTraditionalizeEnabled(context)) LyricsChineseConversion.TO_TRADITIONAL else LyricsChineseConversion.NONE
            null -> LyricsChineseConversion.NONE
        }

    internal fun resolveChineseScript(language: String, country: String, script: String): ChineseScript? {
        if (!language.equals("zh", ignoreCase = true)) return null
        if (script.equals("Hant", ignoreCase = true)) return ChineseScript.TRADITIONAL
        if (script.equals("Hans", ignoreCase = true)) return ChineseScript.SIMPLIFIED
        return if (country.uppercase(Locale.US) in TRADITIONAL_CHINESE_REGIONS) {
            ChineseScript.TRADITIONAL
        } else {
            ChineseScript.SIMPLIFIED
        }
    }

    fun getIgnoreNativeAutoApps(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_IGNORE_NATIVE_AUTO_APPS, false)

    fun setIgnoreNativeAutoApps(context: Context, enabled: Boolean) {
        getPrefs(context).edit() { putBoolean(KEY_IGNORE_NATIVE_AUTO_APPS, enabled) }
    }


    fun getLanguagePreference(context: Context): String =
        getPrefs(context).getString(KEY_LANGUAGE, "") ?: ""

    fun setLanguagePreference(context: Context, language: LanguageOption) {
        getPrefs(context).edit(commit = true) {
            putString(
                KEY_LANGUAGE,
                "${language.language}_${language.country}"
            )
        }
    }

    // Bridged Apps Management
    fun getBridgedApps(context: Context): List<BridgedApp> {
        val jsonString = getPrefs(context).getString(KEY_BRIDGED_APPS, "[]") ?: "[]"
        val jsonArray = safeArray(jsonString)
        val apps = mutableListOf<BridgedApp>()
        
        for (i in 0 until jsonArray.length()) {
            val jsonObject = jsonArray.optJSONObject(i) ?: continue
            if (runCatching { com.gululu.aamediamate.backup.BackupSettingsValidator.validateEntry(KEY_BRIDGED_APPS, jsonObject) }.isFailure) continue
            val packageName = jsonObject.getString("packageName")
            if (packageName == context.packageName) continue

            val storedAppName = jsonObject.getString("appName")
            
            // If stored app name is just the package name, try to get proper app name again
            val refreshedAppName = if (storedAppName == packageName) {
                MediaInformationRetriever.getAppLabel(context, packageName)
            } else {
                storedAppName
            }
            
            apps.add(
                BridgedApp(
                    packageName = packageName,
                    appName = refreshedAppName,
                    firstSeen = jsonObject.getLong("firstSeen"),
                    lastSeen = jsonObject.getLong("lastSeen"),
                    lyricsEnabled = jsonObject.optBoolean("lyricsEnabled", true),
                    headUnitControlEnabled = jsonObject.optBoolean("headUnitControlEnabled", true),
                    swapRewindFastForward = jsonObject.optBoolean("swapRewindFastForward", false)
                )
            )
        }
        return apps
    }

    fun getStoredBridgedAppName(context: Context, packageName: String): String? {
        if (packageName == context.packageName) return null

        val jsonString = getPrefs(context).getString(KEY_BRIDGED_APPS, "[]") ?: "[]"
        val jsonArray = safeArray(jsonString)

        for (i in 0 until jsonArray.length()) {
            val jsonObject = jsonArray.optJSONObject(i) ?: continue
            if (jsonObject.optString("packageName") == packageName) {
                val storedAppName = jsonObject.optString("appName", "")
                if (storedAppName.isNotBlank() && storedAppName != packageName) {
                    return storedAppName
                }
            }
        }

        return null
    }

    fun addOrUpdateBridgedApp(context: Context, packageName: String, appName: String) {
        if (packageName == context.packageName) return

        val apps = getBridgedApps(context).toMutableList()
        val existingIndex = apps.indexOfFirst { it.packageName == packageName }
        val existingAppName = apps.getOrNull(existingIndex)?.appName
        
        val finalAppName = when {
            appName.isNotBlank() && appName != packageName -> {
                // We already have a good app name, use it and cache it.
                MediaInformationRetriever.labelMap[packageName] = appName
                appName
            }
            !existingAppName.isNullOrBlank() && existingAppName != packageName -> {
                // Preserve a previously known good name instead of overwriting it
                // with a transient package-name fallback.
                existingAppName
            }
            else -> MediaInformationRetriever.getAppLabel(context, packageName)
        }

        if (finalAppName.isNotBlank() && finalAppName != packageName) {
            MediaInformationRetriever.labelMap[packageName] = finalAppName
        }
        
        if (existingIndex >= 0) {
            // Update existing app
            val existing = apps[existingIndex]
            apps[existingIndex] = existing.copy(
                appName = finalAppName, // Update app name in case it changed or was cached
                lastSeen = System.currentTimeMillis()
            )
        } else {
            // Add new app
            apps.add(
                BridgedApp(
                    packageName = packageName,
                    appName = finalAppName,
                    firstSeen = System.currentTimeMillis(),
                    lastSeen = System.currentTimeMillis(),
                    lyricsEnabled = true,
                    headUnitControlEnabled = true,
                    swapRewindFastForward = false
                )
            )
        }
        
        saveBridgedApps(context, apps)
    }

    fun setAppLyricsEnabled(context: Context, packageName: String, enabled: Boolean) {
        val apps = getBridgedApps(context).toMutableList()
        val existingIndex = apps.indexOfFirst { it.packageName == packageName }
        
        if (existingIndex >= 0) {
            apps[existingIndex] = apps[existingIndex].copy(lyricsEnabled = enabled)
            saveBridgedApps(context, apps)
        }
    }

    fun isAppLyricsEnabled(context: Context, packageName: String): Boolean {
        return getBridgedApps(context).find { it.packageName == packageName }?.lyricsEnabled ?: true
    }

    fun setAppHeadUnitControlEnabled(context: Context, packageName: String, enabled: Boolean) {
        val apps = getBridgedApps(context).toMutableList()
        val existingIndex = apps.indexOfFirst { it.packageName == packageName }

        if (existingIndex >= 0) {
            apps[existingIndex] = apps[existingIndex].copy(headUnitControlEnabled = enabled)
            saveBridgedApps(context, apps)
        }
    }

    fun isAppHeadUnitControlEnabled(context: Context, packageName: String): Boolean {
        return getBridgedApps(context).find { it.packageName == packageName }?.headUnitControlEnabled ?: true
    }

    fun setAppSwapRewindFastForward(context: Context, packageName: String, enabled: Boolean) {
        val apps = getBridgedApps(context).toMutableList()
        val existingIndex = apps.indexOfFirst { it.packageName == packageName }

        if (existingIndex >= 0) {
            apps[existingIndex] = apps[existingIndex].copy(swapRewindFastForward = enabled)
            saveBridgedApps(context, apps)
        }
    }

    fun isAppSwapRewindFastForward(context: Context, packageName: String): Boolean {
        return getBridgedApps(context).find { it.packageName == packageName }?.swapRewindFastForward ?: false
    }

    private fun saveBridgedApps(context: Context, apps: List<BridgedApp>) {
        val jsonArray = JSONArray()
        apps.forEach { app ->
            val jsonObject = JSONObject().apply {
                put("packageName", app.packageName)
                put("appName", app.appName)
                put("firstSeen", app.firstSeen)
                put("lastSeen", app.lastSeen)
                put("lyricsEnabled", app.lyricsEnabled)
                put("headUnitControlEnabled", app.headUnitControlEnabled)
                put("swapRewindFastForward", app.swapRewindFastForward)
            }
            jsonArray.put(jsonObject)
        }
        
        getPrefs(context).edit {
            putString(KEY_BRIDGED_APPS, jsonArray.toString())
        }
    }

    // Lyrics Providers Management
    fun getLyricsProviders(context: Context): List<LyricsProviderConfig> {
        val jsonString = getPrefs(context).getString(KEY_LYRICS_PROVIDERS, "[]") ?: "[]"
        val jsonArray = safeArray(jsonString)
        val allProviders = LyricsProviderRegistry.getAllProviders()
        val savedProviders = mutableMapOf<String, LyricsProviderConfig>()
        val savedProviderOrder = mutableMapOf<String, Int>()
        val registryOrder = allProviders.mapIndexed { index, provider -> provider.id to index }.toMap()
        
        // Parse saved settings
        for (i in 0 until jsonArray.length()) {
            val jsonObject = jsonArray.optJSONObject(i) ?: continue
            if (runCatching { com.gululu.aamediamate.backup.BackupSettingsValidator.validateEntry(KEY_LYRICS_PROVIDERS, jsonObject) }.isFailure) continue
            val id = jsonObject.getString("id")
            val baseProvider = LyricsProviderRegistry.getProviderById(id)
            savedProviderOrder[id] = i
            
            if (baseProvider != null) {
                savedProviders[id] = baseProvider.copy(
                    isEnabled = jsonObject.optBoolean("isEnabled", baseProvider.isEnabled),
                    priority = jsonObject.optInt("priority", baseProvider.priority)
                )
            }
        }
        
        // Return all providers with saved settings applied, or defaults if not saved
        return allProviders.map { provider ->
            savedProviders[provider.id] ?: provider
        }.sortedWith(
            compareBy<LyricsProviderConfig> { it.priority }
                .thenBy { savedProviderOrder[it.id] ?: Int.MAX_VALUE }
                .thenBy { registryOrder[it.id] ?: Int.MAX_VALUE }
        ).normalizedProviderOrder()
    }

    fun saveLyricsProviders(context: Context, providers: List<LyricsProviderConfig>) {
        val jsonArray = JSONArray()
        providers.normalizedProviderOrder().forEach { provider ->
            val jsonObject = JSONObject().apply {
                put("id", provider.id)
                put("isEnabled", provider.isEnabled)
                put("priority", provider.priority)
            }
            jsonArray.put(jsonObject)
        }
        
        getPrefs(context).edit {
            putString(KEY_LYRICS_PROVIDERS, jsonArray.toString())
        }
    }

    fun updateProviderEnabled(context: Context, providerId: String, enabled: Boolean) {
        val providers = getLyricsProviders(context).toMutableList()
        val index = providers.indexOfFirst { it.id == providerId }
        if (index >= 0) {
            providers[index] = providers[index].copy(isEnabled = enabled)
            saveLyricsProviders(context, providers)
        }
    }

    fun updateProviderPriority(context: Context, providerId: String, priority: Int) {
        val providers = getLyricsProviders(context).toMutableList()
        val index = providers.indexOfFirst { it.id == providerId }
        if (index >= 0) {
            val provider = providers.removeAt(index)
            val targetIndex = (priority - 1).coerceIn(0, providers.size)
            providers.add(targetIndex, provider)
            saveLyricsProviders(context, providers.normalizedProviderOrder())
        }
    }

    /** Moves a lyrics provider by one visible priority slot. */
    fun moveProviderPriority(context: Context, providerId: String, direction: Int) {
        val providers = getLyricsProviders(context)
        val currentIndex = providers.indexOfFirst { it.id == providerId }
        if (currentIndex < 0) return

        val targetIndex = (currentIndex + direction.coerceIn(-1, 1)).coerceIn(providers.indices)
        if (targetIndex == currentIndex) return

        updateProviderPriority(context, providerId, targetIndex + 1)
    }

    fun getEnabledProvidersInOrder(context: Context): List<LyricsProviderConfig> {
        return getLyricsProviders(context)
            .filter { it.isEnabled }
            .sortedBy { it.priority }
    }

    private fun List<LyricsProviderConfig>.normalizedProviderOrder(): List<LyricsProviderConfig> {
        return mapIndexed { index, provider ->
            provider.copy(priority = index + 1)
        }
    }

    fun getLyricsCleanupRules(context: Context): List<LyricsCleanupRule> {
        val prefs = getPrefs(context)
        if (!prefs.contains(KEY_LYRICS_CLEANUP_RULES)) {
            return defaultLyricsCleanupRules()
        }

        val jsonString = prefs.getString(KEY_LYRICS_CLEANUP_RULES, "[]") ?: "[]"
        val jsonArray = safeArray(jsonString)
        val rules = mutableListOf<LyricsCleanupRule>()

        for (i in 0 until jsonArray.length()) {
            val jsonObject = jsonArray.optJSONObject(i) ?: continue
            val field = runCatching {
                LyricsCleanupField.valueOf(jsonObject.optString("field", LyricsCleanupField.ARTIST.name))
            }.getOrDefault(LyricsCleanupField.ARTIST)
            val action = runCatching {
                LyricsCleanupAction.valueOf(jsonObject.optString("action", LyricsCleanupAction.REMOVE.name))
            }.getOrDefault(LyricsCleanupAction.REMOVE)
            val packageName = jsonObject.optString("packageName", "").trim().takeIf { it.isNotEmpty() }

            rules.add(
                LyricsCleanupRule(
                    id = jsonObject.optString("id", UUID.randomUUID().toString()),
                    name = jsonObject.optString("name", ""),
                    field = field,
                    pattern = jsonObject.optString("pattern", ""),
                    isEnabled = jsonObject.optBoolean("isEnabled", true),
                    action = action,
                    packageName = packageName
                )
            )
        }

        return rules
    }

    fun saveLyricsCleanupRules(context: Context, rules: List<LyricsCleanupRule>) {
        val jsonArray = lyricsCleanupRulesToJson(rules)

        getPrefs(context).edit {
            putString(KEY_LYRICS_CLEANUP_RULES, jsonArray.toString())
        }
    }

    private fun defaultLyricsCleanupRules(): List<LyricsCleanupRule> {
        return listOf(
            LyricsCleanupRule(
                id = "default_lossless_artist",
                name = "Lossless",
                field = LyricsCleanupField.ARTIST,
                pattern = """(?i)\s*[•·-]?\s*Lossless\s*$""",
                isEnabled = true
            ),
            LyricsCleanupRule(
                id = "default_siriusxm_title",
                name = "SiriusXM",
                field = LyricsCleanupField.TITLE,
                pattern = """^\s*(?<artist>.+?)\s*[•·]\s*(?<title>.+?)(?:\s*\(\d{2,4}\))?\s*$""",
                isEnabled = true,
                action = LyricsCleanupAction.EXTRACT,
                packageName = "com.sirius"
            )
        )
    }

    private fun android.content.SharedPreferences.getJSONArrayString(key: String): JSONArray {
        val value = getString(key, "[]") ?: "[]"
        return runCatching { JSONArray(value) }.getOrElse { JSONArray() }
    }

    private fun lyricsCleanupRulesToJson(rules: List<LyricsCleanupRule>): JSONArray {
        val jsonArray = JSONArray()
        rules.forEach { rule ->
            jsonArray.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("field", rule.field.name)
                    put("action", rule.action.name)
                    put("pattern", rule.pattern)
                    put("isEnabled", rule.isEnabled)
                    rule.packageName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        put("packageName", it)
                    }
                }
            )
        }
        return jsonArray
    }

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) optBoolean(key) else null

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.optFloatOrNull(key: String): Float? =
        if (has(key) && !isNull(key)) optDouble(key).toFloat() else null

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key, "") else null

    private fun JSONObject.optJSONArrayStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null

        val value = opt(key)
        return when (value) {
            is JSONArray -> value.toString()
            is String -> runCatching { JSONArray(value).toString() }.getOrNull()
            else -> null
        }
    }
}
