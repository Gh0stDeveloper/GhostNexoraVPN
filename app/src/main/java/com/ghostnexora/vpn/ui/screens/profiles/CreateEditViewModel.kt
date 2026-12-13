package com.ghostnexora.vpn.ui.screens.profiles

import com.ghostnexora.vpn.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ghostnexora.vpn.data.model.BhttpOptions
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.FastDnsOptions
import com.ghostnexora.vpn.data.model.HcrOptions
import com.ghostnexora.vpn.data.model.Hysteria2Options
import com.ghostnexora.vpn.data.model.JuicityOptions
import com.ghostnexora.vpn.data.model.NaiveOptions
import com.ghostnexora.vpn.data.model.SnellOptions
import com.ghostnexora.vpn.data.model.ProxyConfig
import com.ghostnexora.vpn.data.model.ShadowsocksCipher
import com.ghostnexora.vpn.data.model.ShadowTlsOptions
import com.ghostnexora.vpn.data.model.ShadowsocksOptions
import com.ghostnexora.vpn.data.model.SlowDnsOptions
import com.ghostnexora.vpn.data.model.UdpgwAddress
import com.ghostnexora.vpn.data.model.WireGuardOptions
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.data.model.TuicOptions
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.XrayOptions
import com.ghostnexora.vpn.data.model.XraySecurity
import com.ghostnexora.vpn.data.repository.ProfileRepository
import com.ghostnexora.vpn.security.HtmlNoteSanitizer
import com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig
import com.ghostnexora.vpn.tunnel.openvpn.OvpnException
import com.ghostnexora.vpn.util.PayloadEngine
import com.ghostnexora.vpn.util.ProtocolLinkParser
import com.ghostnexora.vpn.util.isValidHost
import com.ghostnexora.vpn.util.isValidPort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class CreateEditViewModel @Inject constructor(
    private val repository: ProfileRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateEditUiState())
    val uiState: StateFlow<CreateEditUiState> = _uiState.asStateFlow()

    fun loadProfile(profileId: String?) {
        if (profileId == null) {
            _uiState.update { it.copy(isEditMode = false, isLoading = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val profile = repository.getProfileById(profileId)
            if (profile == null) {
                _uiState.update { it.copy(isLoading = false, error = context.getString(R.string.editor_err_not_found)) }
                return@launch
            }
            if (profile.isLocked) {
                _uiState.update {
                    it.copy(
                        isEditMode = true,
                        isLoading = false,
                        isLockedProfile = true,
                        profileId = profile.id,
                        name = profile.name,
                        error = context.getString(R.string.editor_err_locked_view)
                    )
                }
                return@launch
            }
            _uiState.update {
                it.withProfile(profile).copy(
                    isEditMode = true,
                    isLoading = false,
                    profileId = profile.id,
                    name = profile.name,
                    tags = profile.tagsRaw,
                    noteHtml = profile.displayNoteHtml,
                    enabled = profile.enabled,
                    expiresAt = profile.expiresAt
                )
            }
        }
    }

    /**
     * Fills the editor from a share link (vless://, vmess://, trojan://,
     * anytls://, socks://, http://, hysteria2://, ss://, ssh://) or an Xray JSON outbound. The profile
     * identity, tags and note being edited are preserved.
     */
    fun applyLink(text: String): Boolean {
        val profile = runCatching { ProtocolLinkParser.parseText(text).firstOrNull() }.getOrNull()
        if (profile == null) {
            _uiState.update { it.copy(error = context.getString(R.string.editor_err_link)) }
            return false
        }
        _uiState.update {
            it.withProfile(profile).copy(
                name = it.name.ifBlank { profile.name },
                message = context.getString(R.string.editor_msg_link_loaded),
                nameError = null,
                hostError = null,
                portError = null
            )
        }
        return true
    }

    fun onNameChange(v: String) = _uiState.update { it.copy(name = v, nameError = null) }
    fun onHostChange(v: String) = _uiState.update { it.copy(host = v.trim(), hostError = null) }
    fun onPortChange(v: String) = _uiState.update { it.copy(port = v.filter(Char::isDigit).take(5), portError = null) }
    fun onUsernameChange(v: String) = _uiState.update { it.copy(username = v) }
    fun onPasswordChange(v: String) = _uiState.update { it.copy(password = v) }
    fun generateUuid() = _uiState.update { it.copy(username = UUID.randomUUID().toString()) }

    fun onConnectionModeChange(mode: ConnectionMode) {
        _uiState.update {
            val previous = it.selectedMode
            val payload = when {
                mode == previous -> it.payload
                payloadKind(mode) == payloadKind(previous) -> it.payload
                mode == ConnectionMode.SHADOWSOCKS -> ShadowsocksCipher.AES_256_GCM.id
                mode.isWebSocket -> mode.defaultPayload
                else -> ""
            }
            val xray = if ((mode == ConnectionMode.TROJAN || mode == ConnectionMode.ANYTLS) &&
                it.xray.security == XraySecurity.NONE
            ) {
                it.xray.copy(security = XraySecurity.TLS)
            } else {
                it.xray
            }
            it.copy(
                connectionMode = mode.id,
                method = mode.family,
                sslEnabled = mode.usesTls,
                proxyType = if (mode.requiresProxy && it.proxyType.isBlank()) "http" else it.proxyType,
                payload = payload,
                xray = xray,
                port = when {
                    mode == ConnectionMode.SSH_SLOWDNS -> "53"
                    mode == ConnectionMode.OPENVPN_SSH && previous != mode && it.port == "443" -> "22"
                    previous == ConnectionMode.SSH_SLOWDNS -> if (mode == ConnectionMode.WIREGUARD) "51820" else "443"
                    mode == ConnectionMode.WIREGUARD && previous != mode && it.port == "443" -> "51820"
                    else -> it.port
                },
                error = null
            )
        }
    }

    fun onSniChange(v: String) = _uiState.update { it.copy(sni = v.trim()) }
    fun onCustomSniCompatibilityChange(enabled: Boolean) = _uiState.update {
        it.copy(
            tlsVerificationMode = if (enabled) TlsVerificationMode.CUSTOM_SNI.id else TlsVerificationMode.STRICT.id,
            error = null
        )
    }
    fun onPayloadChange(v: String) = _uiState.update { it.copy(payload = v, error = null) }
    fun onProxyHostChange(v: String) = _uiState.update { it.copy(proxyHost = v.trim()) }
    fun onProxyPortChange(v: String) = _uiState.update { it.copy(proxyPort = v.filter(Char::isDigit).take(5)) }
    fun onProxyTypeChange(v: String) = _uiState.update { it.copy(proxyType = v) }
    fun onProxyUsernameChange(v: String) = _uiState.update { it.copy(proxyUsername = v) }
    fun onProxyPasswordChange(v: String) = _uiState.update { it.copy(proxyPassword = v) }
    fun onProxyHeadersChange(v: String) = _uiState.update { it.copy(proxyHeaders = v) }
    fun onTagsChange(v: String) = _uiState.update { it.copy(tags = v) }
    fun onNoteHtmlChange(v: String) = _uiState.update { it.copy(noteHtml = v.take(64 * 1024)) }
    fun onEnabledChange(v: Boolean) = _uiState.update { it.copy(enabled = v) }
    fun togglePasswordVisible() = _uiState.update { it.copy(passwordVisible = !it.passwordVisible) }
    fun toggleAdvancedSection() = _uiState.update { it.copy(showAdvanced = !it.showAdvanced) }
    fun clearError() = _uiState.update { it.copy(error = null) }
    fun clearMessage() = _uiState.update { it.copy(message = null) }

    fun updateXray(transform: (XrayOptions) -> XrayOptions) =
        _uiState.update { it.copy(xray = transform(it.xray), error = null) }

    fun updateHysteria(transform: (Hysteria2Options) -> Hysteria2Options) =
        _uiState.update { it.copy(hysteria = transform(it.hysteria), error = null) }

    fun updateSlowDns(transform: (SlowDnsOptions) -> SlowDnsOptions) =
        _uiState.update { it.copy(slowDns = transform(it.slowDns), error = null) }

    fun updateWireGuard(transform: (WireGuardOptions) -> WireGuardOptions) =
        _uiState.update { it.copy(wireGuard = transform(it.wireGuard), error = null) }

    fun updateShadowsocks(transform: (ShadowsocksOptions) -> ShadowsocksOptions) =
        _uiState.update { it.copy(shadowsocks = transform(it.shadowsocks), error = null) }

    fun updateTuic(transform: (TuicOptions) -> TuicOptions) =
        _uiState.update { it.copy(tuic = transform(it.tuic), error = null) }

    fun updateHcr(transform: (HcrOptions) -> HcrOptions) =
        _uiState.update { it.copy(hcr = transform(it.hcr), error = null) }

    fun updateBhttp(transform: (BhttpOptions) -> BhttpOptions) =
        _uiState.update { it.copy(bhttp = transform(it.bhttp), error = null) }

    fun updateFastDns(transform: (FastDnsOptions) -> FastDnsOptions) =
        _uiState.update { it.copy(fastDns = transform(it.fastDns), error = null) }

    /** Loads the .ovpn text of a FastDNS profile; the name comes from the file. */
    fun onFastDnsOvpnChange(text: String, fileName: String? = null) = _uiState.update { s ->
        s.copy(
            fastDns = s.fastDns.copy(ovpnProfile = text),
            name = s.name.ifBlank { fileName?.substringBeforeLast('.')?.trim().orEmpty() },
            error = null
        )
    }
    fun updateShadowTls(transform: (ShadowTlsOptions) -> ShadowTlsOptions) =
        _uiState.update { it.copy(shadowTls = transform(it.shadowTls), error = null) }

    fun updateJuicity(transform: (JuicityOptions) -> JuicityOptions) =
        _uiState.update { it.copy(juicity = transform(it.juicity), error = null) }

    fun updateSnell(transform: (SnellOptions) -> SnellOptions) =
        _uiState.update { it.copy(snell = transform(it.snell), error = null) }

    fun updateNaive(transform: (NaiveOptions) -> NaiveOptions) =
        _uiState.update { it.copy(naive = transform(it.naive), error = null) }

    /** Loads an OpenVPN profile; host, port and inline credentials are taken from it. */
    fun onOvpnChange(text: String, fileName: String? = null) = _uiState.update { s ->
        val config = runCatching { OvpnConfig.parse(text) }.getOrNull()
        val remote = config?.remotes?.firstOrNull()
        // With OpenVPN over SSH, host/port/credentials are the SSH endpoint,
        // not the .ovpn remote: only the profile text (and the name) change.
        val sshChain = s.selectedMode == ConnectionMode.OPENVPN_SSH
        s.copy(
            payload = text,
            host = if (sshChain) s.host else remote?.host ?: s.host,
            port = if (sshChain) s.port else remote?.port?.toString() ?: s.port,
            username = if (sshChain) s.username else s.username.ifBlank { config?.inlineUsername.orEmpty() },
            password = if (sshChain) s.password else s.password.ifBlank { config?.inlinePassword.orEmpty() },
            name = s.name.ifBlank { fileName?.substringBeforeLast('.')?.trim().orEmpty() },
            error = null,
            hostError = null,
            portError = null
        )
    }

    fun onTransportPayloadChange(v: String) = _uiState.update { it.copy(transportPayload = v, error = null) }

    /** Removes the optional proxy and payload of an OpenVPN profile. */
    fun clearOpenVpnTransport() = _uiState.update {
        it.copy(
            proxyHost = "", proxyPort = "", proxyType = "", transportPayload = "",
            proxyUsername = "", proxyPassword = "", proxyHeaders = "", error = null
        )
    }

    fun onUdpgwChange(v: String) = _uiState.update { it.copy(udpgw = v.trim(), error = null) }

    fun resetWebSocketPayload() = _uiState.update {
        it.copy(payload = it.selectedMode.defaultPayload, error = null)
    }

    private fun validate(): Boolean {
        val s = _uiState.value
        val mode = s.selectedMode
        var nameError: String? = null
        var hostError: String? = null
        var portError: String? = null

        if (s.name.isBlank()) nameError = context.getString(R.string.editor_err_name)
        if (mode == ConnectionMode.OPENVPN || mode == ConnectionMode.FASTDNS) {
            // Host and port come from the .ovpn profile (FastDNS: from its
            // options) and are validated with it.
        } else if (s.host.isBlank()) {
            hostError = context.getString(R.string.editor_err_host)
        } else if (!s.host.trim().isValidHost()) {
            hostError = context.getString(R.string.editor_err_host_invalid)
        }
        if (mode != ConnectionMode.OPENVPN && mode != ConnectionMode.FASTDNS
            && (s.port.isBlank() || !s.port.isValidPort())
        ) {
            portError = context.getString(R.string.editor_err_port)
        }

        var error: String? = when {
            mode == ConnectionMode.OPENVPN -> try {
                val config = OvpnConfig.parse(s.payload)
                val usesTransport = s.proxyHost.isNotBlank() || s.transportPayload.isNotBlank()
                when {
                    config.authUserPass && s.username.isBlank() -> context.getString(R.string.openvpn_err_credentials)
                    usesTransport && config.remotes.none { it.tcp } -> context.getString(R.string.openvpn_err_proxy_udp)
                    s.proxyHost.isNotBlank() && !s.proxyPort.isValidPort() ->
                        context.getString(R.string.editor_err_proxy_port_invalid)
                    s.proxyHeaders.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                        .any { !it.contains(':') } ->
                        context.getString(R.string.openvpn_err_proxy_header)
                    s.transportPayload.isNotBlank() && !PayloadEngine.validate(s.transportPayload).isValid ->
                        PayloadEngine.validate(s.transportPayload).errors.joinToString(" · ")
                    else -> null
                }
            } catch (failure: OvpnException) {
                failure.message
            }
            // Same .ovpn checks as plain OpenVPN, plus the SSH endpoint
            // credentials; the chain only forwards TCP, so the remote must
            // be TCP. The same username/password serve SSH and auth-user-pass.
            mode == ConnectionMode.OPENVPN_SSH -> try {
                val config = OvpnConfig.parse(s.payload)
                when {
                    s.username.isBlank() -> context.getString(R.string.editor_err_ssh_user)
                    s.password.isBlank() -> context.getString(R.string.editor_err_ssh_password)
                    config.remotes.none { it.tcp } -> context.getString(R.string.tm_openvpn_ssh_tcp)
                    else -> null
                }
            } catch (failure: OvpnException) {
                failure.message
            }
            mode == ConnectionMode.DNSTT && runCatching {
                com.ghostnexora.vpn.tunnel.DnsTunnelProfile.parse(s.payload)
            }.isFailure -> context.getString(R.string.editor_err_dnstt)
            mode == ConnectionMode.FASTDNS -> {
                val optionsError = s.fastDns.validationError()
                if (optionsError != null) {
                    context.getString(optionsError)
                } else try {
                    val config = OvpnConfig.parse(s.fastDns.ovpnProfile)
                    if (config.remotes.none { it.tcp }) context.getString(R.string.tm_fastdns_tcp) else null
                } catch (failure: OvpnException) {
                    failure.message
                }
            }
            mode.isProxy && s.password.isNotEmpty() && s.username.isBlank() -> context.getString(R.string.editor_err_proxy_user)
            mode.isSsh && s.username.isBlank() -> context.getString(R.string.editor_err_ssh_user)
            mode.isSsh && s.password.isBlank() -> context.getString(R.string.editor_err_ssh_password)
            mode == ConnectionMode.V2RAY && s.username.isBlank() -> context.getString(R.string.editor_err_uuid)
            mode == ConnectionMode.V2RAY && !isValidXrayId(s.username.trim()) ->
                context.getString(R.string.editor_err_uuid_format)
            mode == ConnectionMode.SHADOWSOCKS && s.shadowsocks.validationError(s.password) != null ->
                context.getString(s.shadowsocks.validationError(s.password)!!)
            mode == ConnectionMode.TROJAN && s.password.isBlank() -> context.getString(R.string.editor_err_trojan_password)
            mode == ConnectionMode.ANYTLS && s.password.isBlank() -> context.getString(R.string.editor_err_anytls_password)
            mode == ConnectionMode.UDP && s.password.isBlank() -> context.getString(R.string.editor_err_hy2_auth)
            else -> null
        }

        if (error == null && mode == ConnectionMode.V2RAY) {
            error = s.xray.validationError(sni = s.sni)?.let { context.getString(it) }
                ?: if (s.xray.security == XraySecurity.TLS && s.sni.isBlank() && s.host.looksLikeIp()) {
                    context.getString(R.string.editor_err_tls_ip_sni)
                } else {
                    null
                }
        }
        if (error == null && mode == ConnectionMode.TROJAN) {
            error = s.xray.validationError(sni = s.sni, trojan = true)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.ANYTLS) {
            error = s.xray.validationError(sni = s.sni, trojan = true)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.UDP) {
            error = s.hysteria.validationError()?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.TUIC) {
            error = s.tuic.validationError(s.username.trim(), s.password)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.HCR) {
            error = s.hcr.validationError()?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.BHTTP) {
            error = s.bhttp.validationError()?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.SHADOWTLS) {
            error = s.shadowTls.validationError(s.password)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.JUICITY) {
            error = s.juicity.validationError(s.username.trim(), s.password)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.SNELL) {
            error = s.snell.validationError(s.password)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.NAIVE) {
            error = s.naive.validationError(s.username.trim(), s.password)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.SSH_SLOWDNS) {
            error = s.slowDns.validationError(s.host)?.let { context.getString(it) }
        }
        if (error == null && mode == ConnectionMode.WIREGUARD) {
            error = s.wireGuard.validationError(s.password)?.let { context.getString(it) }
        }
        if (error == null && mode.isSsh && s.udpgw.isNotBlank() && !UdpgwAddress.isValid(s.udpgw)) {
            error = context.getString(R.string.udpgw_err)
        }
        if (error == null && mode.requiresSni && s.sni.isBlank()) {
            error = context.getString(R.string.editor_err_sni)
        }
        if (error == null && mode.requiresProxy) {
            error = when {
                s.proxyHost.isBlank() -> context.getString(R.string.editor_err_proxy)
                s.proxyPort.isBlank() -> context.getString(R.string.editor_err_proxy_port)
                !s.proxyPort.isValidPort() -> context.getString(R.string.editor_err_proxy_port_invalid)
                else -> null
            }
        }
        if (error == null && mode.requiresPayload) {
            val validation = PayloadEngine.validate(s.payload)
            if (!validation.isValid) error = validation.errors.joinToString(" · ")
        }

        _uiState.update {
            it.copy(nameError = nameError, hostError = hostError, portError = portError, error = error)
        }
        return nameError == null && hostError == null && portError == null && error == null
    }

    fun save() {
        if (_uiState.value.isLockedProfile) {
            _uiState.update { it.copy(error = context.getString(R.string.editor_err_locked_edit)) }
            return
        }
        if (!validate()) return

        val s = _uiState.value
        val mode = s.selectedMode
        val payload = when (mode) {
            ConnectionMode.V2RAY -> s.xray.encode()
            ConnectionMode.TROJAN -> s.xray.encode(trojan = true)
            ConnectionMode.ANYTLS -> s.xray.encode(trojan = true)
            ConnectionMode.UDP -> s.hysteria.encode()
            ConnectionMode.TUIC -> s.tuic.encode()
            ConnectionMode.HCR -> s.hcr.encode()
            ConnectionMode.BHTTP -> s.bhttp.encode()
            ConnectionMode.SHADOWTLS -> s.shadowTls.encode()
            ConnectionMode.JUICITY -> s.juicity.encode()
            ConnectionMode.SNELL -> s.snell.encode()
            ConnectionMode.NAIVE -> s.naive.encode()
            ConnectionMode.SHADOWSOCKS -> s.shadowsocks.encode()
            ConnectionMode.SSH_SLOWDNS -> s.slowDns.encode()
            ConnectionMode.WIREGUARD -> s.wireGuard.encode()
            ConnectionMode.OPENVPN -> OvpnProxyAuth.apply(
                s.payload.trim(),
                s.proxyUsername,
                s.proxyPassword,
                s.proxyHeaders.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            )
            // Same .ovpn text, but no proxy-auth rewrite: the transport
            // section (and its fields) is not shown for the SSH chain.
            ConnectionMode.OPENVPN_SSH -> s.payload.trim()
            ConnectionMode.FASTDNS -> s.fastDns.encode()
            else -> s.payload.trim()
        }
        val sslEnabled = when (mode) {
            ConnectionMode.V2RAY -> s.xray.security != XraySecurity.NONE
            else -> mode.usesTls
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }

            val profile = VpnProfile(
                id = s.profileId,
                name = s.name.trim(),
                host = s.host.trim(),
                port = s.port.toIntOrNull() ?: 443,
                username = if (mode == ConnectionMode.WIREGUARD) "" else s.username.trim(),
                password = if (mode == ConnectionMode.SHADOWSOCKS || mode.isProxy) s.password else s.password.trim(),
                method = mode.family,
                connectionMode = mode.id,
                sslEnabled = sslEnabled,
                sni = s.sni.trim(),
                tlsVerificationMode = TlsVerificationMode.fromStored(s.tlsVerificationMode).id,
                payload = payload,
                udpgw = if (mode.isSsh) s.udpgw.trim() else "",
                transportPayload = if (mode == ConnectionMode.OPENVPN) s.transportPayload.trim() else "",
                // Editing never removes the expiry inherited from an imported file.
                expiresAt = s.expiresAt,
                proxy = ProxyConfig(
                    host = s.proxyHost.trim(),
                    port = s.proxyPort.toIntOrNull() ?: 0,
                    type = s.proxyType.trim()
                ),
                tagsRaw = s.tags.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(","),
                notes = "",
                noteHtml = HtmlNoteSanitizer.sanitize(s.noteHtml),
                enabled = s.enabled
            )

            runCatching {
                if (s.isEditMode) repository.updateProfile(profile) else repository.saveProfile(profile)
            }.onSuccess {
                _uiState.update { it.copy(isSaving = false, savedSuccessfully = true) }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, error = error.message?.take(160) ?: context.getString(R.string.editor_err_save))
                }
            }
        }
    }

    private fun payloadKind(mode: ConnectionMode): String = when {
        mode == ConnectionMode.OPENVPN || mode == ConnectionMode.OPENVPN_SSH -> "openvpn"
        mode == ConnectionMode.FASTDNS -> "fastdns"
        mode.isWebSocket -> "ws"
        mode == ConnectionMode.SSH_SLOWDNS -> "slowdns"
        mode == ConnectionMode.HCR -> "hcr"
        mode == ConnectionMode.BHTTP -> "bhttp"
        mode.isSsh -> "ssh"
        mode == ConnectionMode.SHADOWSOCKS -> "shadowsocks"
        mode == ConnectionMode.DNSTT -> "dnstt"
        mode == ConnectionMode.NAIVE -> "naive"
        else -> "none"
    }

    /** Xray accepts a canonical UUID or a 1–30 byte string mapped to a UUID. */
    private fun isValidXrayId(value: String): Boolean =
        value.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) ||
            value.toByteArray(Charsets.UTF_8).size in 1..30

    private fun String.looksLikeIp(): Boolean =
        matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) || contains(':')
}

