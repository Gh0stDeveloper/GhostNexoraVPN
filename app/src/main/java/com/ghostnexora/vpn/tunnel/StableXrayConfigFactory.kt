package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.util.AppText
import com.ghostnexora.vpn.R

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.DnsMode
import com.ghostnexora.vpn.data.model.NetworkPreferences
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.ShadowsocksOptions
import com.ghostnexora.vpn.data.model.ShadowsocksPlugin
import com.ghostnexora.vpn.data.model.WireGuardOptions
import com.ghostnexora.vpn.data.model.XrayChoices
import com.ghostnexora.vpn.data.model.XrayOptionCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runtime Xray configuration designed for deterministic Android TUN routing.
 *
 * Unlike the old implicit configuration, every packet entering the TUN has an
 * explicit destination: DNS is hijacked by Xray and all remaining TCP/UDP is
 * routed to the selected proxy outbound. A direct outbound exists only for
 * core-owned bootstrap traffic and is never used as a silent fallback for TUN
 * traffic.
 */
object StableXrayConfigFactory {
    const val TUN_MTU = NetworkPreferences.DEFAULT_MTU

    fun build(
        profile: VpnProfile,
        sshSocksPort: Int? = null,
        preferences: NetworkPreferences = NetworkPreferences()
    ): String = buildConfig(profile, sshSocksPort, preferences, null)

    fun buildDnstt(backend: VpnProfile, localPort: Int, preferences: NetworkPreferences): String =
        buildConfig(backend, null, preferences, localPort)

    private fun buildConfig(
        profile: VpnProfile, sshSocksPort: Int?, preferences: NetworkPreferences, dnsttPort: Int?
    ): String {
        val options = parseOptions(profile.payload)
        val isSshBridge = sshSocksPort != null
        val proxyMode = profile.selectedMode.isProxy
        val proxy = when {
            sshSocksPort != null -> socksOutbound(sshSocksPort)
            profile.selectedMode == ConnectionMode.V2RAY -> v2rayOutbound(profile, options, preferences)
            proxyMode -> tlsProxyOutbound(profile, preferences, forceTls = profile.selectedMode.isTlsProxy)
            profile.selectedMode == ConnectionMode.SHADOWSOCKS -> shadowsocksOutbound(profile)
            profile.selectedMode == ConnectionMode.TROJAN -> trojanOutbound(profile, options, preferences)
            profile.selectedMode == ConnectionMode.ANYTLS -> anytlsOutbound(profile, options, preferences)
            profile.selectedMode == ConnectionMode.UDP -> hysteria2Outbound(profile, options, preferences)
            profile.selectedMode == ConnectionMode.WIREGUARD -> wireGuardOutbound(profile)
            else -> error(AppText.get(R.string.xray_err_no_outbound, profile.connectionModeLabel))
        }
        if (dnsttPort != null) {
            require(dnsttPort in 1..65535)
            val settings = proxy.getJSONObject("settings")
            val endpoint = settings.optJSONArray("vnext")?.getJSONObject(0)
                ?: settings.optJSONArray("servers")?.getJSONObject(0)
                ?: settings
            endpoint.put("address", "127.0.0.1").put("port", dnsttPort)
        }
        val tcpOnly = proxyMode || dnsttPort != null
        val inbounds = JSONArray().put(tunInbound(preferences))

        val outbounds = JSONArray().put(proxy)
        if (preferences.vpnDnsEnabled) {
            outbounds.put(dnsOutbound(preferences, detourThroughProxy = isSshBridge || tcpOnly))
        }
        outbounds.put(directOutbound()).put(blockOutbound())

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning").put("dnsLog", true))
            .put("stats", JSONObject())
            .put("policy", policy())
            .apply { if (preferences.vpnDnsEnabled) put("dns", protectedDns(preferences)) }
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("routing", routing(isSshBridge || tcpOnly, preferences.vpnDnsEnabled, tcpOnly))
            .toString()
    }

