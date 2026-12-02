package com.ghostnexora.vpn.ui.components

import com.ghostnexora.vpn.util.AppText

import com.ghostnexora.vpn.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostnexora.vpn.data.model.LogEntry
import com.ghostnexora.vpn.data.model.LogLevel
import com.ghostnexora.vpn.ui.theme.BorderNormal
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.Dimens
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
import com.ghostnexora.vpn.ui.theme.PrimaryContainer
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.NeonAmber
import com.ghostnexora.vpn.ui.theme.NeonBlue
import com.ghostnexora.vpn.ui.theme.NeonCyan
import com.ghostnexora.vpn.ui.theme.NeonGreen
import com.ghostnexora.vpn.ui.theme.NeonPurple
import com.ghostnexora.vpn.ui.theme.NeonRed
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary

/** One accessible, filterable connection console shared by the dashboard and Logs screen. */
@Composable
fun VpnLogConsole(
    logs: List<LogEntry>,
    modifier: Modifier = Modifier,
    maxHeight: Dp? = 460.dp,
    embedded: Boolean = false
) {
    val listState = rememberLazyListState()
    var filter by remember { mutableStateOf(LogFilter.SUMMARY) }
    var selectedLogId by remember { mutableStateOf<Long?>(null) }
    var followTail by remember { mutableStateOf(true) }
    val orderedLogs = remember(logs, filter) {
        logs.sortedWith(compareBy<LogEntry> { it.timestamp }.thenBy { it.id })
            .filterNot { LogPresentation.isLegacyVpsMotd(it.message) }
            .filter(filter::matches)
    }
    val isAtBottom by remember(orderedLogs, filter) {
        derivedStateOf {
            orderedLogs.isEmpty() ||
                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >=
                orderedLogs.lastIndex - 1
        }
    }

    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress) followTail = isAtBottom
        else if (isAtBottom) followTail = true
    }
    LaunchedEffect(orderedLogs.size, filter, followTail) {
        if (followTail && orderedLogs.isNotEmpty()) listState.scrollToItem(orderedLogs.lastIndex)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(if (embedded) Modifier.padding(horizontal = Dimens.SpaceMD) else Modifier)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            LogFilter.entries.forEach { option ->
                FilterChip(
                    selected = filter == option,
                    onClick = {
                        filter = option
                        followTail = true
                        selectedLogId = null
                    },
                    label = {
                        Text(
                            stringResource(option.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (filter == option) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SurfaceVariant,
                        labelColor = TextSecondary,
                        selectedContainerColor = PrimaryContainer,
                        selectedLabelColor = OnPrimaryContainer
                    )
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth()
                .then(if (embedded) Modifier.padding(horizontal = Dimens.SpaceMD) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = if (orderedLogs.isEmpty()) stringResource(R.string.console_no_events) else stringResource(R.string.console_events, orderedLogs.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Text(
                    text = if (followTail) stringResource(R.string.console_follow_on) else stringResource(R.string.console_follow_off),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (followTail) NeonGreen else NeonAmber
                )
            }
            IconButton(
                onClick = {
                    followTail = true
                    selectedLogId = null
                },
                enabled = orderedLogs.isNotEmpty()
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    stringResource(R.string.console_follow),
                    tint = if (orderedLogs.isNotEmpty()) NeonCyan else TextTertiary
                )
            }
        }

        val consoleModifier = if (maxHeight == null) {
            Modifier.fillMaxWidth().weight(1f)
        } else {
            Modifier.fillMaxWidth().heightIn(min = 180.dp, max = maxHeight)
        }
        Surface(
            modifier = consoleModifier,
            shape = RoundedCornerShape(0.dp),
            color = Color.Transparent,
            tonalElevation = 0.dp
        ) {
            if (orderedLogs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(Dimens.SpaceXL),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.console_empty_filter),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = Dimens.SpaceXS),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(orderedLogs, key = { it.id }) { entry ->
                        if (LogPresentation.serverMessageBody(entry.message) != null) {
                            ServerMessageLogEntry(entry)
                        } else {
                            HttpLogLine(
                                entry = entry,
                                isSelected = entry.id == selectedLogId,
                                onClick = {
                                    selectedLogId = if (selectedLogId == entry.id) null else entry.id
                                    followTail = false
                                }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(Dimens.SpaceXS)) }
                }
            }
        }
    }
}

@Composable
private fun LogCard(
    entry: LogEntry,
    isSelected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val tone = levelColor(entry.level)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(if (isSelected) SurfaceElevated else SurfaceVariant)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Dimens.SpaceLG, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceLG),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(tone.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(levelIcon(entry.level), contentDescription = null, tint = tone, modifier = Modifier.size(22.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    levelLabel(entry.level),
                    style = MaterialTheme.typography.labelLarge,
                    color = tone,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    entry.timeFormatted,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
            content()
        }
    }
}

