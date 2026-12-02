package com.ghostnexora.vpn.util

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

/**
 * Stable device ID used to lock exported files to one phone (HWID lock).
 *
 * It is derived from Settings.Secure.ANDROID_ID, which Android scopes to the
 * app signing key, user and device, and is hashed so the raw value is never
 * shown or shared. When ANDROID_ID is unavailable a random ID is generated
 * once and kept in private storage.
 */
object DeviceIdentity {
    private const val PREFS = "device_identity"
    private const val KEY_FALLBACK = "fallback_id"

    @Volatile
    private var cached: String? = null

    @SuppressLint("HardwareIds")
    fun id(context: Context): String {
        cached?.let { return it }
        val app = context.applicationContext
        val androidId = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
            ?: fallback(app)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("nexora-tunnel/hwid|$androidId".toByteArray(Charsets.UTF_8))
        val value = digest.joinToString("") { "%02x".format(it) }.take(32)
        cached = value
        return value
    }

    /** Normalizes a pasted device ID; returns null when it is not valid. */
    fun normalize(value: String): String? {
        val normalized = value.filterNot { it.isWhitespace() || it == '-' || it == ':' }.lowercase()
        return normalized.takeIf { it.length in 16..64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    private fun fallback(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_FALLBACK, null)?.let { return it }
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_FALLBACK, generated).apply()
        return generated
    }
}
