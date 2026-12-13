package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/** TUIC v5 congestion controller. */
enum class TuicCongestion(val id: String, val label: String) {
    BBR("bbr", "BBR"),
    CUBIC("cubic", "CUBIC"),
    NEW_RENO("new_reno", "New Reno");

    companion object {
        fun fromId(value: String?): TuicCongestion =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: BBR
    }
}

/** TUIC v5 UDP relay mode. */
enum class TuicUdpRelay(val id: String, val label: String) {
    NATIVE("native", "Native"),
    QUIC("quic", "QUIC");

    companion object {
        fun fromId(value: String?): TuicUdpRelay =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: NATIVE
    }
}

/**
 * Typed view of a TUIC v5 profile. The UUID is stored in [VpnProfile.username]
 * and the password in [VpnProfile.password]; the remaining QUIC/TLS tuning
 * lives in [VpnProfile.payload], encoded with [XrayOptionCodec].
 *
 * TUIC is not an Xray-core protocol: it runs through the bundled sing-box
 * subprocess, so these options map to sing-box's `tuic` outbound.
 */
data class TuicOptions(
    val congestion: TuicCongestion = TuicCongestion.BBR,
    val udpRelay: TuicUdpRelay = TuicUdpRelay.NATIVE,
    val alpn: String = "h3",
    val zeroRtt: Boolean = false,
    val allowInsecure: Boolean = false,
    /** Optional ECHConfig (PEM) for Encrypted Client Hello on the TUIC TLS. */
    val echConfig: String = "",
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(uuid: String, password: String): Int? {
        if (uuid.isBlank()) return R.string.tuic_err_uuid
        if (password.isBlank()) return R.string.tuic_err_password
        return null
    }

    fun encode(): String {
        val values = mutableListOf(
            "cc" to congestion.id,
            "urm" to udpRelay.id,
            "alpn" to alpn.replace(" ", "")
        )
        if (zeroRtt) values += "zrtt" to "1"
        if (allowInsecure) values += "insecure" to "1"
        if (echConfig.isNotBlank()) values += "ech" to echConfig.trim()
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("cc", "urm", "alpn", "zrtt", "insecure", "sni", "ech")

        private fun flag(value: String?): Boolean =
            value != null && (value == "1" || value.equals("true", true))

        fun parse(payload: String): TuicOptions {
            val map = XrayOptionCodec.decode(payload)
            return TuicOptions(
                congestion = TuicCongestion.fromId(map["cc"]),
                udpRelay = TuicUdpRelay.fromId(map["urm"]),
                alpn = map["alpn"].orEmpty().ifBlank { "h3" },
                zeroRtt = flag(map["zrtt"]),
                allowInsecure = flag(map["insecure"]),
                echConfig = map["ech"].orEmpty(),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
