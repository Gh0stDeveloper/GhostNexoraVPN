package com.ghostnexora.vpn.util

import com.ghostnexora.vpn.R

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.VpnProfile


data class ProfileTechnicalSummary(
    val protocol: String,
    val server: String,
    val transport: String,
    val security: String,
    val sni: String,
    val hostHeader: String,
    val path: String,
    val serviceName: String,
    val proxy: String,
    val warnings: List<String>
)

object ProfileTechnicalSummaries {
    fun from(profile: VpnProfile): ProfileTechnicalSummary {
        if (profile.isLocked) {
            return ProfileTechnicalSummary(
                protocol = AppText.get(R.string.summary_protected),
                server = "[OCULTO]",
                transport = "[OCULTO]",
                security = AppText.get(R.string.summary_locked_security),
                sni = "",
                hostHeader = "",
                path = "",
                serviceName = "",
                proxy = "",
                warnings = emptyList()
            )
        }
        val options = parseOptions(profile.payload)
        val protocol = when (profile.selectedMode) {
            ConnectionMode.V2RAY -> options["protocol"]?.uppercase()
                ?: if (profile.tags.any { it.equals("vmess", true) }) "VMESS" else "VLESS"
            ConnectionMode.DNSTT -> "DNSTT + Xray"
            ConnectionMode.HTTPS_PROXY -> "HTTPS CONNECT"
            ConnectionMode.SOCKS5_TLS -> "SOCKS5 + TLS"
            ConnectionMode.SOCKS5_PLAIN -> "SOCKS5"
            ConnectionMode.HTTP_PLAIN -> "HTTP"
            ConnectionMode.SHADOWSOCKS -> "SHADOWSOCKS"
            ConnectionMode.TROJAN -> "TROJAN"
            ConnectionMode.ANYTLS -> "ANYTLS"
            ConnectionMode.UDP -> "HYSTERIA2"
            ConnectionMode.TUIC -> "TUIC"
            ConnectionMode.NAIVE -> "NAIVE"
            ConnectionMode.WIREGUARD -> "WIREGUARD"
            ConnectionMode.OPENVPN -> "OPENVPN"
            ConnectionMode.SSH_SLOWDNS -> "SSH + SLOWDNS"
            else -> "SSH"
        }
        val transport = when {
            profile.selectedMode == ConnectionMode.DNSTT -> AppText.get(R.string.summary_transport_dnstt)
            profile.selectedMode == ConnectionMode.SSH_SLOWDNS -> AppText.get(R.string.summary_transport_slowdns)
            profile.selectedMode == ConnectionMode.WIREGUARD -> "UDP"
            profile.selectedMode == ConnectionMode.OPENVPN -> runCatching {
                com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig.parse(profile.payload).transportSummary()
            }.getOrDefault("UDP/TCP")
            profile.selectedMode.isWebSocket -> "WebSocket → SSH"
            profile.selectedMode.isProxy -> "TCP"
            profile.selectedMode == ConnectionMode.SHADOWSOCKS ->
                when (com.ghostnexora.vpn.data.model.ShadowsocksOptions.parse(profile.payload).plugin) {
                    com.ghostnexora.vpn.data.model.ShadowsocksPlugin.NONE -> "TCP/UDP"
                    com.ghostnexora.vpn.data.model.ShadowsocksPlugin.V2RAY ->
                        if (com.ghostnexora.vpn.data.model.ShadowsocksOptions.parse(profile.payload).tlsActive) "WS+TLS" else "WS"
                    com.ghostnexora.vpn.data.model.ShadowsocksPlugin.OBFS_HTTP -> "obfs-http"
                }
            profile.selectedMode.isSsh && profile.selectedMode.requiresProxy -> "${profile.proxy.type.ifBlank { "http" }.uppercase()} → SSH"
            profile.selectedMode.isSsh && profile.selectedMode.requiresPayload -> AppText.get(R.string.summary_transport_payload)
            profile.selectedMode.isSsh -> "TCP"
            else -> normalizeTransport(options["net"] ?: options["type"] ?: "tcp")
        }
        val security = when {
            profile.selectedMode == ConnectionMode.SHADOWSOCKS ->
                com.ghostnexora.vpn.data.model.ShadowsocksOptions.parse(profile.payload).cipher.id
            options["security"].equals("reality", true) -> "REALITY"
            profile.selectedMode.isSsh && profile.selectedMode.usesTls ->
                "TLS · ${profile.selectedTlsVerificationMode.label}"
            profile.selectedMode.usesTls || profile.sslEnabled || options["security"].equals("tls", true) -> "TLS"
            profile.selectedMode.isSsh -> "SSH"
            profile.selectedMode == ConnectionMode.WIREGUARD -> "WireGuard"
            profile.selectedMode == ConnectionMode.OPENVPN -> "TLS"
            else -> AppText.get(R.string.summary_no_tls)
        }
        val sni = profile.sni.ifBlank { options["sni"].orEmpty() }
            .takeUnless {
                profile.selectedMode == ConnectionMode.WIREGUARD || profile.selectedMode == ConnectionMode.SSH_SLOWDNS ||
                    profile.selectedMode == ConnectionMode.OPENVPN
            }
            .orEmpty()
        val hostHeader = options["host"].orEmpty().ifBlank { options["authority"].orEmpty() }
        val path = if (profile.selectedMode in setOf(ConnectionMode.WIREGUARD, ConnectionMode.SSH_SLOWDNS, ConnectionMode.OPENVPN)) "" else options["path"].orEmpty().ifBlank { "/" }
        val serviceName = options["serviceName"].orEmpty()
        val proxy = profile.proxy.takeIf { it.host.isNotBlank() && it.port in 1..65535 }
            ?.let { "${it.type.ifBlank { "http" }.uppercase()} ${it.host}:${it.port}" }
            .orEmpty()
        val warnings = buildList {
            if ((security.startsWith("TLS") || security == "REALITY") && sni.isBlank()) add(AppText.get(R.string.summary_warn_no_sni))
            if (
                profile.selectedMode.isSsh &&
                profile.selectedMode.usesTls &&
                !profile.selectedTlsVerificationMode.verifiesHostname
            ) {
                add(AppText.get(R.string.summary_warn_tls_compat))
            }
            if (profile.selectedMode == ConnectionMode.V2RAY && protocol == "VLESS" && profile.username.isBlank()) add(AppText.get(R.string.summary_warn_uuid))
            if (profile.selectedMode.requiresPayload && PayloadEngine.validate(profile.payload).isValid.not()) add(AppText.get(R.string.summary_warn_payload))
            if (profile.selectedMode.requiresProxy && proxy.isBlank()) add(AppText.get(R.string.summary_warn_proxy))
        }
        return ProfileTechnicalSummary(
            protocol = protocol,
            server = profile.serverAddress,
            transport = transport,
            security = security,
            sni = sni,
            hostHeader = hostHeader,
            path = path,
            serviceName = serviceName,
            proxy = proxy,
            warnings = warnings
        )
    }

    private fun normalizeTransport(value: String): String = when (value.trim().lowercase()) {
        "ws", "websocket" -> "WebSocket"
        "grpc" -> "gRPC"
        "xhttp", "splithttp" -> "XHTTP"
        "httpupgrade" -> "HTTPUpgrade"
        "kcp", "mkcp" -> "mKCP"
        "hysteria", "hysteria2" -> "QUIC / Hysteria2"
        else -> "TCP"
    }

    private fun parseOptions(raw: String): Map<String, String> {
        if (raw.trimStart().startsWith("{")) {
            return runCatching {
                val json = org.json.JSONObject(raw)
                json.keys().asSequence().associateWith(json::optString)
            }.getOrDefault(emptyMap())
        }
        if (raw.isBlank() || !raw.contains('=')) return emptyMap()
        return raw
            .split('|', ';', '\n')
            .mapNotNull { token ->
                val parts = token.trim().split('=', limit = 2)
                val key = parts.getOrNull(0)?.trim().orEmpty()
                val value = parts.getOrNull(1)?.trim().orEmpty()
                if (key.isBlank()) null else key to value
            }
            .toMap()
    }
}
