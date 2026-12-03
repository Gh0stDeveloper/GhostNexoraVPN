@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.profiles

import androidx.compose.foundation.background
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.Button
import com.ghostnexora.vpn.ui.theme.ValueRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.data.model.DnsTransport
import com.ghostnexora.vpn.data.model.SlowDnsOptions
import com.ghostnexora.vpn.data.model.ShadowsocksCipher
import com.ghostnexora.vpn.data.model.ShadowsocksPlugin
import com.ghostnexora.vpn.data.model.TuicCongestion
import com.ghostnexora.vpn.data.model.TuicUdpRelay
import com.ghostnexora.vpn.data.model.TlsVerificationMode
import com.ghostnexora.vpn.data.model.XrayChoices
import com.ghostnexora.vpn.data.model.XrayProtocol
import com.ghostnexora.vpn.data.model.XraySecurity
import com.ghostnexora.vpn.data.model.XrayTransport
import com.ghostnexora.vpn.ui.components.HtmlNoteDialog
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.ChipSelector
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.DropdownField
import com.ghostnexora.vpn.ui.theme.ExpandableBlock
import com.ghostnexora.vpn.ui.theme.FieldCaption
import com.ghostnexora.vpn.ui.theme.FormField
import com.ghostnexora.vpn.ui.theme.GhostButton
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SegmentedSelector
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.SwitchRow
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.Warning

/** Protocol families shown as the first choice of the editor. */
private enum class ProtocolFamily(val label: String, val modes: List<ConnectionMode>) {
    SSH(
        "SSH",
        listOf(
            ConnectionMode.SSH_DIRECT,
            ConnectionMode.SSL_SNI,
            ConnectionMode.SSH_PAYLOAD,
            ConnectionMode.SSH_PAYLOAD_SSL,
            ConnectionMode.SSH_PROXY,
            ConnectionMode.SSH_PAYLOAD_PROXY,
            ConnectionMode.SSH_PAYLOAD_PROXY_SSL,
            ConnectionMode.SSH_WS,
            ConnectionMode.SSH_WS_SSL
        )
    ),
    SLOWDNS("SlowDNS", listOf(ConnectionMode.SSH_SLOWDNS)),
    V2RAY("V2Ray / Xray", listOf(ConnectionMode.V2RAY)),
    TROJAN("Trojan", listOf(ConnectionMode.TROJAN)),
    HYSTERIA("Hysteria2", listOf(ConnectionMode.UDP)),
    TUIC("TUIC", listOf(ConnectionMode.TUIC)),
    SHADOWSOCKS("Shadowsocks", listOf(ConnectionMode.SHADOWSOCKS)),
    WIREGUARD("WireGuard", listOf(ConnectionMode.WIREGUARD)),
    OPENVPN("OpenVPN", listOf(ConnectionMode.OPENVPN)),
    TLS_PROXY("Proxy TLS", listOf(ConnectionMode.HTTPS_PROXY, ConnectionMode.SOCKS5_TLS)),
    DNSTT("DNSTT", listOf(ConnectionMode.DNSTT));

    companion object {
        fun of(mode: ConnectionMode): ProtocolFamily = entries.first { mode in it.modes }
    }
}

@Composable
fun CreateEditProfileScreen(
    profileId: String? = null,
    onBack: () -> Unit,
    viewModel: CreateEditViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showNotePreview by remember { mutableStateOf(false) }
    var showLinkDialog by rememberSaveable { mutableStateOf(false) }

    if (showNotePreview) {
        HtmlNoteDialog(
            title = stringResource(R.string.editor_note_preview),
            html = state.noteHtml,
            onDismiss = { showNotePreview = false }
        )
    }
    if (showLinkDialog) {
        ImportLinkDialog(
            onDismiss = { showLinkDialog = false },
            onApply = { text -> if (viewModel.applyLink(text)) showLinkDialog = false }
        )
    }

    LaunchedEffect(profileId) { viewModel.loadProfile(profileId) }
    LaunchedEffect(state.error) {
        state.error?.let { error ->
            snackbarHostState.showSnackbar(error)
            viewModel.clearError()
        }
    }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) onBack()
    }

    val title = stringResource(if (state.isEditMode) R.string.editor_title_edit else R.string.editor_title_new)

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = { showLinkDialog = true }, enabled = !state.isLockedProfile) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = stringResource(R.string.editor_import_link))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    scrolledContainerColor = SurfaceDark
                )
            )
        },
        bottomBar = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceMD)
            ) {
                GhostButton(
                    text = stringResource(
                        when {
                            state.isSaving -> R.string.editor_saving
                            state.isEditMode -> R.string.editor_save_changes
                            else -> R.string.editor_create
                        }
                    ),
                    onClick = viewModel::save,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isSaving && !state.isLockedProfile,
                    containerColor = BrandCyan,
                    contentColor = TextOnAccent
                )
            }
        },
        containerColor = androidx.compose.ui.graphics.Color.Transparent
    ) { padding ->
        if (state.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BrandCyan)
            }
        } else Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            if (state.isLockedProfile) {
                InfoBanner(
                    text = stringResource(R.string.editor_locked_message),
                    tone = BannerTone.WARNING,
                    title = state.name
                )
            } else {
                ProtocolSection(state, viewModel, onImportLink = { showLinkDialog = true })
                if (state.selectedMode == ConnectionMode.OPENVPN) {
                    OpenVpnSection(state, viewModel)
                } else {
                    ServerSection(state, viewModel)
                }
                CredentialsSection(state, viewModel)

                when (state.selectedMode) {
                    ConnectionMode.V2RAY -> XraySection(state, viewModel, trojan = false)
                    ConnectionMode.TROJAN -> XraySection(state, viewModel, trojan = true)
                    ConnectionMode.UDP -> HysteriaSection(state, viewModel)
                    ConnectionMode.TUIC -> TuicSection(state, viewModel)
                    ConnectionMode.DNSTT -> DnsttSection(state, viewModel)
                    ConnectionMode.WIREGUARD -> WireGuardSection(state, viewModel)
                    ConnectionMode.OPENVPN -> OpenVpnTransportSection(state, viewModel)
                    ConnectionMode.SSH_SLOWDNS -> {
                        SlowDnsSection(state, viewModel)
                        SshTransportSection(state, viewModel)
                    }
                    else -> SshTransportSection(state, viewModel)
                }

                MetadataSection(state, viewModel, onPreview = { showNotePreview = true })
            }
            Spacer(Modifier.height(Dimens.SpaceLG))
        }
    }
}

