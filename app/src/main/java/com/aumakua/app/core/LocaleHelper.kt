package com.aumakua.app.core

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Applies the user-selected locale to a base context (used in attachBaseContext). */
object LocaleHelper {
    fun wrap(base: Context, language: SettingsRepository.Language): Context {
        val locale = language.toLocaleOrNull() ?: return base
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