    fun summary(profile: VpnProfile, preferences: NetworkPreferences = NetworkPreferences()): String {
        if (profile.selectedMode == ConnectionMode.SHADOWSOCKS) {
            val options = ShadowsocksOptions.parse(profile.payload)
            val transport = when (options.plugin) {
                ShadowsocksPlugin.NONE -> "TCP/UDP"
                ShadowsocksPlugin.V2RAY -> if (options.tlsActive) "WS+TLS" else "WS"
                ShadowsocksPlugin.OBFS_HTTP -> "obfs-http"
            }
            return "Shadowsocks · $transport · ${options.cipher.id} · ${preferences.ipMode.label} · MTU ${preferences.validatedMtu}"
        }
        if (profile.selectedMode == ConnectionMode.WIREGUARD) {
            return "WireGuard · UDP · ${preferences.ipMode.label} · MTU ${preferences.validatedMtu}"
        }
        val options = parseOptions(profile.payload)
        val network = normalizeNetwork(options["net"] ?: options["type"] ?: options["network"] ?: "tcp")
        val security = when {
            options["security"].equals("reality", true) -> "REALITY"
            profile.sslEnabled || options["security"].equals("tls", true) || profile.selectedMode.usesTls -> "TLS"
            else -> "none"
        }
        return "${profile.connectionModeLabel} · $network · $security · ${preferences.ipMode.label} · MTU ${preferences.validatedMtu}"
    }

    private fun policy(): JSONObject = JSONObject()
        .put(
            "levels",
            JSONObject().put(
                "8",
                JSONObject()
                    .put("handshake", 8)
                    .put("connIdle", 300)
                    .put("uplinkOnly", 2)
                    .put("downlinkOnly", 2)
            )
        )
        .put(
            "system",
            JSONObject()
                .put("statsOutboundUplink", true)
                .put("statsOutboundDownlink", true)
        )

    private fun tunInbound(preferences: NetworkPreferences): JSONObject = JSONObject()
        .put("tag", "tun")
        .put("protocol", "tun")
        .put(
            "settings",
            JSONObject()
                .put("name", "ghostnexora0")
                .put("mtu", preferences.validatedMtu)
                .put("userLevel", 8)
        )
        .put(
            "sniffing",
            JSONObject()
                .put("enabled", true)
                .put("routeOnly", false)
                .put("destOverride", JSONArray(listOf("http", "tls", "quic")))
        )

    private fun protectedDns(preferences: NetworkPreferences): JSONObject {
        val strategy = preferences.ipMode.xrayQueryStrategy
        val servers = JSONArray()
        when (preferences.dnsMode) {
            DnsMode.AUTOMATIC -> {
                servers.put(dohServer("https://cloudflare-dns.com/dns-query", strategy))
                servers.put(dohServer("https://dns.google/dns-query", strategy))
            }
            DnsMode.CLOUDFLARE -> servers.put(dohServer("https://cloudflare-dns.com/dns-query", strategy))
            DnsMode.GOOGLE -> servers.put(dohServer("https://dns.google/dns-query", strategy))
            DnsMode.CUSTOM -> preferences.dnsServers().forEach { address ->
                servers.put(JSONObject().put("address", address).put("queryStrategy", strategy))
            }
        }
        return JSONObject()
            .put("queryStrategy", strategy)
            .put("disableCache", false)
            .put(
                "hosts",
                JSONObject()
                    .put("cloudflare-dns.com", JSONArray(listOf("1.1.1.1", "1.0.0.1")))
                    .put("dns.google", JSONArray(listOf("8.8.8.8", "8.8.4.4")))
            )
            .put("servers", servers)
    }

    private fun dohServer(address: String, strategy: String): JSONObject = JSONObject()
        .put("address", address)
        .put("queryStrategy", strategy)
        .put("skipFallback", false)

    private fun dnsOutbound(
        preferences: NetworkPreferences,
        detourThroughProxy: Boolean
    ): JSONObject = JSONObject()
        .put("tag", "dns-out")
        .put("protocol", "dns")
        .put(
            "settings",
            JSONObject()
                .put("network", "tcp")
                .put("address", preferences.dnsServers().first())
                .put("port", 53)
                .put("userLevel", 8)
        )
        .apply {
            if (detourThroughProxy) {
                put(
                    "streamSettings",
                    JSONObject().put("sockopt", JSONObject().put("dialerProxy", "proxy"))
                )
            }
        }