@Composable
private fun ServerMessageLogEntry(entry: LogEntry) {
    LogCard(entry) {
        Text(
            stringResource(R.string.console_server_message) + ":",
            color = TextPrimary,
            style = MaterialTheme.typography.bodyLarge
        )
        SshServerMessageView(
            message = entry.message,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Dimens.SpaceSM)
        )
    }
}

@Composable
private fun HttpLogLine(entry: LogEntry, isSelected: Boolean, onClick: () -> Unit) {
    val emphasis = eventColor(entry)
    LogCard(entry, isSelected = isSelected, onClick = onClick) {
        Text(
            text = LogPresentation.displayMessage(entry),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
            color = if (emphasis == NeonAmber || emphasis == NeonGreen) emphasis else TextPrimary,
            softWrap = true,
            overflow = TextOverflow.Clip
        )
        if (isSelected && entry.tag.isNotBlank()) {
            StatusBadge(entry.tag.uppercase(), tagColor(entry.tag))
        }
    }
}

private fun levelColor(level: LogLevel): Color = when (level) {
    LogLevel.ERROR -> NeonRed
    LogLevel.WARNING -> NeonAmber
    LogLevel.SUCCESS -> NeonGreen
    LogLevel.DEBUG -> TextTertiary
    LogLevel.INFO -> BrandCyan
}

private fun levelIcon(level: LogLevel) = when (level) {
    LogLevel.ERROR -> Icons.Filled.ErrorOutline
    LogLevel.WARNING -> Icons.Filled.WarningAmber
    LogLevel.SUCCESS -> Icons.Filled.CheckCircle
    LogLevel.DEBUG -> Icons.Filled.BugReport
    LogLevel.INFO -> Icons.Filled.Info
}

@Composable
private fun StatusBadge(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

private fun eventColor(entry: LogEntry): Color {
    if (entry.level == LogLevel.ERROR) return NeonRed
    if (entry.level == LogLevel.WARNING) return NeonAmber
    if (entry.level == LogLevel.SUCCESS) return NeonGreen
    val uppercase = entry.message.uppercase()
    val isProgress = listOf(
        "SOLICITUD DE CONEXIÓN",
        "INICIANDO",
        "ABRIENDO",
        "HANDSHAKE",
        "NEGOCIANDO",
        "ESPERANDO",
        "PREPARANDO",
        "ADJUNTANDO",
        "ENTREGANDO LA INTERFAZ",
        "CREANDO CONTROLADOR",
        // English log lines
        "CONNECTION REQUEST",
        "STARTING",
        "OPENING",
        "NEGOTIATING",
        "WAITING",
        "PREPARING",
        "ATTACHING",
        "HANDING THE ANDROID INTERFACE",
        "CREATING THE"
    ).any(uppercase::contains)
    return if (isProgress) NeonAmber else TextPrimary
}

private fun levelLabel(level: LogLevel): String = when (level) {
    LogLevel.SUCCESS -> "OK"
    LogLevel.WARNING -> AppText.get(R.string.log_level_warning)
    LogLevel.ERROR -> "ERROR"
    LogLevel.DEBUG -> "Debug"
    LogLevel.INFO -> "Info"
}

private fun tagColor(tag: String): Color = when (tag.uppercase()) {
    "VPN", "SECURITY" -> NeonGreen
    "SSH", "SOCKS" -> NeonCyan
    "TLS" -> NeonPurple
    "NETWORK", "DNS", "ROUTING", "TUN" -> NeonBlue
    "ERROR" -> NeonRed
    else -> TextSecondary
}

private enum class LogFilter(@androidx.annotation.StringRes val labelRes: Int) {
    SUMMARY(R.string.console_filter_summary),
    ALL(R.string.profiles_filter_all),
    NETWORK(R.string.console_filter_network),
    SSH(R.string.console_filter_ssh),
    TLS(R.string.console_filter_tls),
    ERRORS(R.string.console_filter_alerts);

    fun matches(entry: LogEntry): Boolean {
        val tag = entry.tag.uppercase()
        val message = entry.message.uppercase()
        return when (this) {
            SUMMARY -> LogPresentation.belongsToSummary(entry)
            ALL -> true
            NETWORK -> tag in setOf("NETWORK", "DNS", "ROUTING", "TUN") ||
                message.contains("RED") || message.contains("TUN")
            SSH -> tag == "SSH" || tag == "SOCKS" ||
                message.contains("SSH") || message.contains("SOCKS")
            TLS -> tag == "TLS" || message.contains("TLS") || message.contains("CERTIFIC")
            ERRORS -> entry.level == LogLevel.ERROR || entry.level == LogLevel.WARNING
        }
    }
}
