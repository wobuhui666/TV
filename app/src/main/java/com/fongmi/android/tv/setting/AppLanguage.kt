package com.fongmi.android.tv.setting

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import com.fongmi.android.tv.R
import java.util.Locale

enum class AppLanguage(private val tag: String, @get:StringRes val label: Int) {
    SYSTEM("", R.string.app_language_system),
    SIMPLIFIED_CHINESE("zh-CN", R.string.app_language_simplified),
    TRADITIONAL_CHINESE("zh-TW", R.string.app_language_traditional),
    ENGLISH("en", R.string.app_language_english);

    fun apply(context: Context) {
        val locales = LocaleListCompat.forLanguageTags(tag)
        if (Build.VERSION.SDK_INT < 33) {
            // AppCompat localizes activities on older Android. Shared strings also
            // need a localized application context, including during recreation.
            updateLegacyResources(context.applicationContext, locales)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    companion object {
        @Volatile private var legacyResources: Resources? = null

        @JvmStatic
        fun initialize(base: Context) {
            if (Build.VERSION.SDK_INT < 33) {
                updateLegacyResources(base, LocaleManagerCompat.getApplicationLocales(base))
            }
        }

        @JvmStatic
        fun resources(context: Context): Resources = legacyResources ?: context.resources

        @JvmStatic
        fun locale(context: Context): Locale = selectedLocale(context)
            ?: context.resources.configuration.locales[0]
            ?: Locale.getDefault()

        fun current(context: Context): AppLanguage {
            val locale = selectedLocale(context) ?: return SYSTEM
            return when (locale.language) {
                "en" -> ENGLISH
                "zh" -> when (locale.script) {
                    "Hans" -> SIMPLIFIED_CHINESE
                    "Hant" -> TRADITIONAL_CHINESE
                    else -> when (locale.country) {
                        "TW", "HK", "MO" -> TRADITIONAL_CHINESE
                        else -> SIMPLIFIED_CHINESE
                    }
                }
                else -> SYSTEM
            }
        }

        private fun selectedLocale(context: Context): Locale? = if (Build.VERSION.SDK_INT < 33) {
            legacyResources?.configuration?.locales?.get(0)
        } else {
            LocaleManagerCompat.getApplicationLocales(context)[0]
        }

        private fun updateLegacyResources(context: Context, locales: LocaleListCompat) {
            legacyResources = if (locales.isEmpty) null else {
                val configuration = Configuration()
                ConfigurationCompat.setLocales(configuration, locales)
                context.createConfigurationContext(configuration).resources
            }
        }
    }
}
