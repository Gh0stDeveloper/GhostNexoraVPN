package com.ghostnexora.vpn.util

import com.ghostnexora.vpn.data.model.WireGuardImport
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.ProxyConfig
import com.ghostnexora.vpn.data.model.ShadowsocksCipher
import com.ghostnexora.vpn.data.model.ShadowsocksOptions
import com.ghostnexora.vpn.data.model.ShadowsocksPlugin
import com.ghostnexora.vpn.data.model.TuicCongestion
import com.ghostnexora.vpn.data.model.TuicOptions
import com.ghostnexora.vpn.data.model.TuicUdpRelay
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.data.model.VpnProfile
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

/** Imports protocol links and standard Xray JSON without discarding transport parameters. */
object ProtocolLinkParser {
    fun parseText(rawText: String): List<VpnProfile> {
        if (rawText.isBlank()) return emptyList()
        val trimmed = rawText.trim().removePrefix("\uFEFF").trimStart()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseXrayJson(trimmed).takeIf(List<VpnProfile>::isNotEmpty)?.let { return it }
        }
        WireGuardImport.parseConf(trimmed)?.let { return listOf(it.toProfile()) }
        val links = parseLines(trimmed)
        if (links.isNotEmpty()) return links

        // Subscription files are frequently a Base64-encoded list of share links.
        val encoded = trimmed.filterNot(Char::isWhitespace)
        if (!subscriptionBase64.matches(encoded)) return emptyList()
        val decoded = decodeBase64ToString(encoded) ?: return emptyList()
        return parseLines(decoded, includeSsh = false)
    }

    private val subscriptionBase64 = Regex("[A-Za-z0-9+/_-]+={0,2}")

    private fun parseLines(text: String, includeSsh: Boolean = true): List<VpnProfile> =
        text.lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .filter { includeSsh || !it.startsWith("ssh://", true) }
            .flatMap { parseLine(it).asSequence() }
            .toList()

    fun supportsProtocolLinks(rawText: String): Boolean = parseText(rawText).isNotEmpty()

    fun parseXrayJson(rawText: String): List<VpnProfile> {
        val trimmed = rawText.trim()
        return runCatching {
            val outbounds = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                else -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("outbounds")
                        ?: root.optJSONObject("outbound")?.let { JSONArray().put(it) }
                        ?: root.takeIf { it.has("protocol") }?.let { JSONArray().put(it) }
                        ?: JSONArray()
                }
            }
            buildList {
                for (index in 0 until outbounds.length()) {
                    val outbound = outbounds.optJSONObject(index) ?: continue
                    parseXrayOutbound(outbound)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseLine(line: String): List<VpnProfile> = when {
        line.startsWith("vmess://", true) -> parseVmess(line)?.let(::listOf).orEmpty()
        line.startsWith("vless://", true) -> parseVless(line)?.let(::listOf).orEmpty()
        line.startsWith("ss://", true) -> parseShadowsocks(line)?.let(::listOf).orEmpty()
        line.startsWith("trojan://", true) -> parseTrojan(line)?.let(::listOf).orEmpty()
        line.startsWith("anytls://", true) -> parseAnytls(line)?.let(::listOf).orEmpty()
        line.startsWith("socks://", true) -> parsePlainProxy(line, ConnectionMode.SOCKS5_PLAIN, 1080)?.let(::listOf).orEmpty()
        line.startsWith("http://", true) -> parsePlainProxy(line, ConnectionMode.HTTP_PLAIN, 80)?.let(::listOf).orEmpty()
        line.startsWith("hysteria2://", true) || line.startsWith("hy2://", true) -> parseHysteria2(line)?.let(::listOf).orEmpty()
        line.startsWith("tuic://", true) -> parseTuic(line)?.let(::listOf).orEmpty()
        line.startsWith("ssh://", true) -> parseSsh(line)?.let(::listOf).orEmpty()
        line.startsWith("wireguard://", true) || line.startsWith("wg://", true) ->
            WireGuardImport.parseLink(line)?.toProfile()?.let(::listOf).orEmpty()
        else -> emptyList()
    }

    private fun parseShadowsocks(link: String): VpnProfile? {
        val body = link.substringAfter("://").substringBefore('#')
        val label = decodeUriComponent(link.substringAfter('#', ""))
        val authority = if ('@' in body) {
            body
        } else {
            decodeBase64ToString(body) ?: return null
        }
        val separator = authority.lastIndexOf('@')
        if (separator < 1) return null
        val endpoint = runCatching { URI("ss://${authority.substring(separator + 1)}") }.getOrNull()
            ?: return null
        val host = endpoint.host?.removePrefix("[")?.removeSuffix("]") ?: return null
        if (endpoint.rawPath.orEmpty() !in setOf("", "/")) return null
        val pluginSpec = parseQuery(endpoint.rawQuery, ::decodeUriComponent)["plugin"].orEmpty()
        val rawCredentials = authority.substring(0, separator)
        val explicitMethod = ':' in rawCredentials
        val credentials = when {
            '@' !in body -> rawCredentials
            explicitMethod -> rawCredentials
            else -> decodeBase64ToString(rawCredentials) ?: return null
        }
        val method = credentials.substringBefore(':')
        val password = credentials.substringAfter(':', "")
        val percentEncoded = '@' in body && explicitMethod
        return shadowsocksProfile(
            label, host, endpoint.port,
            if (percentEncoded) decodeUriComponent(method) else method,
            if (percentEncoded) decodeUriComponent(password) else password,
            pluginSpec
        )
    }

    private fun shadowsocksProfile(
        label: String, host: String, port: Int, method: String, password: String,
        pluginSpec: String = ""
    ): VpnProfile? {
        val cipher = ShadowsocksCipher.fromId(method) ?: return null
        if (host.isBlank() || port !in 1..65535 || !cipher.accepts(password)) return null
        // A plugin we cannot honor natively (e.g. cloak) must not import silently.
        val options = shadowsocksPlugin(cipher, pluginSpec) ?: return null
        return VpnProfile(
            name = label.ifBlank { "Shadowsocks $host:$port" },
            host = host,
            port = port,
            password = password,
            method = ConnectionMode.SHADOWSOCKS.family,
            connectionMode = ConnectionMode.SHADOWSOCKS.id,
            payload = options.encode(),
            tagsRaw = "shadowsocks",
            enabled = true
        )
    }

    /**
     * Maps a SIP002 `plugin=` spec to typed options. Returns options with no
     * plugin for an empty spec, and null for a plugin Xray-core cannot speak.
     */
    private fun shadowsocksPlugin(cipher: ShadowsocksCipher, spec: String): ShadowsocksOptions? {
        if (spec.isBlank()) return ShadowsocksOptions(cipher = cipher)
        val parts = spec.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val name = parts.firstOrNull()?.lowercase().orEmpty()
        val opts = parts.drop(1).associate { token ->
            token.substringBefore('=').trim().lowercase() to token.substringAfter('=', "").trim()
        }
        return when {
            name == "v2ray-plugin" || name == "v2ray" -> {
                val mode = opts["mode"].orEmpty().lowercase()
                if (mode.isNotBlank() && mode != "websocket") return null
                ShadowsocksOptions(
                    cipher = cipher,
                    plugin = ShadowsocksPlugin.V2RAY,
                    tls = opts.containsKey("tls"),
                    host = opts["host"].orEmpty(),
                    path = opts["path"].orEmpty().ifBlank { "/" }
                )
            }
            name == "obfs-local" || name == "simple-obfs" || name == "obfs" -> {
                if (!opts["obfs"].equals("http", true)) return null
                ShadowsocksOptions(
                    cipher = cipher,
                    plugin = ShadowsocksPlugin.OBFS_HTTP,
                    host = opts["obfs-host"].orEmpty()
                )
            }
            else -> null
        }
    }

    private fun parseVmess(link: String): VpnProfile? {
        val decoded = decodeBase64ToString(link.substringAfter("://").trim()) ?: return null
        val json = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        val host = json.optString("add").trim()
        val port = json.optString("port", "443").toIntOrNull() ?: return null
        val uuid = json.optString("id").trim()
        if (host.isBlank() || port !in 1..65535 || uuid.isBlank()) return null

        if (!supportsXrayTransport(json.optString("net"))) return null
        val security = json.optString("tls").trim().lowercase()
        if (security !in setOf("", "none", "tls", "reality")) return null
        val sni = json.optString("sni").ifBlank { json.optString("host") }.ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = json.optString("ps").ifBlank { "VMess $host:$port" },
            host = host,
            port = port,
            username = uuid,
            method = "v2ray",
            connectionMode = ConnectionMode.V2RAY.id,
            sslEnabled = security == "tls" || security == "reality",
            sni = sni,
            payload = optionsString(
                "protocol" to "vmess",
                "net" to json.optString("net", "tcp"),
                "host" to json.optString("host"),
                "path" to json.optString("path"),
                "type" to json.optString("type"),
                "headerType" to json.optString("type"),
                "security" to security,
                "cipher" to json.optString("scy", "auto"),
                "aid" to json.optString("aid", "0"),
                "sni" to sni,
                "fp" to json.optString("fp"),
                "alpn" to json.optString("alpn"),
                "serviceName" to json.optString("serviceName"),
                "authority" to json.optString("authority"),
                "mode" to json.optString("mode"),
                "seed" to json.optString("seed")
            ),
            proxy = ProxyConfig(),
            tagsRaw = "vmess,v2ray",
            enabled = true
        )
    }

    private fun parseVless(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val userId = decodeUriComponent(uri.rawUserInfo.orEmpty())
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) 443 else uri.port
        if (port !in 1..65535) return null
        if (userId.isBlank() || host.isBlank()) return null

        val query = parseQuery(uri.rawQuery, ::decodeUriComponent)
        if (!supportsXrayTransport(query["type"].orEmpty())) return null
        val security = query["security"].orEmpty().lowercase()
        if (security !in setOf("", "none", "tls", "reality")) return null
        val sni = query["sni"].orEmpty().ifBlank { query["host"].orEmpty() }.ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "VLESS $host:$port" },
            host = host,
            port = port,
            username = userId,
            method = "v2ray",
            connectionMode = ConnectionMode.V2RAY.id,
            sslEnabled = security == "tls" || security == "reality",
            sni = sni,
            payload = optionsString(
                "protocol" to "vless",
                "net" to query["type"].orEmpty(),
                "host" to query["host"].orEmpty(),
                "path" to query["path"].orEmpty(),
                "flow" to query["flow"].orEmpty(),
                "security" to security,
                "encryption" to query["encryption"].orEmpty().ifBlank { "none" },
                "sni" to sni,
                "fp" to query["fp"].orEmpty(),
                "pbk" to query["pbk"].orEmpty(),
                "sid" to query["sid"].orEmpty(),
                "spx" to query["spx"].orEmpty(),
                "alpn" to query["alpn"].orEmpty(),
                "serviceName" to query["serviceName"].orEmpty(),
                "authority" to query["authority"].orEmpty(),
                "mode" to query["mode"].orEmpty(),
                "extra" to safeXhttpExtra(query["extra"]),
                "pcs" to query["pcs"].orEmpty(),
                "vcn" to query["vcn"].orEmpty(),
                "headerType" to query["headerType"].orEmpty(),
                "seed" to query["seed"].orEmpty(),
                "packetEncoding" to query["packetEncoding"].orEmpty()
            ),
            proxy = ProxyConfig(),
            tagsRaw = "vless,v2ray",
            enabled = true
        )
    }

    private fun parseTrojan(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val password = decodeUriComponent(uri.rawUserInfo.orEmpty())
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) 443 else uri.port
        if (port !in 1..65535) return null
        if (password.isBlank() || host.isBlank()) return null

        val query = parseQuery(uri.rawQuery, ::decodeUriComponent)
        if (!supportsXrayTransport(query["type"].orEmpty())) return null
        val security = query["security"].orEmpty().lowercase()
        if (security !in setOf("", "tls", "reality")) return null
        val sni = query["sni"].orEmpty().ifBlank { query["host"].orEmpty() }.ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "Trojan $host:$port" },
            host = host,
            port = port,
            password = password,
            method = "trojan",
            connectionMode = ConnectionMode.TROJAN.id,
            sslEnabled = true,
            sni = sni,
            payload = optionsString(
                "net" to query["type"].orEmpty(),
                "host" to query["host"].orEmpty(),
                "path" to query["path"].orEmpty(),
                "security" to security.ifBlank { "tls" },
                "pbk" to query["pbk"].orEmpty(),
                "sid" to query["sid"].orEmpty(),
                "spx" to query["spx"].orEmpty(),
                "sni" to sni,
                "fp" to query["fp"].orEmpty(),
                "alpn" to query["alpn"].orEmpty(),
                "serviceName" to query["serviceName"].orEmpty(),
                "authority" to query["authority"].orEmpty(),
                "mode" to query["mode"].orEmpty(),
                "extra" to safeXhttpExtra(query["extra"]),
                "pcs" to query["pcs"].orEmpty(),
                "vcn" to query["vcn"].orEmpty(),
                "headerType" to query["headerType"].orEmpty()
            ),
            proxy = ProxyConfig(),
            tagsRaw = "trojan",
            enabled = true
        )
    }

    private fun parseAnytls(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val password = decodeUriComponent(uri.rawUserInfo.orEmpty())
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) 443 else uri.port
        if (port !in 1..65535) return null
        if (password.isBlank() || host.isBlank()) return null

        val query = parseQuery(uri.rawQuery, ::decodeUriComponent)
        val sni = query["sni"].orEmpty().ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "AnyTLS $host:$port" },
            host = host,
            port = port,
            password = password,
            method = ConnectionMode.ANYTLS.family,
            connectionMode = ConnectionMode.ANYTLS.id,
            sslEnabled = true,
            sni = sni,
            payload = optionsString(
                "security" to "tls",
                "sni" to sni,
                "fp" to query["fp"].orEmpty(),
                "alpn" to query["alpn"].orEmpty()
            ),
            proxy = ProxyConfig(),
            tagsRaw = "anytls",
            enabled = true
        )
    }

    /**
     * Imports a plain (no TLS) proxy link: socks://[user:pass@]host[:port]
     * and http://[user:pass@]host[:port]. A path is rejected so a plain
     * subscription URL is never mistaken for a proxy.
     */
    private fun parsePlainProxy(link: String, mode: ConnectionMode, defaultPort: Int): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) defaultPort else uri.port
        if (host.isBlank() || port !in 1..65535) return null
        if (uri.rawPath.orEmpty() !in setOf("", "/")) return null
        val userInfo = decodeUriComponent(uri.rawUserInfo.orEmpty())
        val username = userInfo.substringBefore(':').trim()
        val password = userInfo.substringAfter(':', "").trim()
        if (password.isNotBlank() && username.isBlank()) return null
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "${mode.label} $host:$port" },
            host = host,
            port = port,
            username = username,
            password = password,
            method = mode.family,
            connectionMode = mode.id,
            sslEnabled = false,
            proxy = ProxyConfig(),
            tagsRaw = mode.family,
            enabled = true
        )
    }

    private fun parseHysteria2(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val auth = decodeUriComponent(uri.rawUserInfo.orEmpty())
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) 443 else uri.port
        if (port !in 1..65535) return null
        if (auth.isBlank() || host.isBlank()) return null

        val query = parseQuery(uri.rawQuery, ::decodeUriComponent)
        val sni = query["sni"].orEmpty().ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "Hysteria2 $host:$port" },
            host = host,
            port = port,
            password = auth,
            method = "udp",
            connectionMode = ConnectionMode.UDP.id,
            sslEnabled = true,
            sni = sni,
            payload = optionsString(
                "alpn" to query["alpn"].orEmpty(),
                "obfs" to query["obfs"].orEmpty(),
                "obfs-password" to query["obfs-password"].orEmpty(),
                "udpIdleTimeout" to query["udpIdleTimeout"].orEmpty(),
                "ports" to (query["ports"] ?: query["mport"]).orEmpty(),
                "hopInterval" to query["hopInterval"].orEmpty(),
                "upmbps" to query["upmbps"].orEmpty(),
                "downmbps" to query["downmbps"].orEmpty()
            ),
            proxy = ProxyConfig(),
            tagsRaw = "hysteria2,udp",
            enabled = true
        )
    }

    private fun parseTuic(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val host = uri.host.orEmpty().trim()
        val port = if (uri.port == -1) 443 else uri.port
        if (host.isBlank() || port !in 1..65535) return null
        val userInfo = uri.rawUserInfo.orEmpty()
        if (':' !in userInfo) return null
        val uuid = decodeUriComponent(userInfo.substringBefore(':')).trim()
        val password = decodeUriComponent(userInfo.substringAfter(':', "")).trim()
        if (uuid.isBlank() || password.isBlank()) return null

        val query = parseQuery(uri.rawQuery, ::decodeUriComponent)
        val insecure = query["allow_insecure"].orEmpty().let { it == "1" || it.equals("true", true) }
        val options = TuicOptions(
            congestion = TuicCongestion.fromId(query["congestion_control"]),
            udpRelay = TuicUdpRelay.fromId(query["udp_relay_mode"]),
            alpn = query["alpn"].orEmpty().ifBlank { "h3" },
            zeroRtt = query["zero_rtt_handshake"].orEmpty().let { it == "1" || it.equals("true", true) },
            allowInsecure = insecure
        )
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeUriComponent(uri.rawFragment.orEmpty()).ifBlank { "TUIC $host:$port" },
            host = host,
            port = port,
            username = uuid,
            password = password,
            method = ConnectionMode.TUIC.family,
            connectionMode = ConnectionMode.TUIC.id,
            sslEnabled = true,
            sni = query["sni"].orEmpty().ifBlank { host },
            payload = options.encode(),
            proxy = ProxyConfig(),
            tagsRaw = "tuic",
            enabled = true
        )
    }

    private fun parseSsh(link: String): VpnProfile? {
        val uri = safeUri(link) ?: return null
        val host = uri.host.orEmpty().trim()
        val port = uri.port.takeIf { it in 1..65535 } ?: 22
        val userInfo = decodeQueryComponent(uri.rawUserInfo.orEmpty())
        val username = userInfo.substringBefore(':').trim()
        val password = userInfo.substringAfter(':', "").trim()
        if (host.isBlank() || username.isBlank()) return null

        val query = parseQuery(uri.rawQuery)
        val payload = query["payload"].orEmpty()
        val sni = query["sni"].orEmpty()
        val proxyHost = query["proxyHost"].orEmpty().ifBlank {
            query["proxy"].orEmpty().substringBefore(':').takeUnless { it == query["proxy"].orEmpty() }.orEmpty()
        }
        val proxyPort = query["proxyPort"]?.toIntOrNull()
            ?: query["proxy"].orEmpty().substringAfter(':', "").toIntOrNull()
            ?: 0
        val proxyType = query["proxyType"].orEmpty().ifBlank { "http" }
        val tlsVerificationMode = when {
            query["allowSniMismatch"].equals("true", ignoreCase = true) ->
                TlsVerificationMode.CUSTOM_SNI

            else -> TlsVerificationMode.fromStored(
                query["tlsVerificationMode"].orEmpty()
                    .ifBlank { query["tlsMode"].orEmpty() }
            )
        }
        val requestedMode = query["mode"].orEmpty().lowercase()
        val mode = when {
            requestedMode in setOf("ws_ssl", "wss", "ws_tls") -> ConnectionMode.SSH_WS_SSL
            requestedMode in setOf("ws", "websocket") -> ConnectionMode.SSH_WS
            requestedMode in setOf("ssl_payload_proxy", "payload_proxy_ssl") -> ConnectionMode.SSH_PAYLOAD_PROXY_SSL
            requestedMode in setOf("payload_proxy", "proxy_payload") -> ConnectionMode.SSH_PAYLOAD_PROXY
            requestedMode in setOf("ssl_payload", "payload_ssl") -> ConnectionMode.SSH_PAYLOAD_SSL
            requestedMode == "proxy" -> ConnectionMode.SSH_PROXY
            requestedMode == "payload" -> ConnectionMode.SSH_PAYLOAD
            requestedMode in setOf("ssl", "tls") -> ConnectionMode.SSL_SNI
            proxyHost.isNotBlank() && payload.isNotBlank() && sni.isNotBlank() -> ConnectionMode.SSH_PAYLOAD_PROXY_SSL
            proxyHost.isNotBlank() && payload.isNotBlank() -> ConnectionMode.SSH_PAYLOAD_PROXY
            proxyHost.isNotBlank() -> ConnectionMode.SSH_PROXY
            payload.isNotBlank() && sni.isNotBlank() -> ConnectionMode.SSH_PAYLOAD_SSL
            payload.isNotBlank() -> ConnectionMode.SSH_PAYLOAD
            sni.isNotBlank() -> ConnectionMode.SSL_SNI
            else -> ConnectionMode.SSH_DIRECT
        }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = decodeQueryComponent(uri.rawFragment.orEmpty()).ifBlank { "SSH $host:$port" },
            host = host,
            port = port,
            username = username,
            password = password,
            method = "ssh",
            connectionMode = mode.id,
            sslEnabled = mode.usesTls,
            sni = sni,
            tlsVerificationMode = tlsVerificationMode.id,
            payload = payload.ifBlank { mode.defaultPayload },
            udpgw = query["udpgw"].orEmpty().trim(),
            proxy = ProxyConfig(proxyHost, proxyPort, proxyType),
            tagsRaw = "ssh,imported",
            enabled = true
        )
    }

    private fun parseXrayOutbound(outbound: JSONObject): VpnProfile? {
        val protocol = outbound.optString("protocol").trim().lowercase()
        val settings = outbound.optJSONObject("settings") ?: JSONObject()
        val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
        val network = stream.optString("network")
        if (!supportsXrayTransport(network)) return null
        val security = stream.optString("security").lowercase()
        if (security !in setOf("", "none", "tls", "reality")) return null
        if (protocol == "trojan" && security == "none") return null
        if (protocol == "http" || protocol == "socks") {
            return parseTlsProxy(protocol, outbound, settings, stream)
        }
        if (protocol == "shadowsocks") {
            if (network !in setOf("", "tcp", "raw") || security !in setOf("", "none")) return null
            val server = settings.optJSONArray("servers")?.let { servers ->
                if (servers.length() != 1) return null
                servers.optJSONObject(0) ?: return null
            } ?: settings
            if (server.has("uot") && server.optBoolean("uot")) return null
            return shadowsocksProfile(
                outbound.optString("tag"), server.optString("address"), server.optInt("port"),
                server.optString("method"), server.optString("password")
            )
        }
        return when (protocol) {
            "vless", "vmess" -> parseXrayVnext(protocol, outbound, settings, stream)
            "trojan" -> parseXrayTrojan(outbound, settings, stream)
            "anytls" -> parseXrayAnytls(outbound, settings, stream)
            "hysteria", "hysteria2" -> parseXrayHysteria(outbound, settings, stream)
            else -> null
        }
    }

    private fun parseTlsProxy(
        protocol: String,
        outbound: JSONObject,
        settings: JSONObject,
        stream: JSONObject
    ): VpnProfile? {
        // Import only settings the manual editor and outbound builder can preserve.
        // A proxy without TLS (no security, or "none", and no tlsSettings)
        // imports as a plain proxy mode; anything else must be strict TLS.
        val security = stream.optString("security").lowercase()
        val plain = security.isBlank() || security == "none"
        val tls = stream.optJSONObject("tlsSettings")
        if (plain) {
            if (tls != null ||
                stream.keys().asSequence().any { it !in setOf("security", "network") } ||
                stream.optString("network") !in setOf("", "tcp", "raw")
            ) return null
        } else if (tls == null || security != "tls" ||
            stream.optString("network") !in setOf("", "tcp", "raw") ||
            stream.keys().asSequence().any { it !in setOf("security", "network", "tlsSettings") } ||
            tls.keys().asSequence().any { it != "serverName" }
        ) return null
        if (settings.keys().asSequence().any { it !in setOf("address", "port", "user", "pass", "level", "email") } ||
            outbound.has("proxySettings") || outbound.has("sendThrough") || outbound.has("mux")
        ) return null

        val host = settings.optString("address").trim()
        val port = settings.optInt("port")
        val user = settings.optString("user")
        val password = settings.optString("pass")
        if (host.isBlank() || port !in 1..65535 || (password.isNotEmpty() && user.isBlank())) return null
        val mode = when {
            protocol == "http" && plain -> ConnectionMode.HTTP_PLAIN
            protocol == "http" -> ConnectionMode.HTTPS_PROXY
            plain -> ConnectionMode.SOCKS5_PLAIN
            else -> ConnectionMode.SOCKS5_TLS
        }
        return VpnProfile(
            name = outbound.optString("tag").ifBlank { "${mode.label} $host:$port" },
            host = host,
            port = port,
            username = user,
            password = password,
            method = mode.family,
            connectionMode = mode.id,
            sslEnabled = !plain,
            sni = tls?.optString("serverName").orEmpty(),
            enabled = true
        )
    }

    private fun parseXrayVnext(
        protocol: String,
        outbound: JSONObject,
        settings: JSONObject,
        stream: JSONObject
    ): VpnProfile? {
        val flat = settings.has("address")
        val server = if (flat) settings else settings.optJSONArray("vnext")
            ?.takeIf { it.length() == 1 }?.optJSONObject(0) ?: return null
        val user = if (flat) settings else server.optJSONArray("users")
            ?.takeIf { it.length() == 1 }?.optJSONObject(0) ?: return null
        val host = server.optString("address").trim()
        val port = server.optInt("port", 443)
        val uuid = user.optString("id").trim()
        if (host.isBlank() || port !in 1..65535 || uuid.isBlank()) return null
        val streamOptions = extractStreamOptions(stream, host)
        val security = stream.optString("security")
        val sni = streamOptions["sni"].orEmpty().ifBlank { host }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = outbound.optString("tag").ifBlank { "${protocol.uppercase()} $host:$port" },
            host = host,
            port = port,
            username = uuid,
            method = "v2ray",
            connectionMode = ConnectionMode.V2RAY.id,
            sslEnabled = security.equals("tls", true) || security.equals("reality", true),
            sni = sni,
            payload = optionsString(
                "protocol" to protocol,
                "flow" to user.optString("flow"),
                "encryption" to user.optString("encryption", if (protocol == "vless") "none" else ""),
                "cipher" to user.optString("security", "auto"),
                "aid" to user.optString("alterId", "0"),
                *streamOptions.entries.map { it.key to it.value }.toTypedArray()
            ),
            tagsRaw = "$protocol,v2ray,xray-json",
            enabled = true
        )
    }

    private fun parseXrayTrojan(
        outbound: JSONObject,
        settings: JSONObject,
        stream: JSONObject
    ): VpnProfile? {
        val server = if (settings.has("address")) settings else settings.optJSONArray("servers")
            ?.takeIf { it.length() == 1 }?.optJSONObject(0) ?: return null
        val host = server.optString("address").trim()
        val port = server.optInt("port", 443)
        val password = server.optString("password")
        if (host.isBlank() || port !in 1..65535 || password.isBlank()) return null
        val options = extractStreamOptions(stream, host)
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = outbound.optString("tag").ifBlank { "Trojan $host:$port" },
            host = host,
            port = port,
            password = password,
            method = "trojan",
            connectionMode = ConnectionMode.TROJAN.id,
            sslEnabled = true,
            sni = options["sni"].orEmpty().ifBlank { host },
            payload = optionsString(*options.entries.map { it.key to it.value }.toTypedArray()),
            tagsRaw = "trojan,xray-json",
            enabled = true
        )
    }

    private fun parseXrayAnytls(
        outbound: JSONObject,
        settings: JSONObject,
        stream: JSONObject
    ): VpnProfile? {
        val host = settings.optString("address").trim()
        val port = settings.optInt("port", 443)
        val password = settings.optString("password")
        if (host.isBlank() || port !in 1..65535 || password.isBlank()) return null
        if (!stream.optString("security").equals("tls", true)) return null
        if (stream.optString("network") !in setOf("", "tcp", "raw")) return null
        val options = extractStreamOptions(stream, host)
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = outbound.optString("tag").ifBlank { "AnyTLS $host:$port" },
            host = host,
            port = port,
            password = password,
            method = ConnectionMode.ANYTLS.family,
            connectionMode = ConnectionMode.ANYTLS.id,
            sslEnabled = true,
            sni = options["sni"].orEmpty().ifBlank { host },
            payload = optionsString(*options.entries.map { it.key to it.value }.toTypedArray()),
            tagsRaw = "anytls,xray-json",
            enabled = true
        )
    }

    private fun parseXrayHysteria(
        outbound: JSONObject,
        settings: JSONObject,
        stream: JSONObject
    ): VpnProfile? {
        val host = settings.optString("address").trim()
        val port = settings.optInt("port", 443)
        val hysteria = stream.optJSONObject("hysteriaSettings") ?: JSONObject()
        val auth = hysteria.optString("auth").ifBlank { settings.optString("auth") }
        if (host.isBlank() || port !in 1..65535 || auth.isBlank()) return null
        val finalMask = stream.optJSONObject("finalmask") ?: JSONObject()
        val quicParams = finalMask.optJSONObject("quicParams") ?: JSONObject()
        val udpHop = quicParams.optJSONObject("udpHop") ?: JSONObject()
        val salamander = finalMask.optJSONArray("udp")?.let { masks ->
            (0 until masks.length())
                .asSequence()
                .mapNotNull(masks::optJSONObject)
                .firstOrNull { it.optString("type").equals("salamander", true) }
        }
        val options = extractStreamOptions(stream, host).toMutableMap().apply {
            hysteria.optString("udpIdleTimeout").takeIf(String::isNotBlank)
                ?.let { put("udpIdleTimeout", it) }
            val obfs = salamander?.optString("type")
                .orEmpty()
                .ifBlank { hysteria.optString("obfs") }
            val obfsPassword = salamander
                ?.optJSONObject("settings")
                ?.optString("password")
                .orEmpty()
                .ifBlank { hysteria.optString("obfsPassword") }
            obfs.takeIf(String::isNotBlank)?.let { put("obfs", it) }
            obfsPassword.takeIf(String::isNotBlank)?.let { put("obfs-password", it) }
            quicParams.optString("brutalUp").takeIf(String::isNotBlank)
                ?.let { put("upmbps", it) }
            quicParams.optString("brutalDown").takeIf(String::isNotBlank)
                ?.let { put("downmbps", it) }
            udpHop.optString("ports").takeIf(String::isNotBlank)
                ?.let { put("ports", it) }
            udpHop.optString("interval").takeIf(String::isNotBlank)
                ?.let { put("hopInterval", it) }
        }
        return VpnProfile(
            id = UUID.randomUUID().toString(),
            name = outbound.optString("tag").ifBlank { "Hysteria2 $host:$port" },
            host = host,
            port = port,
            password = auth,
            method = "udp",
            connectionMode = ConnectionMode.UDP.id,
            sslEnabled = true,
            sni = options["sni"].orEmpty().ifBlank { host },
            payload = optionsString(*options.entries.map { it.key to it.value }.toTypedArray()),
            tagsRaw = "hysteria2,udp,xray-json",
            enabled = true
        )
    }

    private fun extractStreamOptions(stream: JSONObject, fallbackHost: String): Map<String, String> {
        val network = stream.optString("network", "tcp")
        val tls = stream.optJSONObject("tlsSettings") ?: JSONObject()
        val reality = stream.optJSONObject("realitySettings") ?: JSONObject()
        val ws = stream.optJSONObject("wsSettings") ?: JSONObject()
        val grpc = stream.optJSONObject("grpcSettings") ?: JSONObject()
        val xhttp = stream.optJSONObject("xhttpSettings")
            ?: stream.optJSONObject("splithttpSettings")
            ?: JSONObject()
        val upgrade = stream.optJSONObject("httpupgradeSettings") ?: JSONObject()
        val transport = when (network.lowercase()) {
            "ws" -> ws
            "grpc" -> grpc
            "xhttp", "splithttp" -> xhttp
            "httpupgrade" -> upgrade
            else -> JSONObject()
        }
        val transportHost = transport.optString("host").ifBlank {
            transport.optJSONObject("headers")?.let { headers ->
                val hostKey = headers.keys().asSequence().firstOrNull { it.equals("Host", true) }
                hostKey?.let(headers::optString)
            }.orEmpty()
        }
        val tcp = stream.optJSONObject("rawSettings") ?: stream.optJSONObject("tcpSettings")
        val security = stream.optString("security")
        val sni = reality.optString("serverName")
            .ifBlank { tls.optString("serverName") }
            .ifBlank { fallbackHost }
        val alpn = tls.optJSONArray("alpn")?.let(::jsonArrayToCsv).orEmpty()
        return linkedMapOf(
            "net" to network,
            "security" to security,
            "sni" to sni,
            "host" to transportHost.ifBlank { transport.optString("authority") },
            "path" to transport.optString("path"),
            "serviceName" to grpc.optString("serviceName"),
            "authority" to grpc.optString("authority"),
            "mode" to if (network.equals("grpc", true) && grpc.optBoolean("multiMode")) {
                "multi"
            } else {
                transport.optString("mode")
            },
            "headerType" to tcp?.optJSONObject("header")?.optString("type").orEmpty(),
            "extra" to safeXhttpExtra(xhttp.optJSONObject("extra")?.toString()),
            "fp" to reality.optString("fingerprint").ifBlank { tls.optString("fingerprint") },
            "pbk" to reality.optString("password").ifBlank { reality.optString("publicKey") },
            "sid" to reality.optString("shortId"),
            "spx" to reality.optString("spiderX"),
            "alpn" to alpn,
            "pcs" to tls.optString("pinnedPeerCertSha256"),
            "vcn" to tls.optString("verifyPeerCertByName")
        ).filterValues(String::isNotBlank)
    }

    private val importedXhttpOptions = setOf(
        "xPaddingBytes", "noGRPCHeader", "noSSEHeader", "scMaxEachPostBytes",
        "scMinPostsIntervalMs", "scMaxBufferedPosts", "scStreamUpServerSecs"
    )

    private fun safeXhttpExtra(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val source = runCatching { JSONObject(raw) }.getOrNull() ?: return ""
        val supported = JSONObject()
        for (name in importedXhttpOptions) {
            val value = source.opt(name)
            if (value is String || value is Number || value is Boolean) supported.put(name, value)
        }
        return if (supported.length() > 0) supported.toString() else ""
    }

    private val xrayTransports = setOf(
        "", "tcp", "raw", "ws", "websocket", "grpc", "xhttp", "splithttp", "httpupgrade",
        "kcp", "mkcp", "hysteria", "hysteria2", "hy2"
    )

    private fun supportsXrayTransport(value: String) = value.trim().lowercase() in xrayTransports

    private fun jsonArrayToCsv(array: JSONArray): String = buildList {
        for (index in 0 until array.length()) array.optString(index).takeIf(String::isNotBlank)?.let(::add)
    }.joinToString(",")

    private fun optionsString(vararg values: Pair<String, String>): String {
        val present = values.filter { (_, value) -> value.isNotBlank() }
        if (present.any { (_, value) -> value.any { it in "|;\n\r" } }) {
            return JSONObject(present.toMap()).toString()
        }
        return present.joinToString(" | ") { (key, value) -> "$key=$value" }
    }

    private fun safeUri(link: String): URI? = runCatching { URI(link) }.getOrNull()
        ?: runCatching { URI(URLDecoder.decode(link, StandardCharsets.UTF_8.name())) }.getOrNull()

    private fun parseQuery(
        rawQuery: String?,
        decode: (String) -> String = ::decodeQueryComponent
    ): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { part ->
            val pieces = part.split("=", limit = 2)
            val key = pieces.getOrNull(0)?.let(decode).orEmpty()
            val value = pieces.getOrNull(1)?.let(decode).orEmpty()
            if (key.isBlank()) null else key to value
        }.toMap()
    }

    private fun decodeUriComponent(value: String): String =
        decodeQueryComponent(value.replace("+", "%2B"))

    private fun decodeQueryComponent(value: String): String = runCatching {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }.getOrDefault(value)

    private fun decodeBase64ToString(value: String): String? {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return runCatching { String(Base64.getDecoder().decode(padded), Charsets.UTF_8) }.getOrNull()
    }
}
