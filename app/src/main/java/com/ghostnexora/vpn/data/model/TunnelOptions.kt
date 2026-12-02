package com.ghostnexora.vpn.data.model

import androidx.annotation.StringRes
import com.ghostnexora.vpn.R
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** DNS transport used by the SlowDNS/DNSTT client. */
enum class DnsTransport(val id: String, val label: String) {
    UDP("udp", "UDP"),
    DOT("dot", "DoT"),
    DOH("doh", "DoH");

    companion object {
        fun fromId(value: String?): DnsTransport =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: UDP
    }
}

/**
 * SlowDNS over SSH. The nameserver (NS domain) is stored in [VpnProfile.host];
 * these options are stored in [VpnProfile.payload] with [XrayOptionCodec].
 */
data class SlowDnsOptions(
    val publicKey: String = "",
    val resolver: String = DEFAULT_RESOLVER,
    val transport: DnsTransport = DnsTransport.UDP
) {
    fun encode(): String = XrayOptionCodec.encode(
        listOf(
            "pubkey" to publicKey.trim().lowercase(),
            "resolver" to resolver.trim(),
            "transport" to transport.id
        )
    )

    /** Resolver with the default port of its transport when none was written. */
    val normalizedResolver: String
        get() {
            val value = resolver.trim()
            if (transport == DnsTransport.DOH) return value
            if (value.isEmpty()) return value
            val defaultPort = if (transport == DnsTransport.DOT) 853 else 53
            return when {
                value.startsWith("[") && value.contains("]:") -> value
                value.startsWith("[") -> "$value:$defaultPort"
                value.count { it == ':' } > 1 -> "[$value]:$defaultPort"
                value.contains(':') -> value
                else -> "$value:$defaultPort"
            }
        }

    @StringRes
    fun validationError(nameserver: String): Int? = when {
        !nameserver.trim().trimEnd('.').matches(DOMAIN) -> R.string.slowdns_err_nameserver
        !publicKey.trim().matches(HEX_KEY) || publicKey.all { it == '0' } -> R.string.slowdns_err_pubkey
        transport == DnsTransport.DOH && !resolver.trim().startsWith("https://") -> R.string.slowdns_err_doh
        transport != DnsTransport.DOH && !validResolver(normalizedResolver) -> R.string.slowdns_err_resolver
        else -> null
    }

    companion object {
        const val DEFAULT_RESOLVER = "8.8.8.8:53"
        private val DOMAIN =
            Regex("(?=.{1,100}$)[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+")
        private val HEX_KEY = Regex("[0-9a-fA-F]{64}")

        fun parse(payload: String): SlowDnsOptions {
            val options = XrayOptionCodec.decode(payload)
            return SlowDnsOptions(
                publicKey = options["pubkey"] ?: options["publicKey"] ?: "",
                resolver = options["resolver"]?.takeIf(String::isNotBlank) ?: DEFAULT_RESOLVER,
                transport = DnsTransport.fromId(options["transport"])
            )
        }

        private fun validResolver(address: String): Boolean = runCatching {
            URI("dns://$address").let {
                it.host != null && it.port in 1..65535 && it.rawUserInfo == null &&
                    it.rawPath.isNullOrEmpty() && it.rawQuery == null && it.rawFragment == null
            }
        }.getOrDefault(false)
    }
}

/**
 * WireGuard peer settings. The endpoint is [VpnProfile.host]/[VpnProfile.port],
 * the interface private key is [VpnProfile.password] and the rest is stored in
 * [VpnProfile.payload] with [XrayOptionCodec].
 */
