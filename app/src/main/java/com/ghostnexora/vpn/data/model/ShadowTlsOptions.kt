package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/**
 * Typed view of a ShadowTLS v3 profile. ShadowTLS disguises Shadowsocks
 * traffic as a plain TLS handshake towards a real SNI; it is not an Xray
 * protocol, so it runs through the bundled sing-box subprocess, like TUIC.
 *
 * The Shadowsocks password lives in [VpnProfile.password] and the cipher in
 * [cipher]; the ShadowTLS v3 handshake password is separate
 * ([shadowTlsPassword]) and lives in [VpnProfile.payload] together with the
 * optional ECH config, encoded with [XrayOptionCodec].
 */
data class ShadowTlsOptions(
    val cipher: ShadowsocksCipher = ShadowsocksCipher.AES_256_GCM,
    val shadowTlsPassword: String = "",
    val echConfig: String = "",
    val allowInsecure: Boolean = false,
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(shadowsocksPassword: String): Int? {
        if (!cipher.accepts(shadowsocksPassword)) return R.string.shadowtls_err_password
        if (shadowTlsPassword.isBlank()) return R.string.shadowtls_err_shadowtls_password
        return null
    }

    fun encode(): String {
        val values = mutableListOf("method" to cipher.id, "stls_pw" to shadowTlsPassword.trim())
        if (echConfig.isNotBlank()) values += "ech" to echConfig.trim()
        if (allowInsecure) values += "insecure" to "1"
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("method", "cipher", "stls_pw", "ech", "insecure")

        private fun flag(value: String?): Boolean =
            value != null && (value == "1" || value.equals("true", true))

        fun parse(payload: String): ShadowTlsOptions {
            val map = XrayOptionCodec.decode(payload)
            return ShadowTlsOptions(
                cipher = ShadowsocksCipher.fromId(map["method"] ?: map["cipher"] ?: "")
                    ?: ShadowsocksCipher.AES_256_GCM,
                shadowTlsPassword = map["stls_pw"].orEmpty(),
                echConfig = map["ech"].orEmpty(),
                allowInsecure = flag(map["insecure"]),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
