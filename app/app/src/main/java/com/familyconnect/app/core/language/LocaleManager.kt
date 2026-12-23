package com.familyconnect.app.core.language

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Manages the per-app language choice. The choice belongs to the phone, not to a Profile,
 * so signing out does not change it. Until someone chooses, the app follows the phone.
 */
object LocaleManager {
    /** Set the app language. Pass null to follow the phone. */
    fun setLocale(locale: Locale?) {
        val locales = if (locale == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.create(locale)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
