@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.settings

import android.Manifest
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import com.ghostnexora.vpn.util.AppLanguage
import com.ghostnexora.vpn.util.DeviceIdentity
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ghostnexora.vpn.ui.theme.AccentColor
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.ControlShape
import com.ghostnexora.vpn.ui.theme.HeaderChip
import com.ghostnexora.vpn.ui.theme.HeaderAction
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import androidx.compose.material.icons.filled.Menu
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.NavRow
import com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
import com.ghostnexora.vpn.ui.theme.PrimaryContainer
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.SuccessDim
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.UiPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import com.ghostnexora.vpn.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.BuildConfig
import com.ghostnexora.vpn.data.model.DnsMode
import com.ghostnexora.vpn.data.model.IpMode
import com.ghostnexora.vpn.data.model.NetworkPreferences
import com.ghostnexora.vpn.diagnostics.DiagnosticStatus
import com.ghostnexora.vpn.ui.theme.NeonRed
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.GhostButton
import com.ghostnexora.vpn.ui.theme.GhostCard
import com.ghostnexora.vpn.ui.theme.NeonAmber
import com.ghostnexora.vpn.ui.theme.NeonCyan
import com.ghostnexora.vpn.ui.theme.NeonGreen
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.util.AppIcon
import com.ghostnexora.vpn.util.AppIconManager
import com.ghostnexora.vpn.util.PermissionHelper

