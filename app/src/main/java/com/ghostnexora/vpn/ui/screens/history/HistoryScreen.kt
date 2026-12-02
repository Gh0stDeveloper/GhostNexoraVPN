package com.ghostnexora.vpn.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.LogEntry
import com.ghostnexora.vpn.data.model.LogLevel
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.Danger
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: (() -> Unit)? = null,
    viewModel: HistoryViewModel = hiltViewModel()
) {
    val logs by viewModel.historyLogs.collectAsState()
    val profiles by viewModel.profiles.collectAsState()
    val selectedProfileId by viewModel.selectedProfileId.collectAsState()
    val selectedProfileName by viewModel.selectedProfileName.collectAsState()

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            item {
                SectionCard(
                    title = stringResource(R.string.history_by_profile),
                    subtitle = stringResource(R.string.history_by_profile_hint),
                    icon = Icons.Outlined.History
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                        StatTile(stringResource(R.string.history_events), logs.size.toString(), BrandCyan, Modifier.weight(1f))
                        StatTile(stringResource(R.string.history_profiles), profiles.size.toString(), BrandViolet, Modifier.weight(1f))
                        StatTile(
                            stringResource(R.string.history_errors),
                            logs.count { it.level == LogLevel.ERROR }.toString(),
                            Danger,
                            Modifier.weight(1f)
                        )
                    }
                    Text(
                        stringResource(R.string.history_current_filter, selectedProfileName),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
                    ) {
                        HistoryChip(
                            label = stringResource(R.string.profiles_filter_all),
                            selected = selectedProfileId == null,
                            onClick = viewModel::clearFilter
                        )
                        profiles.forEach { profile ->
                            HistoryChip(
                                label = profile.name.ifBlank { profile.host },
                                selected = selectedProfileId == profile.id,
                                onClick = { viewModel.selectProfile(profile.id) }
                            )
                        }
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Dimens.Space3XL),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
                    ) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(48.dp))
                        Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            stringResource(R.string.history_empty_message),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(logs, key = { it.id }) { log -> HistoryEntry(log) }
            }

            item { Spacer(modifier = Modifier.height(Dimens.Space3XL)) }
        }
    }
}

@Composable
private fun HistoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = SurfaceDim,
            labelColor = TextSecondary,
            selectedContainerColor = BrandCyan.copy(alpha = 0.16f),
            selectedLabelColor = BrandCyan
        )
    )
}

@Composable
private fun HistoryEntry(log: LogEntry) {
    val color = when (log.level) {
        LogLevel.DEBUG -> TextTertiary
        LogLevel.INFO -> BrandCyan
        LogLevel.SUCCESS -> Success
        LogLevel.WARNING -> Warning
        LogLevel.ERROR -> Danger
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .padding(Dimens.SpaceMD),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                Text(
                    log.level.label,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(color.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    fontWeight = FontWeight.SemiBold
                )
                if (log.tag.isNotBlank()) {
                    Text(log.tag, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Spacer(Modifier.weight(1f))
                Text(log.dateTimeFormatted, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
            }
            Text(log.message, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
    }
}
