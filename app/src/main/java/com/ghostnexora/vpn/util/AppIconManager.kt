package com.ghostnexora.vpn.util

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/**
 * The launcher icon variants the user can choose from. Each maps to an
 * <activity-alias> in the manifest; exactly one alias is enabled at a time.
 */
enum class AppIcon(
    val id: String,
    val alias: String,
    @DrawableRes val preview: Int,
    @StringRes val labelRes: Int,
    @StringRes val descRes: Int
) {
    SOLID_BLACK(
        "solid_black", "com.ghostnexora.vpn.LauncherSolidBlack",
        R.drawable.ic_app_preview_black, R.string.icon_solid_black, R.string.icon_solid_black_desc
    ),
    SOLID_WHITE(
        "solid_white", "com.ghostnexora.vpn.LauncherSolidWhite",
        R.drawable.ic_app_preview_white, R.string.icon_solid_white, R.string.icon_solid_white_desc
    ),
    LIGATURE(
        "ligature", "com.ghostnexora.vpn.LauncherLigature",
        R.drawable.ic_app_preview_ligature, R.string.icon_ligature, R.string.icon_ligature_desc
    ),
    TUNNEL(
        "tunnel", "com.ghostnexora.vpn.LauncherTunnel",
        R.drawable.ic_app_preview_tunnel, R.string.icon_tunnel, R.string.icon_tunnel_desc
    ),
    OUTLINE(
        "outline", "com.ghostnexora.vpn.LauncherOutline",
        R.drawable.ic_app_preview_outline, R.string.icon_outline, R.string.icon_outline_desc
    ),
    MONOLITH(
        "monolith", "com.ghostnexora.vpn.LauncherMonolith",
        R.drawable.ic_app_preview_monolith, R.string.icon_monolith, R.string.icon_monolith_desc
    );

    companion object {
        val DEFAULT = SOLID_BLACK
        fun fromId(id: String?): AppIcon = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * Switches the launcher icon by enabling the chosen alias and disabling the
 * rest. The selection is persisted so the picker can show the current choice.
 */
object AppIconManager {
    private const val FILE = "app_icon_prefs"
    private const val KEY = "selected_icon"

    fun current(context: Context): AppIcon = AppIcon.fromId(prefs(context).getString(KEY, null))

    fun apply(context: Context, icon: AppIcon) {
        if (current(context) == icon) return
        val pm = context.packageManager
        val pkg = context.packageName
        AppIcon.entries.forEach { entry ->
            val state = if (entry == icon) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(
                ComponentName(pkg, entry.alias),
                state,
                PackageManager.DONT_KILL_APP
            )
        }
        prefs(context).edit().putString(KEY, icon.id).apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
