@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.ghostnexora.vpn.ui.screens.profiles

import com.ghostnexora.vpn.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FileDownload
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.HeaderAction
import androidx.compose.material.icons.filled.Menu
import com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
import com.ghostnexora.vpn.ui.theme.OnSecondaryContainer
import com.ghostnexora.vpn.ui.theme.OnTertiaryContainer
import com.ghostnexora.vpn.ui.theme.PrimaryContainer
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.TertiaryContainer
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.ChipSelector
import com.ghostnexora.vpn.ui.theme.FormField
import com.ghostnexora.vpn.ui.theme.SwitchRow
import androidx.compose.ui.text.input.KeyboardType
import com.ghostnexora.vpn.ui.theme.ControlShape
import com.ghostnexora.vpn.ui.theme.NeonGreen
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.TextDisabled
import com.ghostnexora.vpn.ui.theme.ghostFieldColors
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.ui.components.HtmlNoteDialog
import com.ghostnexora.vpn.ui.theme.NeonRed
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.GhostButton
import com.ghostnexora.vpn.ui.theme.GhostCard
import com.ghostnexora.vpn.ui.theme.MonoStyle
import com.ghostnexora.vpn.ui.theme.NeonAmber
import com.ghostnexora.vpn.ui.theme.NeonCyan
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.util.JsonManager
import com.ghostnexora.vpn.util.ProfileTechnicalSummaries
import com.ghostnexora.vpn.util.shareFile
import com.ghostnexora.vpn.util.toReadableDate
import java.io.File

@Composable
fun ProfileListScreen(
    onOpenMenu: () -> Unit = {},
    onImport: () -> Unit = {},
    onCreateNew: () -> Unit,
    onEditProfile: (String) -> Unit,
    viewModel: ProfileListViewModel = hiltViewModel()
) {
    val profiles by viewModel.profiles.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val filter by viewModel.activeFilter.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var noteToShow by remember { mutableStateOf<VpnProfile?>(null) }
    val shareError = stringResource(R.string.profiles_share_error)
    val filterLabels = mapOf(
        ProfileFilter.ALL to stringResource(R.string.profiles_filter_all),
        ProfileFilter.FAVORITES to stringResource(R.string.profiles_filter_favorites),
        ProfileFilter.ENABLED to stringResource(R.string.profiles_filter_enabled)
    )

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(uiState.shareFilePath) {
        uiState.shareFilePath?.let { path ->
            runCatching {
                context.shareFile(File(path), JsonManager.MIME_GNX)
            }.onFailure {
                snackbarHostState.showSnackbar(shareError)
            }
            viewModel.consumeSharedFile()
        }
    }

    noteToShow?.let { profile ->
        HtmlNoteDialog(
            title = profile.name.ifBlank { stringResource(R.string.profiles_creator_note) },
            html = profile.displayNoteHtml,
            onDismiss = { noteToShow = null }
        )
    }

    uiState.exportProfile?.let { profile ->
        IndividualExportDialog(
            profile = profile,
            state = uiState,
            onDismiss = viewModel::dismissIndividualExport,
            onLockedChange = viewModel::setExportLocked,
            onUsePasswordChange = viewModel::setExportUsePassword,
            onPasswordChange = viewModel::setExportPassword,
            onPasswordConfirmationChange = viewModel::setExportPasswordConfirmation,
            exportFolder = viewModel.exportLocation,
            onFileNameChange = viewModel::setExportFileName,
            onLockDeviceChange = viewModel::setExportLockDevice,
            onDeviceIdChange = viewModel::setExportDeviceId,
            onUseThisDevice = viewModel::useThisDeviceForExport,
            onExpiryChange = viewModel::setExportExpiry,
            onNoteChange = viewModel::setExportNoteHtml,
            onSave = { viewModel.exportIndividual(share = false) },
            onShare = { viewModel.exportIndividual(share = true) }
        )
    }

    uiState.profileToDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDelete,
            title = { Text(stringResource(R.string.profiles_delete_title)) },
            text = { Text(stringResource(R.string.profiles_delete_message, pending.name)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonRed)
                ) { Text(stringResource(R.string.btn_delete)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDelete) { Text(stringResource(R.string.btn_cancel_action)) }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.profiles_header),
                icon = Icons.Outlined.Dns,
                chip = stringResource(R.string.profiles_count, profiles.size),
                iconContainer = TertiaryContainer,
                iconTint = OnTertiaryContainer,
                actions = {
                    HeaderAction(
                        icon = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.editor_title_new),
                        onClick = onCreateNew,
                        container = PrimaryContainer,
                        tint = OnPrimaryContainer
                    )
                    HeaderAction(
                        icon = Icons.Outlined.FileDownload,
                        contentDescription = stringResource(R.string.nav_import),
                        onClick = onImport,
                        container = SurfaceVariant,
                        tint = TextPrimary
                    )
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Dimens.SpaceMD),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.profiles_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = ControlShape,
                    colors = ghostFieldColors()
                )
            }

            item {
                ChipSelector(
                    options = ProfileFilter.entries,
                    selected = filter,
                    label = { filterLabels[it] ?: it.label },
                    onSelect = viewModel::setFilter
                )
            }

            if (profiles.isEmpty()) {
                item {
                    if (query.isBlank() && filter == ProfileFilter.ALL) {
                        EmptyProfilesState(onCreateNew)
                    } else {
                        EmptyFilteredState(onClear = {
                            viewModel.clearSearch()
                            viewModel.setFilter(ProfileFilter.ALL)
                        })
                    }
                }
            } else {
                items(items = profiles, key = VpnProfile::id) { profile ->
                    ProfileItem(
                        profile = profile,
                        isActive = profile.id == activeProfileId,
                        onSelect = { viewModel.selectActiveProfile(profile.id) },
                        onFavorite = { viewModel.toggleFavorite(profile) },
                        onDuplicate = { viewModel.duplicateProfile(profile) },
                        onExport = { viewModel.openIndividualExport(profile) },
                        onViewNote = { noteToShow = profile },
                        onEdit = { onEditProfile(profile.id) },
                        onDelete = { viewModel.requestDelete(profile) }
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(Dimens.Space3XL)) }
        }
    }
}

