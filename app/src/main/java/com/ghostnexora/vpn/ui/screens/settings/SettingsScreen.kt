@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.res.stringResource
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
import com.ghostnexora.vpn.util.PermissionHelper

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onCheckUpdates: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var showClearLogs by remember { mutableStateOf(false) }
    var showLogsLimit by remember { mutableStateOf(false) }
    var showClearHosts by remember { mutableStateOf(false) }
    var showIpMode by remember { mutableStateOf(false) }
    var showMtu by remember { mutableStateOf(false) }
    var showDnsMode by remember { mutableStateOf(false) }
    var showCustomDns by remember { mutableStateOf(false) }
    var showReconnectLimit by remember { mutableStateOf(false) }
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
    val installLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { viewModel.refreshPermissions() }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.settings_title), fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.settings_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark)
            )
        },
        containerColor = BackgroundDark
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundDark)
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXL)
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                TextButton(onClick = {
                    val intent = android.content.Intent(
                        android.provider.Settings.ACTION_APP_LOCALE_SETTINGS,
                        android.net.Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                }) {
                    Text(stringResource(R.string.settings_language_device))
                }
            }
            SettingsSection(stringResource(R.string.settings_section_protection)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
                ) {
                    Icon(Icons.Filled.Security, null, tint = NeonGreen)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_secure_storage), color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.settings_secure_storage_desc),
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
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
                GhostButton(
                    text = stringResource(R.string.settings_reset_ssh),
                    onClick = { showClearHosts = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
                    containerColor = NeonRed.copy(alpha = 0.75f),
                    contentColor = Color.White
                )
            }

            SettingsSection(stringResource(R.string.settings_section_engine)) {
                ListSetting(stringResource(R.string.settings_ip_mode), state.networkPreferences.ipMode.label) { showIpMode = true }
                ListSetting("TUN MTU", state.networkPreferences.validatedMtu.toString()) { showMtu = true }
                SwitchSetting(
                    stringResource(R.string.vpn_dns_enabled),
                    stringResource(R.string.vpn_dns_next_session),
                    state.networkPreferences.vpnDnsEnabled,
                    { viewModel.setVpnDnsEnabled(it) }
                )
                if (state.networkPreferences.vpnDnsEnabled) {
                    ListSetting("DNS", state.networkPreferences.dnsMode.label) { showDnsMode = true }
                }
                if (state.networkPreferences.vpnDnsEnabled && state.networkPreferences.dnsMode == DnsMode.CUSTOM) {
                    InfoRow(stringResource(R.string.settings_dns_primary), state.networkPreferences.customDnsPrimary)
                    InfoRow(stringResource(R.string.settings_dns_secondary), state.networkPreferences.customDnsSecondary.ifBlank { stringResource(R.string.settings_not_set) })
                }
                ListSetting(
                    stringResource(R.string.settings_reconnect_attempts),
                    state.networkPreferences.validatedReconnectAttempts.toString()
                ) { showReconnectLimit = true }
                Text(
                    stringResource(R.string.settings_engine_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM)
                )
                GhostButton(
                    text = if (state.diagnosticRunning) stringResource(R.string.settings_diagnostics_running) else stringResource(R.string.settings_diagnostics_run),
                    onClick = viewModel::runDiagnostics,
                    enabled = !state.diagnosticRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
                    containerColor = NeonCyan,
                    contentColor = TextOnAccent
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
                    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.SpaceMD, vertical = 6.dp)) {
                        Text("${step.id} · ${step.label}", color = color, fontWeight = FontWeight.SemiBold)
                        Text(step.detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        step.errorCode?.let { Text(stringResource(R.string.settings_code, it), color = color, style = MaterialTheme.typography.labelSmall) }
                        step.solution?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                state.diagnosticReport?.let { report ->
                    Text(
                        if (report.successful) stringResource(R.string.settings_diagnostics_passed) else stringResource(R.string.settings_diagnostics_failed),
                        color = if (report.successful) NeonGreen else NeonRed,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(Dimens.SpaceMD)
                    )
                    TextButton(onClick = viewModel::clearDiagnosticReport) { Text(stringResource(R.string.settings_diagnostics_clear)) }
                }
            }

            SettingsSection(stringResource(R.string.settings_section_permissions)) {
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
                PermissionAccessRow(
                    title = stringResource(R.string.settings_install_updates),
                    description = stringResource(R.string.settings_install_updates_desc),
                    granted = state.permissionStatus.unknownSources,
                    onClick = {
                        installLauncher.launch(PermissionHelper.installUnknownAppsIntent(context))
                    }
                )
            }

            SettingsSection(stringResource(R.string.settings_section_general)) {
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

            SettingsSection(stringResource(R.string.settings_section_logs)) {
                ListSetting(stringResource(R.string.settings_logs_max), state.logsMaxEntries.toString()) { showLogsLimit = true }
                Text(
                    stringResource(R.string.settings_logs_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM)
                )
                GhostButton(
                    text = stringResource(R.string.settings_logs_clear),
                    onClick = { showClearLogs = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
                    containerColor = NeonRed.copy(alpha = 0.75f),
                    contentColor = Color.White
                )
            }

            SettingsSection(stringResource(R.string.settings_section_encrypted)) {
                InfoRow(stringResource(R.string.settings_format_individual), "GNX4")
                InfoRow(stringResource(R.string.settings_format_backup), "GNX4")
                InfoRow(stringResource(R.string.settings_content_encryption), "XChaCha20-Poly1305 + AES-256-GCM")
                InfoRow(stringResource(R.string.settings_password_derivation), "PBKDF2-HMAC-SHA256")
                Text(
                    stringResource(R.string.settings_encrypted_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM)
                )
            }

            SettingsSection(stringResource(R.string.settings_section_updates)) {
                InfoRow(stringResource(R.string.settings_installed_version), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                Text(
                    stringResource(R.string.settings_updates_note),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM)
                )
                GhostButton(
                    text = stringResource(R.string.settings_check_updates),
                    onClick = onCheckUpdates,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
                    containerColor = NeonCyan,
                    contentColor = TextOnAccent
                )
            }

            SettingsSection(stringResource(R.string.settings_section_about)) {
                InfoRow(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                InfoRow(stringResource(R.string.settings_developed_by), "Ghost Developer")
                InfoRow("GitHub", "@Gh0stDeveloper")
                InfoRow("Telegram", "@Gh0stDeveloper")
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

}

@Composable
private fun PermissionAccessRow(
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    GhostCard(
        modifier = Modifier.padding(horizontal = Dimens.SpaceSM, vertical = 4.dp),
        borderColor = if (granted) NeonGreen.copy(alpha = 0.35f) else NeonAmber.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = if (granted) NeonGreen else NeonAmber
            )
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(description, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = onClick, enabled = !granted) {
                Text(if (granted) stringResource(R.string.settings_granted) else stringResource(R.string.settings_open))
            }
        }
    }
}
