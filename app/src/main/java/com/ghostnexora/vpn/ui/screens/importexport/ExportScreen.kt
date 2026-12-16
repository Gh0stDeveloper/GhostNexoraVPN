@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.importexport

import androidx.activity.compose.rememberLauncherForActivityResult
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.FormField
import com.ghostnexora.vpn.ui.theme.GhostButton
import com.ghostnexora.vpn.ui.theme.GhostOutlineButton
import com.ghostnexora.vpn.ui.theme.OptionCard
import com.ghostnexora.vpn.ui.theme.SwitchRow
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SelectionMark
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning

@Composable
fun ExportScreen(
    onBack: () -> Unit,
    viewModel: ImportExportViewModel = hiltViewModel()
) {
    val state by viewModel.exportState.collectAsState()
    val profiles by viewModel.allProfiles.collectAsState()
    val exportableProfiles = profiles.filterNot { it.isLocked }
    val snackbar = remember { SnackbarHostState() }
    val manualSave = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> uri?.let { viewModel.exportToUri(it, profiles) } }

    val exportMessage = state.savedPath?.let { stringResource(R.string.profiles_msg_saved_at, it) }
        ?: stringResource(R.string.export_count, state.exportedCount)
    LaunchedEffect(state.exportSuccess) {
        if (state.exportSuccess) {
            snackbar.showSnackbar(exportMessage)
            viewModel.clearExportMessage()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            viewModel.clearExportMessage()
        }
    }
    val canExport = exportableProfiles.isNotEmpty() && state.passwordValid && !state.isLoading

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbar) },
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.export_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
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
            if (profiles.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.export_empty),
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = Dimens.Space3XL)
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.export_profiles_section),
                                color = TextPrimary,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                if (state.selectedIds.isEmpty()) {
                                    stringResource(R.string.export_all_count, exportableProfiles.size)
                                } else {
                                    stringResource(R.string.export_selected_count, state.selectedIds.size, exportableProfiles.size)
                                },
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { viewModel.toggleSelectAll(profiles) }) {
                            Text(
                                stringResource(
                                    if (exportableProfiles.isNotEmpty() && state.selectedIds.size == exportableProfiles.size) {
                                        R.string.export_deselect
                                    } else {
                                        R.string.export_select
                                    }
                                ),
                                color = BrandCyan
                            )
                        }
                    }
                }

                items(profiles, key = { it.id }) { profile ->
                    val selected = profile.id in state.selectedIds
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (selected) BrandCyan.copy(alpha = 0.07f) else SurfaceVariant)
                            .border(1.dp, if (selected) BrandCyan.copy(alpha = 0.55f) else BorderSubtle, shape)
                            .clickable(enabled = !profile.isLocked, role = Role.Checkbox) {
                                viewModel.toggleProfileSelection(profile.id)
                            }
                            .padding(Dimens.SpaceMD),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
                    ) {
                        if (profile.isLocked) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Warning)
                        } else {
                            SelectionMark(selected = selected)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                profile.name.takeIf(String::isNotBlank) ?: stringResource(R.string.profile_unnamed),
                                color = TextPrimary,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (profile.isLocked) {
                                    stringResource(R.string.export_locked)
                                } else {
                                    "${profile.host}:${profile.port} · ${profile.connectionModeLabel}"
                                },
                                color = if (profile.isLocked) Warning else TextTertiary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(Dimens.SpaceSM))
                    SectionCard(
                        title = stringResource(R.string.export_encrypted),
                        subtitle = stringResource(R.string.export_protection_hint),
                        icon = Icons.Outlined.Shield,
                        accent = Success
                    ) {
                        FormField(
                            value = state.fileName,
                            onValueChange = viewModel::setExportFileName,
                            label = stringResource(R.string.export_file_name),
                            helper = stringResource(R.string.export_file_name_hint, viewModel.exportLocation),
                            trailingIcon = { Text(".nxt", color = TextTertiary, modifier = Modifier.padding(end = 12.dp)) }
                        )
                        SwitchRow(
                            title = stringResource(R.string.export_choice_locked),
                            subtitle = stringResource(R.string.export_locked_desc),
                            checked = state.lockConfig,
                            enabled = !state.isLoading,
                            onCheckedChange = viewModel::setExportLockConfig
                        )
                        if (state.lockConfig) {
                            FormField(
                                value = state.noteHtml,
                                onValueChange = viewModel::setExportNoteHtml,
                                label = stringResource(R.string.export_note),
                                helper = stringResource(R.string.export_note_hint)
                            )
                        }
                        SwitchRow(
                            title = stringResource(R.string.export_custom_password),
                            subtitle = stringResource(R.string.export_custom_password_desc),
                            checked = state.usePassword,
                            enabled = !state.isLoading,
                            onCheckedChange = viewModel::setExportUsePassword
                        )
                        if (state.usePassword) {
                            var passwordVisible by remember { mutableStateOf(true) }
                            FormField(
                                value = state.password,
                                onValueChange = viewModel::setExportPassword,
                                label = stringResource(R.string.export_password_label),
                                helper = stringResource(R.string.export_password_rules),
                                keyboardType = KeyboardType.Password,
                                visualTransformation = if (passwordVisible) {
                                    androidx.compose.ui.text.input.VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                        Icon(
                                            if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = stringResource(
                                                if (passwordVisible) R.string.editor_hide_secret else R.string.editor_show_secret
                                            )
                                        )
                                    }
                                }
                            )
                        }
                        SwitchRow(
                            title = stringResource(R.string.export_device_lock),
                            subtitle = stringResource(R.string.export_device_lock_desc),
                            checked = state.lockDevice,
                            enabled = !state.isLoading,
                            onCheckedChange = viewModel::setExportLockDevice
                        )
                        if (state.lockDevice) {
                            FormField(
                                value = state.deviceId,
                                onValueChange = viewModel::setExportDeviceId,
                                label = stringResource(R.string.export_device_id),
                                helper = stringResource(R.string.export_device_id_hint),
                                monospace = true
                            )
                            TextButton(onClick = viewModel::useThisDeviceForExport) {
                                Text(stringResource(R.string.export_device_use_this), color = BrandCyan)
                            }
                        }
                        com.ghostnexora.vpn.ui.components.ExpirySelector(
                            expiresAt = state.expiresAt,
                            onChange = viewModel::setExportExpiry,
                            enabled = !state.isLoading
                        )
                    }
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

                item {
                    Column(
                        modifier = Modifier.padding(top = Dimens.SpaceSM),
                        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
                    ) {
                        GhostButton(
                            text = stringResource(R.string.export_save),
                            onClick = { viewModel.exportSelected(profiles) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = canExport,
                            containerColor = BrandCyan,
                            contentColor = TextOnAccent
                        )
                        GhostOutlineButton(
                            text = stringResource(R.string.export_location),
                            onClick = { manualSave.launch(viewModel.exportFileName()) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = canExport
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(Dimens.SpaceXXL)) }
        }
    }
}
