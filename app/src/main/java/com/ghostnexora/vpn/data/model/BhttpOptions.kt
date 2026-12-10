package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/**
 * Typed view of a BHTTP (DragonCore binary HTTP transport) profile. The SSH
 * credentials live in [VpnProfile.username]/[VpnProfile.password] and the
 * panel host/port in [VpnProfile.host]/[VpnProfile.port]; the transport
 * tuning below lives in [VpnProfile.payload], encoded with [XrayOptionCodec].
 *
 * The up/down slots are the number of parallel v2 lanes (1..8 each). On a
 * v1-only server the client falls back to a single connection and the slots
 * have no effect.
 *
 * JTHCP: the reference client exposes a "Modo JTHCP (bhttpMode)" switch, but
 * no wire mapping for it is verified in the DragonCore server sources (the
 * string appears nowhere there). The flag is stored and passed into the
 * framing layer, but no byte is emitted for it until a server-side
 * reference confirms what it does. See [com.ghostnexora.vpn.tunnel.BhttpFraming].
 */
data class BhttpOptions(
    /** Wrap the TCP connection to the panel in TLS. */
    val useTls: Boolean = false,
    /** Parallel v2 upload lanes, 1..8. */
    val upSlots: Int = 1,
    /** Parallel v2 download lanes, 1..8. */
    val downSlots: Int = 1,
    /** Resolve the panel host to an address before connecting. */
    val resolveDns: Boolean = true,
    /** JTHCP mode switch. Unverified wire semantics: stored, not emitted. */
    val jthcp: Boolean = false,
    /** TCP/TLS connect timeout, seconds, 1..120. */
    val connectTimeoutSec: Int = 10,
    /** Reconnect attempts for the initial transport open, 0..10. */
    val retries: Int = 2,
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(): Int? = when {
        upSlots !in 1..8 || downSlots !in 1..8 -> R.string.bhttp_err_slots
        connectTimeoutSec !in 1..120 -> R.string.bhttp_err_timeout
        retries !in 0..10 -> R.string.bhttp_err_retries
        else -> null
    }

    fun encode(): String {
        val values = mutableListOf(
            "up" to upSlots.toString(),
            "down" to downSlots.toString(),
            "timeout" to connectTimeoutSec.toString(),
            "retry" to retries.toString()
        )
        if (useTls) values += "tls" to "1"
        // resolveDns defaults to true on parse, so it must always be
        // written; omitting it when false would silently flip it to true.
        values += "dns" to if (resolveDns) "1" else "0"
        if (jthcp) values += "jthcp" to "1"
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("tls", "up", "down", "dns", "jthcp", "timeout", "retry")

        private fun flag(value: String?): Boolean =
            value != null && (value == "1" || value.equals("true", true))

        private fun intValue(map: Map<String, String>, key: String, fallback: Int): Int =
            map[key]?.toIntOrNull() ?: fallback

        @JvmStatic
        fun parse(payload: String): BhttpOptions {
            val map = XrayOptionCodec.decode(payload)
            return BhttpOptions(
                useTls = flag(map["tls"]),
                upSlots = intValue(map, "up", 1).coerceIn(1, 8),
                downSlots = intValue(map, "down", 1).coerceIn(1, 8),
                resolveDns = if (map.containsKey("dns")) flag(map["dns"]) else true,
                jthcp = flag(map["jthcp"]),
                connectTimeoutSec = intValue(map, "timeout", 10).coerceIn(1, 120),
                retries = intValue(map, "retry", 2).coerceIn(0, 10),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
