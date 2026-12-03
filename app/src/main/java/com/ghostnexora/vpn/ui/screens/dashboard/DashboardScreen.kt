package com.ghostnexora.vpn.ui.screens.dashboard

import android.app.Activity
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ghostnexora.vpn.BuildConfig
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.NetworkPreferences
import com.ghostnexora.vpn.data.model.VpnConnectionState
import com.ghostnexora.vpn.ui.components.ConnectionToast
import com.ghostnexora.vpn.ui.components.ConnectionToastInfo
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.data.model.VpnTrafficStats
import com.ghostnexora.vpn.ui.components.ProfileNoteContent
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.Danger
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.HeaderAction
import com.ghostnexora.vpn.ui.theme.HeaderChip
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
import com.ghostnexora.vpn.ui.theme.OnSecondaryContainer
import com.ghostnexora.vpn.ui.theme.OnTertiaryContainer
import com.ghostnexora.vpn.ui.theme.PrimaryContainer
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.SecondaryContainer
import com.ghostnexora.vpn.ui.theme.SectionShape
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.SwitchRow
import com.ghostnexora.vpn.ui.theme.TertiaryContainer
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.UiPreferences
import com.ghostnexora.vpn.ui.theme.Warning
import com.ghostnexora.vpn.util.toSessionTime
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun DashboardScreen(
    lifecycleOwner: LifecycleOwner,
    onNavigateToProfiles: () -> Unit,
    onOpenMenu: () -> Unit = {},
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val network by viewModel.networkPreferences.collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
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

    val connectedText = stringResource(R.string.toast_connected)
    val errorText = stringResource(R.string.toast_connection_error)
    val credentialText = stringResource(R.string.toast_auth_expired)
    var connectionToast by remember { mutableStateOf<ConnectionToastInfo?>(null) }
    LaunchedEffect(state.connectionState) {
        val next = when (val cs = state.connectionState) {
            is VpnConnectionState.Connected -> ConnectionToastInfo(connectedText, success = true)
            is VpnConnectionState.Error -> ConnectionToastInfo(
                if (cs.code in setOf("SSH-401", "AUTH-401", "EXPIRED")) credentialText else errorText,
                success = false
            )
            else -> null
        }
        connectionToast = next
        if (next != null) {
            kotlinx.coroutines.delay(3_500)
            connectionToast = null
        }
    }

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbar) },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.app_name),
                icon = Icons.Filled.Shield,
                iconPainter = androidx.compose.ui.res.painterResource(com.ghostnexora.vpn.R.drawable.ic_nexora_logo),
                chip = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}",
                iconContainer = PrimaryContainer,
                iconTint = OnPrimaryContainer,
                actions = {
                    HeaderAction(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.nav_open),
                        onClick = onOpenMenu
                    )
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            OverviewPage(
                state = state,
                network = network,
                trafficHistory = trafficHistory,
                onDnsChange = viewModel::setVpnDnsEnabled,
                onAction = { viewModel.onMainAction { vpnPermission.launch(it) } },
                onProfiles = onNavigateToProfiles,
                modifier = Modifier.fillMaxSize()
            )
            ConnectionToast(
                toast = connectionToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Dimens.SpaceXL)
            )
        }
    }
}

