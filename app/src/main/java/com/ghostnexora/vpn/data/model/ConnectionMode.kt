package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.util.AppText

/**
 * Modos de conexión disponibles para un perfil.
 *
 * Todos los modos se resuelven a un túnel TUN real. Los modos SSH usan una
 * sesión SSH como transporte y un bridge SOCKS local; V2Ray, Trojan y
 * Hysteria2 usan Xray Core como motor de datos.
 */
enum class ConnectionMode(
    val id: String,
    @StringRes val labelRes: Int,
    val family: String,
    @StringRes val descriptionRes: Int,
    val usesTls: Boolean = false,
    val requiresSni: Boolean = false,
    val requiresProxy: Boolean = false,
    val requiresPayload: Boolean = false,
    val supported: Boolean = true
) {
    SSH_DIRECT(
        id = "ssh_direct",
        labelRes = R.string.mode_ssh_direct,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_direct_desc
    ),
    SSL_SNI(
        id = "ssl_sni",
        labelRes = R.string.mode_ssl_sni,
        family = "ssh",
        descriptionRes = R.string.mode_ssl_sni_desc,
        usesTls = true,
        requiresSni = true
    ),
    SSH_PAYLOAD(
        id = "ssh_payload",
        labelRes = R.string.mode_ssh_payload,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_payload_desc,
        requiresPayload = true
    ),
    SSH_PAYLOAD_SSL(
        id = "ssh_payload_ssl",
        labelRes = R.string.mode_ssh_payload_ssl,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_payload_ssl_desc,
        usesTls = true,
        requiresSni = true,
        requiresPayload = true
    ),
    SSH_PROXY(
        id = "ssh_proxy",
        labelRes = R.string.mode_ssh_proxy,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_proxy_desc,
        requiresProxy = true
    ),
    SSH_PAYLOAD_PROXY(
        id = "ssh_payload_proxy",
        labelRes = R.string.mode_ssh_payload_proxy,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_payload_proxy_desc,
        requiresProxy = true,
        requiresPayload = true
    ),
    SSH_PAYLOAD_PROXY_SSL(
        id = "ssh_payload_proxy_ssl",
        labelRes = R.string.mode_ssh_payload_proxy_ssl,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_payload_proxy_ssl_desc,
        usesTls = true,
        requiresSni = true,
        requiresProxy = true,
        requiresPayload = true
    ),
    SSH_WS(
        id = "ssh_ws",
        labelRes = R.string.mode_ssh_ws,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_ws_desc,
        requiresPayload = true
    ),
    SSH_WS_SSL(
        id = "ssh_ws_ssl",
        labelRes = R.string.mode_ssh_ws_ssl,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_ws_ssl_desc,
        usesTls = true,
        requiresSni = true,
        requiresPayload = true
    ),
    SSH_SLOWDNS(
        id = "ssh_slowdns",
        labelRes = R.string.mode_ssh_slowdns,
        family = "ssh",
        descriptionRes = R.string.mode_ssh_slowdns_desc
    ),
    UDP(
        id = "udp",
        labelRes = R.string.mode_udp,
        family = "udp",
        descriptionRes = R.string.mode_udp_desc,
        usesTls = true,
        requiresSni = true
    ),
    V2RAY(
        id = "v2ray",
        labelRes = R.string.mode_v2ray,
        family = "v2ray",
        descriptionRes = R.string.mode_v2ray_desc
    ),
    SHADOWSOCKS(
        id = "shadowsocks",
        labelRes = R.string.mode_shadowsocks,
        family = "shadowsocks",
        descriptionRes = R.string.mode_shadowsocks_desc
    ),
    HTTPS_PROXY(
        id = "https_proxy",
        labelRes = R.string.mode_https_proxy,
        family = "https_proxy",
        descriptionRes = R.string.mode_https_proxy_desc,
        usesTls = true
    ),
    SOCKS5_TLS(
        id = "socks5_tls",
        labelRes = R.string.mode_socks5_tls,
        family = "socks5_tls",
        descriptionRes = R.string.mode_socks5_tls_desc,
        usesTls = true
    ),
    SOCKS5_PLAIN(
        id = "socks5_plain",
        labelRes = R.string.mode_socks5_plain,
        family = "socks5_plain",
        descriptionRes = R.string.mode_socks5_plain_desc
    ),
    HTTP_PLAIN(
        id = "http_plain",
        labelRes = R.string.mode_http_plain,
        family = "http_plain",
        descriptionRes = R.string.mode_http_plain_desc
    ),
    DNSTT(
        id = "dnstt",
        labelRes = R.string.mode_dnstt,
        family = "dnstt",
        descriptionRes = R.string.mode_dnstt_desc
    ),
    TROJAN(
        id = "trojan",
        labelRes = R.string.mode_trojan,
        family = "trojan",
        descriptionRes = R.string.mode_trojan_desc,
        usesTls = true,
        requiresSni = true
    ),
    WIREGUARD(
        id = "wireguard",
        labelRes = R.string.mode_wireguard,
        family = "wireguard",
        descriptionRes = R.string.mode_wireguard_desc
    ),
    OPENVPN(
        id = "openvpn",
        labelRes = R.string.mode_openvpn,
        family = "openvpn",
        descriptionRes = R.string.mode_openvpn_desc
    ),
    OPENVPN_SSH(
        id = "openvpn_ssh",
        labelRes = R.string.mode_openvpn_ssh,
        family = "openvpn",
        descriptionRes = R.string.mode_openvpn_ssh_desc
    ),
    FASTDNS(
        id = "fastdns",
        labelRes = R.string.mode_fastdns,
        family = "fastdns",
        descriptionRes = R.string.mode_fastdns_desc
    ),
    TUIC(
        id = "tuic",
        labelRes = R.string.mode_tuic,
        family = "tuic",
        descriptionRes = R.string.mode_tuic_desc,
        usesTls = true,
        requiresSni = true
    ),
    ANYTLS(
        id = "anytls",
        labelRes = R.string.mode_anytls,
        family = "anytls",
        descriptionRes = R.string.mode_anytls_desc,
        usesTls = true,
        requiresSni = true
    ),
    HCR(
        id = "hcr",
        labelRes = R.string.mode_hcr,
        family = "ssh",
        descriptionRes = R.string.mode_hcr_desc
    ),
    BHTTP(
        id = "bhttp",
        labelRes = R.string.mode_bhttp,
        family = "ssh",
        descriptionRes = R.string.mode_bhttp_desc
    ),
    SHADOWTLS(
        id = "shadowtls",
        labelRes = R.string.mode_shadowtls,
        family = "shadowtls",
        descriptionRes = R.string.mode_shadowtls_desc,
        usesTls = true,
        requiresSni = true
    ),
    JUICITY(
        id = "juicity",
        labelRes = R.string.mode_juicity,
        family = "juicity",
        descriptionRes = R.string.mode_juicity_desc,
        usesTls = true,
        requiresSni = true
    ),
    SNELL(
        id = "snell",
        labelRes = R.string.mode_snell,
        family = "snell",
        descriptionRes = R.string.mode_snell_desc
    ),
    NAIVE(
        id = "naive",
        labelRes = R.string.mode_naive,
        family = "naive",
        descriptionRes = R.string.mode_naive_desc,
        usesTls = true
    );


    /** Localized name of the method. */
    val label: String get() = AppText.get(labelRes)

    /** Localized description of the method. */
    val description: String get() = AppText.get(descriptionRes)

    val isTlsProxy: Boolean get() = this == HTTPS_PROXY || this == SOCKS5_TLS

    val isPlainProxy: Boolean get() = this == SOCKS5_PLAIN || this == HTTP_PLAIN

    /** Any Xray proxy outbound (TLS or plain): TCP-only, no UDP through the TUN. */
    val isProxy: Boolean get() = isTlsProxy || isPlainProxy

    val isSsh: Boolean get() = family == "ssh"

    /** Modes served by the bundled sing-box subprocess over its local mixed inbound. */
    val isSingbox: Boolean get() = this == TUIC || this == SHADOWTLS || this == JUICITY || this == SNELL

    /** SSH over WebSocket: the payload is an HTTP Upgrade request answered with 101. */
    val isWebSocket: Boolean get() = this == SSH_WS || this == SSH_WS_SSL

    /** Initial payload of the mode: an HTTP Upgrade request for WebSocket, empty otherwise. WSS uses the SNI as Host. */
    val defaultPayload: String
        get() = if (!isWebSocket) "" else
            "GET / HTTP/1.1[crlf]Host: ${if (usesTls) "[sni]" else "[host]"}[crlf]Upgrade: websocket[crlf]" +
                "Connection: Upgrade[crlf]Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==[crlf]Sec-WebSocket-Version: 13[crlf][crlf]"

    companion object {
        fun fromId(id: String?): ConnectionMode? = entries.firstOrNull { it.id == id }

        fun fromStored(
            storedMode: String?,
            legacyMethod: String? = null,
            sslEnabled: Boolean? = null
        ): ConnectionMode {
            fromId(storedMode)?.let { return it }
            fromId(legacyMethod)?.takeIf { it.isProxy }?.let { return it }
            val method = legacyMethod?.lowercase().orEmpty()
            return when {
                method.contains("anytls") -> ANYTLS
                method.contains("v2ray") || method.contains("vless") || method.contains("vmess") -> V2RAY
                method.contains("shadowsocks") -> SHADOWSOCKS
                method.contains("trojan") -> TROJAN
                method.contains("wireguard") -> WIREGUARD
                method.contains("openvpn") -> OPENVPN
                method.contains("shadowtls") -> SHADOWTLS
                method.contains("juicity") -> JUICITY
                method.contains("snell") -> SNELL
                method.contains("tuic") -> TUIC
                method.contains("naive") -> NAIVE
                method.contains("slowdns") -> SSH_SLOWDNS
                method.contains("hcr") -> HCR
                method.contains("bhttp") -> BHTTP
                method.contains("udp") || method.contains("hysteria") -> UDP
                method.contains("payload") && method.contains("proxy") && (method.contains("ssl") || sslEnabled == true) -> SSH_PAYLOAD_PROXY_SSL
                method.contains("payload") && method.contains("proxy") -> SSH_PAYLOAD_PROXY
                method.contains("payload") && (method.contains("ssl") || sslEnabled == true) -> SSH_PAYLOAD_SSL
                method.contains("payload") -> SSH_PAYLOAD
                method.contains("proxy") -> SSH_PROXY
                method.contains("ssl") || sslEnabled == true -> SSL_SNI
                else -> SSH_DIRECT
            }
        }
    }
}
