package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.DnsTransport
import com.ghostnexora.vpn.data.model.SlowDnsOptions
import com.ghostnexora.vpn.data.model.UdpgwAddress
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.WireGuardImport
import com.ghostnexora.vpn.data.model.WireGuardOptions
import com.ghostnexora.vpn.util.PayloadEngine
import com.ghostnexora.vpn.util.ProtocolLinkParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewTunnelMethodsTest {
    // Placeholder 32-byte values: only the format is checked, they are not real keys.
    private val privateKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
    private val peerKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 101).toByte() })

    @Test
    fun udpgwAddressAcceptsHostPortAndBarePort() {
        val full = UdpGatewayClient.parseAddress("127.0.0.1:7300")!!
        assertEquals("127.0.0.1", full.hostString)
        assertEquals(7300, full.port)
        val bare = UdpGatewayClient.parseAddress("7300")!!
        assertEquals("127.0.0.1", bare.hostString)
        assertNull(UdpGatewayClient.parseAddress("  "))
        assertTrue(UdpgwAddress.isValid("udpgw.local:7300"))
        assertTrue(UdpgwAddress.isValid(""))
        assertFalse(UdpgwAddress.isValid("127.0.0.1:70000"))
        assertFalse(UdpgwAddress.isValid("host:abc"))
    }

    @Test
    fun webSocketModesStartWithAValidUpgradePayload() {
        listOf(ConnectionMode.SSH_WS, ConnectionMode.SSH_WS_SSL).forEach { mode ->
            assertTrue(mode.isSsh)
            assertTrue(mode.requiresPayload)
            assertTrue(mode.defaultPayload.contains("Upgrade: websocket"))
            assertTrue(PayloadEngine.validate(mode.defaultPayload).isValid)
        }
        assertTrue(ConnectionMode.SSH_WS_SSL.defaultPayload.contains("[sni]"))
        assertEquals("", ConnectionMode.SSH_PAYLOAD.defaultPayload)
    }

    @Test
    fun slowDnsOptionsRoundTripAndBuildTheDnsClientProfile() {
        val options = SlowDnsOptions(publicKey = "a".repeat(64), resolver = "1.1.1.1", transport = DnsTransport.UDP)
        assertEquals("1.1.1.1:53", options.normalizedResolver)
        val profile = VpnProfile(
            host = "ns.example.com",
            port = 53,
            username = "user",
            password = "secret",
            connectionMode = ConnectionMode.SSH_SLOWDNS.id,
            payload = options.encode()
        )
        assertEquals(options.copy(publicKey = "a".repeat(64)), SlowDnsOptions.parse(profile.payload))
        val dns = DnsTunnelProfile.forSlowDns(profile)
        assertEquals("ns.example.com", dns.domain)
        assertEquals("1.1.1.1:53", dns.resolver)
        assertEquals("udp", dns.transport)
        val local = DnsTunnelProfile.localSshProfile(profile, 40123)
        assertEquals("127.0.0.1", local.host)
        assertEquals(40123, local.port)
        assertEquals(ConnectionMode.SSH_SLOWDNS, local.selectedMode)
        assertNotNull(SlowDnsOptions(publicKey = "zz").validationError("ns.example.com"))
    }

    @Test
    fun wireGuardConfFileIsImported() {
        val conf = """
            [Interface]
            PrivateKey = $privateKey
            Address = 10.8.0.2/32, fd00::2/128
            DNS = 1.1.1.1
            MTU = 1380

            [Peer]
            PublicKey = $peerKey
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = wg.example.com:51820
            PersistentKeepalive = 25
        """.trimIndent()
        val profile = ProtocolLinkParser.parseText(conf).single()
        assertEquals(ConnectionMode.WIREGUARD, profile.selectedMode)
        assertEquals("wg.example.com", profile.host)
        assertEquals(51820, profile.port)
        assertEquals(privateKey, profile.password)
        val options = WireGuardOptions.parse(profile.payload)
        assertEquals(peerKey, options.peerPublicKey)
        assertEquals(listOf("10.8.0.2/32", "fd00::2/128"), options.addresses)
        assertEquals("1380", options.mtu)
        assertEquals("25", options.keepAlive)
        assertNull(options.validationError(profile.password))
    }

    @Test
    fun wireGuardLinkBuildsAnXrayOutbound() {
        val link = "wireguard://" + java.net.URLEncoder.encode(privateKey, "UTF-8") +
            "@162.159.192.1:2408?publickey=" + java.net.URLEncoder.encode(peerKey, "UTF-8") +
            "&address=172.16.0.2/32&reserved=1,2,3&mtu=1280#WARP"
        val imported = WireGuardImport.parseLink(link)!!
        assertEquals("WARP", imported.name)
        assertEquals(listOf(1, 2, 3), imported.options.reservedBytes)
        val profile = ProtocolLinkParser.parseText(link).single()
        val root = JSONObject(StableXrayConfigFactory.build(profile))
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("wireguard", proxy.getString("protocol"))
        val settings = proxy.getJSONObject("settings")
        assertEquals(privateKey, settings.getString("secretKey"))
        assertEquals(1280, settings.getInt("mtu"))
        assertEquals(3, settings.getJSONArray("reserved").length())
        val peer = settings.getJSONArray("peers").getJSONObject(0)
        assertEquals("162.159.192.1:2408", peer.getString("endpoint"))
        assertEquals(peerKey, peer.getString("publicKey"))
    }

    @Test
    fun sshLinkCarriesUdpgwAndWebSocketMode() {
        val profile = ProtocolLinkParser.parseText(
            "ssh://user:pass@cdn.example.com:443?mode=wss&sni=my.example.com&udpgw=127.0.0.1:7300#WS"
        ).single()
        assertEquals(ConnectionMode.SSH_WS_SSL, profile.selectedMode)
        assertEquals("127.0.0.1:7300", profile.udpgw)
        assertTrue(profile.payload.contains("Upgrade: websocket"))
    }
}
