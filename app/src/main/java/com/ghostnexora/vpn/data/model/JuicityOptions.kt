package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/**
 * Typed view of a Juicity profile. Juicity is a QUIC protocol with its own
 * handshake obfuscation, close to TUIC/Hysteria2. It runs through the
 * bundled sing-box subprocess, so these options map to sing-box's `juicity`
 * outbound.
 *
 * The UUID is stored in [VpnProfile.username] and the password in
 * [VpnProfile.password]; the remaining QUIC/TLS tuning lives in
 * [VpnProfile.payload], encoded with [XrayOptionCodec].
 */
data class JuicityOptions(
    val congestion: TuicCongestion = TuicCongestion.BBR,
    val alpn: String = "h3",
    val allowInsecure: Boolean = false,
    /** Optional ECHConfig (PEM) for Encrypted Client Hello on the Juicity TLS. */
    val echConfig: String = "",
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(uuid: String, password: String): Int? {
        if (uuid.isBlank()) return R.string.juicity_err_uuid
        if (password.isBlank()) return R.string.juicity_err_password
        return null
    }

    fun encode(): String {
        val values = mutableListOf(
            "cc" to congestion.id,
            "alpn" to alpn.replace(" ", "")
        )
        if (allowInsecure) values += "insecure" to "1"
        if (echConfig.isNotBlank()) values += "ech" to echConfig.trim()
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("cc", "alpn", "insecure", "ech", "sni")

        private fun flag(value: String?): Boolean =
            value != null && (value == "1" || value.equals("true", true))

        fun parse(payload: String): JuicityOptions {
            val map = XrayOptionCodec.decode(payload)
            return JuicityOptions(
                congestion = TuicCongestion.fromId(map["cc"]),
                alpn = map["alpn"].orEmpty().ifBlank { "h3" },
                allowInsecure = flag(map["insecure"]),
                echConfig = map["ech"].orEmpty(),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
