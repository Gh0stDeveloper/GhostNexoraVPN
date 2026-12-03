package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.TuicOptions
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.util.AppText
import com.ghostnexora.vpn.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the sing-box configuration for a TUIC profile.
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

        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", sni)
            .put("insecure", options.allowInsecure)
        options.alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.let { tls.put("alpn", JSONArray(it)) }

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
