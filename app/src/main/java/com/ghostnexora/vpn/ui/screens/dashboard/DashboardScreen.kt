@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.dashboard

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.LogEntry
import com.ghostnexora.vpn.data.model.NetworkPreferences
import com.ghostnexora.vpn.data.model.VpnConnectionState
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.VpnTrafficStats
import com.ghostnexora.vpn.ui.components.LogPresentation
import com.ghostnexora.vpn.ui.components.ProfileNoteContent
import com.ghostnexora.vpn.ui.components.VpnLogConsole
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.Danger
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.SectionShape
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning
import com.ghostnexora.vpn.util.toSessionTime
import com.ghostnexora.vpn.util.vpnLogLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DashboardScreen(
    lifecycleOwner: LifecycleOwner,
    onNavigateToProfiles: () -> Unit,
    logsExpanded: Boolean = false,
    onLogsExpanded: (Boolean) -> Unit = {},
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val network by viewModel.networkPreferences.collectAsState(initial = null)
    var showClearLogs by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = logsExpanded) { onLogsExpanded(false) }
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pageCount = { 2 })
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.onVpnPermissionGranted()
        else viewModel.onVpnPermissionDenied()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME, lifecycleOwner = lifecycleOwner) {
        viewModel.refreshRuntime()
    }

    val trafficHistory = rememberTrafficHistory(state)

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    val copiedMessage = stringResource(R.string.dashboard_logs_copied)
    val copyLogs = {
        val ordered = state.recentLogs
            .filterNot { LogPresentation.isLegacyVpsMotd(it.message) }
            .sortedWith(compareBy<LogEntry> { it.timestamp }.thenBy { it.id })
        clipboard.setText(AnnotatedString(ordered.joinToString("\n") { it.vpnLogLine() }))
        scope.launch { snackbar.showSnackbar(copiedMessage) }
        Unit
    }

    if (showClearLogs) {
        AlertDialog(
            onDismissRequest = { showClearLogs = false },
            title = { Text(stringResource(R.string.dashboard_logs_clear)) },
            text = { Text(stringResource(R.string.dashboard_logs_clear_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearLogs = false
                    viewModel.clearLogs()
                }) { Text(stringResource(R.string.dashboard_logs_clear), color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showClearLogs = false }) {
                    Text(stringResource(R.string.btn_cancel_action))
                }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = BackgroundDark,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (logsExpanded) {
                LogPage(state.recentLogs, true, copyLogs, { showClearLogs = true }) {
                    onLogsExpanded(false)
                }
            } else {
                DashboardTabs(
                    selectedPage = pager.currentPage,
                    onSelect = { page -> scope.launch { pager.animateScrollToPage(page) } }
                )
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    if (page == 0) {
                        OverviewPage(
                            state = state,
                            network = network,
                            trafficHistory = trafficHistory,
                            onDnsChange = viewModel::setVpnDnsEnabled,
                            onAction = { viewModel.onMainAction { vpnPermission.launch(it) } },
                            onProfiles = onNavigateToProfiles
                        )
                    } else {
                        LogPage(state.recentLogs, false, copyLogs, { showClearLogs = true }) {
                            onLogsExpanded(true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardTabs(selectedPage: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceDim)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        DashboardTab(
            selected = selectedPage == 0,
            onClick = { onSelect(0) },
            label = stringResource(R.string.dashboard_tab_overview),
            icon = Icons.Filled.Shield,
            modifier = Modifier.weight(1f).testTag("dashboard-home-tab")
        )
        DashboardTab(
            selected = selectedPage == 1,
            onClick = { onSelect(1) },
            label = stringResource(R.string.dashboard_log_tab),
            icon = Icons.AutoMirrored.Filled.Article,
            modifier = Modifier.weight(1f).testTag("dashboard-log-tab")
        )
    }
}

@Composable
private fun DashboardTab(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val content = if (selected) BrandCyan else TextSecondary
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) BrandCyan.copy(alpha = 0.14f) else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(17.dp))
        Spacer(Modifier.size(6.dp))
        Text(
            label,
            color = content,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun OverviewPage(
    state: DashboardUiState,
    network: NetworkPreferences?,
    trafficHistory: List<TrafficSample>,
    onDnsChange: (Boolean) -> Unit,
    onAction: () -> Unit,
    onProfiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPadding)
            .padding(bottom = Dimens.SpaceXXL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
    ) {
        ConnectionHero(state, onAction)

        val reconnecting = state.connectionState as? VpnConnectionState.Reconnecting
        if (reconnecting != null) {
            InfoBanner(
                title = stringResource(R.string.dashboard_kill_switch_title),
                text = stringResource(R.string.dashboard_kill_switch_message, reconnecting.attempt),
                tone = BannerTone.WARNING
            )
        }

        ActiveProfileCard(state.activeProfile, onProfiles)
        ConnectionFacts(state)
        val note = state.activeProfile?.displayNoteHtml.orEmpty()
        if (note.isNotBlank()) {
            ProfileNoteContent(
                note = note,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SectionShape)
                    .background(SurfaceVariant)
                    .border(1.dp, BorderSubtle, SectionShape)
                    .padding(Dimens.SpaceMD)
            )
        }
        LiveStatsCard(state.traffic, state.sessionElapsed, state.isConnected, trafficHistory)
        if (network != null) {
            DnsToggleCard(network.vpnDnsEnabled, onDnsChange)
        }
    }
}

@Composable
private fun ConnectionHero(state: DashboardUiState, onAction: () -> Unit) {
    val connection = state.connectionState
    val target = stateColor(connection)
    val color by animateColorAsState(target, animationSpec = tween(450), label = "hero-color")
    val enabled = connection !is VpnConnectionState.Connecting && connection !is VpnConnectionState.Disconnecting
    val busy = connection is VpnConnectionState.Connecting ||
        connection is VpnConnectionState.Reconnecting ||
        connection is VpnConnectionState.Disconnecting
    val action = stringResource(connection.actionLabelRes)

    // The infinite animation only exists while the tunnel is changing state,
    // so an idle or connected dashboard does not redraw every frame.
    val (pulse, sweep) = if (busy) busyAnimation() else 0f to 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.verticalGradient(
                    listOf(color.copy(alpha = 0.14f), BrandViolet.copy(alpha = 0.05f), SurfaceVariant)
                )
            )
            .border(1.dp, color.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
            .padding(vertical = Dimens.SpaceXXL, horizontal = Dimens.SpaceLG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
    ) {
        StatusPill(stringResource(connection.labelRes), color)

        // The button and its label form one touch target so that the visible
        // action text ("Conectar") is itself actionable.
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(32.dp))
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onAction)
                .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceXS),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            Box(
                modifier = Modifier
                    .size(188.dp)
                    .drawBehind {
                        val radius = size.minDimension / 2f
                        // Soft halo behind the button.
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(color.copy(alpha = 0.28f), Color.Transparent),
                                center = center,
                                radius = radius
                            ),
                            radius = radius
                        )
                        if (busy) {
                            // Expanding wave while the tunnel is being prepared.
                            drawCircle(
                                color = color.copy(alpha = 0.35f * (1f - pulse)),
                                radius = radius * (0.62f + 0.38f * pulse),
                                style = Stroke(width = 2.dp.toPx())
                            )
                            // Rotating arc as an activity indicator.
                            drawArc(
                                color = color,
                                startAngle = sweep,
                                sweepAngle = 70f,
                                useCenter = false,
                                topLeft = Offset(center.x - radius * 0.78f, center.y - radius * 0.78f),
                                size = androidx.compose.ui.geometry.Size(radius * 1.56f, radius * 1.56f),
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        } else {
                            drawCircle(
                                color = color.copy(alpha = 0.35f),
                                radius = radius * 0.78f,
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .scale(if (state.isConnected) 1f else 0.97f)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                if (state.isConnected) listOf(color, BrandCyan) else listOf(SurfaceElevated, SurfaceVariant)
                            )
                        )
                        .border(2.dp, color.copy(alpha = if (enabled) 0.9f else 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (state.isConnected) TextOnAccent else color,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }

            Text(action, color = TextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.isConnected) {
                Text(
                    state.sessionElapsed.toSessionTime(),
                    color = color,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                connectionSubtitle(state),
                color = TextSecondary,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun busyAnimation(): Pair<Float, Float> {
    val transition = rememberInfiniteTransition(label = "hero")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "hero-pulse"
    )
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "hero-sweep"
    )
    return pulse to sweep
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.3f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ActiveProfileCard(profile: VpnProfile?, onProfiles: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.dashboard_change_profile),
                onClick = onProfiles
            )
            .padding(Dimens.SpaceLG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(BrandCyan.copy(alpha = 0.22f), BrandViolet.copy(alpha = 0.22f)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Dns, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.dashboard_server).uppercase(Locale.getDefault()),
                color = TextTertiary,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                profile?.name ?: stringResource(R.string.dashboard_no_profile),
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when {
                    profile == null -> stringResource(R.string.dashboard_choose_profile)
                    profile.isLocked -> stringResource(R.string.dashboard_locked)
                    else -> profile.serverAddress
                },
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary)
    }
}

@Composable
private fun ConnectionFacts(state: DashboardUiState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
        ConnectionFact(
            Icons.Outlined.Layers,
            stringResource(R.string.dashboard_protocol),
            state.activeProfile?.connectionModeLabel ?: "—",
            BrandViolet,
            Modifier.weight(1f)
        )
        ConnectionFact(
            Icons.Outlined.SignalCellularAlt,
            stringResource(R.string.dashboard_network),
            state.traffic.networkType.takeIf { state.isConnected && it != "--" }
                ?: state.defaultNetworkLabel.ifBlank { "—" },
            BrandCyan,
            Modifier.weight(1f)
        )
        ConnectionFact(
            Icons.Outlined.Speed,
            stringResource(R.string.dashboard_latency),
            if (state.traffic.latencyMs > 0) "${state.traffic.latencyMs} ms" else "—",
            Success,
            Modifier.weight(1f)
        )
    }
}

@Composable
private fun ConnectionFact(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .padding(Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
        }
        Text(label, color = TextTertiary, style = MaterialTheme.typography.labelSmall)
        Text(
            value,
            color = TextPrimary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LiveStatsCard(
    stats: VpnTrafficStats,
    elapsed: Long,
    connected: Boolean,
    history: List<TrafficSample>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .padding(Dimens.SpaceLG),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Text(stringResource(R.string.dashboard_session_activity), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            Metric(
                Icons.Filled.ArrowDownward,
                stringResource(R.string.dashboard_download),
                formatRate(stats.downloadBytesPerSecond),
                formatBytes(stats.receivedBytes),
                BrandCyan,
                Modifier.weight(1f)
            )
            Metric(
                Icons.Filled.ArrowUpward,
                stringResource(R.string.dashboard_upload),
                formatRate(stats.uploadBytesPerSecond),
                formatBytes(stats.sentBytes),
                BrandViolet,
                Modifier.weight(1f)
            )
        }
        if (history.size >= 2) {
            TrafficChart(history)
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceDim),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(if (connected) R.string.dashboard_chart_collecting else R.string.dashboard_chart_idle),
                    color = TextTertiary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Text(
            stringResource(R.string.dashboard_session_duration, elapsed.toSessionTime(), stats.reconnectCount),
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun DnsToggleCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val accessibilityLabel = stringResource(R.string.vpn_dns_enabled)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = accessibilityLabel }
            .padding(Dimens.SpaceLG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Success.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Success, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(accessibilityLabel, color = TextPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                stringResource(if (enabled) R.string.vpn_dns_managed else R.string.vpn_dns_system),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                stringResource(R.string.vpn_dns_next_session),
                color = TextTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextOnAccent,
                checkedTrackColor = BrandCyan,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceElevated
            )
        )
    }
}

private data class TrafficSample(val download: Long, val upload: Long)

@Composable
private fun rememberTrafficHistory(state: DashboardUiState): List<TrafficSample> {
    var history by remember { mutableStateOf(emptyList<TrafficSample>()) }
    val stats by rememberUpdatedState(state.traffic)
    LaunchedEffect((state.connectionState as? VpnConnectionState.Connected)?.connectedSince) {
        history = emptyList()
        if (state.isConnected) {
            while (true) {
                history = (history + TrafficSample(stats.downloadBytesPerSecond, stats.uploadBytesPerSecond)).takeLast(40)
                delay(1_000)
            }
        }
    }
    return history
}

@Composable
private fun TrafficChart(history: List<TrafficSample>) {
    val maxRate = history.maxOf { maxOf(it.download, it.upload) }.coerceAtLeast(1L)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceDim)
            .padding(vertical = 6.dp)
    ) {
        for (line in 1..2) {
            val y = size.height * line / 3
            drawLine(BorderSubtle, Offset(0f, y), Offset(size.width, y))
        }
        fun series(rate: (TrafficSample) -> Long): Path {
            val path = Path()
            history.forEachIndexed { index, sample ->
                val x = size.width * index / history.lastIndex
                val y = size.height * (1f - 0.9f * rate(sample).coerceAtLeast(0L) / maxRate)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }
        val download = series(TrafficSample::download)
        val area = Path().apply {
            addPath(download)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(BrandCyan.copy(alpha = 0.28f), Color.Transparent)))
        drawPath(series(TrafficSample::upload), BrandViolet, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
        drawPath(download, BrandCyan, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun Metric(
    icon: ImageVector,
    label: String,
    value: String,
    detail: String,
    color: Color,
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.07f))
            .border(1.dp, color.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            .padding(Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(label, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Text(
            value,
            color = TextPrimary,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 17.sp)
        )
        Text(detail, color = TextTertiary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LogPage(
    logs: List<LogEntry>,
    expanded: Boolean,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    onToggleExpanded: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = Dimens.ScreenPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.dashboard_log_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
            IconButton(onClick = onCopy, enabled = logs.isNotEmpty()) {
                Icon(Icons.Filled.ContentCopy, stringResource(R.string.dashboard_logs_copy))
            }
            IconButton(onClick = onClear, enabled = logs.isNotEmpty()) {
                Icon(Icons.Filled.DeleteOutline, stringResource(R.string.dashboard_logs_clear))
            }
            IconButton(onClick = onToggleExpanded) {
                Icon(
                    if (expanded) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    stringResource(if (expanded) R.string.dashboard_logs_shrink else R.string.dashboard_logs_expand)
                )
            }
        }
        VpnLogConsole(
            logs = logs,
            modifier = Modifier.fillMaxWidth().weight(1f),
            maxHeight = null,
            embedded = true
        )
    }
}

private fun stateColor(state: VpnConnectionState): Color = when (state) {
    is VpnConnectionState.Connected -> Success
    is VpnConnectionState.Reconnecting -> Warning
    is VpnConnectionState.Connecting -> BrandCyan
    is VpnConnectionState.Disconnecting -> Warning
    is VpnConnectionState.Error -> Danger
    VpnConnectionState.Disconnected -> TextSecondary
}

@Composable
private fun connectionSubtitle(state: DashboardUiState): String = when (val connection = state.connectionState) {
    is VpnConnectionState.Connected -> stringResource(R.string.dashboard_tunnel_active)
    is VpnConnectionState.Reconnecting -> stringResource(R.string.dashboard_rebuilding_route)
    is VpnConnectionState.Connecting -> stringResource(R.string.dashboard_preparing_route)
    is VpnConnectionState.Disconnecting -> stringResource(R.string.dashboard_releasing_route)
    is VpnConnectionState.Error -> connection.message
    VpnConnectionState.Disconnected -> stringResource(R.string.dashboard_waiting)
}

private fun formatRate(bytes: Long): String = "${formatBytes(bytes)}/s"

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
