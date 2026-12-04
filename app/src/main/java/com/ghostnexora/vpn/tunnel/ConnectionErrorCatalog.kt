package com.ghostnexora.vpn.tunnel

import com.ghostnexora.vpn.util.AppText
import com.ghostnexora.vpn.R

import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.VpnProfile

/** Stable user-facing error with a searchable code and remediation. */
data class VpnFailure(
    val code: String,
    val stage: String,
    val title: String,
    val detail: String,
    val solution: String
) {
    fun userMessage(): String = "$title · $solution [$code]"
    fun logMessage(): String = AppText.get(R.string.err_log_format, code, stage, title, detail, solution)
}

object ConnectionErrorCatalog {
    /**
     * Past-state expiry phrases (English and Spanish) that a server prints in
     * its banner, MOTD or auth rejection when the account or config is no
     * longer valid. Kept to past-tense forms so a valid account's banner that
     * merely shows its future expiry date ("expires on …") is not matched.
     */
    private val EXPIRY_MARKERS = listOf(
        "expired", "has expired", "account expired", "subscription expired",
        "expirada", "expirado", "expiró", "ha expirado", "cuenta expirada",
        "vencida", "vencido", "venció", "ha vencido",
        "caducada", "caducado", "caducó", "ha caducado"
    )

    fun classify(error: Throwable, profile: VpnProfile): VpnFailure {
        val raw = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.takeIf(String::isNotBlank) }
            .joinToString(" · ")
            .take(360)
        val lower = raw.lowercase()

