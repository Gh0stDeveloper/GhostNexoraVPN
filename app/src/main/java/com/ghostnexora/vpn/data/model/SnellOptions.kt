package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/** Snell protocol version. */
enum class SnellVersion(val id: String, val label: String) {
    V2("v2", "v2"),
    V3("v3", "v3"),
    V4("v4", "v4");

    companion object {
        fun fromId(value: String?): SnellVersion =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: V2
    }
}

/** Snell obfuscation layered on the TCP stream. */
enum class SnellObfs(val id: String, val label: String) {
    NONE("", "Ninguno"),
    HTTP("http", "HTTP"),
    TLS("tls", "TLS");

    companion object {
        fun fromId(value: String?): SnellObfs {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return when {
                normalized.isBlank() || normalized == "none" -> NONE
                normalized.startsWith("http") -> HTTP
                normalized.startsWith("tls") -> TLS
                else -> NONE
            }
        }
    }
}

/**
 * Typed view of a Snell profile. Snell is the simple Surge proxy protocol
 * (PSK auth, optional HTTP/TLS obfuscation). It runs through the bundled
 * sing-box subprocess, so these options map to sing-box's `snell` outbound.
 *
 * The PSK is stored in [VpnProfile.password]; version and obfuscation live
 * in [VpnProfile.payload], encoded with [XrayOptionCodec].
 *
 * Note: Snell has no TLS object in sing-box, so ECH does not apply here —
 * ECH only exists on the TLS outbounds (TUIC, ShadowTLS, Juicity).
 */
data class SnellOptions(
    val version: SnellVersion = SnellVersion.V2,
    val obfs: SnellObfs = SnellObfs.NONE,
    val obfsHost: String = "",
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(psk: String): Int? {
        if (psk.isBlank()) return R.string.snell_err_psk
        return null
    }

    fun encode(): String {
        val values = mutableListOf("version" to version.id)
        if (obfs != SnellObfs.NONE) {
            values += "obfs" to obfs.id
            if (obfsHost.isNotBlank()) values += "obfs_host" to obfsHost.trim()
        }
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("version", "obfs", "obfs_host")

        fun parse(payload: String): SnellOptions {
            val map = XrayOptionCodec.decode(payload)
            val obfs = SnellObfs.fromId(map["obfs"])
            return SnellOptions(
                version = SnellVersion.fromId(map["version"]),
                obfs = obfs,
                obfsHost = if (obfs == SnellObfs.NONE) "" else map["obfs_host"].orEmpty(),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