@Composable
private fun OverviewPage(
    state: DashboardUiState,
    network: NetworkPreferences?,
    trafficHistory: List<TrafficSample>,
    onDnsChange: (Boolean) -> Unit,
    onAction: () -> Unit,
    onProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    var trafficExpanded by rememberSaveable { mutableStateOf(true) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.SpaceMD)
            .padding(bottom = Dimens.SpaceXXL),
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

        SectionTitle(stringResource(R.string.dashboard_server))
        ActiveProfileCard(state.activeProfile, onProfiles)
        ConnectionFacts(state)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) { trafficExpanded = !trafficExpanded }
                .padding(horizontal = Dimens.SpaceSM),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            Text(
                stringResource(R.string.dashboard_traffic),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            HorizontalDivider(Modifier.weight(1f), color = SurfaceElevated)
            Icon(
                if (trafficExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = stringResource(
                    if (trafficExpanded) R.string.dashboard_collapse_traffic else R.string.dashboard_expand_traffic
                ),
                tint = TextSecondary
            )
        }
        AnimatedVisibility(visible = trafficExpanded) {
            LiveStatsCard(state.traffic, state.sessionElapsed, state.isConnected, trafficHistory)
        }
        if (network != null) {
            val dnsLabel = stringResource(R.string.vpn_dns_enabled)
            SwitchRow(
                title = dnsLabel,
                subtitle = stringResource(if (network.vpnDnsEnabled) R.string.vpn_dns_managed else R.string.vpn_dns_system) +
                    " · " + stringResource(R.string.vpn_dns_next_session),
                checked = network.vpnDnsEnabled,
                onCheckedChange = onDnsChange,
                modifier = Modifier.semantics { contentDescription = dnsLabel }
            )
        }

        // The creator note goes last and takes only the height of its content.
        val note = state.activeProfile?.displayNoteHtml.orEmpty()
        if (note.isNotBlank()) {
            ProfileNoteContent(
                note = note,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SectionShape)
                    .background(SurfaceVariant)
                    .padding(Dimens.SpaceMD),
                fitContent = true
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = Dimens.SpaceSM),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    )
}

@Composable
private fun ConnectionHero(state: DashboardUiState, onAction: () -> Unit) {
    val connection = state.connectionState
    val target = stateColor(connection)
    val color by animateColorAsState(target, animationSpec = tween(300), label = "hero-color")
    val enabled = connection !is VpnConnectionState.Connecting && connection !is VpnConnectionState.Disconnecting
    val busy = connection is VpnConnectionState.Connecting ||
        connection is VpnConnectionState.Reconnecting ||
        connection is VpnConnectionState.Disconnecting
    val action = stringResource(connection.actionLabelRes)
    val sweep = if (busy && UiPreferences.animations) busyRotation() else 0f
    val decoration = SurfaceElevated.copy(alpha = 0.55f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(36.dp))
            .background(SurfaceVariant)
            .drawBehind {
                // Static decorative shapes inside the card.
                drawCircle(decoration, radius = size.width * 0.22f, center = Offset(size.width * 0.98f, size.height * 0.08f))
                drawRoundRect(
                    decoration,
                    topLeft = Offset(-size.width * 0.06f, size.height * 0.62f),
                    size = Size(size.width * 0.28f, size.height * 0.5f),
                    cornerRadius = CornerRadius(size.width * 0.08f)
                )
            }
            .padding(vertical = Dimens.SpaceXXL, horizontal = Dimens.SpaceLG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceDim)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                if (state.isConnected) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp)
            )
            Text(
                stringResource(connection.labelRes),
                color = TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }

        // The button and its label form one touch target so that the visible
        // action text ("Conectar") is itself actionable.
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(32.dp))
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onAction)
                .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceXS),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .drawBehind {
                        val radius = size.minDimension / 2f
                        val stroke = 4.dp.toPx()
                        drawCircle(
                            color = if (state.isConnected) color else TextSecondary.copy(alpha = 0.7f),
                            radius = radius - stroke / 2,
                            style = Stroke(width = stroke)
                        )
                        if (busy) {
                            drawArc(
                                color = color,
                                startAngle = sweep,
                                sweepAngle = if (UiPreferences.animations) 80f else 360f,
                                useCenter = false,
                                topLeft = Offset(stroke / 2, stroke / 2),
                                size = Size(size.width - stroke, size.height - stroke),
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(if (state.isConnected) PrimaryContainer else SurfaceDim),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (state.isConnected) OnPrimaryContainer else TextSecondary,
                    modifier = Modifier.size(64.dp)
                )
            }
            Text(
                action,
                color = TextPrimary,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.isConnected) {
                HeaderChip(
                    text = state.sessionElapsed.toSessionTime(),
                    container = Success.copy(alpha = 0.18f),
                    content = Success
                )
            }
            Text(
                connectionSubtitle(state),
                color = TextSecondary,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
private fun busyRotation(): Float {
    val transition = rememberInfiniteTransition(label = "hero")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "hero-sweep"
    )
    return sweep
}

@Composable
private fun ActiveProfileCard(profile: VpnProfile?, onProfiles: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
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
                .size(56.dp)
                .clip(CircleShape)
                .background(PrimaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Public, contentDescription = null, tint = OnPrimaryContainer, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                profile?.name ?: stringResource(R.string.dashboard_no_profile),
                color = TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when {
                    profile == null -> stringResource(R.string.dashboard_choose_profile)
                    profile.isLocked -> stringResource(R.string.dashboard_locked)
                    else -> "${profile.serverAddress} • ${profile.connectionModeLabel}"
                },
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        profile?.tags?.firstOrNull()?.let { tag ->
            HeaderChip(text = tag, container = TertiaryContainer, content = OnTertiaryContainer)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary)
    }
}

@Composable
private fun ConnectionFacts(state: DashboardUiState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
        FactTile(
            Icons.Outlined.Key,
            stringResource(R.string.dashboard_protocol),
            state.activeProfile?.connectionModeLabel ?: "—",
            PrimaryContainer,
            OnPrimaryContainer,
            Modifier.weight(1f)
        )
        FactTile(
            Icons.Outlined.SignalCellularAlt,
            stringResource(R.string.dashboard_network),
            state.traffic.networkType.takeIf { state.isConnected && it != "--" }
                ?: state.defaultNetworkLabel.ifBlank { "—" },
            SecondaryContainer,
            OnSecondaryContainer,
            Modifier.weight(1f)
        )
        FactTile(
            Icons.Outlined.Speed,
            stringResource(R.string.dashboard_latency),
            if (state.traffic.latencyMs > 0) "${state.traffic.latencyMs} ms" else "—",
            TertiaryContainer,
            OnTertiaryContainer,
            Modifier.weight(1f)
        )
    }
}