@Composable
fun SettingsScreen(
    onOpenMenu: () -> Unit = {},
    onOpenLanguage: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var showClearLogs by remember { mutableStateOf(false) }
    var showLogsLimit by remember { mutableStateOf(false) }
    var showClearHosts by remember { mutableStateOf(false) }
    var showIpMode by remember { mutableStateOf(false) }
    var showMtu by remember { mutableStateOf(false) }
    var showDnsMode by remember { mutableStateOf(false) }
    var showCustomDns by remember { mutableStateOf(false) }
    var showReconnectLimit by remember { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    var currentIcon by remember { mutableStateOf(AppIconManager.current(context)) }
    var customDnsPrimary by remember { mutableStateOf(state.networkPreferences.customDnsPrimary) }
    var customDnsSecondary by remember { mutableStateOf(state.networkPreferences.customDnsSecondary) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { viewModel.refreshPermissions() }
    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { viewModel.refreshPermissions() }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbar) },
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.settings_title),
                icon = Icons.Filled.Settings,
                actions = {
                    HeaderAction(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.nav_open),
                        onClick = onOpenMenu,
                        container = SurfaceVariant,
                        tint = TextPrimary
                    )
                }
            )
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            SettingsSection(stringResource(R.string.settings_section_personalization), Icons.Outlined.Palette) {
                NavRow(
                    title = stringResource(R.string.settings_language),
                    subtitle = stringResource(AppLanguage.current(context).labelRes),
                    icon = Icons.Outlined.Translate,
                    onClick = onOpenLanguage
                )
                SwitchSetting(
                    stringResource(R.string.settings_amoled),
                    stringResource(R.string.settings_amoled_desc),
                    UiPreferences.amoled
                ) { UiPreferences.updateAmoled(it) }
                AccentPicker()
                NavRow(
                    title = stringResource(R.string.settings_app_icon),
                    subtitle = stringResource(currentIcon.labelRes),
                    icon = Icons.Outlined.Wallpaper,
                    onClick = { showIconPicker = true }
                )
                SwitchSetting(
                    stringResource(R.string.settings_animations),
                    stringResource(R.string.settings_animations_desc),
                    UiPreferences.animations
                ) { UiPreferences.updateAnimations(it) }
            }

            SettingsSection(stringResource(R.string.settings_device_id), Icons.Outlined.Fingerprint) {
                val deviceId = remember { DeviceIdentity.id(context) }
                val copiedMessage = stringResource(R.string.settings_device_id_copied)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ControlShape)
                        .background(SurfaceDim)
                        .padding(start = Dimens.SpaceLG, end = Dimens.SpaceSM, top = Dimens.SpaceMD, bottom = Dimens.SpaceMD),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_device_id),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            deviceId,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                            color = TextSecondary
                        )
                    }
                    HeaderAction(
                        icon = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.settings_device_id_copy),
                        onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(deviceId))
                            scope.launch { snackbar.showSnackbar(copiedMessage) }
                        },
                        container = PrimaryContainer,
                        tint = OnPrimaryContainer
                    )
                }
                Text(
                    stringResource(R.string.settings_device_id_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceXS)
                )
            }

            SettingsSection(stringResource(R.string.settings_section_protection), Icons.Outlined.Shield) {
                InfoBanner(
                    title = stringResource(R.string.settings_secure_storage),
                    text = stringResource(R.string.settings_secure_storage_desc),
                    tone = BannerTone.SUCCESS
                )
                SwitchSetting(
                    "Kill Switch",
                    stringResource(R.string.settings_kill_switch_desc),
                    state.killSwitch
                ) { viewModel.toggleKillSwitch() }
                SwitchSetting(
                    stringResource(R.string.settings_auto_reconnect),
                    stringResource(R.string.settings_auto_reconnect_desc),
                    state.autoReconnect
                ) { viewModel.toggleAutoReconnect() }
                InfoRow(stringResource(R.string.settings_trusted_ssh), state.knownHostCount.toString())
                NavRow(
                    title = stringResource(R.string.settings_reset_ssh),
                    icon = Icons.Outlined.DeleteSweep,
                    onClick = { showClearHosts = true }
                )
            }

            SettingsSection(stringResource(R.string.settings_section_engine), Icons.Outlined.Tune) {
                ListSetting(stringResource(R.string.settings_ip_mode), state.networkPreferences.ipMode.label, Icons.Outlined.Language) { showIpMode = true }
                ListSetting("MTU", state.networkPreferences.validatedMtu.toString(), Icons.Outlined.Straighten) { showMtu = true }
                SwitchSetting(
                    stringResource(R.string.vpn_dns_enabled),
                    stringResource(R.string.vpn_dns_next_session),
                    state.networkPreferences.vpnDnsEnabled
                ) { viewModel.setVpnDnsEnabled(it) }
                if (state.networkPreferences.vpnDnsEnabled) {
                    ListSetting("DNS", state.networkPreferences.dnsMode.label, Icons.Outlined.Dns) { showDnsMode = true }
                }
                if (state.networkPreferences.vpnDnsEnabled && state.networkPreferences.dnsMode == DnsMode.CUSTOM) {
                    InfoRow(stringResource(R.string.settings_dns_primary), state.networkPreferences.customDnsPrimary)
                    InfoRow(stringResource(R.string.settings_dns_secondary), state.networkPreferences.customDnsSecondary.ifBlank { stringResource(R.string.settings_not_set) })
                }
                ListSetting(
                    stringResource(R.string.settings_reconnect_attempts),
                    state.networkPreferences.validatedReconnectAttempts.toString(),
                    Icons.Outlined.Sync
                ) { showReconnectLimit = true }
                Text(
                    stringResource(R.string.settings_engine_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceXS)
                )
                GhostButton(
                    text = if (state.diagnosticRunning) stringResource(R.string.settings_diagnostics_running) else stringResource(R.string.settings_diagnostics_run),
                    onClick = viewModel::runDiagnostics,
                    enabled = !state.diagnosticRunning,
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.diagnosticRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(Dimens.SpaceMD),
                        horizontalArrangement = Arrangement.Center
                    ) { CircularProgressIndicator(color = NeonCyan) }
                }
                state.diagnosticSteps.forEach { step ->
                    val color = when (step.status) {
                        DiagnosticStatus.PASSED -> NeonGreen
                        DiagnosticStatus.FAILED -> NeonRed
                        DiagnosticStatus.SKIPPED -> TextSecondary
                        DiagnosticStatus.RUNNING -> NeonCyan
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(ControlShape)
                            .background(SurfaceDim)
                            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD)
                    ) {
                        Text("${step.id} · ${step.label}", color = color, fontWeight = FontWeight.SemiBold)
                        Text(step.detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        step.errorCode?.let { Text(stringResource(R.string.settings_code, it), color = color, style = MaterialTheme.typography.labelSmall) }
                        step.solution?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                state.diagnosticReport?.let { report ->
                    InfoBanner(
                        text = stringResource(if (report.successful) R.string.settings_diagnostics_passed else R.string.settings_diagnostics_failed),
                        tone = if (report.successful) BannerTone.SUCCESS else BannerTone.ERROR
                    )
                    TextButton(onClick = viewModel::clearDiagnosticReport) { Text(stringResource(R.string.settings_diagnostics_clear)) }
                }
            }

            SettingsSection(stringResource(R.string.settings_section_permissions), Icons.Outlined.AdminPanelSettings) {
                PermissionAccessRow(
                    title = stringResource(R.string.settings_notifications),
                    description = stringResource(R.string.settings_notifications_desc),
                    granted = state.permissionStatus.notification,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.refreshPermissions()
                        }
                    }
                )
                PermissionAccessRow(
                    title = stringResource(R.string.settings_battery),
                    description = stringResource(R.string.settings_battery_desc),
                    granted = state.permissionStatus.battery,
                    onClick = {
                        batteryLauncher.launch(PermissionHelper.batteryOptimizationIntent(context))
                    }
                )
                PermissionAccessRow(
                    title = stringResource(R.string.settings_overlay),
                    description = stringResource(R.string.settings_overlay_desc),
                    granted = state.permissionStatus.overlay,
                    onClick = {
                        overlayLauncher.launch(PermissionHelper.overlayPermissionIntent(context))
                    }
                )
            }

            SettingsSection(stringResource(R.string.settings_section_general), Icons.Outlined.Widgets) {
                SwitchSetting(
                    stringResource(R.string.settings_floating),
                    stringResource(R.string.settings_floating_desc),
                    state.floatingWindow
                ) { viewModel.toggleFloatingWindow() }
                SwitchSetting(
                    stringResource(R.string.settings_notifications),
                    stringResource(R.string.settings_notifications_toggle_desc),
                    state.notifications
                ) { viewModel.toggleNotifications() }
            }

            SettingsSection(stringResource(R.string.settings_section_logs), Icons.Outlined.Description) {
                ListSetting(stringResource(R.string.settings_logs_max), state.logsMaxEntries.toString(), Icons.Outlined.FormatListNumbered) { showLogsLimit = true }
                Text(
                    stringResource(R.string.settings_logs_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceXS)
                )
                NavRow(
                    title = stringResource(R.string.settings_logs_clear),
                    icon = Icons.Outlined.DeleteSweep,
                    onClick = { showClearLogs = true }
                )
            }

            SettingsSection(stringResource(R.string.settings_section_about), Icons.Outlined.Info) {
                InfoRow(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                InfoRow(stringResource(R.string.settings_developed_by), "Ghost Developer")
                TelegramRow(
                    handle = "@Gh0stDeveloper",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Gh0stDeveloper"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                )
            }
            Spacer(Modifier.height(Dimens.Space3XL))
        }
    }

    if (showLogsLimit) {
        AlertDialog(
            onDismissRequest = { showLogsLimit = false },
            title = { Text(stringResource(R.string.settings_logs_max_title)) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(250, 500, 1000).forEach { value ->
                        AssistChip(
                            onClick = {
                                viewModel.setLogsMaxEntries(value)
                                showLogsLimit = false
                            },
                            label = { Text(value.toString()) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setLogsMaxEntries(2000)
                    showLogsLimit = false
                }) { Text("2000") }
            },
            dismissButton = { TextButton(onClick = { showLogsLimit = false }) { Text(stringResource(R.string.settings_close)) } }
        )
    }

    if (showClearLogs) {
        AlertDialog(
            onDismissRequest = { showClearLogs = false },
            title = { Text(stringResource(R.string.settings_logs_clear)) },
            text = { Text(stringResource(R.string.settings_logs_clear_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearLogs()
                    showClearLogs = false
                }) { Text(stringResource(R.string.settings_clear), color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { showClearLogs = false }) { Text(stringResource(R.string.settings_cancel)) } }
        )
    }

    if (showClearHosts) {
        AlertDialog(
            onDismissRequest = { showClearHosts = false },
            icon = { Icon(Icons.Filled.DeleteSweep, null) },
            title = { Text(stringResource(R.string.settings_reset_ssh_title)) },
            text = { Text(stringResource(R.string.settings_reset_ssh_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearKnownHosts()
                    showClearHosts = false
                }) { Text(stringResource(R.string.settings_reset), color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { showClearHosts = false }) { Text(stringResource(R.string.settings_cancel)) } }
        )
    }
    if (showIpMode) {
        AlertDialog(
            onDismissRequest = { showIpMode = false },
            title = { Text(stringResource(R.string.settings_ip_mode)) },
            text = { Column { IpMode.entries.forEach { mode -> TextButton(onClick = { viewModel.setIpMode(mode); showIpMode = false }) { Text(mode.label) } } } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showIpMode = false }) { Text(stringResource(R.string.settings_close)) } }
        )
    }

    if (showMtu) {
        AlertDialog(
            onDismissRequest = { showMtu = false },
            title = { Text("TUN MTU") },
            text = { Column { NetworkPreferences.MTU_PRESETS.forEach { value -> TextButton(onClick = { viewModel.setTunMtu(value); showMtu = false }) { Text(value.toString()) } } } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showMtu = false }) { Text(stringResource(R.string.settings_close)) } }
        )
    }

    if (showDnsMode) {
        AlertDialog(
            onDismissRequest = { showDnsMode = false },
            title = { Text(stringResource(R.string.settings_dns_mode)) },
            text = { Column { DnsMode.entries.forEach { mode -> TextButton(onClick = { if (mode == DnsMode.CUSTOM) { customDnsPrimary = state.networkPreferences.customDnsPrimary; customDnsSecondary = state.networkPreferences.customDnsSecondary; showCustomDns = true } else viewModel.setDnsMode(mode); showDnsMode = false }) { Text(mode.label) } } } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showDnsMode = false }) { Text(stringResource(R.string.settings_close)) } }
        )
    }

    if (showCustomDns) {
        AlertDialog(
            onDismissRequest = { showCustomDns = false },
            title = { Text(stringResource(R.string.settings_dns_custom)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = customDnsPrimary, onValueChange = { customDnsPrimary = it }, label = { Text(stringResource(R.string.settings_resolver_primary)) }, singleLine = true)
                    OutlinedTextField(value = customDnsSecondary, onValueChange = { customDnsSecondary = it }, label = { Text(stringResource(R.string.settings_resolver_secondary)) }, singleLine = true)
                    Text(stringResource(R.string.settings_resolver_hint), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.setCustomDns(customDnsPrimary, customDnsSecondary); showCustomDns = false }) { Text(stringResource(R.string.settings_save)) } },
            dismissButton = { TextButton(onClick = { showCustomDns = false }) { Text(stringResource(R.string.settings_cancel)) } }
        )
    }

    if (showReconnectLimit) {
        AlertDialog(
            onDismissRequest = { showReconnectLimit = false },
            title = { Text(stringResource(R.string.settings_reconnect_attempts)) },
            text = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(3, 5, 8, 12).forEach { value -> AssistChip(onClick = { viewModel.setReconnectMaxAttempts(value); showReconnectLimit = false }, label = { Text(value.toString()) }) } } },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showReconnectLimit = false }) { Text(stringResource(R.string.settings_close)) } }
        )
    }

    if (showIconPicker) {
        AppIconDialog(
            current = currentIcon,
            onPick = { icon ->
                AppIconManager.apply(context, icon)
                currentIcon = icon
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
    }

}

@Composable
private fun PermissionAccessRow(
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .clickable(enabled = !granted, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
            contentDescription = null,
            tint = if (granted) NeonGreen else NeonAmber
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        HeaderChip(
            text = stringResource(if (granted) R.string.settings_granted else R.string.settings_open),
            container = if (granted) SuccessDim else PrimaryContainer,
            content = if (granted) TextPrimary else OnPrimaryContainer
        )
    }
}

@Composable
private fun AccentPicker() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Text(
            stringResource(R.string.settings_accent),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            AccentColor.entries.forEach { accent ->
                val selected = UiPreferences.accent == accent
                val label = stringResource(accent.labelRes)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(accent.swatch)
                        .then(if (selected) Modifier.border(3.dp, TextPrimary, CircleShape) else Modifier)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { UiPreferences.updateAccent(accent) }
                        )
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun TelegramRow(handle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PrimaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_telegram),
                contentDescription = null,
                tint = OnPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                "Telegram",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(handle, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = TextTertiary)
    }
}