// ── Protocol ─────────────────────────────────────────────────────────────

@Composable
private fun ProtocolSection(
    state: CreateEditUiState,
    viewModel: CreateEditViewModel,
    onImportLink: () -> Unit
) {
    val mode = state.selectedMode
    val family = ProtocolFamily.of(mode)
    SectionCard(
        title = stringResource(R.string.editor_section_protocol),
        subtitle = stringResource(R.string.editor_section_protocol_hint),
        icon = Icons.Outlined.Layers
    ) {
        FormField(
            value = state.name,
            onValueChange = viewModel::onNameChange,
            label = stringResource(R.string.editor_profile_name),
            error = state.nameError
        )
        FieldCaption(stringResource(R.string.editor_caption_family))
        ChipSelector(
            options = ProtocolFamily.entries,
            selected = family,
            label = { it.label },
            onSelect = { selected ->
                if (selected != family) viewModel.onConnectionModeChange(selected.modes.first())
            }
        )
        when (family) {
            ProtocolFamily.SSH -> SshMethodPicker(
                selected = mode,
                options = family.modes,
                onSelect = viewModel::onConnectionModeChange
            )
            ProtocolFamily.TLS_PROXY -> SegmentedSelector(
                options = family.modes,
                selected = mode,
                label = { it.label },
                onSelect = viewModel::onConnectionModeChange
            )
            else -> Unit
        }
        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        if (family in setOf(
                ProtocolFamily.V2RAY, ProtocolFamily.TROJAN, ProtocolFamily.HYSTERIA,
                ProtocolFamily.SHADOWSOCKS, ProtocolFamily.WIREGUARD
            )
        ) {
            OutlinedButton(onClick = onImportLink, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(Dimens.SpaceSM))
                Text(stringResource(R.string.editor_import_link))
            }
        }
    }
}

// ── Server ───────────────────────────────────────────────────────────────

@Composable
private fun ServerSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    SectionCard(
        title = stringResource(R.string.editor_section_server),
        icon = Icons.Outlined.Dns
    ) {
        if (state.selectedMode == ConnectionMode.SSH_SLOWDNS) {
            FormField(
                value = state.host,
                onValueChange = viewModel::onHostChange,
                label = stringResource(R.string.slowdns_nameserver),
                placeholder = "ns.example.com",
                helper = stringResource(R.string.slowdns_nameserver_hint),
                error = state.hostError,
                keyboardType = KeyboardType.Uri
            )
            return@SectionCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            FormField(
                value = state.host,
                onValueChange = viewModel::onHostChange,
                label = stringResource(
                    if (state.selectedMode == ConnectionMode.WIREGUARD) R.string.wireguard_endpoint else R.string.editor_host
                ),
                placeholder = "vpn.example.com",
                error = state.hostError,
                keyboardType = KeyboardType.Uri,
                modifier = Modifier.weight(0.68f)
            )
            FormField(
                value = state.port,
                onValueChange = viewModel::onPortChange,
                label = stringResource(R.string.editor_port),
                error = state.portError,
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(0.32f)
            )
        }
    }
}

// ── Credentials ──────────────────────────────────────────────────────────

@Composable
private fun CredentialsSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val mode = state.selectedMode
    if (mode != ConnectionMode.DNSTT) SectionCard(
        title = stringResource(R.string.editor_section_credentials),
        icon = Icons.Outlined.VpnKey,
        accent = BrandViolet
    ) {
        when {
            mode == ConnectionMode.V2RAY || mode == ConnectionMode.TUIC -> FormField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = stringResource(R.string.editor_uuid),
                helper = stringResource(R.string.editor_uuid_hint),
                monospace = true,
                trailingIcon = {
                    IconButton(onClick = viewModel::generateUuid) {
                        Icon(Icons.Filled.Autorenew, contentDescription = stringResource(R.string.editor_generate_uuid))
                    }
                }
            )
            mode.isSsh -> FormField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = stringResource(R.string.editor_ssh_user)
            )
            mode.isTlsProxy -> FormField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = stringResource(R.string.tls_proxy_username)
            )
            mode == ConnectionMode.OPENVPN -> FormField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = stringResource(R.string.openvpn_username),
                helper = stringResource(R.string.openvpn_credentials_hint)
            )
        }

        if (mode == ConnectionMode.SHADOWSOCKS) {
            val ss = state.shadowsocks
            DropdownField(
                label = stringResource(R.string.shadowsocks_cipher),
                options = ShadowsocksCipher.entries,
                selected = ss.cipher,
                display = { it.id },
                onSelect = { cipher -> viewModel.updateShadowsocks { it.copy(cipher = cipher) } }
            )
            DropdownField(
                label = stringResource(R.string.shadowsocks_plugin),
                options = ShadowsocksPlugin.entries,
                selected = ss.plugin,
                display = { it.label },
                onSelect = { plugin -> viewModel.updateShadowsocks { it.copy(plugin = plugin) } }
            )
            if (ss.plugin != ShadowsocksPlugin.NONE) {
                FieldCaption(stringResource(R.string.shadowsocks_plugin_hint))
                FormField(
                    value = ss.host,
                    onValueChange = { v -> viewModel.updateShadowsocks { it.copy(host = v.trim()) } },
                    label = stringResource(R.string.shadowsocks_plugin_host),
                    helper = stringResource(R.string.shadowsocks_plugin_host_hint)
                )
                FormField(
                    value = ss.path,
                    onValueChange = { v -> viewModel.updateShadowsocks { it.copy(path = v.trim()) } },
                    label = stringResource(R.string.shadowsocks_plugin_path)
                )
                if (ss.plugin.supportsTls) {
                    SwitchRow(
                        title = stringResource(R.string.shadowsocks_plugin_tls),
                        subtitle = stringResource(R.string.shadowsocks_plugin_tls_hint),
                        checked = ss.tls,
                        onCheckedChange = { checked -> viewModel.updateShadowsocks { it.copy(tls = checked) } }
                    )
                }
            }
        }

        if (mode != ConnectionMode.V2RAY) {
            val label = when (mode) {
                ConnectionMode.SHADOWSOCKS -> stringResource(R.string.shadowsocks_password)
                ConnectionMode.HTTPS_PROXY, ConnectionMode.SOCKS5_TLS -> stringResource(R.string.tls_proxy_password)
                ConnectionMode.TROJAN -> stringResource(R.string.editor_trojan_password)
                ConnectionMode.UDP -> stringResource(R.string.editor_hysteria_auth)
                ConnectionMode.TUIC -> stringResource(R.string.tuic_password)
                ConnectionMode.WIREGUARD -> stringResource(R.string.wireguard_private_key)
                ConnectionMode.OPENVPN -> stringResource(R.string.openvpn_password)
                else -> stringResource(R.string.editor_ssh_password)
            }
            FormField(
                value = state.password,
                onValueChange = viewModel::onPasswordChange,
                label = label,
                helper = if (mode == ConnectionMode.WIREGUARD) stringResource(R.string.wireguard_private_key_hint) else null,
                monospace = mode == ConnectionMode.WIREGUARD,
                keyboardType = KeyboardType.Password,
                visualTransformation = if (state.passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = viewModel::togglePasswordVisible) {
                        Icon(
                            if (state.passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = stringResource(
                                if (state.passwordVisible) R.string.editor_hide_secret else R.string.editor_show_secret
                            )
                        )
                    }
                }
            )
        }
    }
}