/** Copies the connection fields of [profile] into the editor state. */
private fun CreateEditUiState.withProfile(profile: VpnProfile): CreateEditUiState {
    val mode = profile.selectedMode
    return copy(
        host = profile.host,
        port = profile.port.toString(),
        username = profile.username,
        password = profile.password,
        method = profile.method,
        connectionMode = mode.id,
        sslEnabled = profile.sslEnabled,
        sni = profile.sni,
        tlsVerificationMode = profile.selectedTlsVerificationMode.id,
        payload = if (mode in setOf(
                ConnectionMode.V2RAY, ConnectionMode.TROJAN, ConnectionMode.ANYTLS, ConnectionMode.UDP, ConnectionMode.TUIC,
                ConnectionMode.HCR, ConnectionMode.BHTTP,
                ConnectionMode.SHADOWTLS, ConnectionMode.JUICITY, ConnectionMode.SNELL, ConnectionMode.NAIVE,
                ConnectionMode.SHADOWSOCKS, ConnectionMode.SSH_SLOWDNS, ConnectionMode.WIREGUARD
            )
        ) {
            ""
        } else {
            profile.payload
        },
        proxyHost = profile.proxy.host,
        proxyPort = profile.proxy.port.takeIf { p -> p > 0 }?.toString() ?: "",
        proxyType = profile.proxy.type,
        // Proxy credentials and custom headers of an OpenVPN profile live in
        // the .ovpn text (http-proxy-user-pass [inline] / CUSTOM-HEADER).
        proxyUsername = if (mode == ConnectionMode.OPENVPN) {
            runCatching { OvpnConfig.parse(profile.payload).proxy?.username.orEmpty() }.getOrDefault("")
        } else {
            proxyUsername
        },
        proxyPassword = if (mode == ConnectionMode.OPENVPN) {
            runCatching { OvpnConfig.parse(profile.payload).proxy?.password.orEmpty() }.getOrDefault("")
        } else {
            proxyPassword
        },
        proxyHeaders = if (mode == ConnectionMode.OPENVPN) {
            runCatching {
                OvpnConfig.parse(profile.payload).proxy?.headers?.joinToString("\n").orEmpty()
            }.getOrDefault("")
        } else {
            proxyHeaders
        },
        xray = when (mode) {
            ConnectionMode.V2RAY -> XrayOptions.parse(profile.payload, profile.tags, profile.sslEnabled)
            ConnectionMode.TROJAN -> XrayOptions.parse(profile.payload, sslEnabled = true).let { options ->
                if (options.security == XraySecurity.NONE) options.copy(security = XraySecurity.TLS) else options
            }
            ConnectionMode.ANYTLS -> XrayOptions.parse(profile.payload, sslEnabled = true).let { options ->
                if (options.security == XraySecurity.NONE) options.copy(security = XraySecurity.TLS) else options
            }
            else -> xray
        },
        hysteria = if (mode == ConnectionMode.UDP) Hysteria2Options.parse(profile.payload) else hysteria,
        shadowsocks = if (mode == ConnectionMode.SHADOWSOCKS) ShadowsocksOptions.parse(profile.payload) else shadowsocks,
        tuic = if (mode == ConnectionMode.TUIC) TuicOptions.parse(profile.payload) else tuic,
        hcr = if (mode == ConnectionMode.HCR) HcrOptions.parse(profile.payload) else hcr,
        bhttp = if (mode == ConnectionMode.BHTTP) BhttpOptions.parse(profile.payload) else bhttp,
        shadowTls = if (mode == ConnectionMode.SHADOWTLS) ShadowTlsOptions.parse(profile.payload) else shadowTls,
        juicity = if (mode == ConnectionMode.JUICITY) JuicityOptions.parse(profile.payload) else juicity,
        snell = if (mode == ConnectionMode.SNELL) SnellOptions.parse(profile.payload) else snell,
        naive = if (mode == ConnectionMode.NAIVE) NaiveOptions.parse(profile.payload) else naive,
        slowDns = if (mode == ConnectionMode.SSH_SLOWDNS) SlowDnsOptions.parse(profile.payload) else slowDns,
        fastDns = if (mode == ConnectionMode.FASTDNS) FastDnsOptions.parse(profile.payload) else fastDns,
        wireGuard = if (mode == ConnectionMode.WIREGUARD) WireGuardOptions.parse(profile.payload) else wireGuard,
        udpgw = profile.udpgw,
        transportPayload = profile.transportPayload
    )
}

