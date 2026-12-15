package com.aumakua.app.core

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/**
 * User settings. Backed by plain SharedPreferences; every default matches the
 * product spec table (section 12) with system time zone / language / theme.
 */
class SettingsRepository(context: Context) {

    enum class ThemeMode { SYSTEM, LIGHT, DARK, LIQUID_GLASS }
    enum class Language { SYSTEM, FA, EN }
    enum class CalendarType { JALALI, GREGORIAN }
    enum class Quality { HIGHEST, MAX_1080, MAX_720, MAX_480 }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("aumakua_settings", Context.MODE_PRIVATE)

    /** Explicit consent is bound to one signed-in identity, not every future login. */
    var publicAccountUserId: String?
        get() = prefs.getString("public_account_user_id", null)?.takeIf { it.matches(Regex("[0-9]+")) }
        set(value) { require(value == null || value.matches(Regex("[0-9]+")))
            prefs.edit().putString("public_account_user_id", value).apply() }

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!) }
            .getOrDefault(ThemeMode.SYSTEM)
        set(v) = prefs.edit().putString(KEY_THEME, v.name).apply()

    var language: Language
        get() = runCatching { Language.valueOf(prefs.getString(KEY_LANG, Language.SYSTEM.name)!!) }
            .getOrDefault(Language.SYSTEM)
        set(v) = prefs.edit().putString(KEY_LANG, v.name).apply()

    var calendarType: CalendarType
        get() = runCatching {
            CalendarType.valueOf(prefs.getString(KEY_CALENDAR, CalendarType.GREGORIAN.name)!!)
        }.getOrDefault(CalendarType.GREGORIAN)
        set(v) = prefs.edit().putString(KEY_CALENDAR, v.name).apply()

    val timeZoneId: String
        get() = prefs.getString(KEY_TZ, null) ?: java.util.TimeZone.getDefault().id

    var showStats: Boolean
        get() = prefs.getBoolean(KEY_STATS, true)
        set(v) = prefs.edit().putBoolean(KEY_STATS, v).apply()

    var defaultQuality: Quality
        get() = runCatching { Quality.valueOf(prefs.getString(KEY_QUALITY, Quality.HIGHEST.name)!!) }
            .getOrDefault(Quality.HIGHEST)
        set(v) = prefs.edit().putString(KEY_QUALITY, v.name).apply()

    var favoritesSort: com.aumakua.app.data.FavoritesRepository.Sort
        get() = runCatching { com.aumakua.app.data.FavoritesRepository.Sort.valueOf(prefs.getString("favorites_sort", "NEWEST")!!) }
            .getOrDefault(com.aumakua.app.data.FavoritesRepository.Sort.NEWEST)
        set(value) = prefs.edit().putString("favorites_sort", value.name).apply()

    var autoMetadata: Boolean
        get() = prefs.getBoolean(KEY_AUTO_META, true)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_META, v).apply()

    var notifyNewPost: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_POST, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_POST, v).apply()

    var notifyNewStory: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_STORY, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_STORY, v).apply()

    var lastUpdateCheckAt: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, v).apply()

    /** Guest Instagram throttling survives process restarts; no account/session data. */
    var instagramGuestRetryAfterAt: Long
        get() = prefs.getLong("instagram_guest_retry_after_at", 0L)
        set(value) { prefs.edit().putLong("instagram_guest_retry_after_at", value).commit() }

    var publicRetryAfterAt: Long
        get() = prefs.getLong("public_retry_after", 0L)
        set(v) = prefs.edit().putLong("public_retry_after", v).apply()

    var hiddenProfiles: Set<String>
        get() = prefs.getStringSet("hidden_profiles", emptySet()).orEmpty().toSet()
        set(value) {
            require(value.size <= 10000 && value.all { com.aumakua.app.engine.LinkParser.looksLikeUsername(it) == it })
            prefs.edit().putStringSet("hidden_profiles", value.map { it.lowercase(java.util.Locale.ROOT) }.toSet()).apply()
        }

    /** Explicit allowlist: identity, consent, tokens, throttles and update state never leave the device. */
    fun exportPersonalization(): org.json.JSONObject = org.json.JSONObject()
        .put("hiddenProfiles", org.json.JSONArray(hiddenProfiles.sorted())).put("favoritesSort", favoritesSort.name).put("theme", themeMode.name).put("language", language.name).put("calendar", calendarType.name)
        .put("quality", defaultQuality.name).put("showStats", showStats).put("autoMetadata", autoMetadata)
        .put("notifyPost", notifyNewPost).put("notifyStory", notifyNewStory).put("timezone", timeZoneId)

    fun restorePersonalization(root: org.json.JSONObject) {
        validatePersonalization(root)
        hiddenProfiles = root.optJSONArray("hiddenProfiles")?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }.orEmpty()
        prefs.edit().putString("favorites_sort", root.getString("favoritesSort")).putString(KEY_THEME, root.getString("theme")).putString(KEY_LANG, root.getString("language"))
            .putString(KEY_CALENDAR, root.getString("calendar")).putString(KEY_QUALITY, root.getString("quality"))
            .putBoolean(KEY_STATS, root.getBoolean("showStats")).putBoolean(KEY_AUTO_META, root.getBoolean("autoMetadata"))
            .putBoolean(KEY_NOTIFY_POST, root.getBoolean("notifyPost")).putBoolean(KEY_NOTIFY_STORY, root.getBoolean("notifyStory"))
            .putString(KEY_TZ, root.getString("timezone")).apply()
    }

    companion object {
        fun validatePersonalization(root: org.json.JSONObject) {
            val keys = setOf("favoritesSort", "theme", "language", "calendar", "quality", "showStats", "autoMetadata", "notifyPost", "notifyStory", "timezone")
            require(root.keys().asSequence().toSet() == keys || root.keys().asSequence().toSet() == keys + "hiddenProfiles")
            root.optJSONArray("hiddenProfiles")?.let { array ->
                require(array.length() <= 10000)
                for (i in 0 until array.length()) require(com.aumakua.app.engine.LinkParser.looksLikeUsername(array.getString(i)) == array.getString(i))
            }
            if (root.has("hiddenProfiles")) require(root.get("hiddenProfiles") is org.json.JSONArray)
            com.aumakua.app.data.FavoritesRepository.Sort.valueOf(root.getString("favoritesSort"))
            ThemeMode.valueOf(root.getString("theme")); Language.valueOf(root.getString("language"))
            CalendarType.valueOf(root.getString("calendar")); Quality.valueOf(root.getString("quality"))
            for (key in listOf("showStats", "autoMetadata", "notifyPost", "notifyStory")) require(root.get(key) is Boolean)
            require(root.getString("timezone") in java.util.TimeZone.getAvailableIDs())
        }
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LANG = "language"
        private const val KEY_CALENDAR = "calendar"
        private const val KEY_TZ = "timezone"
        private const val KEY_STATS = "show_stats"
        private const val KEY_QUALITY = "default_quality"
        private const val KEY_AUTO_META = "auto_metadata"
        private const val KEY_NOTIFY_POST = "notify_new_post"
        private const val KEY_NOTIFY_STORY = "notify_new_story"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
    }
}

/** Resolves the effective app locale from the setting (null = follow system). */
fun SettingsRepository.Language.toLocaleOrNull(): Locale? = when (this) {
    SettingsRepository.Language.SYSTEM -> null
    SettingsRepository.Language.FA -> Locale("fa")
    SettingsRepository.Language.EN -> Locale.ENGLISH
}