// ── V2Ray / Trojan ───────────────────────────────────────────────────────

@Composable
private fun XraySection(state: CreateEditUiState, viewModel: CreateEditViewModel, trojan: Boolean) {
    val options = state.xray
    var advanced by rememberSaveable { mutableStateOf(false) }
    val noneLabel = stringResource(R.string.editor_security_none)
    val defaultLabel = stringResource(R.string.editor_default_value)

    SectionCard(
        title = stringResource(R.string.editor_section_transport),
        subtitle = stringResource(R.string.editor_section_transport_hint),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        FieldCaption(stringResource(R.string.editor_caption_preset))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            OutlinedButton(
                onClick = {
                    viewModel.updateXray {
                        it.copy(
                            transport = XrayTransport.WS,
                            security = XraySecurity.TLS,
                            path = it.path.ifBlank { "/" },
                            flow = ""
                        )
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.editor_preset_cdn)) }
            OutlinedButton(
                onClick = {
                    viewModel.updateXray {
                        it.copy(
                            transport = XrayTransport.TCP,
                            security = XraySecurity.REALITY,
                            flow = if (!trojan && it.protocol == XrayProtocol.VLESS) XrayChoices.FLOW_VISION else ""
                        )
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.editor_preset_reality)) }
            OutlinedButton(
                onClick = {
                    viewModel.updateXray {
                        it.copy(transport = XrayTransport.TCP, security = XraySecurity.TLS, tcpHttpHeader = false)
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.editor_preset_direct)) }
        }
        if (options.transport.usesHostAndPath && options.security == XraySecurity.TLS) {
            InfoBanner(stringResource(R.string.editor_cdn_hint))
        }

        if (!trojan) {
            FieldCaption(stringResource(R.string.editor_caption_protocol))
            SegmentedSelector(
                options = XrayProtocol.entries,
                selected = options.protocol,
                label = { it.label },
                onSelect = { protocol -> viewModel.updateXray { it.copy(protocol = protocol) } }
            )
        }

        FieldCaption(stringResource(R.string.editor_caption_transport))
        ChipSelector(
            options = XrayTransport.entries,
            selected = options.transport,
            label = { it.label },
            onSelect = { transport ->
                viewModel.updateXray {
                    it.copy(
                        transport = transport,
                        security = if (it.security == XraySecurity.REALITY && !transport.supportsReality) {
                            XraySecurity.TLS
                        } else {
                            it.security
                        },
                        flow = if (transport == XrayTransport.TCP) it.flow else ""
                    )
                }
            }
        )

        when (options.transport) {
            XrayTransport.WS, XrayTransport.HTTP_UPGRADE, XrayTransport.XHTTP -> {
                FormField(
                    value = options.host,
                    onValueChange = { value -> viewModel.updateXray { it.copy(host = value.trim()) } },
                    label = stringResource(R.string.editor_ws_host),
                    helper = stringResource(R.string.editor_ws_host_hint),
                    keyboardType = KeyboardType.Uri
                )
                FormField(
                    value = options.path,
                    onValueChange = { value -> viewModel.updateXray { it.copy(path = value.trim()) } },
                    label = stringResource(R.string.editor_path),
                    placeholder = "/",
                    monospace = true
                )
                if (options.transport == XrayTransport.XHTTP) {
                    DropdownField(
                        label = stringResource(R.string.editor_xhttp_mode),
                        options = XrayChoices.xhttpModes,
                        selected = options.xhttpMode,
                        display = { it },
                        onSelect = { mode -> viewModel.updateXray { it.copy(xhttpMode = mode) } }
                    )
                }
            }
            XrayTransport.GRPC -> {
                FormField(
                    value = options.serviceName,
                    onValueChange = { value -> viewModel.updateXray { it.copy(serviceName = value.trim()) } },
                    label = stringResource(R.string.editor_grpc_service),
                    monospace = true
                )
                SwitchRow(
                    title = stringResource(R.string.editor_grpc_multi),
                    subtitle = stringResource(R.string.editor_grpc_multi_hint),
                    checked = options.grpcMultiMode,
                    onCheckedChange = { enabled -> viewModel.updateXray { it.copy(grpcMultiMode = enabled) } }
                )
            }
            XrayTransport.TCP -> {
                SwitchRow(
                    title = stringResource(R.string.editor_tcp_http_header),
                    subtitle = stringResource(R.string.editor_tcp_http_header_hint),
                    checked = options.tcpHttpHeader,
                    onCheckedChange = { enabled -> viewModel.updateXray { it.copy(tcpHttpHeader = enabled) } }
                )
                if (options.tcpHttpHeader) {
                    FormField(
                        value = options.host,
                        onValueChange = { value -> viewModel.updateXray { it.copy(host = value.trim()) } },
                        label = stringResource(R.string.editor_ws_host),
                        keyboardType = KeyboardType.Uri
                    )
                    FormField(
                        value = options.path,
                        onValueChange = { value -> viewModel.updateXray { it.copy(path = value.trim()) } },
                        label = stringResource(R.string.editor_path),
                        placeholder = "/",
                        monospace = true
                    )
                }
            }
            XrayTransport.KCP -> InfoBanner(stringResource(R.string.editor_kcp_hint))
        }
    }

    SectionCard(
        title = stringResource(R.string.editor_section_security),
        icon = Icons.Outlined.Lock,
        accent = Success
    ) {
        val securities = if (trojan) listOf(XraySecurity.TLS, XraySecurity.REALITY) else XraySecurity.entries
        SegmentedSelector(
            options = securities,
            selected = options.security,
            label = { if (it == XraySecurity.NONE) noneLabel else it.label },
            enabled = { it != XraySecurity.REALITY || options.transport.supportsReality },
            onSelect = { security ->
                viewModel.updateXray {
                    it.copy(security = security, flow = if (security == XraySecurity.NONE) "" else it.flow)
                }
            }
        )
        if (!options.transport.supportsReality) {
            Text(
                stringResource(R.string.editor_reality_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        if (options.security == XraySecurity.NONE) {
            InfoBanner(
                text = stringResource(
                    if (options.protocol == XrayProtocol.VLESS) R.string.editor_vless_plain_warning
                    else R.string.editor_vmess_plain_info
                ),
                tone = if (options.protocol == XrayProtocol.VLESS) BannerTone.ERROR else BannerTone.WARNING
            )
        } else {
            FormField(
                value = state.sni,
                onValueChange = viewModel::onSniChange,
                label = stringResource(R.string.editor_sni),
                helper = stringResource(
                    if (options.security == XraySecurity.REALITY) R.string.editor_sni_reality_hint
                    else R.string.editor_sni_tls_hint
                ),
                keyboardType = KeyboardType.Uri
            )
            DropdownField(
                label = stringResource(R.string.editor_fingerprint),
                options = XrayChoices.fingerprints,
                selected = options.fingerprint.ifBlank { XrayChoices.DEFAULT_FINGERPRINT },
                display = { it },
                helper = stringResource(R.string.editor_fingerprint_hint),
                onSelect = { fp -> viewModel.updateXray { it.copy(fingerprint = fp) } }
            )
        }
        if (options.security == XraySecurity.REALITY) {
            FormField(
                value = options.publicKey,
                onValueChange = { value -> viewModel.updateXray { it.copy(publicKey = value.trim()) } },
                label = stringResource(R.string.editor_reality_public_key),
                monospace = true
            )
            FormField(
                value = options.shortId,
                onValueChange = { value -> viewModel.updateXray { it.copy(shortId = value.trim()) } },
                label = stringResource(R.string.editor_reality_short_id),
                helper = stringResource(R.string.editor_reality_short_id_hint),
                monospace = true
            )
        }
        if (options.security == XraySecurity.TLS) {
            DropdownField(
                label = stringResource(R.string.editor_alpn),
                options = (XrayChoices.alpnPresets + options.alpn).distinct(),
                selected = options.alpn,
                display = { it.ifBlank { defaultLabel } },
                onSelect = { alpn -> viewModel.updateXray { it.copy(alpn = alpn) } }
            )
        }
        if (!trojan && options.protocol == XrayProtocol.VLESS) {
            SwitchRow(
                title = stringResource(R.string.editor_vision),
                subtitle = stringResource(
                    if (options.visionAvailable) R.string.editor_vision_hint else R.string.editor_vision_unavailable
                ),
                checked = options.usesVision,
                enabled = options.visionAvailable,
                onCheckedChange = { enabled ->
                    viewModel.updateXray { it.copy(flow = if (enabled) XrayChoices.FLOW_VISION else "") }
                }
            )
        }

        ExpandableBlock(
            title = stringResource(R.string.editor_advanced),
            subtitle = stringResource(R.string.editor_advanced_hint),
            expanded = advanced,
            onToggle = { advanced = !advanced }
        ) {
            if (!trojan && options.protocol == XrayProtocol.VLESS) {
                FormField(
                    value = options.encryption,
                    onValueChange = { value -> viewModel.updateXray { it.copy(encryption = value.trim()) } },
                    label = stringResource(R.string.editor_vless_encryption),
                    helper = stringResource(R.string.editor_vless_encryption_hint),
                    monospace = true
                )
            }
            if (!trojan && options.protocol == XrayProtocol.VMESS) {
                DropdownField(
                    label = stringResource(R.string.editor_vmess_cipher),
                    options = XrayChoices.vmessCiphers,
                    selected = options.vmessCipher,
                    display = { it },
                    onSelect = { cipher -> viewModel.updateXray { it.copy(vmessCipher = cipher) } }
                )
            }
            if (options.transport == XrayTransport.GRPC) {
                FormField(
                    value = options.authority,
                    onValueChange = { value -> viewModel.updateXray { it.copy(authority = value.trim()) } },
                    label = stringResource(R.string.editor_grpc_authority)
                )
            }
            if (options.security == XraySecurity.REALITY) {
                FormField(
                    value = options.spiderX,
                    onValueChange = { value -> viewModel.updateXray { it.copy(spiderX = value.trim()) } },
                    label = stringResource(R.string.editor_reality_spider_x),
                    placeholder = "/",
                    monospace = true
                )
            }
            if (options.security == XraySecurity.TLS) {
                FormField(
                    value = options.pinnedCertSha256,
                    onValueChange = { value -> viewModel.updateXray { it.copy(pinnedCertSha256 = value.trim()) } },
                    label = stringResource(R.string.editor_pinned_cert),
                    helper = stringResource(R.string.editor_pinned_cert_hint),
                    monospace = true
                )
            }
            if (options.extras.isNotEmpty()) {
                Text(
                    stringResource(
                        R.string.editor_preserved_options,
                        options.extras.entries.joinToString(" · ") { "${it.key}=${it.value}" }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

// ── Hysteria2 ────────────────────────────────────────────────────────────

@Composable
private fun HysteriaSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val options = state.hysteria
    var advanced by rememberSaveable { mutableStateOf(false) }
    val defaultLabel = stringResource(R.string.editor_default_value)
    SectionCard(
        title = stringResource(R.string.editor_section_security),
        icon = Icons.Outlined.Lock,
        accent = Success
    ) {
        FormField(
            value = state.sni,
            onValueChange = viewModel::onSniChange,
            label = stringResource(R.string.editor_sni),
            helper = stringResource(R.string.editor_sni_tls_hint),
            keyboardType = KeyboardType.Uri
        )
        SwitchRow(
            title = stringResource(R.string.editor_hy2_obfs),
            subtitle = stringResource(R.string.editor_hy2_obfs_hint),
            checked = options.obfsEnabled,
            onCheckedChange = { enabled -> viewModel.updateHysteria { it.copy(obfsEnabled = enabled) } }
        )
        if (options.obfsEnabled) {
            FormField(
                value = options.obfsPassword,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(obfsPassword = value) } },
                label = stringResource(R.string.editor_hy2_obfs_password),
                keyboardType = KeyboardType.Password,
                visualTransformation = PasswordVisualTransformation()
            )
        }
    }
    SectionCard(
        title = stringResource(R.string.editor_section_performance),
        icon = Icons.Outlined.Speed
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            FormField(
                value = options.upMbps,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(upMbps = value.trim()) } },
                label = stringResource(R.string.editor_hy2_up),
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
            FormField(
                value = options.downMbps,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(downMbps = value.trim()) } },
                label = stringResource(R.string.editor_hy2_down),
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
        }
        Text(stringResource(R.string.editor_hy2_bandwidth_hint), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        FormField(
            value = options.hopPorts,
            onValueChange = { value -> viewModel.updateHysteria { it.copy(hopPorts = value) } },
            label = stringResource(R.string.editor_hy2_ports),
            placeholder = "20000-30000",
            monospace = true
        )
        if (options.hopPorts.isNotBlank()) {
            FormField(
                value = options.hopInterval,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(hopInterval = value.trim()) } },
                label = stringResource(R.string.editor_hy2_interval),
                placeholder = "30"
            )
        }
        ExpandableBlock(
            title = stringResource(R.string.editor_advanced),
            expanded = advanced,
            onToggle = { advanced = !advanced }
        ) {
            DropdownField(
                label = stringResource(R.string.editor_fingerprint),
                options = listOf("") + XrayChoices.fingerprints,
                selected = options.fingerprint,
                display = { it.ifBlank { defaultLabel } },
                onSelect = { fp -> viewModel.updateHysteria { it.copy(fingerprint = fp) } }
            )
            FormField(
                value = options.alpn,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(alpn = value.trim()) } },
                label = stringResource(R.string.editor_alpn),
                placeholder = "h3"
            )
            FormField(
                value = options.pinnedCertSha256,
                onValueChange = { value -> viewModel.updateHysteria { it.copy(pinnedCertSha256 = value.trim()) } },
                label = stringResource(R.string.editor_pinned_cert),
                helper = stringResource(R.string.editor_pinned_cert_hint),
                monospace = true
            )
        }
    }
}