    private fun directOutbound(): JSONObject = JSONObject()
        .put("tag", "direct")
        .put("protocol", "freedom")
        .put("settings", JSONObject().put("domainStrategy", "UseIP"))
        .put("streamSettings", JSONObject().put("sockopt", JSONObject().put("domainStrategy", "UseIP")))

    private fun blockOutbound(): JSONObject = JSONObject()
        .put("tag", "block")
        .put("protocol", "blackhole")
        .put("settings", JSONObject().put("response", JSONObject().put("type", "none")))

    private fun routing(resolveRemotely: Boolean, vpnDnsEnabled: Boolean, tcpOnly: Boolean): JSONObject {
        val rules = JSONArray()
        if (vpnDnsEnabled) {
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("inboundTag", JSONArray().put("tun"))
                    .put("network", "tcp,udp")
                    .put("port", "53")
                    .put("outboundTag", "dns-out")
            )
        }
        if (tcpOnly) {
            rules.put(JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("tun"))
                .put("network", "udp")
                .put("outboundTag", "block"))
        }
        rules.put(
            JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("tun"))
                .put("network", "tcp,udp")
                .put("outboundTag", "proxy")
        )

        return JSONObject()
            // SSH direct-tcpip resolves destination names at the SSH server.
            // Avoid resolving them on the physical Android network first.
            .put("domainStrategy", if (resolveRemotely) "AsIs" else "IPIfNonMatch")
            .put("rules", rules)
    }

    private fun socksOutbound(port: Int): JSONObject {
        require(port in 1..65535) { "Invalid SSH SOCKS port" }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "socks")
            .put(
                "settings",
                JSONObject().put(
                    "servers",
                    JSONArray().put(
                        JSONObject()
                            .put("address", "127.0.0.1")
                            .put("port", port)
                    )
                )
            )
    }

    private fun v2rayOutbound(profile: VpnProfile, options: Map<String, String>, preferences: NetworkPreferences): JSONObject {
        require(profile.host.isNotBlank()) { AppText.get(R.string.xray_err_v2ray_host) }
        require(profile.port in 1..65535) { AppText.get(R.string.xray_err_v2ray_port) }
        require(profile.username.isNotBlank()) { AppText.get(R.string.xray_err_v2ray_uuid) }

        // The explicit protocol option written by the editor and importers is
        // authoritative; tags are only a fallback for profiles created before
        // the typed V2Ray editor existed.
        val protocol = when {
            options["protocol"].equals("vmess", true) -> "vmess"
            options["protocol"].equals("vless", true) -> "vless"
            profile.tags.any { it.equals("vmess", true) } -> "vmess"
            else -> "vless"
        }
        val security = options["cipher"].orEmpty().ifBlank { "auto" }
        val encryption = options["encryption"].orEmpty().ifBlank { "none" }
        val user = JSONObject()
            .put("id", profile.username.trim())
            .put("level", 8)

        if (protocol == "vmess") {
            user.put("security", security).put("alterId", options["aid"]?.toIntOrNull() ?: 0)
        } else {
            user.put("encryption", encryption)
            options["flow"]?.takeIf(String::isNotBlank)?.let { flow ->
                val network = normalizeNetwork(options["net"] ?: options["type"] ?: options["network"] ?: "tcp")
                require(network == "tcp") { AppText.get(R.string.xray_err_flow, flow) }
                user.put("flow", flow)
            }
            if (encryption.equals("none", true)) {
                require(profile.sslEnabled || options["security"].equals("tls", true) || options["security"].equals("reality", true)) {
                    AppText.get(R.string.xray_err_vless_security)
                }
            }
        }

        val settings = JSONObject().put(
            "vnext",
            JSONArray().put(
                JSONObject()
                    .put("address", profile.host.trim())
                    .put("port", profile.port)
                    .put("users", JSONArray().put(user))
            )
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", protocol)
            .put("settings", settings)
            .put("streamSettings", streamSettings(profile, options, preferences))
            .put("mux", JSONObject().put("enabled", false).put("concurrency", -1))
    }

    private fun tlsProxyOutbound(
        profile: VpnProfile,
        preferences: NetworkPreferences,
        forceTls: Boolean = false
    ): JSONObject {
        require(profile.host.isNotBlank() && profile.port in 1..65535) { AppText.get(R.string.xray_err_proxy_endpoint) }
        require(profile.password.isEmpty() || profile.username.isNotBlank()) { AppText.get(R.string.xray_err_proxy_user) }

        val settings = JSONObject()
            .put("address", profile.host)
            .put("port", profile.port)
            .put("level", 8)
        if (profile.username.isNotBlank()) {
            settings.put("user", profile.username).put("pass", profile.password)
        }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", if (profile.selectedMode == ConnectionMode.HTTPS_PROXY || profile.selectedMode == ConnectionMode.HTTP_PLAIN) "http" else "socks")
            .put("settings", settings)
            .apply {
                if (forceTls) {
                    put("streamSettings", streamSettings(profile, emptyMap(), preferences, forceTls = true))
                }
            }
    }

    private fun shadowsocksOutbound(profile: VpnProfile): JSONObject {
        require(profile.host.isNotBlank() && profile.port in 1..65535) { AppText.get(R.string.xray_err_ss_endpoint) }
        val options = ShadowsocksOptions.parse(profile.payload)
        require(options.cipher.accepts(profile.password)) { AppText.get(R.string.xray_err_ss_password) }
        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "shadowsocks")
            .put("settings", JSONObject()
                .put("address", profile.host.trim())
                .put("port", profile.port)
                .put("method", options.cipher.id)
                .put("password", profile.password)
                .put("level", 8))
        shadowsocksStream(profile, options)?.let { outbound.put("streamSettings", it) }
        return outbound
    }

    /**
     * Reproduces a Shadowsocks SIP003 plugin with Xray's native transports:
     * v2ray-plugin as a WebSocket stream (optionally TLS) and simple-obfs as a
     * fake HTTP header over TCP. No external plugin binary is used.
     */
    private fun shadowsocksStream(profile: VpnProfile, options: ShadowsocksOptions): JSONObject? {
        val host = options.host.trim().ifBlank { profile.host.trim() }
        val path = options.path.trim().ifBlank { "/" }
        return when (options.plugin) {
            ShadowsocksPlugin.NONE -> null
            ShadowsocksPlugin.V2RAY -> JSONObject()
                .put("network", "ws")
                .put("wsSettings", JSONObject().put("host", host).put("path", path))
                .apply {
                    if (options.tlsActive) {
                        put("security", "tls")
                        put("tlsSettings", JSONObject().put("serverName", host))
                    }
                }
            ShadowsocksPlugin.OBFS_HTTP -> JSONObject()
                .put("network", "tcp")
                .put(
                    "tcpSettings",
                    JSONObject().put(
                        "header",
                        JSONObject()
                            .put("type", "http")
                            .put(
                                "request",
                                JSONObject()
                                    .put("path", JSONArray().put(path))
                                    .apply {
                                        if (host.isNotBlank()) {
                                            put("headers", JSONObject().put("Host", JSONArray().put(host)))
                                        }
                                    }
                            )
                    )
                )
        }
    }

    /** WireGuard peer through Xray's userspace (gVisor) WireGuard implementation. */
    private fun wireGuardOutbound(profile: VpnProfile): JSONObject {
        require(profile.host.isNotBlank() && profile.port in 1..65535) { AppText.get(R.string.xray_err_wg_endpoint) }
        val options = WireGuardOptions.parse(profile.payload)
        require(options.validationError(profile.password) == null) { AppText.get(R.string.xray_err_wg_config) }
        val host = profile.host.trim()
        val endpoint = if (host.contains(':')) "[$host]:${profile.port}" else "$host:${profile.port}"
        val peer = JSONObject()
            .put("endpoint", endpoint)
            .put("publicKey", options.peerPublicKey.trim())
            .put("allowedIPs", JSONArray(options.allowedIpList))
        if (options.presharedKey.isNotBlank()) peer.put("preSharedKey", options.presharedKey.trim())
        options.keepAlive.trim().toIntOrNull()?.takeIf { it > 0 }?.let { peer.put("keepAlive", it) }
        val settings = JSONObject()
            .put("secretKey", profile.password.trim())
            .put("address", JSONArray(options.addresses))
            .put("peers", JSONArray().put(peer))
            .put("mtu", options.mtu.trim().toIntOrNull() ?: 1420)
            .put("noKernelTun", true)
            .put("domainStrategy", "ForceIP")
        options.reservedBytes?.let { settings.put("reserved", JSONArray(it)) }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "wireguard")
            .put("settings", settings)
    }

    private fun anytlsOutbound(profile: VpnProfile, options: Map<String, String>, preferences: NetworkPreferences): JSONObject {
        require(profile.host.isNotBlank()) { AppText.get(R.string.xray_err_anytls_host) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.xray_err_anytls_password) }
        // AnyTLS is TCP + TLS only: force the transport and security so an
        // imported or edited profile can never smuggle in WS/gRPC/REALITY.
        val streamOptions = options + mapOf("net" to "tcp", "security" to "tls")
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "anytls")
            .put(
                "settings",
                JSONObject()
                    .put("address", profile.host.trim())
                    .put("port", profile.port)
                    .put("password", profile.password)
                    .put("level", 8)
            )
            .put("streamSettings", streamSettings(profile, streamOptions, preferences, forceTls = true))
            .put("mux", JSONObject().put("enabled", false).put("concurrency", -1))
    }

    private fun trojanOutbound(profile: VpnProfile, options: Map<String, String>, preferences: NetworkPreferences): JSONObject {
        require(profile.host.isNotBlank()) { AppText.get(R.string.xray_err_trojan_host) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.xray_err_trojan_password) }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "trojan")
            .put(
                "settings",
                JSONObject().put(
                    "servers",
                    JSONArray().put(
                        JSONObject()
                            .put("address", profile.host.trim())
                            .put("port", profile.port)
                            .put("password", profile.password)
                            .put("level", 8)
                    )
                )
            )
            .put("streamSettings", streamSettings(profile, options, preferences, forceTls = true))
            .put("mux", JSONObject().put("enabled", false).put("concurrency", -1))
    }

    private fun hysteria2Outbound(profile: VpnProfile, options: Map<String, String>, preferences: NetworkPreferences): JSONObject {
        require(profile.host.isNotBlank()) { AppText.get(R.string.xray_err_hy2_host) }
        require(profile.password.isNotBlank()) { AppText.get(R.string.xray_err_hy2_auth) }
        val hysteria = JSONObject()
            .put("version", 2)
            .put("auth", profile.password)
        normalizeSeconds(options["udpIdleTimeout"], minimum = 2, maximum = 600)
            ?.let { hysteria.put("udpIdleTimeout", it) }

        val streamSettings = JSONObject()
            .put("network", "hysteria")
            .put("security", "tls")
            .put("hysteriaSettings", hysteria)
            .put("tlsSettings", tlsSettings(profile.sni.ifBlank { profile.host }, options))
        hysteriaFinalMask(options)?.let { streamSettings.put("finalmask", it) }

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "hysteria")
            .put(
                "settings",
                JSONObject()
                    .put("address", profile.host.trim())
                    .put("port", profile.port)
                    .put("version", 2)
            )
            .put("streamSettings", streamSettings)
            .put("mux", JSONObject().put("enabled", false).put("concurrency", -1))
    }

    /**
     * Xray 26.5 stores Hysteria2 obfuscation and QUIC tuning in finalmask,
     * not in hysteriaSettings. Keeping these values in the old object makes
     * imports look successful while the core silently ignores the options.
     */
    private fun hysteriaFinalMask(options: Map<String, String>): JSONObject? {
        val udpMasks = JSONArray()
        val obfs = options["obfs"].orEmpty().trim().lowercase()
        val obfsPassword = (options["obfs-password"] ?: options["obfsPassword"]).orEmpty().trim()
        if (obfs.isNotBlank() || obfsPassword.isNotBlank()) {
            require(obfs == "salamander") {
                AppText.get(R.string.xray_err_hy2_obfs, obfs)
            }
            require(obfsPassword.isNotBlank()) {
                AppText.get(R.string.xray_err_hy2_salamander)
            }
            udpMasks.put(
                JSONObject()
                    .put("type", "salamander")
                    .put("settings", JSONObject().put("password", obfsPassword))
            )
        }

        val quicParams = JSONObject()
        normalizeMbps(options["upmbps"])?.let { quicParams.put("brutalUp", it) }
        normalizeMbps(options["downmbps"])?.let { quicParams.put("brutalDown", it) }
        if (quicParams.has("brutalUp") || quicParams.has("brutalDown")) {
            quicParams.put("congestion", "brutal")
        }

        val ports = normalizePortList(options["ports"])
        val hopInterval = normalizeSecondsRange(options["hopInterval"], minimum = 5)
        if (ports != null || hopInterval != null) {
            val udpHop = JSONObject()
            ports?.let { udpHop.put("ports", it) }
            hopInterval?.let { udpHop.put("interval", it) }
            quicParams.put("udpHop", udpHop)
        }

        if (udpMasks.length() == 0 && quicParams.length() == 0) return null
        return JSONObject()
            .putOpt("udp", udpMasks.takeIf { it.length() > 0 })
            .putOpt("quicParams", quicParams.takeIf { it.length() > 0 })
    }

    private fun streamSettings(
        profile: VpnProfile,
        options: Map<String, String>,
        preferences: NetworkPreferences,
        forceTls: Boolean = false
    ): JSONObject {
        val requested = options["net"] ?: options["type"] ?: options["network"] ?: "tcp"
        val network = normalizeNetwork(requested)
        val stream = JSONObject().put("network", network)

        when (network) {
            "ws" -> stream.put(
                "wsSettings",
                JSONObject()
                    .put("host", options["host"].orEmpty())
                    .put("path", options["path"].orEmpty().ifBlank { "/" })
            )
            "grpc" -> stream.put(
                "grpcSettings",
                JSONObject()
                    .put("serviceName", options["serviceName"] ?: options["path"].orEmpty().trimStart('/'))
                    .put("authority", options["authority"] ?: options["host"].orEmpty())
                    .put("multiMode", options["mode"].equals("multi", true))
            )
            "xhttp" -> stream.put(
                "xhttpSettings",
                JSONObject()
                    .put("host", options["host"].orEmpty())
                    .put("path", options["path"].orEmpty().ifBlank { "/" })
                    .putOpt("mode", options["mode"]?.takeIf(String::isNotBlank))
                    .putOpt("extra", options["extra"]?.takeIf(String::isNotBlank)?.let(::parseJsonObjectOrNull))
            )
            "httpupgrade" -> stream.put(
                "httpupgradeSettings",
                JSONObject()
                    .put("host", options["host"].orEmpty())
                    .put("path", options["path"].orEmpty().ifBlank { "/" })
            )
            "kcp" -> stream.put("kcpSettings", JSONObject().put("mtu", preferences.validatedMtu))
            "tcp" -> if (options["headerType"].equals("http", true)) {
                val request = JSONObject()
                    .put("path", JSONArray().put(options["path"].orEmpty().ifBlank { "/" }))
                splitHosts(options["host"]).takeIf { it.isNotEmpty() }?.let { hosts ->
                    request.put("headers", JSONObject().put("Host", JSONArray(hosts)))
                }
                stream.put(
                    "tcpSettings",
                    JSONObject().put("header", JSONObject().put("type", "http").put("request", request))
                )
            }
        }

        val security = when {
            options["security"].equals("reality", true) -> "reality"
            forceTls || profile.sslEnabled || options["security"].equals("tls", true) -> "tls"
            else -> null
        }
        if (security != null) {
            val sni = profile.sni.ifBlank { options["sni"].orEmpty() }.ifBlank { profile.host }
            stream.put("security", security)
            if (security == "reality") {
                require(network in setOf("tcp", "xhttp", "grpc")) {
                    AppText.get(R.string.xray_err_reality_transport)
                }
                val reality = tlsSettings(sni, options)
                if (!reality.has("fingerprint")) reality.put("fingerprint", XrayChoices.DEFAULT_FINGERPRINT)
                val publicKey = options["pbk"] ?: options["publicKey"]
                require(!publicKey.isNullOrBlank()) { AppText.get(R.string.xray_err_reality_key) }
                reality.put("publicKey", publicKey)
                (options["sid"] ?: options["shortId"])?.takeIf(String::isNotBlank)?.let { reality.put("shortId", it) }
                (options["spx"] ?: options["spiderX"])?.takeIf(String::isNotBlank)?.let { reality.put("spiderX", it) }
                stream.put("realitySettings", reality)
            } else {
                stream.put("tlsSettings", tlsSettings(sni, options))
            }
        }
        return stream
    }

    private fun tlsSettings(sni: String, options: Map<String, String>): JSONObject = JSONObject()
        .put("serverName", sni)
        .putOpt("fingerprint", (options["fp"] ?: options["fingerprint"])?.takeIf(String::isNotBlank))
        .putOpt(
            "alpn",
            options["alpn"]?.takeIf(String::isNotBlank)?.let {
                JSONArray(it.split(',').map(String::trim).filter(String::isNotBlank))
            }
        )
        .putOpt("pinnedPeerCertSha256", options["pcs"]?.takeIf(String::isNotBlank))
        .putOpt("verifyPeerCertByName", options["vcn"]?.takeIf(String::isNotBlank))

    private fun normalizeMbps(raw: String?): String? {
        val value = raw?.trim()?.lowercase().orEmpty()
        if (value.isBlank()) return null
        val numeric = Regex("""\d+(?:\.\d+)?""")
        if (numeric.matches(value)) return "${value}mbps"
        require(Regex("""\d+(?:\.\d+)?\s*(?:k|m|g|t)?bps""").matches(value)) {
            AppText.get(R.string.xray_err_hy2_bandwidth, value)
        }
        return value.replace(" ", "")
    }

    private fun normalizePortList(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        val normalized = value.replace(" ", "")
        require(Regex("""\d+(?:-\d+)?(?:,\d+(?:-\d+)?)*""").matches(normalized)) {
            AppText.get(R.string.xray_err_hy2_ports, value)
        }
        normalized.split(',').forEach { part ->
            val from = part.substringBefore('-').toInt()
            val to = part.substringAfter('-', part).toInt()
            require(from in 1..65535 && to in 1..65535 && from <= to) {
                AppText.get(R.string.xray_err_hy2_range, part)
            }
        }
        return normalized
    }

    private fun normalizeSeconds(raw: String?, minimum: Int, maximum: Int): Int? {
        val value = raw?.trim()?.lowercase().orEmpty()
        if (value.isBlank()) return null
        val seconds = value.removeSuffix("seconds").removeSuffix("second").removeSuffix("s").trim().toIntOrNull()
            ?: error(AppText.get(R.string.xray_err_duration, value))
        require(seconds in minimum..maximum) {
            AppText.get(R.string.xray_err_duration_range, minimum, maximum)
        }
        return seconds
    }

    private fun normalizeSecondsRange(raw: String?, minimum: Int): String? {
        val value = raw?.trim()?.lowercase().orEmpty()
        if (value.isBlank()) return null
        val normalized = value
            .replace("seconds", "")
            .replace("second", "")
            .replace("s", "")
            .replace(" ", "")
        require(Regex("""\d+(?:-\d+)?""").matches(normalized)) {
            AppText.get(R.string.xray_err_duration_pair, value)
        }
        normalized.split('-').forEach { seconds ->
            require(seconds.toInt() >= minimum) {
                AppText.get(R.string.xray_err_hop, minimum)
            }
        }
        return normalized
    }

    private fun normalizeNetwork(raw: String): String = when (raw.trim().lowercase()) {
        "ws", "websocket" -> "ws"
        "grpc" -> "grpc"
        "xhttp", "splithttp", "h2", "http" -> "xhttp"
        "httpupgrade" -> "httpupgrade"
        "kcp", "mkcp" -> "kcp"
        "hysteria", "hysteria2", "hy2" -> "hysteria"
        else -> "tcp"
    }

    private fun parseOptions(raw: String): Map<String, String> = XrayOptionCodec.decode(raw)

    private fun splitHosts(value: String?): List<String> = value
        .orEmpty()
        .split(',')
        .map(String::trim)
        .filter(String::isNotEmpty)

    private fun parseJsonObjectOrNull(value: String): JSONObject? = runCatching { JSONObject(value) }.getOrNull()
}
