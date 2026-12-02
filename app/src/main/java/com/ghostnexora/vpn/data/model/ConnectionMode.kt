package com.ghostnexora.vpn.data.model

/**
 * Modos de conexión disponibles para un perfil.
 *
 * Todos los modos se resuelven a un túnel TUN real. Los modos SSH usan una
 * sesión SSH como transporte y un bridge SOCKS local; V2Ray, Trojan y
 * Hysteria2 usan Xray Core como motor de datos.
 */
enum class ConnectionMode(
    val id: String,
    val label: String,
    val family: String,
    val description: String,
    val usesTls: Boolean = false,
    val requiresSni: Boolean = false,
    val requiresProxy: Boolean = false,
    val requiresPayload: Boolean = false,
    val requiredFields: List<String> = emptyList(),
    val supported: Boolean = true
) {
    SSH_DIRECT(
        id = "ssh_direct",
        label = "Conexión directa",
        family = "ssh",
        description = "Túnel SSH directo con transporte cifrado y tráfico Android enrutado por TUN.",
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña")
    ),
    SSL_SNI(
        id = "ssl_sni",
        label = "SSH + SSL",
        family = "ssh",
        description = "SSH encapsulado en TLS con política SNI estricta o flexible.",
        usesTls = true,
        requiresSni = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "SNI")
    ),
    SSH_PAYLOAD(
        id = "ssh_payload",
        label = "SSH + Payload",
        family = "ssh",
        description = "Inyección de payload HTTP antes del handshake SSH.",
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "Payload")
    ),
    SSH_PAYLOAD_SSL(
        id = "ssh_payload_ssl",
        label = "SSH + SSL + Payload",
        family = "ssh",
        description = "TLS con SNI estricto o compatible, payload HTTP y sesión SSH cifrada.",
        usesTls = true,
        requiresSni = true,
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "SNI", "Payload")
    ),
    SSH_PROXY(
        id = "ssh_proxy",
        label = "SSH + Proxy",
        family = "ssh",
        description = "SSH a través de proxy HTTP CONNECT o SOCKS5.",
        requiresProxy = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "Proxy Host", "Proxy Puerto", "Tipo de proxy")
    ),
    SSH_PAYLOAD_PROXY(
        id = "ssh_payload_proxy",
        label = "SSH + Payload + Proxy:Port",
        family = "ssh",
        description = "Payload personalizado enviado a través del proxy antes de levantar SSH.",
        requiresProxy = true,
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "Payload", "Proxy Host", "Proxy Puerto", "Tipo de proxy")
    ),
    SSH_PAYLOAD_PROXY_SSL(
        id = "ssh_payload_proxy_ssl",
        label = "SSH + Payload + Proxy:Port + SSL",
        family = "ssh",
        description = "Proxy, payload, TLS con política SNI seleccionable y SSH en una única cadena.",
        usesTls = true,
        requiresSni = true,
        requiresProxy = true,
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "SNI", "Payload", "Proxy Host", "Proxy Puerto")
    ),
    SSH_WS(
        id = "ssh_ws",
        label = "SSH + WebSocket",
        family = "ssh",
        description = "SSH sobre WebSocket (HTTP Upgrade). Compatible con CDN y proxies inversos que aceptan WebSocket.",
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "Payload WebSocket")
    ),
    SSH_WS_SSL(
        id = "ssh_ws_ssl",
        label = "SSH + WebSocket + SSL",
        family = "ssh",
        description = "SSH sobre WebSocket seguro (WSS) con SNI. Recomendado para CDN como Cloudflare en el puerto 443.",
        usesTls = true,
        requiresSni = true,
        requiresPayload = true,
        requiredFields = listOf("Host/IP", "Puerto", "Usuario", "Contraseña", "SNI", "Payload WebSocket")
    ),
    SSH_SLOWDNS(
        id = "ssh_slowdns",
        label = "SlowDNS (SSH)",
        family = "ssh",
        description = "SSH transportado dentro de consultas DNS mediante un servidor SlowDNS/DNSTT. Funciona en redes que solo permiten DNS.",
        requiredFields = listOf("Nameserver", "Clave pública", "Resolver DNS", "Usuario", "Contraseña")
    ),
    UDP(
        id = "udp",
        label = "Hysteria2 / UDP",
        family = "udp",
        description = "Túnel UDP dedicado mediante Hysteria2 sobre QUIC/TLS. No representa UDP genérico sobre SSH.",
        usesTls = true,
        requiresSni = true,
        requiredFields = listOf("Host/IP", "Puerto", "Contraseña/Auth", "SNI")
    ),
    V2RAY(
        id = "v2ray",
        label = "V2Ray / Xray",
        family = "v2ray",
        description = "Motor Xray compatible con perfiles VLESS y VMess y transportes modernos.",
        requiredFields = listOf("Host/IP", "Puerto", "UUID / User ID")
    ),
    SHADOWSOCKS(
        id = "shadowsocks",
        label = "Shadowsocks",
        family = "shadowsocks",
        description = "Shadowsocks con Xray para TCP y UDP.",
        requiredFields = listOf("Host/IP", "Puerto", "Cifrado", "Contraseña")
    ),
    HTTPS_PROXY(
        id = "https_proxy",
        label = "Proxy HTTPS",
        family = "https_proxy",
        description = "Proxy HTTP CONNECT protegido por TLS. Solo TCP.",
        usesTls = true,
        requiredFields = listOf("Host/IP", "Puerto")
    ),
    SOCKS5_TLS(
        id = "socks5_tls",
        label = "SOCKS5 + TLS",
        family = "socks5_tls",
        description = "Proxy SOCKS5 accesible mediante TLS. Solo TCP.",
        usesTls = true,
        requiredFields = listOf("Host/IP", "Puerto")
    ),
    DNSTT(
        id = "dnstt",
        label = "DNSTT + Xray",
        family = "dnstt",
        description = "Túnel DNS autenticado con un servidor DNSTT y un backend TCP.",
        requiredFields = listOf("Dominio", "Resolver", "Clave pública", "Backend TCP")
    ),
    TROJAN(
        id = "trojan",
        label = "Trojan",
        family = "trojan",
        description = "Trojan cifrado con TLS y validación SNI.",
        usesTls = true,
        requiresSni = true,
        requiredFields = listOf("Host/IP", "Puerto", "Password", "SNI")
    ),
    WIREGUARD(
        id = "wireguard",
        label = "WireGuard",
        family = "wireguard",
        description = "WireGuard con Xray: túnel UDP ligero con claves Curve25519. Admite archivos .conf y enlaces wireguard://.",
        requiredFields = listOf("Endpoint", "Puerto", "Clave privada", "Clave pública del peer", "Dirección")
    ),
    OPENVPN(
        id = "openvpn",
        label = "OpenVPN",
        family = "openvpn",
        description = "Cliente propio compatible con servidores OpenVPN 2.4+: UDP o TCP, tls-auth, tls-crypt, certificados y usuario/contraseña.",
        requiredFields = listOf("Perfil .ovpn")
    );

    val isTlsProxy: Boolean get() = this == HTTPS_PROXY || this == SOCKS5_TLS

    val isSsh: Boolean get() = family == "ssh"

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
            fromId(legacyMethod)?.takeIf { it.isTlsProxy }?.let { return it }
            val method = legacyMethod?.lowercase().orEmpty()
            return when {
                method.contains("v2ray") || method.contains("vless") || method.contains("vmess") -> V2RAY
                method.contains("shadowsocks") -> SHADOWSOCKS
                method.contains("trojan") -> TROJAN
                method.contains("wireguard") -> WIREGUARD
                method.contains("openvpn") -> OPENVPN
                method.contains("slowdns") -> SSH_SLOWDNS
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