// ── TUIC (sing-box) ──────────────────────────────────────────────────────

@Composable
private fun TuicSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val options = state.tuic
    SectionCard(
        title = stringResource(R.string.editor_section_transport),
        subtitle = stringResource(R.string.tuic_section_hint),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        FieldCaption(stringResource(R.string.tuic_congestion))
        SegmentedSelector(
            options = TuicCongestion.entries,
            selected = options.congestion,
            label = { it.label },
            onSelect = { cc -> viewModel.updateTuic { it.copy(congestion = cc) } }
        )
        FieldCaption(stringResource(R.string.tuic_udp_relay))
        SegmentedSelector(
            options = TuicUdpRelay.entries,
            selected = options.udpRelay,
            label = { it.label },
            onSelect = { urm -> viewModel.updateTuic { it.copy(udpRelay = urm) } }
        )
        FormField(
            value = options.alpn,
            onValueChange = { value -> viewModel.updateTuic { it.copy(alpn = value.trim()) } },
            label = stringResource(R.string.editor_alpn),
            placeholder = "h3"
        )
        SwitchRow(
            title = stringResource(R.string.tuic_zero_rtt),
            subtitle = stringResource(R.string.tuic_zero_rtt_hint),
            checked = options.zeroRtt,
            onCheckedChange = { checked -> viewModel.updateTuic { it.copy(zeroRtt = checked) } }
        )
        SwitchRow(
            title = stringResource(R.string.tuic_allow_insecure),
            subtitle = stringResource(R.string.tuic_allow_insecure_hint),
            checked = options.allowInsecure,
            onCheckedChange = { checked -> viewModel.updateTuic { it.copy(allowInsecure = checked) } }
        )
    }
}

