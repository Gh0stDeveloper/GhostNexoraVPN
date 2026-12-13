package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.AppText
import java.net.URLEncoder

/** NaiveProxy transport: the upstream proxy speaks HTTP/2 (or QUIC). */
enum class NaiveProtocol(val id: String, val label: String) {
    HTTPS("https", "HTTPS"),
    QUIC("quic", "QUIC");

    companion object {
        fun fromId(value: String?): NaiveProtocol =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: HTTPS
    }
}

/**
 * Typed view of a NaiveProxy profile. The username is stored in
 * [VpnProfile.username] and the password in [VpnProfile.password]; the
 * remaining tuning lives in [VpnProfile.payload], encoded with
 * [XrayOptionCodec].
 *
 * NaiveProxy is not an Xray-core protocol: it runs through the bundled
 * `naive` subprocess (Chromium network stack), which exposes a local SOCKS
 * endpoint; the Xray TUN then routes to that SOCKS endpoint, exactly like
 * the sing-box bridge used for TUIC. The SNI is the proxy hostname itself:
 * the naive CLI has no custom-SNI flag.
 */
data class NaiveOptions(
    val protocol: NaiveProtocol = NaiveProtocol.HTTPS,
    val extras: Map<String, String> = emptyMap()
) {
    @StringRes
    fun validationError(username: String, password: String): Int? {
        if (username.isBlank()) return R.string.naive_err_username
        if (password.isBlank()) return R.string.naive_err_password
        return null
    }

    fun encode(): String {
        val values = mutableListOf("proto" to protocol.id)
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf("proto")

        fun parse(payload: String): NaiveOptions {
            val map = XrayOptionCodec.decode(payload)
            return NaiveOptions(
                protocol = NaiveProtocol.fromId(map["proto"]),
                extras = map.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }

        /** Local SOCKS endpoint the naive subprocess listens on. */
        fun listenUrl(localPort: Int): String {
            require(localPort in 1..65535) { "invalid local port" }
            return "socks://127.0.0.1:$localPort"
        }

        /**
         * The `--proxy` URL for a profile: `scheme://user:pass@host:port`.
         * Credentials are percent-encoded; IPv6 hosts are bracketed.
         */
        fun proxyUrl(profile: VpnProfile): String {
            require(profile.host.isNotBlank()) { AppText.get(R.string.naive_err_host) }
            require(profile.port in 1..65535) { AppText.get(R.string.naive_err_port) }
            require(profile.username.isNotBlank()) { AppText.get(R.string.naive_err_username) }
            require(profile.password.isNotBlank()) { AppText.get(R.string.naive_err_password) }
            val options = parse(profile.payload)
            val host = profile.host.trim().let { raw ->
                if (raw.contains(':') && !raw.startsWith("[")) "[$raw]" else raw
            }
            val user = encodeUserInfo(profile.username.trim())
            val pass = encodeUserInfo(profile.password)
            return "${options.protocol.id}://$user:$pass@$host:${profile.port}"
        }

        /**
         * Full CLI argv (after the binary path) for a profile: a local SOCKS
         * listener plus the upstream naive proxy URL.
         */
        @JvmStatic
        fun args(profile: VpnProfile, localPort: Int): List<String> = listOf(
            "--listen=${listenUrl(localPort)}",
            "--proxy=${proxyUrl(profile)}"
        )

        private fun encodeUserInfo(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
    }
}