data class CreateEditUiState(
    val isEditMode: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isLockedProfile: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val profileId: String = VpnProfile.empty().id,
    val name: String = "",
    val host: String = "",
    val port: String = "443",
    val username: String = "",
    val password: String = "",
    val method: String = "ssh",
    val connectionMode: String = ConnectionMode.SSH_DIRECT.id,
    val sslEnabled: Boolean = false,
    val sni: String = "",
    val tlsVerificationMode: String = TlsVerificationMode.STRICT.id,
    val payload: String = "",
    val proxyHost: String = "",
    val proxyPort: String = "",
    val proxyType: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val proxyHeaders: String = "",
    val xray: XrayOptions = XrayOptions(),
    val hysteria: Hysteria2Options = Hysteria2Options(),
    val tuic: TuicOptions = TuicOptions(),
    val hcr: HcrOptions = HcrOptions(),
    val bhttp: BhttpOptions = BhttpOptions(),
    val fastDns: FastDnsOptions = FastDnsOptions(),
    val shadowTls: ShadowTlsOptions = ShadowTlsOptions(),
    val juicity: JuicityOptions = JuicityOptions(),
    val snell: SnellOptions = SnellOptions(),
    val naive: NaiveOptions = NaiveOptions(),
    val shadowsocks: ShadowsocksOptions = ShadowsocksOptions(),
    val slowDns: SlowDnsOptions = SlowDnsOptions(),
    val wireGuard: WireGuardOptions = WireGuardOptions(),
    val udpgw: String = "",
    val transportPayload: String = "",
    val expiresAt: Long = 0L,
    val tags: String = "",
    val noteHtml: String = "",
    val enabled: Boolean = true,
    val passwordVisible: Boolean = false,
    val showAdvanced: Boolean = false,
    val nameError: String? = null,
    val hostError: String? = null,
    val portError: String? = null
) {
    val hasErrors: Boolean get() = nameError != null || hostError != null || portError != null
    val selectedMode: ConnectionMode get() = ConnectionMode.fromStored(connectionMode, method, sslEnabled)
    val selectedTlsVerificationMode: TlsVerificationMode
        get() = TlsVerificationMode.fromStored(tlsVerificationMode)
}

val PROXY_TYPES = listOf("", "http", "socks5")