// ── SSH and TLS proxies ──────────────────────────────────────────────────

@Composable
private fun SshTransportSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val mode = state.selectedMode
    val hasOptions = mode.isSsh || mode.usesTls || mode.requiresPayload || mode.requiresProxy || mode.isTlsProxy
    if (hasOptions) SectionCard(
        title = stringResource(R.string.editor_section_transport),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        if (mode.isTlsProxy || mode.requiresSni) {
            FormField(
                value = state.sni,
                onValueChange = viewModel::onSniChange,
                label = stringResource(R.string.editor_sni),
                helper = stringResource(
                    if (mode.isSsh && state.selectedTlsVerificationMode == TlsVerificationMode.CUSTOM_SNI) {
                        R.string.editor_sni_custom_hint
                    } else {
                        R.string.editor_sni_strict_hint
                    }
                ),
                keyboardType = KeyboardType.Uri
            )
        }
        if (mode.isSsh && mode.usesTls) {
            SwitchRow(
                title = stringResource(R.string.editor_ssh_tls_compat),
                subtitle = stringResource(
                    if (state.selectedTlsVerificationMode == TlsVerificationMode.CUSTOM_SNI) {
                        R.string.editor_ssh_tls_compat_on
                    } else {
                        R.string.editor_ssh_tls_compat_off
                    }
                ),
                checked = state.selectedTlsVerificationMode == TlsVerificationMode.CUSTOM_SNI,
                onCheckedChange = viewModel::onCustomSniCompatibilityChange
            )
            if (state.selectedTlsVerificationMode == TlsVerificationMode.CUSTOM_SNI) {
                InfoBanner(stringResource(R.string.editor_ssh_tls_compat_warning), tone = BannerTone.WARNING)
            }
        }
        if (mode.requiresProxy) {
            FieldCaption(stringResource(R.string.editor_caption_proxy))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                FormField(
                    value = state.proxyHost,
                    onValueChange = viewModel::onProxyHostChange,
                    label = stringResource(R.string.editor_proxy_host),
                    keyboardType = KeyboardType.Uri,
                    modifier = Modifier.weight(0.68f)
                )
                FormField(
                    value = state.proxyPort,
                    onValueChange = viewModel::onProxyPortChange,
                    label = stringResource(R.string.editor_port),
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(0.32f)
                )
            }
            SegmentedSelector(
                options = listOf("http", "socks5"),
                selected = state.proxyType.ifBlank { "http" },
                label = { if (it == "http") "HTTP CONNECT" else "SOCKS5" },
                onSelect = viewModel::onProxyTypeChange
            )
        }
        if (mode.isWebSocket) {
            InfoBanner(stringResource(R.string.ws_hint), tone = BannerTone.INFO)
            OutlinedButton(onClick = viewModel::resetWebSocketPayload, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Autorenew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(Dimens.SpaceSM))
                Text(stringResource(R.string.ws_reset_payload))
            }
        }
        if (mode.requiresPayload) {
            AdvancedPayloadEditor(
                payload = state.payload,
                host = state.host,
                port = state.port.toIntOrNull() ?: 443,
                sni = state.sni,
                proxyHost = state.proxyHost,
                proxyPort = state.proxyPort.toIntOrNull() ?: 0,
                onPayloadChange = viewModel::onPayloadChange
            )
        }
        if (mode.isSsh) {
            FieldCaption(stringResource(R.string.udpgw_caption))
            FormField(
                value = state.udpgw,
                onValueChange = viewModel::onUdpgwChange,
                label = stringResource(R.string.udpgw_label),
                placeholder = "127.0.0.1:7300",
                helper = stringResource(R.string.udpgw_hint),
                keyboardType = KeyboardType.Uri,
                monospace = true
            )
        }
    }
}