data class WireGuardOptions(
    val peerPublicKey: String = "",
    val presharedKey: String = "",
    val address: String = "10.0.0.2/32",
    val mtu: String = "1420",
    val keepAlive: String = "",
    val reserved: String = "",
    val allowedIps: String = "0.0.0.0/0, ::/0",
    val dns: String = ""
) {
    fun encode(): String = XrayOptionCodec.encode(
        listOf(
            "publicKey" to peerPublicKey.trim(),
            "presharedKey" to presharedKey.trim(),
            "address" to normalizeList(address),
            "mtu" to mtu.trim(),
            "keepAlive" to keepAlive.trim(),
            "reserved" to normalizeList(reserved),
            "allowedIPs" to normalizeList(allowedIps),
            "dns" to normalizeList(dns)
        )
    )

    val addresses: List<String> get() = splitList(address)
    val allowedIpList: List<String> get() = splitList(allowedIps).ifEmpty { listOf("0.0.0.0/0", "::/0") }

    /** `reserved` as three bytes, accepting `1,2,3` or a base64 client id. */
    val reservedBytes: List<Int>?
        get() {
            val value = reserved.trim()
            if (value.isEmpty()) return null
            val numbers = splitList(value).mapNotNull(String::toIntOrNull)
            if (numbers.size == 3 && numbers.all { it in 0..255 }) return numbers
            return runCatching { Base64.getDecoder().decode(value) }.getOrNull()
                ?.takeIf { it.size == 3 }
                ?.map { it.toInt() and 0xFF }
        }

    @StringRes
    fun validationError(privateKey: String): Int? = when {
        !isKey(privateKey) -> R.string.wireguard_err_private_key
        !isKey(peerPublicKey) -> R.string.wireguard_err_public_key
        presharedKey.isNotBlank() && !isKey(presharedKey) -> R.string.wireguard_err_preshared
        addresses.isEmpty() || addresses.any { !it.matches(CIDR) } -> R.string.wireguard_err_address
        mtu.isNotBlank() && (mtu.trim().toIntOrNull() ?: 0) !in 1280..1500 -> R.string.wireguard_err_mtu
        keepAlive.isNotBlank() && (keepAlive.trim().toIntOrNull() ?: -1) !in 0..65535 -> R.string.wireguard_err_keepalive
        reserved.isNotBlank() && reservedBytes == null -> R.string.wireguard_err_reserved
        else -> null
    }

    companion object {
        private val CIDR = Regex("""[0-9a-fA-F:.]+(/\d{1,3})?""")

        fun isKey(value: String): Boolean = runCatching {
            Base64.getDecoder().decode(value.trim()).size == 32
        }.getOrDefault(false)

        fun parse(payload: String): WireGuardOptions {
            val options = XrayOptionCodec.decode(payload)
            val defaults = WireGuardOptions()
            return WireGuardOptions(
                peerPublicKey = options["publicKey"].orEmpty(),
                presharedKey = options["presharedKey"].orEmpty(),
                address = options["address"] ?: defaults.address,
                mtu = options["mtu"] ?: defaults.mtu,
                keepAlive = options["keepAlive"].orEmpty(),
                reserved = options["reserved"].orEmpty(),
                allowedIps = options["allowedIPs"] ?: defaults.allowedIps,
                dns = options["dns"].orEmpty()
            )
        }

        private fun splitList(value: String): List<String> =
            value.split(',', ' ', '\n').map(String::trim).filter(String::isNotEmpty)

        private fun normalizeList(value: String): String = splitList(value).joinToString(",")
    }
}

