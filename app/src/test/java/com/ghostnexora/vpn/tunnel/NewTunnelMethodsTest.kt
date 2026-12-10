package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.DnsTransport
import com.ghostnexora.vpn.data.model.FastDnsOptions
import com.ghostnexora.vpn.data.model.SlowDnsEngine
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
    fun openVpnSshModeIsAChainWithItsOwnRuntimePlan() {
        val mode = ConnectionMode.fromId("openvpn_ssh")
        assertEquals(ConnectionMode.OPENVPN_SSH, mode)
        assertEquals("openvpn", mode?.family)
        assertFalse(mode?.isSsh ?: true)
        // The legacy "openvpn" id still resolves to plain OpenVPN.
        assertEquals(ConnectionMode.OPENVPN, ConnectionMode.fromStored("openvpn"))
        val plan = NativeRuntimeArchitecture.plan(ConnectionMode.OPENVPN_SSH)
        assertTrue(plan.protocolCore.contains("JSch"))
        assertTrue(plan.protocolCore.contains("OpenVPN"))
        assertTrue(plan.localHop?.contains("127.0.0.1") == true)
        assertTrue(plan.isCarriesTcp())
    }

    @Test
    fun fastDnsModeIsAChainWithItsOwnRuntimePlan() {
        val mode = ConnectionMode.fromId("fastdns")
        assertEquals(ConnectionMode.FASTDNS, mode)
        assertEquals("fastdns", mode?.family)
        assertFalse(mode?.isSsh ?: true)
        val plan = NativeRuntimeArchitecture.plan(ConnectionMode.FASTDNS)
        assertTrue(plan.protocolCore.contains("DNSTT"))
        assertTrue(plan.protocolCore.contains("OpenVPN"))
        assertTrue(plan.localHop?.contains("127.0.0.1") == true)
        assertTrue(plan.isCarriesTcp())
    }

    @Test
    fun fastDnsOptionsRoundTrip() {
        val ovpn = "client\ndev tun\nproto tcp\nremote 127.0.0.1 8080\nauth-user-pass\n" +
            "<ca>\n-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n</ca>\n"
        val options = FastDnsOptions(
            dnsServer = "1.1.1.1",
            domain = "t.example.net",
            publicKey = "b".repeat(64),
            transport = DnsTransport.UDP,
            localPort = "8080",
            pollMs = "0",
            ovpnProfile = ovpn
        )
        assertEquals("1.1.1.1:53", options.normalizedDnsServer)
        assertEquals(8080, options.localPortValue)
        assertNull(options.validationError())
        assertEquals(options, FastDnsOptions.parse(options.encode()))
        assertEquals(ovpn, FastDnsOptions.parse(options.encode()).ovpnProfile)
    }

    @Test
    fun fastDnsOptionsRejectsBadValues() {
        val valid = FastDnsOptions(
            dnsServer = "1.1.1.1:53",
            domain = "t.example.net",
            publicKey = "b".repeat(64),
            ovpnProfile = "client\nremote 127.0.0.1 8080\n"
        )
        assertNull(valid.validationError())
        assertNotNull(valid.copy(publicKey = "zz").validationError())
        assertNotNull(valid.copy(domain = "not a domain").validationError())
        assertNotNull(valid.copy(dnsServer = "999.999.999.999:53").validationError())
        assertNotNull(valid.copy(localPort = "70000").validationError())
        assertNotNull(valid.copy(pollMs = "60001").validationError())
        assertNotNull(valid.copy(ovpnProfile = "").validationError())
        assertEquals(0, valid.copy(localPort = "").localPortValue)
    }

    @Test
    fun slowDnsEngineAndHardeningRoundTripButOnlyClassicRuns() {
        val options = SlowDnsOptions(
            publicKey = "a".repeat(64),
            resolver = "1.1.1.1",
            engine = SlowDnsEngine.VAYDNS,
            noise = true,
            boost = true
        )
        assertEquals(options, SlowDnsOptions.parse(options.encode()))
        assertEquals(R.string.slowdns_err_engine, options.validationError("ns.example.com"))
        val classic = options.copy(engine = SlowDnsEngine.CLASSIC)
        assertEquals(R.string.slowdns_err_hardening, classic.validationError("ns.example.com"))
        val clean = SlowDnsOptions(publicKey = "a".repeat(64))
        assertNull(clean.validationError("ns.example.com"))
        assertFalse(clean.hardeningEnabled)
        assertTrue(classic.hardeningEnabled)
        // Old payloads without the new keys keep working and default to classic.
        assertEquals(SlowDnsEngine.CLASSIC, SlowDnsOptions.parse("pubkey=${"a".repeat(64)}").engine)
        assertEquals(SlowDnsEngine.MASTERDNS, SlowDnsEngine.fromId("masterdns"))
        assertEquals(SlowDnsEngine.CLASSIC, SlowDnsEngine.fromId("unknown-engine"))
    }

    @Test
    fun slowDnsProfileCarriesEngineAndHardeningFlags() {
        val options = SlowDnsOptions(
            publicKey = "a".repeat(64),
            engine = SlowDnsEngine.CLASSIC,
            authoritative = true,
            stealth = true
        )
        val profile = VpnProfile(
            host = "ns.example.com",
            port = 53,
            username = "user",
            password = "secret",
            connectionMode = ConnectionMode.SSH_SLOWDNS.id,
            payload = options.encode()
        )
        val dns = DnsTunnelProfile.forSlowDns(profile)
        assertEquals(SlowDnsEngine.CLASSIC, dns.engine)
        assertTrue(dns.authoritative)
        assertTrue(dns.stealth)
        assertFalse(dns.noise)
        assertFalse(dns.boost)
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
    fun plainProxyLinksAreImportedAndBuildOutboundsWithoutTls() {
        val socks = ProtocolLinkParser.parseText("socks://user:pass@proxy.example.com:1080#Socks").single()
        assertEquals(ConnectionMode.SOCKS5_PLAIN, socks.selectedMode)
        assertEquals("proxy.example.com", socks.host)
        assertEquals(1080, socks.port)
        assertEquals("user", socks.username)
        assertEquals("pass", socks.password)
        assertFalse(socks.selectedMode.usesTls)

        val socksRoot = JSONObject(StableXrayConfigFactory.build(socks))
        val socksProxy = socksRoot.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("socks", socksProxy.getString("protocol"))
        assertFalse(socksProxy.has("streamSettings"))
        assertEquals("user", socksProxy.getJSONObject("settings").getString("user"))

        val http = ProtocolLinkParser.parseText("http://proxy.example.com:8080").single()
        assertEquals(ConnectionMode.HTTP_PLAIN, http.selectedMode)
        assertEquals(8080, http.port)
        assertTrue(http.username.isBlank())
        val httpRoot = JSONObject(StableXrayConfigFactory.build(http))
        val httpProxy = httpRoot.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("http", httpProxy.getString("protocol"))
        assertFalse(httpProxy.has("streamSettings"))
        // Plain proxies are TCP-only: UDP from the TUN is blocked, like TLS proxies.
        val rules = httpRoot.getJSONObject("routing").getJSONArray("rules")
        var udpBlocked = false
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (rule.optString("network") == "udp" && rule.optString("outboundTag") == "block") udpBlocked = true
        }
        assertTrue(udpBlocked)
    }

    @Test
    fun plainProxyLinksRejectPasswordWithoutUserAndSubscriptionUrls() {
        assertTrue(ProtocolLinkParser.parseText("socks://:pass@proxy.example.com:1080").isEmpty())
        assertTrue(ProtocolLinkParser.parseText("http://example.com/sub/abc123").isEmpty())
        val bare = ProtocolLinkParser.parseText("socks://proxy.example.com").single()
        assertEquals(1080, bare.port)
    }

    @Test
    fun plainProxyXrayJsonIsImportedAndTlsProxyJsonStillImportsAsTls() {
        val plainJson = """
            {"protocol": "socks",
             "settings": {"address": "proxy.example.com", "port": 1080, "user": "u", "pass": "p"}}
        """.trimIndent()
        val plain = ProtocolLinkParser.parseText(plainJson).single()
        assertEquals(ConnectionMode.SOCKS5_PLAIN, plain.selectedMode)
        assertFalse(plain.sslEnabled)

        val tlsJson = """
            {"protocol": "socks",
             "settings": {"address": "proxy.example.com", "port": 1080},
             "streamSettings": {"network": "tcp", "security": "tls",
               "tlsSettings": {"serverName": "sni.example.com"}}}
        """.trimIndent()
        val tls = ProtocolLinkParser.parseText(tlsJson).single()
        assertEquals(ConnectionMode.SOCKS5_TLS, tls.selectedMode)
        assertTrue(tls.sslEnabled)
        assertEquals("sni.example.com", tls.sni)

        val tlsRoot = JSONObject(StableXrayConfigFactory.build(tls))
        val tlsProxy = tlsRoot.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("tls", tlsProxy.getJSONObject("streamSettings").getString("security"))
    }

    @Test
    fun anytlsLinkIsImportedAndBuildsAnOutbound() {
        val profile = ProtocolLinkParser.parseText(
            "anytls://secret@any.example.com:443?sni=sni.example.com&fp=firefox&alpn=h2#Any"
        ).single()
        assertEquals(ConnectionMode.ANYTLS, profile.selectedMode)
        assertEquals("any.example.com", profile.host)
        assertEquals(443, profile.port)
        assertEquals("secret", profile.password)
        assertEquals("sni.example.com", profile.sni)
        assertTrue(profile.selectedMode.usesTls)
        assertTrue(profile.selectedMode.requiresSni)

        val root = JSONObject(StableXrayConfigFactory.build(profile))
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("anytls", proxy.getString("protocol"))
        val settings = proxy.getJSONObject("settings")
        assertEquals("any.example.com", settings.getString("address"))
        assertEquals(443, settings.getInt("port"))
        assertEquals("secret", settings.getString("password"))
        assertEquals(8, settings.getInt("level"))
        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("tcp", stream.getString("network"))
        assertEquals("tls", stream.getString("security"))
        val tls = stream.getJSONObject("tlsSettings")
        assertEquals("sni.example.com", tls.getString("serverName"))
        assertEquals("firefox", tls.getString("fingerprint"))
        assertEquals("h2", tls.getJSONArray("alpn").getString(0))
    }

    @Test
    fun anytlsLinkRequiresPasswordAndFallsBackToHostSni() {
        assertTrue(ProtocolLinkParser.parseText("anytls://@any.example.com:443").isEmpty())
        val profile = ProtocolLinkParser.parseText("anytls://secret@any.example.com:8443").single()
        assertEquals(ConnectionMode.ANYTLS, profile.selectedMode)
        assertEquals("any.example.com", profile.sni)
        val root = JSONObject(StableXrayConfigFactory.build(profile))
        val tls = root.getJSONArray("outbounds").getJSONObject(0)
            .getJSONObject("streamSettings").getJSONObject("tlsSettings")
        assertEquals("any.example.com", tls.getString("serverName"))
    }

    @Test
    fun anytlsXrayJsonIsImported() {
        val json = """
            {"protocol": "anytls",
             "settings": {"address": "any.example.com", "port": 443, "password": "secret"},
             "streamSettings": {"network": "tcp", "security": "tls",
               "tlsSettings": {"serverName": "sni.example.com", "fingerprint": "chrome"}}}
        """.trimIndent()
        val profile = ProtocolLinkParser.parseText(json).single()
        assertEquals(ConnectionMode.ANYTLS, profile.selectedMode)
        assertEquals("secret", profile.password)
        assertEquals("sni.example.com", profile.sni)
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

    @Test
    fun naiveModeResolvesAndRoutesThroughTheSocksBridge() {
        assertEquals(ConnectionMode.NAIVE, ConnectionMode.fromStored("naive"))
        assertEquals(ConnectionMode.NAIVE, ConnectionMode.fromStored(null, "naive"))
        assertTrue(ConnectionMode.NAIVE.usesTls)
        assertFalse(ConnectionMode.NAIVE.requiresSni)

        val profile = VpnProfile(
            name = "Naive",
            host = "naive.example.com",
            port = 443,
            username = "alice",
            password = "secret",
            connectionMode = ConnectionMode.NAIVE.id,
            sslEnabled = true,
            payload = "proto=https"
        )
        val root = JSONObject(StableXrayConfigFactory.build(profile, sshSocksPort = 10809))
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        val server = proxy.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
        assertEquals("socks", proxy.getString("protocol"))
        assertEquals("127.0.0.1", server.getString("address"))
        assertEquals(10809, server.getInt("port"))
        // The summary label is an AppText lookup ("#id" without an app
        // context in unit tests); the transport half is stable.
        assertTrue(StableXrayConfigFactory.summary(profile).contains(" · tcp · TLS · "))
    }
}