@Composable
private fun FactTile(
    icon: ImageVector,
    label: String,
    value: String,
    container: Color,
    content: Color,
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(container)
            .padding(Dimens.SpaceLG),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(content.copy(alpha = 0.9f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = container, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = content.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        Text(
            value,
            color = content,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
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
            .padding(Dimens.SpaceLG),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PrimaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Outlined.ShowChart, contentDescription = null, tint = OnPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.dashboard_live_speed),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    stringResource(if (connected) R.string.dashboard_live_connected else R.string.dashboard_live_idle),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            HeaderChip(
                text = stringResource(if (connected) R.string.dashboard_live_badge else R.string.dashboard_paused_badge),
                container = if (connected) Success.copy(alpha = 0.18f) else SurfaceDim,
                content = if (connected) Success else TextSecondary
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
            Metric(
                "↓ " + stringResource(R.string.dashboard_download),
                formatRate(stats.downloadBytesPerSecond),
                formatBytes(stats.receivedBytes),
                BrandCyan,
                Modifier.weight(1f)
            )
            Metric(
                "↑ " + stringResource(R.string.dashboard_upload),
                formatRate(stats.uploadBytesPerSecond),
                formatBytes(stats.sentBytes),
                BrandViolet,
                Modifier.weight(1f)
            )
        }
        if (history.size >= 2) {
            TrafficChart(history)
        }
        Text(
            stringResource(R.string.dashboard_session_duration, elapsed.toSessionTime(), stats.reconnectCount),
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall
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
    val download = BrandCyan
    val upload = BrandViolet
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceDim)
            .padding(vertical = 8.dp)
    ) {
        fun series(rate: (TrafficSample) -> Long): Path {
            val path = Path()
            history.forEachIndexed { index, sample ->
                val x = size.width * index / history.lastIndex
                val y = size.height * (1f - 0.9f * rate(sample).coerceAtLeast(0L) / maxRate)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }
        val downloadPath = series(TrafficSample::download)
        val area = Path().apply {
            addPath(downloadPath)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(download.copy(alpha = 0.3f), Color.Transparent)))
        drawPath(series(TrafficSample::upload), upload, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawPath(downloadPath, download, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun Metric(label: String, value: String, detail: String, color: Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceDim)
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Text(label, color = TextSecondary, style = MaterialTheme.typography.labelLarge)
        }
        Text(
            value,
            color = TextPrimary,
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Bold
        )
        Text(detail, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

private fun stateColor(state: VpnConnectionState): Color = when (state) {
    is VpnConnectionState.Connected -> BrandCyan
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
    VpnConnectionState.Disconnected -> stringResource(R.string.dashboard_not_protected)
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