@Composable
private fun ProfileItem(
    profile: VpnProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onFavorite: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onViewNote: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val summary = remember(profile) { ProfileTechnicalSummaries.from(profile) }
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    val content = if (isActive) OnPrimaryContainer else TextPrimary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isActive) PrimaryContainer else SurfaceVariant)
            .clickable(onClick = onSelect)
            .padding(start = Dimens.SpaceLG, top = Dimens.SpaceMD, bottom = Dimens.SpaceSM, end = Dimens.SpaceXS),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isActive) OnPrimaryContainer else SurfaceDim),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    when {
                        profile.isLocked -> Icons.Filled.Lock
                        isActive -> Icons.Filled.CheckCircle
                        else -> Icons.Filled.VpnKey
                    },
                    contentDescription = null,
                    tint = if (isActive) PrimaryContainer else TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = profile.name.ifEmpty { stringResource(R.string.profiles_unnamed) },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary.server,
                    style = MaterialTheme.typography.bodyMedium.copy(color = content.copy(alpha = 0.75f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onFavorite) {
                Icon(
                    if (profile.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = stringResource(R.string.profiles_favorite),
                    tint = if (profile.isFavorite) NeonAmber else content.copy(alpha = 0.6f)
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.profiles_more_actions), tint = content.copy(alpha = 0.8f))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.background(SurfaceElevated)
                ) {
                    ProfileMenuItem(stringResource(R.string.btn_edit), Icons.Filled.Edit, enabled = !profile.isLocked) {
                        menuOpen = false
                        onEdit()
                    }
                    ProfileMenuItem(stringResource(R.string.profiles_duplicate), Icons.Filled.ContentCopy, enabled = !profile.isLocked) {
                        menuOpen = false
                        onDuplicate()
                    }
                    ProfileMenuItem(stringResource(R.string.profiles_export_single), Icons.Filled.Share, enabled = !profile.isLocked) {
                        menuOpen = false
                        onExport()
                    }
                    if (profile.displayNoteHtml.isNotBlank()) {
                        ProfileMenuItem(stringResource(R.string.profiles_view_note), Icons.AutoMirrored.Filled.Notes) {
                            menuOpen = false
                            onViewNote()
                        }
                    }
                    HorizontalDivider(color = BorderSubtle)
                    ProfileMenuItem(stringResource(R.string.btn_delete), Icons.Filled.Delete, tint = NeonRed) {
                        menuOpen = false
                        onDelete()
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(end = Dimens.SpaceMD),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (profile.isLocked) ProfileBadge(stringResource(R.string.profiles_badge_locked), NeonAmber)
            if (profile.expiresAt > 0) {
                val expired = System.currentTimeMillis() >= profile.expiresAt
                ProfileBadge(
                    if (expired) stringResource(R.string.profiles_badge_expired)
                    else stringResource(R.string.profiles_badge_expires,
                        com.ghostnexora.vpn.ui.components.formatExpiry(profile.expiresAt)),
                    if (expired) com.ghostnexora.vpn.ui.theme.Danger else NeonAmber
                )
            }
            ProfileBadge(summary.protocol, if (isActive) OnPrimaryContainer else OnSecondaryContainer)
            summary.transport.takeIf(String::isNotBlank)?.let { ProfileBadge(it, BrandViolet) }
            summary.security.takeIf(String::isNotBlank)?.let { ProfileBadge(it, NeonGreen) }
            profile.tags.take(3).forEach { ProfileBadge("#$it", if (isActive) OnPrimaryContainer else TextSecondary) }
        }

        summary.warnings.firstOrNull()?.let {
            Text(
                it,
                color = NeonAmber,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(end = Dimens.SpaceMD)
            )
        }
        Text(
            text = stringResource(R.string.profiles_created, profile.createdAt.toReadableDate()) +
                profile.lastUsed.takeIf(String::isNotBlank)?.let { " · " + stringResource(R.string.profiles_used, it) }.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = content.copy(alpha = 0.6f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ProfileBadge(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun ProfileMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, color = if (enabled) tint else TextDisabled) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = if (enabled) tint else TextDisabled) },
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
private fun IndividualExportDialog(
    profile: VpnProfile,
    state: ProfileListUiState,
    onDismiss: () -> Unit,
    onLockedChange: (Boolean) -> Unit,
    onUsePasswordChange: (Boolean) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPasswordConfirmationChange: (String) -> Unit,
    exportFolder: String,
    onFileNameChange: (String) -> Unit,
    onLockDeviceChange: (Boolean) -> Unit,
    onDeviceIdChange: (String) -> Unit,
    onUseThisDevice: () -> Unit,
    onExpiryChange: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    var showPreview by remember(profile.id) { mutableStateOf(false) }
    if (showPreview) {
        HtmlNoteDialog(
            title = stringResource(R.string.editor_note_preview),
            html = state.exportNoteHtml,
            onDismiss = { showPreview = false }
        )
    }

    AlertDialog(
        onDismissRequest = {
            if (!state.exportInProgress && !showPreview) onDismiss()
        },
        title = {
            Column {
                Text(stringResource(R.string.export_dialog_title))
                Text(
                    profile.name.ifBlank { stringResource(R.string.profiles_unnamed) },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
            ) {
                Text(
                    stringResource(R.string.export_permissions),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall
                )
                ExportChoiceRow(
                    selected = !state.exportLocked,
                    title = stringResource(R.string.export_editable),
                    description = stringResource(R.string.export_editable_desc),
                    enabled = !state.exportInProgress,
                    onClick = { onLockedChange(false) }
                )
                ExportChoiceRow(
                    selected = state.exportLocked,
                    title = stringResource(R.string.export_choice_locked),
                    description = stringResource(R.string.export_locked_desc),
                    enabled = !state.exportInProgress,
                    onClick = { onLockedChange(true) }
                )

                FormField(
                    value = state.exportFileName,
                    onValueChange = onFileNameChange,
                    label = stringResource(R.string.export_file_name),
                    helper = stringResource(R.string.export_file_name_hint, exportFolder),
                    trailingIcon = { Text(".nxt", color = TextTertiary, modifier = Modifier.padding(end = 12.dp)) },
                    enabled = !state.exportInProgress
                )
                Text(
                    stringResource(R.string.export_protection),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    stringResource(R.string.export_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
                SwitchRow(
                    title = stringResource(R.string.export_custom_password),
                    subtitle = stringResource(R.string.export_custom_password_desc),
                    checked = state.exportUsePassword,
                    enabled = !state.exportInProgress,
                    onCheckedChange = onUsePasswordChange
                )
                if (state.exportUsePassword) {
                    var passwordVisible by remember { mutableStateOf(true) }
                    FormField(
                        value = state.exportPassword,
                        onValueChange = onPasswordChange,
                        label = stringResource(R.string.export_import_password),
                        helper = stringResource(R.string.export_password_hint),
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
                        },
                        enabled = !state.exportInProgress
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.export_device_lock),
                    subtitle = stringResource(R.string.export_device_lock_desc),
                    checked = state.exportLockDevice,
                    enabled = !state.exportInProgress,
                    onCheckedChange = onLockDeviceChange
                )
                if (state.exportLockDevice) {
                    FormField(
                        value = state.exportDeviceId,
                        onValueChange = onDeviceIdChange,
                        label = stringResource(R.string.export_device_id),
                        helper = stringResource(R.string.export_device_id_hint),
                        monospace = true,
                        enabled = !state.exportInProgress
                    )
                    TextButton(onClick = onUseThisDevice, enabled = !state.exportInProgress) {
                        Text(stringResource(R.string.export_device_use_this), color = BrandCyan)
                    }
                }
                com.ghostnexora.vpn.ui.components.ExpirySelector(
                    expiresAt = state.exportExpiresAt,
                    onChange = onExpiryChange,
                    enabled = !state.exportInProgress
                )

                OutlinedTextField(
                    value = state.exportNoteHtml,
                    onValueChange = onNoteChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.export_note)) },
                    supportingText = {
                        Text(stringResource(R.string.export_note_hint))
                    },
                    minLines = 5,
                    maxLines = 10,
                    enabled = !state.exportInProgress
                )
                TextButton(
                    onClick = { showPreview = true },
                    enabled = state.exportNoteHtml.isNotBlank() && !state.exportInProgress
                ) {
                    Text(stringResource(R.string.editor_note_preview), color = NeonCyan)
                }

                Text(
                    stringResource(
                        R.string.export_result,
                        stringResource(if (state.exportLocked) R.string.export_result_locked else R.string.export_result_editable),
                        stringResource(if (state.exportUsePassword) R.string.export_result_app_password else R.string.export_result_app)
                    ) + if (state.exportLockDevice) " · " + stringResource(R.string.export_result_device) else "",
                    color = NeonAmber,
                    style = MaterialTheme.typography.bodySmall
                )
                state.exportError?.let {
                    Text(it, color = NeonRed, style = MaterialTheme.typography.bodySmall)
                }
                if (state.exportInProgress) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onShare,
                enabled = state.exportPasswordValid && !state.exportInProgress
            ) {
                Text(stringResource(R.string.btn_share))
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onSave,
                    enabled = state.exportPasswordValid && !state.exportInProgress
                ) {
                    Text(stringResource(R.string.btn_save))
                }
                TextButton(onClick = onDismiss, enabled = !state.exportInProgress) {
                    Text(stringResource(R.string.btn_cancel_action))
                }
            }
        }
    )
}

@Composable
private fun ExportChoiceRow(
    selected: Boolean,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
            Text(description, color = TextTertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EmptyProfilesState(onCreateNew: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.Space4XL),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXL)
        ) {
            Icon(Icons.Filled.VpnKey, null, tint = TextTertiary, modifier = Modifier.size(72.dp))
            Text(
                stringResource(R.string.profiles_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TextSecondary
            )
            Text(
                text = stringResource(R.string.profiles_empty_message),
                style = MaterialTheme.typography.bodyLarge,
                color = TextTertiary,
                textAlign = TextAlign.Center
            )
            GhostButton(
                text = stringResource(R.string.profiles_empty_action),
                onClick = onCreateNew,
                containerColor = NeonCyan,
                contentColor = TextOnAccent
            )
        }
    }
}

@Composable
private fun EmptyFilteredState(onClear: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.Space4XL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Text(stringResource(R.string.profiles_no_match), color = TextSecondary)
        TextButton(onClick = onClear) { Text(stringResource(R.string.btn_clear_filters)) }
    }
}
