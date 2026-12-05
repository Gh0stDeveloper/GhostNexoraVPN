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
        ENGLISH("en", R.string.language_english, R.string.language_english_desc),
        PORTUGUESE("pt", R.string.language_portuguese, R.string.language_portuguese_desc),
        FRENCH("fr", R.string.language_french, R.string.language_french_desc),
        RUSSIAN("ru", R.string.language_russian, R.string.language_russian_desc),
        CHINESE("zh", R.string.language_chinese, R.string.language_chinese_desc),
        ARABIC("ar", R.string.language_arabic, R.string.language_arabic_desc),
        HINDI("hi", R.string.language_hindi, R.string.language_hindi_desc),
        INDONESIAN("in", R.string.language_indonesian, R.string.language_indonesian_desc),
        VIETNAMESE("vi", R.string.language_vietnamese, R.string.language_vietnamese_desc),
        BENGALI("bn", R.string.language_bengali, R.string.language_bengali_desc),
        THAI("th", R.string.language_thai, R.string.language_thai_desc),
        PERSIAN("fa", R.string.language_persian, R.string.language_persian_desc),
        URDU("ur", R.string.language_urdu, R.string.language_urdu_desc),
        TURKISH("tr", R.string.language_turkish, R.string.language_turkish_desc),
        UKRAINIAN("uk", R.string.language_ukrainian, R.string.language_ukrainian_desc),
        MALAY("ms", R.string.language_malay, R.string.language_malay_desc),
        FILIPINO("tl", R.string.language_filipino, R.string.language_filipino_desc),
        BURMESE("my", R.string.language_burmese, R.string.language_burmese_desc),
        SWAHILI("sw", R.string.language_swahili, R.string.language_swahili_desc),
        GERMAN("de", R.string.language_german, R.string.language_german_desc),
        ITALIAN("it", R.string.language_italian, R.string.language_italian_desc),
        DUTCH("nl", R.string.language_dutch, R.string.language_dutch_desc),
        POLISH("pl", R.string.language_polish, R.string.language_polish_desc),
        JAPANESE("ja", R.string.language_japanese, R.string.language_japanese_desc),
        KOREAN("ko", R.string.language_korean, R.string.language_korean_desc),
        TAMIL("ta", R.string.language_tamil, R.string.language_tamil_desc),
        TELUGU("te", R.string.language_telugu, R.string.language_telugu_desc),
        NEPALI("ne", R.string.language_nepali, R.string.language_nepali_desc),
        PUNJABI("pa", R.string.language_punjabi, R.string.language_punjabi_desc),
        UZBEK("uz", R.string.language_uzbek, R.string.language_uzbek_desc),
        KAZAKH("kk", R.string.language_kazakh, R.string.language_kazakh_desc),
        AZERBAIJANI("az", R.string.language_azerbaijani, R.string.language_azerbaijani_desc),
        PASHTO("ps", R.string.language_pashto, R.string.language_pashto_desc);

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
