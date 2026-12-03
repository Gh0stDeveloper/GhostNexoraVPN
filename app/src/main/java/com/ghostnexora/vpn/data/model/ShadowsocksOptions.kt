package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R

/**
 * SIP003-style transport plugin layered on top of a Shadowsocks outbound.
 *
 * Xray-core does not load external SIP003 plugin binaries, but it applies the
 * outbound [streamSettings] under any protocol, Shadowsocks included. That lets
 * the two most common plugins be reproduced natively, with no extra binary:
 *
 * - [V2RAY]: `v2ray-plugin` — Shadowsocks carried inside a WebSocket stream,
 *   optionally wrapped in TLS. Equivalent to `plugin=v2ray-plugin` with
 *   `mode=websocket` (and `tls` when protected).
 * - [OBFS_HTTP]: `simple-obfs` in HTTP mode — a fake HTTP/1.1 request header is
 *   prepended to the TCP stream. Equivalent to `plugin=obfs-local;obfs=http`.
 *
 * `cloak` and other full protocols are intentionally absent: they are separate
 * wire protocols that Xray-core cannot speak.
 */
enum class ShadowsocksPlugin(val id: String, val label: String) {
    NONE("", "Ninguno"),
    V2RAY("v2ray", "v2ray-plugin (WebSocket)"),
    OBFS_HTTP("obfs-http", "simple-obfs (HTTP)");

    val carriesHostAndPath: Boolean get() = this == V2RAY
    val supportsTls: Boolean get() = this == V2RAY

    companion object {
        fun fromId(value: String?): ShadowsocksPlugin {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return when {
                normalized.isBlank() -> NONE
                normalized.startsWith("v2ray") || normalized == "ws" || normalized == "websocket" -> V2RAY
                normalized.startsWith("obfs") || normalized == "http" -> OBFS_HTTP
                else -> NONE
            }
        }
    }
}

/**
 * Typed view of a Shadowsocks profile stored in [VpnProfile.payload].
 *
 * Backward compatible: a payload that is only a cipher id (the historical
 * format) decodes to a plugin-less profile, and [encode] writes that same bare
 * id back when no plugin is configured, so old profiles are never rewritten.
 */
data class ShadowsocksOptions(
    val cipher: ShadowsocksCipher = ShadowsocksCipher.AES_256_GCM,
    val plugin: ShadowsocksPlugin = ShadowsocksPlugin.NONE,
    val tls: Boolean = false,
    val host: String = "",
    val path: String = "/"
) {
    /** TLS only applies to the WebSocket plugin. */
    val tlsActive: Boolean get() = plugin.supportsTls && tls

    @StringRes
    fun validationError(password: String): Int? {
        if (!cipher.accepts(password)) return R.string.editor_err_shadowsocks
        return null
    }

    fun encode(): String {
        if (plugin == ShadowsocksPlugin.NONE) return cipher.id
        val values = mutableListOf("method" to cipher.id, "plugin" to plugin.id)
        if (plugin.carriesHostAndPath) {
            values += "host" to host.trim()
            values += "path" to normalizedPath()
        }
        if (plugin.supportsTls && tls) values += "tls" to "1"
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
        fun parse(raw: String): ShadowsocksOptions {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ShadowsocksOptions()
            // Historical format: the payload is only the cipher id.
            if (!trimmed.contains('=') && !trimmed.startsWith("{")) {
                ShadowsocksCipher.fromId(trimmed)?.let { return ShadowsocksOptions(cipher = it) }
            }
            val map = XrayOptionCodec.decode(raw)
            val cipher = ShadowsocksCipher.fromId(map["method"] ?: map["cipher"] ?: "")
                ?: ShadowsocksCipher.AES_256_GCM
            val plugin = ShadowsocksPlugin.fromId(map["plugin"])
            val tls = map["tls"].orEmpty().let { it == "1" || it.equals("true", true) || it.equals("tls", true) }
            return ShadowsocksOptions(
                cipher = cipher,
                plugin = plugin,
                tls = plugin.supportsTls && tls,
                host = map["host"].orEmpty(),
                path = map["path"].orEmpty().ifBlank { "/" }
            )
        }
    }
}
