package com.ghostnexora.vpn.util

import android.content.Context
import androidx.annotation.StringRes

/**
 * Localized text for code that has no Activity at hand (VPN engine, service,
 * importers). It uses the application context, which already carries the
 * language chosen in the app (see [AppLanguage]).
 *
 * Every user-visible text lives in the strings.xml resources; code only
 * references resource ids.
 */
object AppText {
    @Volatile
    private var context: Context? = null

    fun init(application: Context) {
        context = application.applicationContext
        com.ghostnexora.vpn.tunnel.OpenVpnStrings.install()
    }

    /** Resource text, or `#id` followed by the arguments when called before [init] (unit tests). */
    @JvmStatic
    fun get(@StringRes id: Int, vararg args: Any?): String {
        val current = context ?: return "#$id" + args.joinToString("") { " $it" }
        return if (args.isEmpty()) current.getString(id) else current.getString(id, *args)
    }
}
