package com.ghostnexora.vpn.util

/** HTTP method of the request that carries the bug host. */
enum class PayloadMethod { CONNECT, GET, POST, PUT, HEAD, OPTIONS, PATCH, DELETE, TRACE }

/**
 * Where the bug host goes relative to the tunnel request (`CONNECT [host_port]`):
 * - [NORMAL]: one request; the bug host only appears in the headers;
 * - [FRONT_QUERY] / [BACK_QUERY]: `bug@[host_port]` / `[host_port]@bug`;
 * - [FRONT_INJECT] / [BACK_INJECT]: a bug request before / after the tunnel request;
 * - [SPLIT]: like front inject, sent as two separate segments.
 */
enum class PayloadInjection { NORMAL, FRONT_QUERY, BACK_QUERY, FRONT_INJECT, BACK_INJECT, SPLIT }

/** Optional headers. Names are protocol tokens and are not translated. */
enum class PayloadHeader(val header: String) {
    HOST("Host"),
    X_ONLINE_HOST("X-Online-Host"),
    X_FORWARD_HOST("X-Forward-Host"),
    X_FORWARDED_FOR("X-Forwarded-For"),
    CONNECTION("Connection"),
    PROXY_CONNECTION("Proxy-Connection"),
    USER_AGENT("User-Agent"),
    REFERER("Referer"),
    UPGRADE("Upgrade")
}

data class PayloadSpec(
    val method: PayloadMethod = PayloadMethod.CONNECT,
    val injection: PayloadInjection = PayloadInjection.NORMAL,
    /** Host allowed by the operator; blank uses the server host. */
    val bugHost: String = "",
    val http11: Boolean = true,
    val headers: Set<PayloadHeader> = setOf(PayloadHeader.HOST, PayloadHeader.CONNECTION),
    val userAgent: String = DEFAULT_USER_AGENT
) {
    companion object {
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}

/**
 * Builds payloads in the app payload syntax ([crlf], [split], [host_port]...),
 * so the result can still be edited and is rendered by [PayloadEngine].
 */
object PayloadGenerator {
    private const val CRLF = "[crlf]"

    fun generate(spec: PayloadSpec): String {
        val bug = spec.bugHost.trim().ifBlank { "[host]" }
        val version = if (spec.http11) "HTTP/1.1" else "HTTP/1.0"
        val headers = headerLines(spec, bug)

        return when (spec.injection) {
            PayloadInjection.NORMAL -> request(
                if (spec.method == PayloadMethod.CONNECT) "CONNECT [host_port] $version"
                else "${spec.method.name} http://$bug/ $version",
                headers
            )
            PayloadInjection.FRONT_QUERY -> request("CONNECT $bug@[host_port] $version", headers)
            PayloadInjection.BACK_QUERY -> request("CONNECT [host_port]@$bug $version", headers)
            PayloadInjection.FRONT_INJECT -> bugRequest(spec, bug, version, headers) + tunnelRequest(version)
            PayloadInjection.BACK_INJECT -> tunnelRequest(version) + bugRequest(spec, bug, version, headers)
            PayloadInjection.SPLIT -> bugRequest(spec, bug, version, headers) + "[split]" + tunnelRequest(version)
        }
    }

    private fun bugRequest(spec: PayloadSpec, bug: String, version: String, headers: List<String>): String {
        val method = if (spec.method == PayloadMethod.CONNECT) PayloadMethod.GET else spec.method
        return request("${method.name} http://$bug/ $version", headers)
    }

    private fun tunnelRequest(version: String): String = request("CONNECT [host_port] $version", emptyList())

    private fun request(line: String, headers: List<String>): String =
        (listOf(line) + headers).joinToString(CRLF) + CRLF + CRLF

    private fun headerLines(spec: PayloadSpec, bug: String): List<String> {
        val upgrade = PayloadHeader.UPGRADE in spec.headers
        return PayloadHeader.entries.filter { it in spec.headers }.mapNotNull { header ->
            when (header) {
                PayloadHeader.HOST, PayloadHeader.X_ONLINE_HOST, PayloadHeader.X_FORWARD_HOST,
                PayloadHeader.X_FORWARDED_FOR -> "${header.header}: $bug"
                PayloadHeader.CONNECTION -> "Connection: " + if (upgrade) "Upgrade" else "Keep-Alive"
                PayloadHeader.PROXY_CONNECTION -> "Proxy-Connection: Keep-Alive"
                PayloadHeader.USER_AGENT -> spec.userAgent.trim().takeIf(String::isNotEmpty)?.let { "User-Agent: $it" }
                PayloadHeader.REFERER -> "Referer: http://$bug/"
                PayloadHeader.UPGRADE -> "Upgrade: websocket"
            }
        }
    }
}
