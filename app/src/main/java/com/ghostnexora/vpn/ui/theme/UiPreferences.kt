package com.ghostnexora.vpn.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.ghostnexora.vpn.R

/** Accent families offered in Settings > Personalization. */
enum class AccentColor(
    val id: String,
    @StringRes val labelRes: Int,
    val primary: Color,
    val onPrimary: Color,
    val container: Color,
    val onContainer: Color,
    val swatch: Color
) {
    BLUE("blue", R.string.accent_blue, Color(0xFFAFC6FF), Color(0xFF0F2F60), Color(0xFF2C4678), Color(0xFFD9E2FF), Color(0xFF4A7BE0)),
    VIOLET("violet", R.string.accent_violet, Color(0xFFCFBDFE), Color(0xFF36275D), Color(0xFF4D3D75), Color(0xFFE9DDFF), Color(0xFF7E5BC2)),
    GREEN("green", R.string.accent_green, Color(0xFF8FD88A), Color(0xFF00390A), Color(0xFF1F5223), Color(0xFFAAF5A4), Color(0xFF43A047)),
    ORANGE("orange", R.string.accent_orange, Color(0xFFFFB77C), Color(0xFF4D2600), Color(0xFF6D3A06), Color(0xFFFFDCC2), Color(0xFFF57C00)),
    RED("red", R.string.accent_red, Color(0xFFFFB4AB), Color(0xFF690005), Color(0xFF7F2A26), Color(0xFFFFDAD6), Color(0xFFE53935));

    companion object {
        fun fromId(id: String?): AccentColor = entries.firstOrNull { it.id == id } ?: BLUE
    }
}

/**
 * Interface preferences of the UI process. Values are Compose state, so every
 * color token that reads them recomposes as soon as the user changes them.
 */
object UiPreferences {
    private const val FILE = "ui_preferences"
    private const val KEY_ACCENT = "accent"
    private const val KEY_AMOLED = "amoled"
    private const val KEY_ANIMATIONS = "animations"

    private var prefs: SharedPreferences? = null

    var accent by mutableStateOf(AccentColor.BLUE)
        private set
    var amoled by mutableStateOf(false)
        private set
    var animations by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = store
        accent = AccentColor.fromId(store.getString(KEY_ACCENT, null))
        amoled = store.getBoolean(KEY_AMOLED, false)
        animations = store.getBoolean(KEY_ANIMATIONS, true)
    }

    fun updateAccent(value: AccentColor) {
        accent = value
        prefs?.edit()?.putString(KEY_ACCENT, value.id)?.apply()
    }

    fun updateAmoled(value: Boolean) {
        amoled = value
        prefs?.edit()?.putBoolean(KEY_AMOLED, value)?.apply()
    }

    fun updateAnimations(value: Boolean) {
        animations = value
        prefs?.edit()?.putBoolean(KEY_ANIMATIONS, value)?.apply()
    }
}
