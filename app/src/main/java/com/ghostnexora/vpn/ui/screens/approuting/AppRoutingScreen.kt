@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.approuting

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.AppRoutingMode
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.ControlShape
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SegmentedSelector
import com.ghostnexora.vpn.ui.theme.SelectionMark
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.ghostFieldColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoutingScreen(
    onBack: () -> Unit,
    viewModel: AppRoutingViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val modeLabels = mapOf(
        AppRoutingMode.ALL to stringResource(R.string.routing_mode_all),
        AppRoutingMode.ONLY_SELECTED to stringResource(R.string.routing_mode_only),
        AppRoutingMode.EXCLUDE_SELECTED to stringResource(R.string.routing_mode_exclude)
    )

    LaunchedEffect(state.savedMessage, state.error) {
        val message = state.error ?: state.savedMessage
        if (!message.isNullOrBlank()) {
            snackbar.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.routing_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refreshApps) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.routing_refresh))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        },
        containerColor = androidx.compose.ui.graphics.Color.Transparent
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
                    title = stringResource(R.string.routing_mode_title),
                    subtitle = stringResource(R.string.routing_mode_hint),
                    icon = Icons.Outlined.Apps
                ) {
                    SegmentedSelector(
                        options = AppRoutingMode.entries,
                        selected = state.mode,
                        label = { modeLabels[it] ?: it.label },
                        onSelect = viewModel::setMode
                    )
                    Text(
                        stringResource(
                            when (state.mode) {
                                AppRoutingMode.ALL -> R.string.routing_mode_all_desc
                                AppRoutingMode.ONLY_SELECTED -> R.string.routing_mode_only_desc
                                AppRoutingMode.EXCLUDE_SELECTED -> R.string.routing_mode_exclude_desc
                            }
                        ),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        stringResource(R.string.routing_selected_count, state.selectedPackages.size),
                        color = TextTertiary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (state.mode == AppRoutingMode.ONLY_SELECTED && state.selectedPackages.isEmpty()) {
                        InfoBanner(stringResource(R.string.routing_only_warning), tone = BannerTone.WARNING)
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    modifier = Modifier.fillMaxWidth().padding(top = Dimens.SpaceSM),
                    placeholder = { Text(stringResource(R.string.routing_search), color = TextTertiary) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextTertiary) },
                    singleLine = true,
                    shape = ControlShape,
                    colors = ghostFieldColors(),
                    trailingIcon = {
                        if (state.selectedPackages.isNotEmpty()) {
                            IconButton(onClick = viewModel::clearSelection) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.routing_clear_selection))
                            }
                        }
                    }
                )
            }

            if (state.isLoading) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = BrandCyan,
                        trackColor = SurfaceElevated
                    )
                }
            }

            items(state.filteredApps, key = InstalledAppItem::packageName) { app ->
                val selected = app.packageName in state.selectedPackages
                val enabledInMode = state.mode != AppRoutingMode.ALL
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) BrandCyan.copy(alpha = 0.07f) else SurfaceVariant)
                        .border(1.dp, if (selected) BrandCyan.copy(alpha = 0.45f) else BorderSubtle, RoundedCornerShape(14.dp))
                        .toggleable(
                            value = selected,
                            role = Role.Checkbox,
                            onValueChange = { viewModel.togglePackage(app.packageName) }
                        )
                        .padding(horizontal = Dimens.SpaceMD, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BrandViolet.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            app.label.take(1).uppercase(),
                            color = BrandViolet,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            app.label,
                            color = if (enabledInMode) TextPrimary else TextSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            app.packageName,
                            color = TextTertiary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (app.isSystem) {
                        Text(
                            stringResource(R.string.routing_system),
                            color = TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    SelectionMark(selected = selected)
                }
            }

            if (!state.isLoading && state.filteredApps.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(stringResource(R.string.routing_empty), color = TextSecondary)
                        TextButton(onClick = viewModel::refreshApps) {
                            Text(stringResource(R.string.routing_reload), color = BrandCyan)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}
