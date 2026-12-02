package com.ghostnexora.vpn.security

import android.os.Build
import android.os.SystemClock
import java.net.HttpURLConnection
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Current date and time that the user cannot move by changing the phone clock.
 *
 * Sources, in order:
 * 1. the network time kept by Android (NITZ/NTP, Android 13+);
 * 2. the Date header of HTTPS responses from well-known servers (TLS
 *    guarantees the answer comes from them).
 *
 * A successful reading is anchored to [SystemClock.elapsedRealtime], which is
 * monotonic and not affected by clock changes, so later calls in the same
 * process do not need the network. Returns 0 when no trusted time is
 * available; callers must then refuse anything that expires.
 */
object TrustedClock {
    private val SOURCES = listOf(
        "https://www.google.com/generate_204",
        "https://www.cloudflare.com/cdn-cgi/trace",
        "https://www.apple.com/library/test/success.html"
    )
    private const val TIMEOUT_MS = 6_000

    @Volatile
    private var anchorWallMillis = 0L

    @Volatile
    private var anchorElapsedMillis = 0L

    /** Trusted epoch milliseconds, or 0. Performs network I/O: never call it on the main thread. */
    fun nowMillis(): Long {
        if (anchorWallMillis > 0) return anchorWallMillis + (SystemClock.elapsedRealtime() - anchorElapsedMillis)
        val network = systemNetworkTime() ?: httpsDate() ?: return 0L
        anchor(network)
        return network
    }

    private fun anchor(wallMillis: Long) {
        anchorElapsedMillis = SystemClock.elapsedRealtime()
        anchorWallMillis = wallMillis
    }

    private fun systemNetworkTime(): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching { SystemClock.currentNetworkTimeClock().millis() }.getOrNull()?.takeIf { it > 0 }
    }

    private fun httpsDate(): Long? {
        for (source in SOURCES) {
            val started = SystemClock.elapsedRealtime()
            val date = runCatching {
                val connection = java.net.URI(source).toURL().openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "HEAD"
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.connect()
                    connection.responseCode
                    connection.getHeaderField("Date")
                } finally {
                    connection.disconnect()
                }
            }.getOrNull() ?: continue
            val parsed = runCatching {
                SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("GMT") }
                    .parse(date)?.time
            }.getOrNull() ?: continue
            // Half of the round trip compensates the delay of the answer.
            return parsed + (SystemClock.elapsedRealtime() - started) / 2
        }
        return null
    }
}
