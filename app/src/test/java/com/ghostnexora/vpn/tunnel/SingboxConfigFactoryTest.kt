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

    @Test
    fun tuicEchConfigIsAddedWhenPresentAndAbsentOtherwise() {
        val withEch = JSONObject(SingboxConfigFactory.buildTuic(
            tuicProfile("cc=bbr|urm=native|alpn=h3|ech=-----BEGIN ECHCONFIG-----AAAA-----END ECHCONFIG-----"),
            20002
        )).getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls")
        val ech = withEch.getJSONObject("ech")
        assertTrue(ech.getBoolean("enabled"))
        assertTrue(ech.getJSONArray("config").getString(0).contains("ECHCONFIG"))

        val withoutEch = JSONObject(SingboxConfigFactory.buildTuic(
            tuicProfile("cc=bbr|urm=native|alpn=h3"), 20003
        )).getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls")
        assertTrue(withoutEch.isNull("ech"))
    }

    private fun shadowTlsProfile(payload: String) = VpnProfile(
        name = "ShadowTLS",
        host = "ss.example.com",
        port = 8388,
        password = "ss-secret",
        connectionMode = ConnectionMode.SHADOWTLS.id,
        sslEnabled = true,
        sni = "www.example.com",
        payload = payload
    )

    @Test
    fun buildsShadowTlsV3InsideShadowsocksTls() {
        val config = JSONObject(
            SingboxConfigFactory.buildShadowTls(
                shadowTlsProfile("method=aes-256-gcm | stls_pw=shadow-secret"), 10809
            )
        )

        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("mixed", inbound.getString("type"))
        assertEquals(10809, inbound.getInt("listen_port"))

        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("shadowsocks", outbound.getString("type"))
        assertEquals("ss.example.com", outbound.getString("server"))
        assertEquals(8388, outbound.getInt("server_port"))
        assertEquals("aes-256-gcm", outbound.getString("method"))
        assertEquals("ss-secret", outbound.getString("password"))

        val tls = outbound.getJSONObject("tls")
        assertTrue(tls.getBoolean("enabled"))
        assertEquals("www.example.com", tls.getString("server_name"))
        val shadowTls = tls.getJSONObject("shadowtls")
        assertTrue(shadowTls.getBoolean("enabled"))
        assertEquals(3, shadowTls.getInt("version"))
        assertEquals("shadow-secret", shadowTls.getString("password"))
        assertTrue(tls.isNull("ech"))

        assertEquals("proxy", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun shadowTlsSniFallsBackToHostAndEchIsAdded() {
        val outbound = JSONObject(
            SingboxConfigFactory.buildShadowTls(
                shadowTlsProfile("stls_pw=shadow-secret | ech=-----BEGIN ECHCONFIG-----\\nAAAA\\n-----END ECHCONFIG-----")
                    .copy(sni = ""),
                20001
            )
        ).getJSONArray("outbounds").getJSONObject(0)
        val tls = outbound.getJSONObject("tls")
        assertEquals("ss.example.com", tls.getString("server_name"))
        val ech = tls.getJSONObject("ech")
        assertTrue(ech.getBoolean("enabled"))
        assertTrue(ech.getJSONArray("config").getString(0).contains("ECHCONFIG"))
    }

    private fun juicityProfile(payload: String) = VpnProfile(
        name = "Juicity",
        host = "juicity.example.com",
        port = 443,
        username = "a3482e88-686a-4a58-8126-99c9df64b7bf",
        password = "juicity-secret",
        connectionMode = ConnectionMode.JUICITY.id,
        sslEnabled = true,
        sni = "cdn.example.com",
        payload = payload
    )

    @Test
    fun buildsJuicityOutboundWithTlsAndEch() {
        val config = JSONObject(
            SingboxConfigFactory.buildJuicity(
                juicityProfile("cc=cubic|alpn=h3|ech=-----BEGIN ECHCONFIG-----AAAA-----END ECHCONFIG-----"),
                10810
            )
        )

        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("mixed", inbound.getString("type"))
        assertEquals(10810, inbound.getInt("listen_port"))

        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("juicity", outbound.getString("type"))
        assertEquals("juicity.example.com", outbound.getString("server"))
        assertEquals(443, outbound.getInt("server_port"))
        assertEquals("a3482e88-686a-4a58-8126-99c9df64b7bf", outbound.getString("uuid"))
        assertEquals("juicity-secret", outbound.getString("password"))
        assertEquals("cubic", outbound.getString("congestion_control"))

        val tls = outbound.getJSONObject("tls")
        assertTrue(tls.getBoolean("enabled"))
        assertEquals("cdn.example.com", tls.getString("server_name"))
        assertEquals("h3", tls.getJSONArray("alpn").getString(0))
        assertTrue(tls.getJSONObject("ech").getBoolean("enabled"))

        assertEquals("proxy", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun juicitySniFallsBackToHost() {
        val outbound = JSONObject(
            SingboxConfigFactory.buildJuicity(juicityProfile("").copy(sni = ""), 20004)
        ).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("juicity.example.com", outbound.getJSONObject("tls").getString("server_name"))
        assertTrue(outbound.getJSONObject("tls").isNull("ech"))
    }

    private fun snellProfile(payload: String) = VpnProfile(
        name = "Snell",
        host = "snell.example.com",
        port = 8388,
        password = "snell-psk",
        connectionMode = ConnectionMode.SNELL.id,
        payload = payload
    )

    @Test
    fun buildsSnellOutboundWithTlsObfs() {
        val config = JSONObject(
            SingboxConfigFactory.buildSnell(
                snellProfile("version=v3 | obfs=tls | obfs_host=www.example.com"), 10811
            )
        )

        val inbound = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("mixed", inbound.getString("type"))
        assertEquals(10811, inbound.getInt("listen_port"))

        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("snell", outbound.getString("type"))
        assertEquals("snell.example.com", outbound.getString("server"))
        assertEquals(8388, outbound.getInt("server_port"))
        assertEquals("v3", outbound.getString("version"))
        assertEquals("snell-psk", outbound.getString("psk"))
        val obfs = outbound.getJSONObject("obfs")
        assertTrue(obfs.getBoolean("enabled"))
        assertEquals("tls", obfs.getString("type"))
        assertEquals("www.example.com", obfs.getString("host"))

        assertEquals("proxy", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun snellWithoutObfsHasNoObfsObjectAndDefaultsToV2() {
        val outbound = JSONObject(
            SingboxConfigFactory.buildSnell(snellProfile(""), 20005)
        ).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("v2", outbound.getString("version"))
        assertTrue(outbound.isNull("obfs"))
        assertTrue(outbound.isNull("tls"))
    }
}
