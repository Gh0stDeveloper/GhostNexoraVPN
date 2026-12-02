package com.ghostnexora.vpn.data.model

import org.json.JSONObject

/**
 * Codec for the option string stored in [VpnProfile.payload] for Xray-based
 * profiles (V2Ray, Trojan and Hysteria2).
 *
 * Two encodings are accepted:
 * - `key=value | key=value` (also `;` or new lines as separators);
 * - a flat JSON object, used automatically when a value contains a separator.
 *
 * Both the profile editor and [com.ghostnexora.vpn.tunnel.StableXrayConfigFactory]
 * use this codec, so an option written by the editor is always read back the
 * same way by the runtime.
 */
object XrayOptionCodec {
    private val separators = charArrayOf('|', ';', '\n', '\r')

    fun decode(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        if (raw.trimStart().startsWith("{")) {
            return runCatching {
                val json = JSONObject(raw)
                val result = LinkedHashMap<String, String>()
                json.keys().forEach { key -> result[key] = json.optString(key) }
                result
            }.getOrDefault(emptyMap())
        }
        val result = LinkedHashMap<String, String>()
        raw.split(*separators).forEach { token ->
            val parts = token.trim().split('=', limit = 2)
            val key = parts.getOrNull(0)?.trim().orEmpty()
            val value = parts.getOrNull(1)?.trim().orEmpty()
            if (key.isNotBlank()) result[key] = value
        }
        return result
    }

    fun encode(values: List<Pair<String, String>>): String {
        val present = values.filter { (key, value) -> key.isNotBlank() && value.isNotBlank() }
        if (present.isEmpty()) return ""
        if (present.any { (_, value) -> value.any { it in separators } }) {
            val json = JSONObject()
            present.forEach { (key, value) -> json.put(key, value) }
            return json.toString()
        }
        return present.joinToString(" | ") { (key, value) -> "$key=$value" }
    }
}

enum class XrayProtocol(val id: String, val label: String) {
    VLESS("vless", "VLESS"),
    VMESS("vmess", "VMess");

    companion object {
        fun fromId(value: String?): XrayProtocol? =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class XrayTransport(val id: String, val label: String) {
    TCP("tcp", "TCP"),
    WS("ws", "WebSocket"),
    GRPC("grpc", "gRPC"),
    XHTTP("xhttp", "XHTTP"),
    HTTP_UPGRADE("httpupgrade", "HTTPUpgrade"),
    KCP("kcp", "mKCP");

    /** Transports that carry an HTTP Host header and a request path. */
    val usesHostAndPath: Boolean get() = this == WS || this == XHTTP || this == HTTP_UPGRADE

    /** REALITY is only valid on these transports in Xray. */
    val supportsReality: Boolean get() = this == TCP || this == XHTTP || this == GRPC

    companion object {
        fun fromRaw(value: String?): XrayTransport = when (value?.trim()?.lowercase()) {
            "ws", "websocket" -> WS
            "grpc", "gun" -> GRPC
            "xhttp", "splithttp", "h2", "http" -> XHTTP
            "httpupgrade" -> HTTP_UPGRADE
            "kcp", "mkcp" -> KCP
            else -> TCP
        }
    }
}

enum class XraySecurity(val id: String, val label: String) {
    NONE("none", "Ninguna"),
    TLS("tls", "TLS"),
    REALITY("reality", "REALITY");

    companion object {
        fun fromId(value: String?): XraySecurity? =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) }
    }
}

object XrayChoices {
    const val FLOW_VISION = "xtls-rprx-vision"
    const val DEFAULT_FINGERPRINT = "chrome"

    val fingerprints = listOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized"
    )
    val vmessCiphers = listOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero")
    val xhttpModes = listOf("auto", "packet-up", "stream-up", "stream-one")
    val alpnPresets = listOf("", "h2,http/1.1", "h2", "http/1.1", "h3")
}

