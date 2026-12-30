package com.mobilerun.portal.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import com.mobilerun.portal.R

/** The device language applies until the user selects a language in Portal or Android settings. */
object AppLanguage {
    /** [nativeName] stays readable even when the current app language is unfamiliar. */
    data class Option(val tag: String, @StringRes val nativeName: Int, @StringRes val name: Int)

    val OPTIONS = listOf(
        Option("tg", R.string.language_tajik, R.string.language_name_tajik),
        Option("ru", R.string.language_russian, R.string.language_name_russian),
        Option("en", R.string.language_english, R.string.language_name_english),
    )

    /** The tag in the resolved catalog also handles a multilingual device or English fallback. */
    fun current(context: Context): Option =
        OPTIONS.first { it.tag == context.getString(R.string.portal_locale_tag) }

    fun set(tag: String) {
        require(OPTIONS.any { it.tag == tag })
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }

    /** Older versions offered Korean. Fall back to the device rather than silently pinning English. */
    fun migrateLegacyChoice() {
        if (AppCompatDelegate.getApplicationLocales()[0]?.language == "ko") {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }

    /** Non-AppCompat activities, overlay views and notifications need a localized context before API 33. */
    fun localized(context: Context): Context = ContextCompat.getContextForLanguage(context)
}

/** Localize user-facing service strings without changing the locale of API payloads or logs. */
fun Context.portalText(@StringRes id: Int, vararg args: Any): String {
    val localized = AppLanguage.localized(this)
    return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
}
