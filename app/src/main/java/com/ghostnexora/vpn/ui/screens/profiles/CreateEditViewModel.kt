package com.ghostnexora.vpn.ui.screens.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.Hysteria2Options
import com.ghostnexora.vpn.data.model.ProxyConfig
import com.ghostnexora.vpn.data.model.ShadowsocksCipher
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.XrayOptions
import com.ghostnexora.vpn.data.model.XraySecurity
import com.ghostnexora.vpn.data.repository.ProfileRepository
import com.ghostnexora.vpn.security.HtmlNoteSanitizer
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
    private val repository: ProfileRepository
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
                _uiState.update { it.copy(isLoading = false, error = "Perfil no encontrado") }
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
                        error = "El creador bloqueó la edición y visualización de esta configuración"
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
                    enabled = profile.enabled
                )
            }
        }
    }

    /**
     * Fills the editor from a share link (vless://, vmess://, trojan://,
     * hysteria2://, ss://, ssh://) or an Xray JSON outbound. The profile
     * identity, tags and note being edited are preserved.
     */
    fun applyLink(text: String): Boolean {
        val profile = runCatching { ProtocolLinkParser.parseText(text).firstOrNull() }.getOrNull()
        if (profile == null) {
            _uiState.update { it.copy(error = "El texto no contiene un enlace o JSON compatible") }
            return false
        }
        _uiState.update {
            it.withProfile(profile).copy(
                name = it.name.ifBlank { profile.name },
                message = "Configuración cargada desde el enlace",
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
                else -> ""
            }
            val xray = if (mode == ConnectionMode.TROJAN && it.xray.security == XraySecurity.NONE) {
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

    private fun validate(): Boolean {
        val s = _uiState.value
        val mode = s.selectedMode
        var nameError: String? = null
        var hostError: String? = null
        var portError: String? = null

        if (s.name.isBlank()) nameError = "El nombre es obligatorio"
        if (s.host.isBlank()) {
            hostError = "El servidor es obligatorio"
        } else if (!s.host.trim().isValidHost()) {
            hostError = "Servidor inválido (dominio, IPv4 o IPv6)"
        }
        if (s.port.isBlank() || !s.port.isValidPort()) {
            portError = "Puerto inválido (1–65535)"
        }

        var error: String? = when {
            mode == ConnectionMode.DNSTT && runCatching {
                com.ghostnexora.vpn.tunnel.DnsTunnelProfile.parse(s.payload)
            }.isFailure -> "Introduce un perfil JSON DNSTT válido"
            mode.isTlsProxy && s.password.isNotEmpty() && s.username.isBlank() -> "Introduce el usuario del proxy"
            mode.isSsh && s.username.isBlank() -> "El usuario SSH es obligatorio"
            mode.isSsh && s.password.isBlank() -> "La contraseña SSH es obligatoria"
            mode == ConnectionMode.V2RAY && s.username.isBlank() -> "V2Ray requiere el UUID del usuario"
            mode == ConnectionMode.V2RAY && !isValidXrayId(s.username.trim()) ->
                "El ID debe ser un UUID o un texto de 1 a 30 caracteres"
            mode == ConnectionMode.SHADOWSOCKS && ShadowsocksCipher.fromId(s.payload)?.accepts(s.password) != true ->
                "Shadowsocks requiere un cifrado válido y su contraseña o clave compatible"
            mode == ConnectionMode.TROJAN && s.password.isBlank() -> "Trojan requiere contraseña"
            mode == ConnectionMode.UDP && s.password.isBlank() -> "Hysteria2 requiere contraseña o auth"
            else -> null
        }

        if (error == null && mode == ConnectionMode.V2RAY) {
            error = s.xray.validationError(sni = s.sni)
                ?: if (s.xray.security == XraySecurity.TLS && s.sni.isBlank() && s.host.looksLikeIp()) {
                    "Con TLS y un servidor IP debes indicar el SNI del certificado"
                } else {
                    null
                }
        }
        if (error == null && mode == ConnectionMode.TROJAN) {
            error = s.xray.validationError(sni = s.sni, trojan = true)
        }
        if (error == null && mode == ConnectionMode.UDP) {
            error = s.hysteria.validationError()
        }
        if (error == null && mode.requiresSni && s.sni.isBlank()) {
            error = "El modo seleccionado requiere un SNI"
        }
        if (error == null && mode.requiresProxy) {
            error = when {
                s.proxyHost.isBlank() -> "El modo seleccionado requiere proxy"
                s.proxyPort.isBlank() -> "El puerto del proxy es obligatorio"
                !s.proxyPort.isValidPort() -> "Puerto de proxy inválido"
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
            _uiState.update { it.copy(error = "Las configuraciones bloqueadas no se pueden editar") }
            return
        }
        if (!validate()) return

        val s = _uiState.value
        val mode = s.selectedMode
        val payload = when (mode) {
            ConnectionMode.V2RAY -> s.xray.encode()
            ConnectionMode.TROJAN -> s.xray.encode(trojan = true)
            ConnectionMode.UDP -> s.hysteria.encode()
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
                username = s.username.trim(),
                password = if (mode == ConnectionMode.SHADOWSOCKS || mode.isTlsProxy) s.password else s.password.trim(),
                method = mode.family,
                connectionMode = mode.id,
                sslEnabled = sslEnabled,
                sni = s.sni.trim(),
                tlsVerificationMode = TlsVerificationMode.fromStored(s.tlsVerificationMode).id,
                payload = payload,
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
                    it.copy(isSaving = false, error = error.message?.take(160) ?: "No se pudo guardar el perfil")
                }
            }
        }
    }

    private fun payloadKind(mode: ConnectionMode): String = when {
        mode.isSsh -> "ssh"
        mode == ConnectionMode.SHADOWSOCKS -> "shadowsocks"
        mode == ConnectionMode.DNSTT -> "dnstt"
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
        payload = if (mode == ConnectionMode.V2RAY || mode == ConnectionMode.TROJAN || mode == ConnectionMode.UDP) {
            ""
        } else {
            profile.payload
        },
        proxyHost = profile.proxy.host,
        proxyPort = profile.proxy.port.takeIf { p -> p > 0 }?.toString() ?: "",
        proxyType = profile.proxy.type,
        xray = when (mode) {
            ConnectionMode.V2RAY -> XrayOptions.parse(profile.payload, profile.tags, profile.sslEnabled)
            ConnectionMode.TROJAN -> XrayOptions.parse(profile.payload, sslEnabled = true).let { options ->
                if (options.security == XraySecurity.NONE) options.copy(security = XraySecurity.TLS) else options
            }
            else -> xray
        },
        hysteria = if (mode == ConnectionMode.UDP) Hysteria2Options.parse(profile.payload) else hysteria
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
    val xray: XrayOptions = XrayOptions(),
    val hysteria: Hysteria2Options = Hysteria2Options(),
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
