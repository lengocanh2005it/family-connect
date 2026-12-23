package com.familyconnect.app.core.language

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Manages the per-app language choice. The choice belongs to the phone, not to a Profile,
 * so signing out does not change it. Until someone chooses, the app follows the phone.
 */
object LocaleManager {
    private const val KEY_LOCALE = "app_locale"

    /** The currently selected locale, or null to follow the phone. */
    fun getSelectedLocale(context: Context): Locale? {
        val locales = AppCompatDelegate.getApplicationLocales()
        return if (locales.isEmpty) null else locales[0]
    }

    /** Set the app language. Pass null to follow the phone. */
    fun setLocale(context: Context, locale: Locale?) {
        val locales = if (locale == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.create(locale)
        AppCompatDelegate.setApplicationLocales(locales)
    }

    /** Set by language tag, e.g. "en" or "vi". Pass null to follow the phone. */
    fun setLocaleByTag(context: Context, tag: String?) {
        val locale = tag?.let { Locale.forLanguageTag(it) }
        setLocale(context, locale)
    }

    /** The language tag of the currently selected locale, or null to follow the phone. */
    fun getSelectedLocaleTag(context: Context): String? {
        return getSelectedLocale(context)?.toLanguageTag()
    }

    /** Whether the app is currently showing Vietnamese. */
    fun isVietnamese(context: Context): Boolean {
        val locale = getSelectedLocale(context) ?: Locale.getDefault()
        return locale.language == "vi"
    }
}
