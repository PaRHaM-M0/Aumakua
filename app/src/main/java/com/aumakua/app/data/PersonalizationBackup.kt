package com.aumakua.app.data

import com.aumakua.app.core.SettingsRepository
import org.json.JSONObject

/** Versioned, bounded local JSON. No cookies, account identity, consent or downloaded media. */
object PersonalizationBackup {
    const val MAX_BYTES = 4 * 1024 * 1024
    data class Prepared(val settings: JSONObject, val favorites: FavoritesRepository.Snapshot)
    fun export(settings: SettingsRepository, favorites: FavoritesRepository): String = JSONObject()
        .put("format", "aumakua-personalization").put("version", 1)
        .put("settings", settings.exportPersonalization()).put("favorites", favorites.export()).toString(2)
    fun prepare(text: String): Prepared {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val root = JSONObject(text)
        require(root.keys().asSequence().toSet() == setOf("format", "version", "settings", "favorites"))
        require(root.getString("format") == "aumakua-personalization" && root.getInt("version") == 1)
        val settings = root.getJSONObject("settings")
        SettingsRepository.validatePersonalization(settings)
        return Prepared(settings, FavoritesRepository.decode(root.getJSONObject("favorites")))
    }
    fun restore(prepared: Prepared, settings: SettingsRepository, favorites: FavoritesRepository, merge: Boolean = false) {
        // Revalidate both before either store is changed, even for programmatic callers.
        SettingsRepository.validatePersonalization(prepared.settings)
        val validated = FavoritesRepository.decode(FavoritesRepository.encode(prepared.favorites))
        val hidden = settings.hiddenProfiles
        val importedHidden = prepared.settings.optJSONArray("hiddenProfiles")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
        if (merge) require((hidden + importedHidden).size <= 10000)
        if (merge) favorites.merge(validated) else favorites.restore(validated)
        settings.restorePersonalization(prepared.settings)
        if (merge) settings.hiddenProfiles = settings.hiddenProfiles + hidden
    }
}