        return when {
            lower.contains("no hay una red") || lower.contains("network is unreachable") -> failure(
                "NET-001", "NETWORK", AppText.get(R.string.err_net001_title), raw,
                AppText.get(R.string.err_net001_fix)
            )
            // Account/config expiry reported by the server (banner, MOTD or auth
            // rejection). Checked before the auth/connection branches so it is
            // never mistaken for a wrong password or a network failure.
            EXPIRY_MARKERS.any { lower.contains(it) } -> failure(
                "EXPIRED-ACCOUNT", "ACCOUNT", AppText.get(R.string.err_expired_title), raw,
                AppText.get(R.string.err_expired_fix)
            )
            lower.contains("vpn-loop-001") || lower.contains("protect(socket)") -> failure(
                "VPN-LOOP-001", "NETWORK",
                AppText.get(R.string.err_loop_title),
                raw,
                AppText.get(R.string.err_loop_fix)
            )
            lower.contains("unknownhost") || lower.contains("unable to resolve") || lower.contains("name or service") -> failure(
                "DNS-001", "DNS", AppText.get(R.string.err_dns_title), raw,
                AppText.get(R.string.err_dns_fix)
            )
            profile.selectedMode.isSsh && (
                lower.contains("route-data-204") ||
                    lower.contains("ruta de datos activa") ||
                lower.contains("ruta xray") ||
                    lower.contains("health-check") ||
                    lower.contains("xray socks outbound")
                ) -> failure(
                "SSH-ROUTE-204", "SSH",
                AppText.get(R.string.err_ssh_route_title, profile.connectionModeLabel),
                raw,
                AppText.get(R.string.err_ssh_route_fix, profile.connectionModeLabel)
            )
            lower.contains("tcp-all-failed") || lower.contains("no fue posible conectar con ninguna ip") -> failure(
                "TCP-003", "TCP", AppText.get(R.string.err_tcp003_title), raw,
                if (
                    profile.selectedMode.isSsh &&
                    profile.selectedMode.usesTls &&
                    !profile.selectedTlsVerificationMode.verifiesHostname
                ) {
                    AppText.get(R.string.err_tcp003_fix_compat)
                } else {
                    AppText.get(R.string.err_tcp003_fix)
                }
            )
            lower.contains("connection refused") || lower.contains("econnrefused") -> failure(
                "TCP-002", "TCP", AppText.get(R.string.err_tcp002_title), raw,
                if (
                    profile.selectedMode.isSsh &&
                    profile.selectedMode.usesTls &&
                    !profile.selectedTlsVerificationMode.verifiesHostname
                ) {
                    AppText.get(R.string.err_tcp002_fix_compat)
                } else {
                    AppText.get(R.string.err_tcp002_fix)
                }
            )
            lower.contains("timeout") || lower.contains("timed out") || lower.contains("deadline exceeded") -> failure(
                "NET-003", "NETWORK", AppText.get(R.string.err_timeout_title), raw,
                AppText.get(R.string.err_timeout_fix)
            )
            lower.contains("407") || lower.contains("proxy authentication") -> failure(
                "PROXY-407", "PROXY", AppText.get(R.string.err_proxy407_title), raw,
                AppText.get(R.string.err_proxy407_fix)
            )
            lower.contains("proxy") && (lower.contains("refused") || lower.contains("failed")) -> failure(
                "PROXY-002", "PROXY", AppText.get(R.string.err_proxy_title), raw,
                AppText.get(R.string.err_proxy_fix)
            )
            lower.contains("certificate") || lower.contains("certificado") ||
                lower.contains("trust anchor") || lower.contains("hostname") || lower.contains("sni") -> failure(
                "TLS-004", "TLS", AppText.get(R.string.err_tls_title), raw,
                if (
                    profile.selectedMode.isSsh &&
                    profile.selectedMode.usesTls &&
                    !profile.selectedTlsVerificationMode.verifiesHostname
                ) {
                    AppText.get(R.string.err_tls_fix_compat)
                } else {
                    AppText.get(R.string.err_tls_fix)
                }
            )
            profile.selectedMode.isSsh && profile.selectedMode.usesTls && (
                lower.contains("connection is closed by foreign host") ||
                    lower.contains("closed by foreign host") ||
                    lower.contains("foreign host closed")
                ) -> failure(
                "SSH-TLS-502", "SSH",
                AppText.get(R.string.err_ssh_tls_title),
                raw,
                AppText.get(R.string.err_ssh_tls_fix)
            )
            lower.contains("auth fail") || lower.contains("authentication") || lower.contains("autenticación") -> failure(
                if (profile.selectedMode.isSsh) "SSH-401" else "AUTH-401",
                if (profile.selectedMode.isSsh) "SSH" else "AUTH",
                AppText.get(R.string.err_auth_title), raw,
                if (profile.selectedMode.isSsh) {
                    AppText.get(R.string.err_auth_fix_ssh)
                } else {
                    AppText.get(R.string.err_auth_fix)
                }
            )
            lower.contains("hostkey") || lower.contains("host key") -> failure(
                "SSH-409", "SSH", AppText.get(R.string.err_hostkey_title), raw,
                AppText.get(R.string.err_hostkey_fix)
            )
            lower.contains("classnotfoundexception") || lower.contains("com.jcraft.jsch") -> failure(
                "SSH-500", "SSH", AppText.get(R.string.err_ssh_runtime_title), raw,
                AppText.get(R.string.err_ssh_runtime_fix)
            )
            lower.contains("uuid") -> failure(
                "XRAY-UUID", "XRAY", AppText.get(R.string.err_uuid_title), raw,
                AppText.get(R.string.err_uuid_fix)
            )
            lower.contains("app-routing") || lower.contains("split tunneling") || lower.contains("selected application") -> failure(
                "APP-ROUTE-001", "APP_ROUTING", AppText.get(R.string.err_app_route_title), raw,
                AppText.get(R.string.err_app_route_fix)
            )
            lower.contains("package") && lower.contains("not found") -> failure(
                "APP-ROUTE-404", "APP_ROUTING", AppText.get(R.string.err_app_missing_title), raw,
                AppText.get(R.string.err_app_missing_fix)
            )
            profile.selectedMode.isSsh && lower.contains("closed pipe") -> failure(
                "SSH-BRIDGE-502", "SSH",
                AppText.get(R.string.err_ssh_bridge_title, profile.connectionModeLabel),
                raw,
                AppText.get(R.string.err_ssh_bridge_fix)
            )
            lower.contains("route-data-204") || lower.contains("ruta de datos") ||
                lower.contains("no entregan acceso") || lower.contains("no pudo entregar") ||
                lower.contains("generate_204") || lower.contains("outbound") -> failure(
                if (profile.selectedMode.isSsh) "SSH-ROUTE-204" else "ROUTE-204",
                if (profile.selectedMode.isSsh) "SSH" else "ROUTING",
                if (profile.selectedMode.isSsh) {
                    AppText.get(R.string.err_ssh_no_internet_title, profile.connectionModeLabel)
                } else {
                    AppText.get(R.string.err_no_internet_title)
                },
                raw,
                if (profile.selectedMode.isSsh) {
                    AppText.get(R.string.err_ssh_no_internet_fix, profile.connectionModeLabel)
                } else {
                    AppText.get(R.string.err_no_internet_fix, profile.connectionModeLabel)
                }
            )
            lower.contains("libv2ray") || lower.contains("xray core") || lower.contains("go_seq") -> failure(
                "XRAY-500", "XRAY", AppText.get(R.string.err_xray_title), raw,
                AppText.get(R.string.err_xray_fix)
            )
            lower.contains("tun") || lower.contains("descriptor") -> failure(
                "TUN-500", "TUN", AppText.get(R.string.err_tun_title), raw,
                AppText.get(R.string.err_tun_fix)
            )
            profile.selectedMode == ConnectionMode.V2RAY -> failure(
                "XRAY-000", "XRAY", AppText.get(R.string.err_v2ray_title), raw,
                AppText.get(R.string.err_v2ray_fix)
            )
            else -> failure(
                "VPN-000", "VPN", AppText.get(R.string.err_generic_title), raw.ifBlank { error.javaClass.simpleName },
                AppText.get(R.string.err_generic_fix)
            )
        }
    }

    private fun failure(code: String, stage: String, title: String, detail: String, solution: String) =
        VpnFailure(code, stage, title, detail.ifBlank { AppText.get(R.string.err_no_detail) }, solution)
}
