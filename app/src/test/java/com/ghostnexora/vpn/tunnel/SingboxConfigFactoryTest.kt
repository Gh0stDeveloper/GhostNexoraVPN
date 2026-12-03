package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.VpnProfile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SingboxConfigFactoryTest {
    private fun tuicProfile(payload: String) = VpnProfile(
        name = "TUIC",
        host = "tuic.example.com",
        port = 443,
        username = "a3482e88-686a-4a58-8126-99c9df64b7bf",
        password = "tuic-secret",
        connectionMode = ConnectionMode.TUIC.id,
        sslEnabled = true,
        sni = "cdn.example.com",
        payload = payload
    )

    @Test
    fun buildsMixedInboundAndTuicOutboundOnLocalPort() {
        val config = JSONObject(
            SingboxConfigFactory.buildTuic(tuicProfile("cc=bbr|urm=native|alpn=h3"), 10808)
        )

        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("mixed", inbound.getString("type"))
        assertEquals("127.0.0.1", inbound.getString("listen"))
        assertEquals(10808, inbound.getInt("listen_port"))

        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("tuic", outbound.getString("type"))
        assertEquals("proxy", outbound.getString("tag"))
        assertEquals("tuic.example.com", outbound.getString("server"))
        assertEquals(443, outbound.getInt("server_port"))
        assertEquals("a3482e88-686a-4a58-8126-99c9df64b7bf", outbound.getString("uuid"))
        assertEquals("tuic-secret", outbound.getString("password"))
        assertEquals("bbr", outbound.getString("congestion_control"))
        assertEquals("native", outbound.getString("udp_relay_mode"))

        val tls = outbound.getJSONObject("tls")
        assertTrue(tls.getBoolean("enabled"))
        assertEquals("cdn.example.com", tls.getString("server_name"))
        assertEquals("h3", tls.getJSONArray("alpn").getString(0))

        assertEquals("proxy", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun sniFallsBackToHostAndInsecureIsHonored() {
        val profile = tuicProfile("insecure=1").copy(sni = "")
        val outbound = JSONObject(SingboxConfigFactory.buildTuic(profile, 20000))
            .getJSONArray("outbounds").getJSONObject(0)
        val tls = outbound.getJSONObject("tls")
        assertEquals("tuic.example.com", tls.getString("server_name"))
        assertTrue(tls.getBoolean("insecure"))
    }
}
