package com.alexandr5476.lifetracing.ui.appearance

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat

enum class AppLanguage(
    val languageTag: String,
) {
    SYSTEM(""),
    ENGLISH("en"),
    RUSSIAN("ru"),
    ;

    companion object {
        fun fromLanguageTag(value: String?): AppLanguage = entries.firstOrNull { it.languageTag == value } ?: SYSTEM
    }
}

/**
 * AppCompat persists per-app locales itself, so language is intentionally not duplicated in DataStore.
 */
object AppLanguageController {
    /** The application resources can still have the system locale after the last Activity closes. */
    internal fun forBackground(context: Context): Context {
        val selected = LocaleManagerCompat.getApplicationLocales(context)
        if (selected.isEmpty || selected.get(0) == context.resources.configuration.locales[0]) return context
        // Override only language. Keep the display width, font scale and other device settings.
        val override = Configuration().apply { ConfigurationCompat.setLocales(this, selected) }
        return context.createConfigurationContext(override)
    }

    fun current(): AppLanguage {
        val locales = AppCompatDelegate.getApplicationLocales()
        val language = AppLanguage.fromLanguageTag(locales.get(0)?.language)
        // Unsupported leading locales must relinquish the platform override as well as select SYSTEM.
        if (language == AppLanguage.SYSTEM && !locales.isEmpty) {
            apply(AppLanguage.SYSTEM)
        }
        return language
    }

    fun apply(language: AppLanguage) {
        val locales =
            if (language == AppLanguage.SYSTEM) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(language.languageTag)
            }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
