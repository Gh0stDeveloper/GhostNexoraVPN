package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.JuicityOptions
import com.ghostnexora.vpn.data.model.SnellObfs
import com.ghostnexora.vpn.data.model.SnellOptions
import com.ghostnexora.vpn.data.model.ShadowTlsOptions
import com.ghostnexora.vpn.data.model.TuicOptions
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.util.AppText
import com.ghostnexora.vpn.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the sing-box configuration for the modes served by the bundled
 * sing-box subprocess (TUIC, ShadowTLS, Juicity, Snell).
 *
 * sing-box runs as a subprocess and only exposes a local SOCKS/HTTP (`mixed`)
 * inbound on [localPort]; the Xray TUN then routes every packet to that port,
 * exactly like the SSH SOCKS bridge. No TUN is created inside sing-box, so the
 * two cores never contend for the Android interface.
 */
object SingboxConfigFactory {
    fun buildTuic(profile: VpnProfile, localPort: Int): String {
        require(profile.host.isNotBlank()) { AppText.get(R.string.tuic_err_host) }
        require(profile.port in 1..65535) { AppText.get(R.string.tuic_err_port) }
        require(profile.username.isNotBlank()) { AppText.get(R.string.tuic_err_uuid) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.tuic_err_password) }
        require(localPort in 1..65535) { "invalid local port" }

        val options = TuicOptions.parse(profile.payload)
        val sni = profile.sni.trim().ifBlank { profile.host.trim() }

        val tls = tlsObject(sni, options.allowInsecure, options.alpn)
        applyEch(tls, options.echConfig)

        val outbound = JSONObject()
            .put("type", "tuic")
            .put("tag", "proxy")
            .put("server", profile.host.trim())
            .put("server_port", profile.port)
            .put("uuid", profile.username.trim())
            .put("password", profile.password)
            .put("congestion_control", options.congestion.id)
            .put("udp_relay_mode", options.udpRelay.id)
            .put("zero_rtt_handshake", options.zeroRtt)
            .put("tls", tls)

        return envelope(outbound, localPort)
    }

    /**
     * ShadowTLS v3 wrapping a Shadowsocks outbound. sing-box carries
     * ShadowTLS inside the outbound TLS object (`tls.shadowtls`), so the
     * handshake towards [VpnProfile.sni] (or the host) looks like plain TLS
     * while Shadowsocks travels inside it. The ShadowTLS v3 handshake
     * password is separate from the Shadowsocks password.
     */
    fun buildShadowTls(profile: VpnProfile, localPort: Int): String {
        require(profile.host.isNotBlank()) { AppText.get(R.string.shadowtls_err_host) }
        require(profile.port in 1..65535) { AppText.get(R.string.shadowtls_err_port) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.shadowtls_err_password) }
        require(localPort in 1..65535) { "invalid local port" }

        val options = ShadowTlsOptions.parse(profile.payload)
        require(options.shadowTlsPassword.isNotBlank()) {
            AppText.get(R.string.shadowtls_err_shadowtls_password)
        }
        val sni = profile.sni.trim().ifBlank { profile.host.trim() }

        val shadowTls = JSONObject()
            .put("enabled", true)
            .put("version", 3)
            .put("password", options.shadowTlsPassword)
        val tls = tlsObject(sni, options.allowInsecure, null)
            .put("shadowtls", shadowTls)
        applyEch(tls, options.echConfig)

        val outbound = JSONObject()
            .put("type", "shadowsocks")
            .put("tag", "proxy")
            .put("server", profile.host.trim())
            .put("server_port", profile.port)
            .put("method", options.cipher.id)
            .put("password", profile.password)
            .put("tls", tls)

        return envelope(outbound, localPort)
    }

    /**
     * Juicity outbound (QUIC with handshake obfuscation). UUID and password
     * come from the profile credentials; congestion control, ALPN and ECH
     * come from [JuicityOptions].
     */
    fun buildJuicity(profile: VpnProfile, localPort: Int): String {
        require(profile.host.isNotBlank()) { AppText.get(R.string.juicity_err_host) }
        require(profile.port in 1..65535) { AppText.get(R.string.juicity_err_port) }
        require(profile.username.isNotBlank()) { AppText.get(R.string.juicity_err_uuid) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.juicity_err_password) }
        require(localPort in 1..65535) { "invalid local port" }

        val options = JuicityOptions.parse(profile.payload)
        val sni = profile.sni.trim().ifBlank { profile.host.trim() }

        val tls = tlsObject(sni, options.allowInsecure, options.alpn)
        applyEch(tls, options.echConfig)

        val outbound = JSONObject()
            .put("type", "juicity")
            .put("tag", "proxy")
            .put("server", profile.host.trim())
            .put("server_port", profile.port)
            .put("uuid", profile.username.trim())
            .put("password", profile.password)
            .put("congestion_control", options.congestion.id)
            .put("tls", tls)

        return envelope(outbound, localPort)
    }

    /**
     * Snell outbound (Surge protocol: PSK auth, optional HTTP/TLS obfs).
     * No TLS object exists for Snell in sing-box, so ECH does not apply.
     */
    fun buildSnell(profile: VpnProfile, localPort: Int): String {
        require(profile.host.isNotBlank()) { AppText.get(R.string.snell_err_host) }
        require(profile.port in 1..65535) { AppText.get(R.string.snell_err_port) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.snell_err_psk) }
        require(localPort in 1..65535) { "invalid local port" }

        val options = SnellOptions.parse(profile.payload)

        val outbound = JSONObject()
            .put("type", "snell")
            .put("tag", "proxy")
            .put("server", profile.host.trim())
            .put("server_port", profile.port)
            .put("version", options.version.id)
            .put("psk", profile.password)
        if (options.obfs != SnellObfs.NONE) {
            val obfs = JSONObject()
                .put("enabled", true)
                .put("type", options.obfs.id)
            if (options.obfsHost.isNotBlank()) obfs.put("host", options.obfsHost.trim())
            outbound.put("obfs", obfs)
        }

        return envelope(outbound, localPort)
    }

    /** TLS object shared by the sing-box outbounds; [alpn] is omitted when null/blank. */
    private fun tlsObject(sni: String, allowInsecure: Boolean, alpn: String?): JSONObject {
        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", sni)
            .put("insecure", allowInsecure)
        alpn?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { tls.put("alpn", JSONArray(it)) }
        return tls
    }

    /**
     * Optional Encrypted Client Hello (`ech.config`) on a sing-box TLS
     * object. sing-box is the only bundled core with ECH support; Xray-core
     * has no ECH option. A blank config leaves TLS untouched.
     */
    private fun applyEch(tls: JSONObject, echConfig: String) {
        if (echConfig.isBlank()) return
        tls.put(
            "ech",
            JSONObject()
                .put("enabled", true)
                .put("config", JSONArray().put(echConfig.trim()))
        )
    }

    private fun envelope(outbound: JSONObject, localPort: Int): String {
        val inbound = JSONObject()
            .put("type", "mixed")
            .put("tag", "in")
            .put("listen", "127.0.0.1")
            .put("listen_port", localPort)

        val outbounds = JSONArray()
            .put(outbound)
            .put(JSONObject().put("type", "direct").put("tag", "direct"))

        return JSONObject()
            .put("log", JSONObject().put("level", "warn").put("timestamp", false))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", outbounds)
            .put("route", JSONObject().put("final", "proxy"))
            .toString()
    }
}