@Composable
private fun OpenVpnSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var readError by rememberSaveable { mutableStateOf<String?>(null) }
    val unreadable = stringResource(R.string.openvpn_err_read)
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val loaded = runCatching {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().takeIf { it.size <= 512 * 1024 }
            } ?: error("too large")
            bytes.toString(Charsets.UTF_8) to name
        }.getOrNull()
        if (loaded == null) {
            readError = unreadable
        } else {
            readError = null
            viewModel.onOvpnChange(loaded.first, loaded.second)
        }
    }
    val parsed = remember(state.payload) {
        if (state.payload.isBlank()) null
        else runCatching { com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig.parse(state.payload) }
    }
    SectionCard(
        title = stringResource(R.string.openvpn_section),
        subtitle = stringResource(R.string.openvpn_section_hint),
        icon = Icons.Outlined.Dns
    ) {
        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(Dimens.SpaceSM))
            Text(stringResource(R.string.openvpn_pick_file))
        }
        readError?.let { InfoBanner(it, tone = BannerTone.ERROR) }
        parsed?.onSuccess { config ->
            val first = config.remotes.first()
            ValueRow(stringResource(R.string.openvpn_server), "${first.host}:${first.port}")
            ValueRow(stringResource(R.string.openvpn_transport), config.transportSummary())
            ValueRow(
                stringResource(R.string.openvpn_authentication),
                when {
                    config.hasClientCertificate() && config.authUserPass -> stringResource(R.string.openvpn_auth_both)
                    config.hasClientCertificate() -> stringResource(R.string.openvpn_auth_cert)
                    else -> stringResource(R.string.openvpn_auth_password)
                }
            )
            if (config.remotes.size > 1) {
                ValueRow(stringResource(R.string.openvpn_alternatives), (config.remotes.size - 1).toString())
            }
            config.warnings.take(4).forEach { warning -> InfoBanner(warning, tone = BannerTone.WARNING) }
        }?.onFailure { failure ->
            InfoBanner(failure.message ?: unreadable, tone = BannerTone.ERROR)
        }
        FormField(
            value = state.payload,
            onValueChange = { viewModel.onOvpnChange(it) },
            label = stringResource(R.string.openvpn_profile_text),
            helper = stringResource(R.string.openvpn_profile_text_hint),
            singleLine = false,
            minLines = 5,
            monospace = true
        )
    }
}