/** Result of parsing a WireGuard `.conf` file or a `wireguard://` link. */
data class WireGuardImport(
    val name: String,
    val host: String,
    val port: Int,
    val privateKey: String,
    val options: WireGuardOptions
) {
    fun toProfile(): VpnProfile = VpnProfile(
        name = name.ifBlank { host },
        host = host,
        port = port,
        password = privateKey,
        method = ConnectionMode.WIREGUARD.family,
        connectionMode = ConnectionMode.WIREGUARD.id,
        payload = options.encode()
    )

    companion object {
        /** Parses the standard WireGuard configuration format. */
        fun parseConf(text: String, name: String = ""): WireGuardImport? {
            if (!text.contains("[Interface]", ignoreCase = true) || !text.contains("[Peer]", ignoreCase = true)) return null
            val iface = LinkedHashMap<String, String>()
            val peer = LinkedHashMap<String, String>()
            var section: MutableMap<String, String>? = null
            var peers = 0
            text.lineSequence().map { it.substringBefore('#').trim() }.filter(String::isNotEmpty).forEach { line ->
                when {
                    line.equals("[Interface]", ignoreCase = true) -> section = iface
                    line.equals("[Peer]", ignoreCase = true) -> {
                        peers += 1
                        // Only the first peer is used.
                        section = if (peers == 1) peer else null
                    }
                    line.contains('=') -> {
                        val key = line.substringBefore('=').trim().lowercase()
                        val value = line.substringAfter('=').trim()
                        section?.merge(key, value) { old, new -> "$old,$new" }
                    }
                }
            }
            val endpoint = peer["endpoint"] ?: return null
            val (host, port) = splitEndpoint(endpoint) ?: return null
            return WireGuardImport(
                name = name,
                host = host,
                port = port,
                privateKey = iface["privatekey"].orEmpty(),
                options = WireGuardOptions(
                    peerPublicKey = peer["publickey"].orEmpty(),
                    presharedKey = peer["presharedkey"].orEmpty(),
                    address = iface["address"].orEmpty(),
                    mtu = iface["mtu"] ?: "1420",
                    keepAlive = peer["persistentkeepalive"].orEmpty(),
                    allowedIps = peer["allowedips"] ?: "0.0.0.0/0, ::/0",
                    dns = iface["dns"].orEmpty()
                )
            )
        }

        /**
         * Parses `wireguard://<private key>@host:port?publickey=..&address=..#name`
         * (also `wg://`), the format used by Xray-based clients.
         */
        fun parseLink(link: String): WireGuardImport? {
            val trimmed = link.trim()
            val scheme = trimmed.substringBefore("://").lowercase()
            if (scheme != "wireguard" && scheme != "wg") return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val host = uri.host?.removePrefix("[")?.removeSuffix("]") ?: return null
            val port = uri.port.takeIf { it in 1..65535 } ?: return null
            val privateKey = decode(uri.rawUserInfo.orEmpty())
            val query = uri.rawQuery.orEmpty().split('&').filter { it.contains('=') }.associate {
                it.substringBefore('=').lowercase() to decode(it.substringAfter('='))
            }
            return WireGuardImport(
                name = decode(uri.rawFragment.orEmpty()),
                host = host,
                port = port,
                privateKey = privateKey,
                options = WireGuardOptions(
                    peerPublicKey = query["publickey"] ?: query["peer"] ?: "",
                    presharedKey = query["presharedkey"] ?: query["psk"] ?: "",
                    address = query["address"] ?: query["ip"] ?: "10.0.0.2/32",
                    mtu = query["mtu"] ?: "1420",
                    keepAlive = query["keepalive"].orEmpty(),
                    reserved = query["reserved"].orEmpty(),
                    allowedIps = query["allowedips"] ?: "0.0.0.0/0, ::/0"
                )
            )
        }

        private fun splitEndpoint(value: String): Pair<String, Int>? {
            val trimmed = value.trim()
            val colon = trimmed.lastIndexOf(':')
            if (colon <= 0) return null
            val host = trimmed.substring(0, colon).removePrefix("[").removeSuffix("]")
            val port = trimmed.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return host to port
        }

        private fun decode(value: String): String =
            runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
    }
}

/** `host:port` or a bare port of the BadVPN UDP Gateway on the SSH server. */
object UdpgwAddress {
    private val HOST = Regex("""[A-Za-z0-9.\-]+|\[[0-9A-Fa-f:]+]""")

    fun isValid(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty()) return true
        val colon = value.lastIndexOf(':')
        val host = if (colon >= 0) value.substring(0, colon) else "127.0.0.1"
        val port = (if (colon >= 0) value.substring(colon + 1) else value).toIntOrNull()
        return port != null && port in 1..65535 && host.matches(HOST)
    }
}