/**
 * Typed view of the Xray options of a V2Ray (VLESS/VMess) or Trojan profile.
 *
 * Unknown keys found in an imported profile are preserved in [extras] and
 * written back unchanged, so editing a profile never drops options that the
 * editor does not expose.
 */
data class XrayOptions(
    val protocol: XrayProtocol = XrayProtocol.VLESS,
    val transport: XrayTransport = XrayTransport.TCP,
    val security: XraySecurity = XraySecurity.TLS,
    val host: String = "",
    val path: String = "",
    val serviceName: String = "",
    val authority: String = "",
    val grpcMultiMode: Boolean = false,
    val xhttpMode: String = "auto",
    val tcpHttpHeader: Boolean = false,
    val flow: String = "",
    val encryption: String = "none",
    val vmessCipher: String = "auto",
    val fingerprint: String = XrayChoices.DEFAULT_FINGERPRINT,
    val alpn: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val spiderX: String = "",
    val pinnedCertSha256: String = "",
    val extras: Map<String, String> = emptyMap()
) {
    val usesVision: Boolean get() = flow.equals(XrayChoices.FLOW_VISION, ignoreCase = true)

    /** XTLS Vision requires VLESS over raw TCP protected by TLS or REALITY. */
    val visionAvailable: Boolean
        get() = protocol == XrayProtocol.VLESS &&
            transport == XrayTransport.TCP &&
            security != XraySecurity.NONE

    /**
     * Returns the first configuration problem, or null when the options can
     * produce a valid Xray outbound. [sni] is the profile SNI.
     */
    fun validationError(sni: String, trojan: Boolean = false): String? {
        if (trojan && security == XraySecurity.NONE) return "Trojan requiere TLS o REALITY"
        if (!trojan && protocol == XrayProtocol.VLESS && security == XraySecurity.NONE &&
            encryption.equals("none", true)
        ) {
            return "VLESS sin cifrado de protocolo requiere TLS o REALITY"
        }
        if (security == XraySecurity.REALITY) {
            if (!transport.supportsReality) return "REALITY solo funciona con TCP, XHTTP o gRPC"
            if (sni.isBlank()) return "REALITY requiere el SNI (serverName) del sitio de destino"
            if (publicKey.isBlank()) return "REALITY requiere la clave pública (pbk)"
            if (!publicKey.trim().matches(Regex("[A-Za-z0-9_\\-]{42,44}={0,1}"))) {
                return "La clave pública REALITY no tiene un formato válido"
            }
            if (shortId.isNotBlank() && !shortId.trim().matches(Regex("([0-9a-fA-F]{2}){1,8}"))) {
                return "El Short ID debe ser hexadecimal de longitud par (máximo 16)"
            }
        }
        if (flow.isNotBlank() && !visionAvailable) {
            return "XTLS Vision solo funciona con VLESS sobre TCP con TLS o REALITY"
        }
        if (transport == XrayTransport.GRPC && serviceName.isBlank() && path.isBlank()) {
            return "gRPC requiere el nombre del servicio"
        }
        return null
    }

    fun encode(trojan: Boolean = false): String {
        val values = mutableListOf<Pair<String, String>>()
        if (!trojan) values += "protocol" to protocol.id
        values += "net" to transport.id
        values += "security" to security.id
        when (transport) {
            XrayTransport.WS, XrayTransport.HTTP_UPGRADE -> {
                values += "host" to host.trim()
                values += "path" to normalizedPath()
            }
            XrayTransport.XHTTP -> {
                values += "host" to host.trim()
                values += "path" to normalizedPath()
                values += "mode" to xhttpMode.takeUnless { it == "auto" }.orEmpty()
            }
            XrayTransport.GRPC -> {
                values += "serviceName" to serviceName.trim().trimStart('/')
                values += "authority" to authority.trim()
                values += "mode" to if (grpcMultiMode) "multi" else ""
            }
            XrayTransport.TCP -> if (tcpHttpHeader) {
                values += "headerType" to "http"
                values += "host" to host.trim()
                values += "path" to normalizedPath()
            }
            XrayTransport.KCP -> Unit
        }
        if (!trojan) {
            when (protocol) {
                XrayProtocol.VLESS -> {
                    values += "encryption" to encryption.trim().ifBlank { "none" }
                    values += "flow" to if (visionAvailable) flow.trim() else ""
                }
                XrayProtocol.VMESS -> values += "cipher" to vmessCipher.trim().ifBlank { "auto" }
            }
        }
        if (security != XraySecurity.NONE) {
            values += "fp" to fingerprint.trim()
        }
        if (security == XraySecurity.TLS) {
            values += "alpn" to alpn.replace(" ", "")
            values += "pcs" to pinnedCertSha256.trim()
        }
        if (security == XraySecurity.REALITY) {
            values += "pbk" to publicKey.trim()
            values += "sid" to shortId.trim()
            values += "spx" to spiderX.trim()
        }
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    private fun normalizedPath(): String {
        val value = path.trim()
        return when {
            value.isBlank() -> "/"
            value.startsWith("/") -> value
            else -> "/$value"
        }
    }

    companion object {
        private val knownKeys = setOf(
            "protocol", "net", "network", "type", "security", "host", "path", "serviceName",
            "authority", "mode", "headerType", "flow", "encryption", "cipher", "fp", "fingerprint",
            "alpn", "pbk", "publicKey", "sid", "shortId", "spx", "spiderX", "pcs", "sni"
        )

        fun parse(
            payload: String,
            tags: List<String> = emptyList(),
            sslEnabled: Boolean = true
        ): XrayOptions {
            val options = XrayOptionCodec.decode(payload)
            val protocol = XrayProtocol.fromId(options["protocol"])
                ?: if (tags.any { it.equals("vmess", true) }) XrayProtocol.VMESS else XrayProtocol.VLESS
            val transport = XrayTransport.fromRaw(options["net"] ?: options["network"] ?: options["type"])
            val security = when (XraySecurity.fromId(options["security"])) {
                XraySecurity.REALITY -> XraySecurity.REALITY
                XraySecurity.TLS -> XraySecurity.TLS
                else -> if (sslEnabled) XraySecurity.TLS else XraySecurity.NONE
            }
            val mode = options["mode"].orEmpty()
            val extras = options.filterKeys { it !in knownKeys }
                .filterValues(String::isNotBlank)
            return XrayOptions(
                protocol = protocol,
                transport = transport,
                security = security,
                host = options["host"].orEmpty(),
                path = options["path"].orEmpty(),
                serviceName = options["serviceName"].orEmpty()
                    .ifBlank { if (transport == XrayTransport.GRPC) options["path"].orEmpty().trimStart('/') else "" },
                authority = options["authority"].orEmpty(),
                grpcMultiMode = transport == XrayTransport.GRPC && mode.equals("multi", true),
                xhttpMode = if (transport == XrayTransport.XHTTP) mode.ifBlank { "auto" } else "auto",
                tcpHttpHeader = options["headerType"].equals("http", true),
                flow = options["flow"].orEmpty(),
                encryption = options["encryption"].orEmpty().ifBlank { "none" },
                vmessCipher = options["cipher"].orEmpty().ifBlank { "auto" },
                fingerprint = (options["fp"] ?: options["fingerprint"]).orEmpty()
                    .ifBlank { XrayChoices.DEFAULT_FINGERPRINT },
                alpn = options["alpn"].orEmpty(),
                publicKey = (options["pbk"] ?: options["publicKey"]).orEmpty(),
                shortId = (options["sid"] ?: options["shortId"]).orEmpty(),
                spiderX = (options["spx"] ?: options["spiderX"]).orEmpty(),
                pinnedCertSha256 = options["pcs"].orEmpty(),
                extras = extras
            )
        }
    }
}

/** Typed view of the Hysteria2 options of a UDP profile. */
data class Hysteria2Options(
    val obfsEnabled: Boolean = false,
    val obfsPassword: String = "",
    val upMbps: String = "",
    val downMbps: String = "",
    val hopPorts: String = "",
    val hopInterval: String = "",
    val fingerprint: String = "",
    val alpn: String = "",
    val pinnedCertSha256: String = "",
    val extras: Map<String, String> = emptyMap()
) {
    fun validationError(): String? {
        if (obfsEnabled && obfsPassword.isBlank()) return "La ofuscación Salamander requiere contraseña"
        val bandwidth = Regex("""\d+(?:\.\d+)?\s*(?:[kmgt]?bps)?""", RegexOption.IGNORE_CASE)
        if (upMbps.isNotBlank() && !bandwidth.matches(upMbps.trim())) return "La subida debe ser un número en Mbps"
        if (downMbps.isNotBlank() && !bandwidth.matches(downMbps.trim())) return "La bajada debe ser un número en Mbps"
        if (hopPorts.isNotBlank()) {
            val normalized = hopPorts.replace(" ", "")
            val valid = Regex("""\d+(?:-\d+)?(?:,\d+(?:-\d+)?)*""").matches(normalized) &&
                normalized.split(',').all { part ->
                    val from = part.substringBefore('-').toIntOrNull() ?: return@all false
                    val to = part.substringAfter('-', part).toIntOrNull() ?: return@all false
                    from in 1..65535 && to in 1..65535 && from <= to
                }
            if (!valid) return "Lista de puertos inválida (ejemplo: 20000-30000,443)"
        }
        if (hopInterval.isNotBlank()) {
            val parts = hopInterval.trim().lowercase().removeSuffix("s").split('-').map { it.trim().toIntOrNull() }
            if (parts.size > 2 || parts.any { it == null || it < 5 }) {
                return "El intervalo de salto debe ser de al menos 5 segundos (ejemplo: 30 o 20-40)"
            }
        }
        return null
    }

    fun encode(): String {
        val values = mutableListOf<Pair<String, String>>()
        if (obfsEnabled) {
            values += "obfs" to "salamander"
            values += "obfs-password" to obfsPassword.trim()
        }
        values += "upmbps" to upMbps.trim()
        values += "downmbps" to downMbps.trim()
        values += "ports" to hopPorts.replace(" ", "")
        values += "hopInterval" to hopInterval.trim()
        values += "fp" to fingerprint.trim()
        values += "alpn" to alpn.replace(" ", "")
        values += "pcs" to pinnedCertSha256.trim()
        extras.forEach { (key, value) -> values += key to value }
        return XrayOptionCodec.encode(values)
    }

    companion object {
        private val knownKeys = setOf(
            "obfs", "obfs-password", "obfsPassword", "upmbps", "downmbps", "ports",
            "hopInterval", "fp", "fingerprint", "alpn", "pcs", "sni", "security", "net"
        )

        fun parse(payload: String): Hysteria2Options {
            val options = XrayOptionCodec.decode(payload)
            val obfsPassword = (options["obfs-password"] ?: options["obfsPassword"]).orEmpty()
            return Hysteria2Options(
                obfsEnabled = options["obfs"].orEmpty().isNotBlank() || obfsPassword.isNotBlank(),
                obfsPassword = obfsPassword,
                upMbps = options["upmbps"].orEmpty().lowercase().removeSuffix("mbps").trim(),
                downMbps = options["downmbps"].orEmpty().lowercase().removeSuffix("mbps").trim(),
                hopPorts = options["ports"].orEmpty(),
                hopInterval = options["hopInterval"].orEmpty(),
                fingerprint = (options["fp"] ?: options["fingerprint"]).orEmpty(),
                alpn = options["alpn"].orEmpty(),
                pinnedCertSha256 = options["pcs"].orEmpty(),
                extras = options.filterKeys { it !in knownKeys }.filterValues(String::isNotBlank)
            )
        }
    }
}