@Composable
private fun OpenVpnTransportSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    var enabled by rememberSaveable {
        mutableStateOf(state.proxyHost.isNotBlank() || state.transportPayload.isNotBlank())
    }
    val remote = remember(state.payload) {
        runCatching { com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig.parse(state.payload).remotes.first() }.getOrNull()
    }
    SectionCard(
        title = stringResource(R.string.openvpn_transport_section),
        subtitle = stringResource(R.string.openvpn_transport_section_hint),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        SwitchRow(
            title = stringResource(R.string.openvpn_transport_switch),
            subtitle = stringResource(R.string.openvpn_transport_switch_hint),
            checked = enabled,
            onCheckedChange = { checked ->
                enabled = checked
                if (!checked) viewModel.clearOpenVpnTransport()
            }
        )
        if (enabled) {
            if (remote != null && !remote.tcp) {
                InfoBanner(stringResource(R.string.openvpn_err_proxy_udp), tone = BannerTone.WARNING)
            }
            FieldCaption(stringResource(R.string.editor_caption_proxy))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                FormField(
                    value = state.proxyHost,
                    onValueChange = viewModel::onProxyHostChange,
                    label = stringResource(R.string.editor_proxy_host),
                    keyboardType = KeyboardType.Uri,
                    modifier = Modifier.weight(0.68f)
                )
                FormField(
                    value = state.proxyPort,
                    onValueChange = viewModel::onProxyPortChange,
                    label = stringResource(R.string.editor_port),
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(0.32f)
                )
            }
            SegmentedSelector(
                options = listOf("http", "socks5"),
                selected = state.proxyType.ifBlank { "http" },
                label = { if (it == "http") "HTTP CONNECT" else "SOCKS5" },
                onSelect = viewModel::onProxyTypeChange
            )
            AdvancedPayloadEditor(
                payload = state.transportPayload,
                host = remote?.host ?: "",
                port = remote?.port ?: 443,
                sni = remote?.host ?: "",
                proxyHost = state.proxyHost,
                proxyPort = state.proxyPort.toIntOrNull() ?: 0,
                onPayloadChange = viewModel::onTransportPayloadChange
            )
        }
    }
}

@Composable
private fun SlowDnsSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val options = state.slowDns
    SectionCard(
        title = stringResource(R.string.slowdns_section),
        subtitle = stringResource(R.string.slowdns_section_hint),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        FormField(
            value = options.publicKey,
            onValueChange = { value -> viewModel.updateSlowDns { it.copy(publicKey = value.trim()) } },
            label = stringResource(R.string.slowdns_pubkey),
            helper = stringResource(R.string.slowdns_pubkey_hint),
            monospace = true,
            singleLine = false,
            minLines = 2
        )
        FieldCaption(stringResource(R.string.slowdns_transport))
        SegmentedSelector(
            options = DnsTransport.entries,
            selected = options.transport,
            label = { it.label },
            onSelect = { transport ->
                viewModel.updateSlowDns {
                    it.copy(
                        transport = transport,
                        resolver = when (transport) {
                            DnsTransport.DOH -> if (it.resolver.startsWith("https://")) it.resolver else "https://dns.google/dns-query"
                            DnsTransport.DOT -> if (it.resolver.startsWith("https://") || it.resolver.endsWith(":53")) "dns.google:853" else it.resolver
                            DnsTransport.UDP -> if (it.resolver.startsWith("https://") || it.resolver.endsWith(":853")) SlowDnsOptions.DEFAULT_RESOLVER else it.resolver
                        }
                    )
                }
            }
        )
        FormField(
            value = options.resolver,
            onValueChange = { value -> viewModel.updateSlowDns { it.copy(resolver = value.trim()) } },
            label = stringResource(R.string.slowdns_resolver),
            helper = stringResource(
                when (options.transport) {
                    DnsTransport.DOH -> R.string.slowdns_resolver_doh_hint
                    DnsTransport.DOT -> R.string.slowdns_resolver_dot_hint
                    DnsTransport.UDP -> R.string.slowdns_resolver_udp_hint
                }
            ),
            keyboardType = KeyboardType.Uri,
            monospace = true
        )
    }
}

@Composable
private fun WireGuardSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    val options = state.wireGuard
    var advanced by rememberSaveable { mutableStateOf(false) }
    SectionCard(
        title = stringResource(R.string.wireguard_section),
        subtitle = stringResource(R.string.wireguard_section_hint),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        FormField(
            value = options.peerPublicKey,
            onValueChange = { value -> viewModel.updateWireGuard { it.copy(peerPublicKey = value.trim()) } },
            label = stringResource(R.string.wireguard_peer_key),
            monospace = true
        )
        FormField(
            value = options.address,
            onValueChange = { value -> viewModel.updateWireGuard { it.copy(address = value) } },
            label = stringResource(R.string.wireguard_address),
            helper = stringResource(R.string.wireguard_address_hint),
            placeholder = "10.0.0.2/32",
            keyboardType = KeyboardType.Uri,
            monospace = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            FormField(
                value = options.mtu,
                onValueChange = { value -> viewModel.updateWireGuard { it.copy(mtu = value.filter(Char::isDigit).take(4)) } },
                label = "MTU",
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f)
            )
            FormField(
                value = options.keepAlive,
                onValueChange = { value -> viewModel.updateWireGuard { it.copy(keepAlive = value.filter(Char::isDigit).take(5)) } },
                label = stringResource(R.string.wireguard_keepalive),
                placeholder = "25",
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f)
            )
        }
        SwitchRow(
            title = stringResource(R.string.wireguard_advanced),
            subtitle = stringResource(R.string.wireguard_advanced_hint),
            checked = advanced,
            onCheckedChange = { advanced = it }
        )
        if (advanced) {
            FormField(
                value = options.presharedKey,
                onValueChange = { value -> viewModel.updateWireGuard { it.copy(presharedKey = value.trim()) } },
                label = stringResource(R.string.wireguard_preshared),
                monospace = true
            )
            FormField(
                value = options.allowedIps,
                onValueChange = { value -> viewModel.updateWireGuard { it.copy(allowedIps = value) } },
                label = stringResource(R.string.wireguard_allowed_ips),
                keyboardType = KeyboardType.Uri,
                monospace = true
            )
            FormField(
                value = options.reserved,
                onValueChange = { value -> viewModel.updateWireGuard { it.copy(reserved = value.trim()) } },
                label = stringResource(R.string.wireguard_reserved),
                helper = stringResource(R.string.wireguard_reserved_hint),
                placeholder = "0,0,0",
                monospace = true
            )
        }
    }
}

