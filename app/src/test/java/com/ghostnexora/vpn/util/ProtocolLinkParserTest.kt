package com.ghostnexora.vpn.util

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.tunnel.StableXrayConfigFactory
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolLinkParserTest {
    @Test
    fun importsTlsProxiesWithoutChangingCertificatePolicy() {
        for ((protocol, mode) in listOf("http" to ConnectionMode.HTTPS_PROXY, "socks" to ConnectionMode.SOCKS5_TLS)) {
            val json = """{"protocol":"$protocol","settings":{"address":"proxy.example","port":443,"user":"test","pass":"fixture"},"streamSettings":{"network":"raw","security":"tls","tlsSettings":{"serverName":"proxy.example"}}}"""
            val profile = ProtocolLinkParser.parseText(json).single()
            assertEquals(mode, profile.selectedMode)
            val root = JSONObject(StableXrayConfigFactory.build(profile))
            val outbounds = root.getJSONArray("outbounds")
            val proxy = outbounds.getJSONObject(0)
            assertEquals(protocol, proxy.getString("protocol"))
            assertEquals("fixture", proxy.getJSONObject("settings").getString("pass"))
            assertEquals("tls", proxy.getJSONObject("streamSettings").getString("security"))
            assertEquals("proxy", outbounds.getJSONObject(1).getJSONObject("streamSettings")
                .getJSONObject("sockopt").getString("dialerProxy"))
            val rules = root.getJSONObject("routing").getJSONArray("rules")
            assertEquals("dns-out", rules.getJSONObject(0).getString("outboundTag"))
            assertEquals("udp", rules.getJSONObject(1).getString("network"))
            assertEquals("block", rules.getJSONObject(1).getString("outboundTag"))
            val insecure = JSONObject(json)
            insecure.getJSONObject("streamSettings").put("security", "none")
            assertTrue(ProtocolLinkParser.parseText(insecure.toString()).isEmpty())
            val skipVerify = JSONObject(json)
            skipVerify.getJSONObject("streamSettings").getJSONObject("tlsSettings").put("allowInsecure", true)
            assertTrue(ProtocolLinkParser.parseText(skipVerify.toString()).isEmpty())
        }
    }

    @Test
    fun shadowsocksImportPreservesCipherPasswordAndEndpoint() {
        val profile = ProtocolLinkParser.parseText(
            "ss://aes-256-gcm:Example%2BSecret%3AWith%40Symbols@[2001:db8::1]:8388#Test%20SS"
        ).single()
        assertEquals(ConnectionMode.SHADOWSOCKS, profile.selectedMode)
        assertEquals("Test SS", profile.name)
        assertEquals("2001:db8::1", profile.host)
        assertEquals("Example+Secret:With@Symbols", profile.password)
        val outbound = JSONObject(StableXrayConfigFactory.build(profile))
            .getJSONArray("outbounds").getJSONObject(0)
        assertEquals("shadowsocks", outbound.getString("protocol"))
        assertEquals("aes-256-gcm", outbound.getJSONObject("settings").getString("method"))
        assertEquals(profile.password, outbound.getJSONObject("settings").getString("password"))

        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-128-gcm:secret".encodeToByteArray())
        assertEquals("secret", ProtocolLinkParser.parseText("ss://$encoded@ss.example:8388").single().password)
        assertTrue(ProtocolLinkParser.parseText("ss://2022-blake3-aes-256-gcm:short@ss.example:8388").isEmpty())

        // A supported SIP002 plugin imports with typed options.
        val v2rayPlugin = ProtocolLinkParser.parseText(
            "ss://$encoded@ss.example:8388/?plugin=v2ray-plugin%3Btls%3Bhost%3Dcdn.example.com%3Bpath%3D%2Fss"
        ).single()
        val v2rayOptions = com.ghostnexora.vpn.data.model.ShadowsocksOptions.parse(v2rayPlugin.payload)
        assertEquals(com.ghostnexora.vpn.data.model.ShadowsocksPlugin.V2RAY, v2rayOptions.plugin)
        assertTrue(v2rayOptions.tlsActive)
        assertEquals("cdn.example.com", v2rayOptions.host)
        assertEquals("/ss", v2rayOptions.path)

        // simple-obfs in HTTP mode imports too.
        val obfs = ProtocolLinkParser.parseText(
            "ss://$encoded@ss.example:8388/?plugin=obfs-local%3Bobfs%3Dhttp%3Bobfs-host%3Dwww.example.com"
        ).single()
        assertEquals(
            com.ghostnexora.vpn.data.model.ShadowsocksPlugin.OBFS_HTTP,
            com.ghostnexora.vpn.data.model.ShadowsocksOptions.parse(obfs.payload).plugin
        )

        // A plugin Xray-core cannot speak (cloak) must not import silently.
        assertTrue(ProtocolLinkParser.parseText("ss://$encoded@ss.example:8388/?plugin=cloak").isEmpty())
    }

    @Test
    fun parsesSshTlsPayloadProxyLink() {
        val link = "ssh://ghost:secret@ssh.example.com:443?mode=ssl_payload_proxy&sni=cdn.example.com&tlsMode=custom_sni&payload=CONNECT%20%5Bhost_port%5D%20HTTP%2F1.1%5Bcrlf%5D%5Bcrlf%5D&proxyHost=proxy.example.com&proxyPort=8080&proxyType=http#Servidor%20SSH"
        val profile = ProtocolLinkParser.parseText(link).single()

        assertEquals(ConnectionMode.SSH_PAYLOAD_PROXY_SSL, profile.selectedMode)
        assertEquals("ssh.example.com", profile.host)
        assertEquals("ghost", profile.username)
        assertEquals("secret", profile.password)
        assertEquals("cdn.example.com", profile.sni)
        assertEquals(TlsVerificationMode.CUSTOM_SNI, profile.selectedTlsVerificationMode)
        assertEquals("proxy.example.com", profile.proxy.host)
        assertTrue(profile.payload.contains("[host_port]"))
    }

    @Test
    fun parsesVlessRealityLinkWithoutLosingParameters() {
        val link = "vless://a3482e88-686a-4a58-8126-99c9df64b7bf@vpn.example.com:443?type=grpc&security=reality&sni=cdn.example.com&pbk=public-key&sid=abcd&fp=chrome&serviceName=tunnel#Reality"
        val profile = ProtocolLinkParser.parseText(link).single()

        assertEquals(ConnectionMode.V2RAY, profile.selectedMode)
        assertEquals("vpn.example.com", profile.host)
        assertTrue(profile.payload.contains("security=reality"))
        assertTrue(profile.payload.contains("pbk=public-key"))
        assertTrue(profile.payload.contains("serviceName=tunnel"))
    }

    @Test
    fun parsesStandardXrayOutboundJson() {
        val json = """
            {
              "outbounds": [
                {
                  "tag": "production-vless",
                  "protocol": "vless",
                  "settings": {
                    "vnext": [{
                      "address": "vpn.example.com",
                      "port": 443,
                      "users": [{
                        "id": "a3482e88-686a-4a58-8126-99c9df64b7bf",
                        "encryption": "none",
                        "flow": "xtls-rprx-vision"
                      }]
                    }]
                  },
                  "streamSettings": {
                    "network": "grpc",
                    "security": "tls",
                    "grpcSettings": {"serviceName": "ghost"},
                    "tlsSettings": {"serverName": "cdn.example.com", "fingerprint": "chrome"}
                  }
                }
              ]
            }
        """.trimIndent()

        val profile = ProtocolLinkParser.parseXrayJson(json).single()
        assertEquals("production-vless", profile.name)
        assertEquals("cdn.example.com", profile.sni)
        assertTrue(profile.payload.contains("flow=xtls-rprx-vision"))
        assertTrue(profile.payload.contains("serviceName=ghost"))
    }

    @Test
    fun parsesCanonicalHysteria2FinalMaskOptions() {
        val json = """
            {
              "outbounds": [{
                "tag": "production-hy2",
                "protocol": "hysteria",
                "settings": {
                  "address": "hy2.example.com",
                  "port": 443,
                  "version": 2
                },
                "streamSettings": {
                  "network": "hysteria",
                  "security": "tls",
                  "hysteriaSettings": {
                    "auth": "auth-secret",
                    "udpIdleTimeout": 60
                  },
                  "tlsSettings": {
                    "serverName": "cdn.example.com",
                    "alpn": ["h3"]
                  },
                  "finalmask": {
                    "udp": [{
                      "type": "salamander",
                      "settings": {"password": "mask-secret"}
                    }],
                    "quicParams": {
                      "congestion": "brutal",
                      "brutalUp": "20mbps",
                      "brutalDown": "100mbps",
                      "udpHop": {
                        "ports": "443,8443-8445",
                        "interval": "30"
                      }
                    }
                  }
                }
              }]
            }
        """.trimIndent()

        val profile = ProtocolLinkParser.parseXrayJson(json).single()
        assertEquals(ConnectionMode.UDP, profile.selectedMode)
        assertEquals("hy2.example.com", profile.host)
        assertEquals("auth-secret", profile.password)
        assertEquals("cdn.example.com", profile.sni)
        assertTrue(profile.payload.contains("obfs=salamander"))
        assertTrue(profile.payload.contains("obfs-password=mask-secret"))
        assertTrue(profile.payload.contains("ports=443,8443-8445"))
        assertTrue(profile.payload.contains("hopInterval=30"))
        assertTrue(profile.payload.contains("upmbps=20mbps"))
        assertTrue(profile.payload.contains("downmbps=100mbps"))
        assertTrue(profile.payload.contains("udpIdleTimeout=60"))
    }

    @Test
    fun importsBase64SubscriptionWithCaseInsensitiveSchemeAndLiteralPlus() {
        val vmess = Base64.getEncoder().encodeToString(
            """{"ps":"VMess","add":"vmess.example","port":443,"id":"a3482e88-686a-4a58-8126-99c9df64b7bf","tls":"tls"}"""
                .toByteArray()
        )
        val lines = "VMESS://$vmess\ntrojan://alpha+beta@trojan.example:443#Trojan+TLS"
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(lines.toByteArray())
        val profiles = ProtocolLinkParser.parseText(encoded.chunked(64).joinToString("\n"))

        assertEquals(2, profiles.size)
        assertEquals("vmess", runtimeOutbound(profiles[0]).getString("protocol"))
        assertEquals("alpha+beta", profiles[1].password)
        assertEquals("Trojan+TLS", profiles[1].name)
        assertEquals("trojan", runtimeOutbound(profiles[1]).getString("protocol"))
    }

    @Test
    fun flatXrayOutboundsKeepRealityAndGrpcMultiMode() {
        val json = """
            {"outbounds":[
                {"protocol":"vless","settings":{
                    "address":"vless.example","port":8443,
                    "id":"a3482e88-686a-4a58-8126-99c9df64b7bf","encryption":"none"},
                 "streamSettings":{
                    "network":"grpc","security":"reality",
                    "grpcSettings":{"serviceName":"tunnel","multiMode":true},
                    "realitySettings":{"serverName":"front.example","password":"fixture-key","shortId":"abcd"}
                 }},
                {"protocol":"trojan","settings":{"address":"trojan.example","port":443,"password":"test-password"}}
            ]}
        """.trimIndent()

        val profiles = ProtocolLinkParser.parseXrayJson(json)
        assertEquals(2, profiles.size)
        val stream = runtimeOutbound(profiles.first()).getJSONObject("streamSettings")
        assertEquals("fixture-key", stream.getJSONObject("realitySettings").getString("publicKey"))
        assertTrue(stream.getJSONObject("grpcSettings").getBoolean("multiMode"))
        assertEquals("test-password", profiles[1].password)
    }

    @Test
    fun buildsXhttpFromAnImportedLinkWithoutBreakingPathOrNestedOptions() {
        val link = "vless://a3482e88-686a-4a58-8126-99c9df64b7bf@vpn.example:443" +
            "?type=xhttp&security=tls&path=%2Fvpn%3Ba%7Cb&mode=packet-up" +
            "&extra=%7B%22xPaddingBytes%22%3A%22100-500%22%2C%22downloadSettings%22%3A%7B%7D%7D"
        val profile = ProtocolLinkParser.parseText(link).single()
        val stream = runtimeOutbound(profile).getJSONObject("streamSettings")
        val xhttp = stream.getJSONObject("xhttpSettings")
        assertEquals("/vpn;a|b", xhttp.getString("path"))
        assertEquals("/vpn;a|b", ProfileTechnicalSummaries.from(profile).path)
        assertEquals("packet-up", xhttp.getString("mode"))
        val extra = xhttp.getJSONObject("extra")
        assertEquals("100-500", extra.getString("xPaddingBytes"))
        assertEquals(1, extra.length())
    }

    @Test
    fun rejectsInvalidExplicitPortsAndUnsupportedTransports() {
        assertTrue(ProtocolLinkParser.parseText("trojan://test@vpn.example:70000").isEmpty())
        assertTrue(ProtocolLinkParser.parseText("trojan://test@vpn.example:443?type=quic").isEmpty())
        assertTrue(ProtocolLinkParser.parseText("trojan://test@vpn.example:443?security=none").isEmpty())
    }

    private fun runtimeOutbound(profile: com.ghostnexora.vpn.data.model.VpnProfile): JSONObject =
        JSONObject(StableXrayConfigFactory.build(profile)).getJSONArray("outbounds").getJSONObject(0)
}
