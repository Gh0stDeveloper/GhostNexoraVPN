package com.ghostnexora.vpn.util

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import java.util.Locale

/**
 * In-app language selection. Android 13+ stores the choice as the per-app
 * locale; older versions keep it in private preferences and apply it when the
 * application and activity contexts are created.
 */
object AppLanguage {
    enum class Option(val tag: String, @StringRes val labelRes: Int, @StringRes val descriptionRes: Int) {
        SYSTEM("", R.string.language_system, R.string.language_system_desc),
        SPANISH("es", R.string.language_spanish, R.string.language_spanish_desc),
        ENGLISH("en", R.string.language_english, R.string.language_english_desc);

        companion object {
            fun fromTag(tag: String?): Option =
                entries.firstOrNull { it.tag.isNotEmpty() && tag?.startsWith(it.tag) == true } ?: SYSTEM
        }
    }

    private const val PREFS = "app_language"
    private const val KEY_TAG = "tag"

    fun current(context: Context): Option =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            Option.fromTag(locales?.takeIf { !it.isEmpty }?.get(0)?.language)
        } else {
            Option.fromTag(storedTag(context))
        }

    fun apply(activity: Activity, option: Option) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The system persists the choice and recreates the activity.
            activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (option == Option.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(option.tag)
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TAG, option.tag).apply()
            activity.recreate()
        }
    }

    /** Applies the stored language to [base] on Android 12 and older. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = storedTag(base)?.takeIf(String::isNotBlank) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLocales(LocaleList(locale))
        return base.createConfigurationContext(configuration)
    }

    private fun storedTag(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null)
}