@Composable
private fun DnsttSection(state: CreateEditUiState, viewModel: CreateEditViewModel) {
    SectionCard(
        title = stringResource(R.string.editor_section_transport),
        icon = Icons.Outlined.SettingsEthernet
    ) {
        FormField(
            value = state.payload,
            onValueChange = viewModel::onPayloadChange,
            label = stringResource(R.string.editor_dnstt_json),
            helper = stringResource(R.string.editor_dnstt_json_hint),
            singleLine = false,
            minLines = 6,
            monospace = true
        )
    }
}

// ── Metadata ─────────────────────────────────────────────────────────────

@Composable
private fun MetadataSection(state: CreateEditUiState, viewModel: CreateEditViewModel, onPreview: () -> Unit) {
    SectionCard(
        title = stringResource(R.string.editor_section_metadata),
        icon = Icons.Outlined.BookmarkBorder,
        accent = Warning
    ) {
        FormField(
            value = state.tags,
            onValueChange = viewModel::onTagsChange,
            label = stringResource(R.string.editor_tags),
            helper = stringResource(R.string.editor_tags_hint)
        )
        FormField(
            value = state.noteHtml,
            onValueChange = viewModel::onNoteHtmlChange,
            label = stringResource(R.string.editor_note),
            helper = stringResource(R.string.editor_note_hint),
            singleLine = false,
            minLines = 4
        )
        TextButton(onClick = onPreview, enabled = state.noteHtml.isNotBlank()) {
            Text(stringResource(R.string.editor_note_preview), color = BrandCyan)
        }
        SwitchRow(
            title = stringResource(R.string.editor_enabled),
            subtitle = stringResource(R.string.editor_enabled_hint),
            checked = state.enabled,
            onCheckedChange = viewModel::onEnabledChange
        )
    }
}

// ── Link import dialog ───────────────────────────────────────────────────

@Composable
private fun ImportLinkDialog(onDismiss: () -> Unit, onApply: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var text by rememberSaveable { mutableStateOf(clipboard.getText()?.text.orEmpty().trim().take(16 * 1024)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text(stringResource(R.string.editor_import_link), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                Text(
                    stringResource(R.string.editor_import_link_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                FormField(
                    value = text,
                    onValueChange = { text = it },
                    label = stringResource(R.string.editor_import_link_field),
                    singleLine = false,
                    minLines = 4,
                    monospace = true,
                    modifier = Modifier.background(SurfaceDark)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.editor_import_link_apply), color = BrandCyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel_action)) }
        },
        modifier = Modifier.padding(vertical = Dimens.SpaceSM)
    )
}

// ── SSH method picker ────────────────────────────────────────────────────

/** Components that make up each SSH method, shown as chips. */
private fun sshComponents(mode: ConnectionMode): List<String> = buildList {
    add("SSH")
    if (mode.usesTls) add("SSL/TLS")
    if (mode.isWebSocket) add("WebSocket") else if (mode.requiresPayload) add("Payload")
    if (mode.requiresProxy) add("Proxy")
}

@Composable
private fun SshMethodPicker(
    selected: ConnectionMode,
    options: List<ConnectionMode>,
    onSelect: (ConnectionMode) -> Unit
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(com.ghostnexora.vpn.ui.theme.ControlShape)
            .background(com.ghostnexora.vpn.ui.theme.PrimaryContainer)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { open = true }
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.editor_ssh_variant),
                style = MaterialTheme.typography.labelMedium,
                color = com.ghostnexora.vpn.ui.theme.OnPrimaryContainer.copy(alpha = 0.8f)
            )
            Text(
                selected.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
            )
            ComponentChips(sshComponents(selected), onAccent = true)
        }
        Icon(
            Icons.Filled.UnfoldMore,
            contentDescription = stringResource(R.string.editor_ssh_variant_choose),
            tint = com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
        )
    }

    if (open) {
        val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = sheetState,
            containerColor = SurfaceDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.ScreenPadding)
                    .padding(bottom = Dimens.SpaceXXL),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
            ) {
                Text(
                    stringResource(R.string.editor_ssh_variant_choose),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    stringResource(R.string.editor_ssh_variant_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                options.forEach { option ->
                    val isSelected = option == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(com.ghostnexora.vpn.ui.theme.ControlShape)
                            .background(
                                if (isSelected) com.ghostnexora.vpn.ui.theme.PrimaryContainer
                                else com.ghostnexora.vpn.ui.theme.SurfaceDim
                            )
                            .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) {
                                onSelect(option)
                                open = false
                            }
                            .padding(Dimens.SpaceLG),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                option.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = if (isSelected) com.ghostnexora.vpn.ui.theme.OnPrimaryContainer else TextPrimary
                            )
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) {
                                    com.ghostnexora.vpn.ui.theme.OnPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    TextSecondary
                                }
                            )
                            ComponentChips(sshComponents(option), onAccent = isSelected)
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComponentChips(items: List<String>, onAccent: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            Text(
                item,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (onAccent) com.ghostnexora.vpn.ui.theme.OnPrimaryContainer.copy(alpha = 0.16f)
                        else BrandCyan.copy(alpha = 0.14f)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = if (onAccent) com.ghostnexora.vpn.ui.theme.OnPrimaryContainer else BrandCyan
            )
        }
    }
}
