package com.ghostnexora.vpn.data.model

import com.ghostnexora.vpn.tunnel.StableXrayConfigFactory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayOptionsTest {
    private val realityKey = "Z84J2IelR9ch3k8VtlVhhs5ycBUlXA7wHBWcBrjqnAw"

    @Test
    fun importedVlessRealityOptionsRoundTripWithoutLosingUnknownKeys() {
        val payload = "protocol=vless | net=tcp | flow=xtls-rprx-vision | security=reality | " +
            "encryption=none | sni=www.example.com | fp=firefox | pbk=$realityKey | sid=6ba85179e30d4fc2 | " +
            "spx=/ | packetEncoding=xudp"
        val options = XrayOptions.parse(payload)

        assertEquals(XrayProtocol.VLESS, options.protocol)
        assertEquals(XrayTransport.TCP, options.transport)
        assertEquals(XraySecurity.REALITY, options.security)
        assertTrue(options.usesVision)
        assertEquals("firefox", options.fingerprint)
        assertEquals(mapOf("packetEncoding" to "xudp"), options.extras)
        assertNull(options.validationError(sni = "www.example.com"))

        val decoded = XrayOptionCodec.decode(options.encode())
        assertEquals("vless", decoded["protocol"])
        assertEquals("xtls-rprx-vision", decoded["flow"])
        assertEquals(realityKey, decoded["pbk"])
        assertEquals("xudp", decoded["packetEncoding"])
        assertFalse("The profile SNI is authoritative", decoded.containsKey("sni"))
    }

    @Test
    fun explicitProtocolOverridesLegacyVmessTag() {
        val options = XrayOptions.parse("protocol=vless | net=ws", tags = listOf("vmess"))
        assertEquals(XrayProtocol.VLESS, options.protocol)
        assertEquals(XrayProtocol.VMESS, XrayOptions.parse("net=ws", tags = listOf("vmess")).protocol)
    }

    @Test
    fun visionIsDroppedWhenTheTransportCannotCarryIt() {
        val options = XrayOptions(
            transport = XrayTransport.WS,
            security = XraySecurity.TLS,
            flow = XrayChoices.FLOW_VISION
        )
        assertNotNull(options.validationError(sni = "cdn.example.com"))
        assertFalse(XrayOptionCodec.decode(options.encode()).containsKey("flow"))
    }

    @Test
    fun validationRejectsInsecureAndIncompleteCombinations() {
        assertNotNull(XrayOptions(security = XraySecurity.NONE).validationError(sni = ""))
        assertNull(
            XrayOptions(protocol = XrayProtocol.VMESS, security = XraySecurity.NONE).validationError(sni = "")
        )
        assertNotNull(
            XrayOptions(transport = XrayTransport.WS, security = XraySecurity.REALITY, publicKey = realityKey)
                .validationError(sni = "www.example.com")
        )
        assertNotNull(XrayOptions(security = XraySecurity.REALITY).validationError(sni = "www.example.com"))
        assertNotNull(
            XrayOptions(security = XraySecurity.REALITY, publicKey = realityKey, shortId = "xyz")
                .validationError(sni = "www.example.com")
        )
        assertNotNull(XrayOptions(security = XraySecurity.NONE).validationError(sni = "", trojan = true))
    }

    @Test
    fun pathsAreNormalizedAndSeparatorsSwitchToJson() {
        val encoded = XrayOptions(transport = XrayTransport.WS, host = "cdn.example.com", path = "ws")
            .encode()
        assertEquals("/ws", XrayOptionCodec.decode(encoded)["path"])

        val withSeparator = XrayOptions(transport = XrayTransport.WS, path = "/a|b").encode()
        assertTrue(withSeparator.startsWith("{"))
        assertEquals("/a|b", XrayOptionCodec.decode(withSeparator)["path"])
    }

    @Test
    fun editorOutputProducesTheExpectedXrayOutbound() {
        val options = XrayOptions(
            protocol = XrayProtocol.VLESS,
            transport = XrayTransport.TCP,
            security = XraySecurity.REALITY,
            flow = XrayChoices.FLOW_VISION,
            publicKey = realityKey,
            shortId = "6ba85179e30d4fc2",
            fingerprint = ""
        )
        val profile = VpnProfile(
            name = "Reality",
            host = "203.0.113.10",
            port = 443,
            username = "b831381d-6324-4d53-ad4f-8cda48b30811",
            connectionMode = ConnectionMode.V2RAY.id,
            sslEnabled = true,
            sni = "www.example.com",
            payload = options.encode()
        )
        val outbound = JSONObject(StableXrayConfigFactory.build(profile))
            .getJSONArray("outbounds").getJSONObject(0)
        val user = outbound.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
            .getJSONArray("users").getJSONObject(0)
        val stream = outbound.getJSONObject("streamSettings")
        val reality = stream.getJSONObject("realitySettings")

        assertEquals("vless", outbound.getString("protocol"))
        assertEquals("xtls-rprx-vision", user.getString("flow"))
        assertEquals("tcp", stream.getString("network"))
        assertEquals("reality", stream.getString("security"))
        assertEquals("www.example.com", reality.getString("serverName"))
        assertEquals(realityKey, reality.getString("publicKey"))
        assertEquals(XrayChoices.DEFAULT_FINGERPRINT, reality.getString("fingerprint"))
    }

    @Test
    fun tcpHttpHeaderCarriesHostAndPath() {
        val profile = VpnProfile(
            host = "vmess.example.com",
            port = 80,
            username = "b831381d-6324-4d53-ad4f-8cda48b30811",
            connectionMode = ConnectionMode.V2RAY.id,
            sslEnabled = false,
            payload = XrayOptions(
                protocol = XrayProtocol.VMESS,
                security = XraySecurity.NONE,
                tcpHttpHeader = true,
                host = "front.example.com",
                path = "/video"
            ).encode()
        )
        val header = JSONObject(StableXrayConfigFactory.build(profile))
            .getJSONArray("outbounds").getJSONObject(0)
            .getJSONObject("streamSettings").getJSONObject("tcpSettings").getJSONObject("header")
        val request = header.getJSONObject("request")
        assertEquals("http", header.getString("type"))
        assertEquals("/video", request.getJSONArray("path").getString(0))
        assertEquals("front.example.com", request.getJSONObject("headers").getJSONArray("Host").getString(0))
    }

    @Test
    fun hysteria2OptionsRoundTripAndValidate() {
        val options = Hysteria2Options.parse(
            "obfs=salamander | obfs-password=secret | upmbps=50mbps | downmbps=200 | ports=20000-30000 | hopInterval=30"
        )
        assertTrue(options.obfsEnabled)
        assertEquals("50", options.upMbps)
        assertNull(options.validationError())

        val decoded = XrayOptionCodec.decode(options.encode())
        assertEquals("salamander", decoded["obfs"])
        assertEquals("20000-30000", decoded["ports"])

        assertNotNull(options.copy(obfsPassword = "").validationError())
        assertNotNull(options.copy(hopPorts = "70000").validationError())
        assertNotNull(options.copy(hopInterval = "2").validationError())
    }
}
