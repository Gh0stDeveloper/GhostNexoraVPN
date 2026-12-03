@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.importexport

import android.content.ClipboardManager
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.IncomingImport
import com.ghostnexora.vpn.ui.IncomingImportBus
import com.ghostnexora.vpn.ui.components.HtmlNoteDialog
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BannerTone
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.FormField
import com.ghostnexora.vpn.ui.theme.GhostButton
import com.ghostnexora.vpn.ui.theme.GhostOutlineButton
import com.ghostnexora.vpn.ui.theme.InfoBanner
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SectionShape
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.SurfaceElevated
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextOnAccent
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning
import com.ghostnexora.vpn.util.JsonManager
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch

@Composable
fun ImportScreen(
    onBack: () -> Unit,
    viewModel: ImportExportViewModel = hiltViewModel()
) {
    val state by viewModel.importState.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var notePreview by remember { mutableStateOf<Pair<String, String>?>(null) }
    val qrScanner = remember(context) { GmsBarcodeScanning.getClient(context) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::onFilePicked)
    }

    val qrEmptyMessage = stringResource(R.string.import_qr_empty)
    val qrErrorMessage = stringResource(R.string.import_qr_error)
    val clipboardEmptyMessage = stringResource(R.string.import_clipboard_empty)
    val clipboardSource = stringResource(R.string.import_source_clipboard)
    val creatorNoteTitle = stringResource(R.string.profiles_creator_note)
    val importedMessage = stringResource(R.string.import_done, state.importedCount)
    val importedSkippedMessage = stringResource(
        R.string.import_done_skipped,
        state.importedCount,
        state.skippedDuplicateCount
    )

    val sharedSource = stringResource(R.string.import_source_shared)
    val incoming by IncomingImportBus.pending.collectAsState()
    LaunchedEffect(incoming) {
        when (val item = IncomingImportBus.consume()) {
            is IncomingImport.File -> viewModel.onFilePicked(item.uri)
            is IncomingImport.Text -> viewModel.onTextProvided(item.text, sharedSource)
            null -> Unit
        }
    }

    notePreview?.let { (title, html) ->
        HtmlNoteDialog(title = title, html = html, onDismiss = { notePreview = null })
    }

    LaunchedEffect(state.importSuccess) {
        if (state.importSuccess) {
            snackbar.showSnackbar(if (state.skippedDuplicateCount > 0) importedSkippedMessage else importedMessage)
            viewModel.clearImportMessage()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            viewModel.clearImportMessage()
        }
    }

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbar) },
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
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
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            item {
                SectionCard(
                    title = stringResource(R.string.import_sources_title),
                    subtitle = stringResource(R.string.import_summary),
                    icon = Icons.Outlined.FileDownload
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                        SourceTile(
                            icon = Icons.Outlined.FolderOpen,
                            label = stringResource(R.string.import_source_file),
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                picker.launch(
                                    arrayOf(JsonManager.MIME_GNX, "application/octet-stream", "application/json", "text/plain", "*/*")
                                )
                            }
                        )
                        SourceTile(
                            icon = Icons.Outlined.QrCodeScanner,
                            label = stringResource(R.string.import_source_qr),
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                qrScanner.startScan()
                                    .addOnSuccessListener { barcode ->
                                        val raw = barcode.rawValue.orEmpty().trim()
                                        if (raw.isNotEmpty()) viewModel.onTextProvided(raw, "QR")
                                        else scope.launch { snackbar.showSnackbar(qrEmptyMessage) }
                                    }
                                    .addOnFailureListener { error ->
                                        scope.launch { snackbar.showSnackbar(error.message?.take(120) ?: qrErrorMessage) }
                                    }
                            }
                        )
                        SourceTile(
                            icon = Icons.Outlined.ContentPaste,
                            label = stringResource(R.string.import_source_clipboard),
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val raw = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (raw.isBlank()) scope.launch { snackbar.showSnackbar(clipboardEmptyMessage) }
                                else viewModel.onTextProvided(raw, clipboardSource)
                            }
                        )
                    }
                    if (state.isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = BrandCyan,
                            trackColor = SurfaceElevated
                        )
                    }
                }
            }

            if (state.passwordRequired && (state.selectedUri != null || state.selectedRawText != null)) {
                item {
                    SectionCard(
                        title = stringResource(R.string.import_password_label),
                        subtitle = stringResource(R.string.import_password_required),
                        icon = Icons.Outlined.Lock,
                        accent = Warning
                    ) {
                        var importPasswordVisible by remember { mutableStateOf(false) }
                        FormField(
                            value = state.password,
                            onValueChange = viewModel::setImportPassword,
                            label = stringResource(R.string.import_password_label),
                            helper = stringResource(R.string.import_password_hint),
                            keyboardType = KeyboardType.Password,
                            visualTransformation = if (importPasswordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { importPasswordVisible = !importPasswordVisible }) {
                                    Icon(
                                        if (importPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = stringResource(
                                            if (importPasswordVisible) R.string.editor_hide_secret else R.string.editor_show_secret
                                        )
                                    )
                                }
                            },
                            enabled = !state.isLoading
                        )
                        GhostButton(
                            text = stringResource(R.string.import_unlock),
                            onClick = viewModel::retryEncryptedImport,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state.password.isNotEmpty() && !state.isLoading,
                            containerColor = BrandCyan,
                            contentColor = TextOnAccent
                        )
                    }
                }
            }

            if (state.hasFile || state.sourceName.isNotBlank()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                        val validation = state.validation
                        InfoBanner(
                            title = state.fileName.takeIf(String::isNotBlank) ?: stringResource(R.string.import_content),
                            text = listOfNotNull(state.sourceName.takeIf(String::isNotBlank), validation?.message)
                                .joinToString(" · "),
                            tone = when {
                                validation == null -> BannerTone.INFO
                                validation.isValid -> BannerTone.SUCCESS
                                else -> BannerTone.WARNING
                            }
                        )
                        if (state.duplicateCount > 0) {
                            InfoBanner(
                                text = stringResource(R.string.import_duplicates, state.duplicateCount),
                                tone = BannerTone.WARNING
                            )
                        }
                    }
                }
            }

            if (state.previewProfiles.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.import_preview_count, state.previewProfiles.size),
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                itemsIndexed(state.previewProfiles.take(12), key = { _, profile -> profile.id }) { index, profile ->
                    val summary = state.technicalSummaries.getOrNull(index)
                    PreviewCard(
                        name = profile.name.takeIf(String::isNotBlank) ?: stringResource(R.string.profile_unnamed),
                        headline = "${summary?.protocol ?: profile.connectionModeLabel} · ${summary?.server ?: profile.serverAddress}",
                        locked = profile.isLocked,
                        rows = if (profile.isLocked || summary == null) {
                            emptyList()
                        } else {
                            listOfNotNull(
                                stringResource(R.string.import_row_transport) to summary.transport,
                                stringResource(R.string.import_row_security) to summary.security,
                                summary.sni.takeIf(String::isNotBlank)?.let { "SNI" to it },
                                summary.hostHeader.takeIf(String::isNotBlank)?.let { "Host" to it },
                                summary.path.takeIf(String::isNotBlank)?.let { "Path" to it },
                                summary.serviceName.takeIf(String::isNotBlank)?.let { "Service" to it },
                                summary.proxy.takeIf(String::isNotBlank)?.let { "Proxy" to it }
                            )
                        },
                        warnings = summary?.warnings.orEmpty(),
                        hasNote = profile.displayNoteHtml.isNotBlank(),
                        onNote = { notePreview = profile.name.ifBlank { creatorNoteTitle } to profile.displayNoteHtml }
                    )
                }
                if (state.previewProfiles.size > 12) {
                    item {
                        Text(
                            stringResource(R.string.import_preview_more, state.previewProfiles.size),
                            color = TextTertiary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                        GhostButton(
                            text = stringResource(R.string.import_merge_unique),
                            onClick = { viewModel.confirmImport(true) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state.canImport,
                            containerColor = BrandCyan,
                            contentColor = TextOnAccent
                        )
                        GhostOutlineButton(
                            text = stringResource(R.string.import_replace),
                            onClick = { viewModel.confirmImport(false) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state.canImport,
                            borderColor = Warning,
                            contentColor = Warning
                        )
                        Text(
                            stringResource(R.string.import_replace_hint),
                            color = TextTertiary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                InfoBanner(text = stringResource(R.string.import_footer))
                Spacer(Modifier.height(Dimens.SpaceXXL))
            }
        }
    }
}

@Composable
private fun SourceTile(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceDim)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = Dimens.SpaceLG, horizontal = Dimens.SpaceSM),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BrandCyan.copy(alpha = if (enabled) 0.14f else 0.05f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (enabled) BrandCyan else TextTertiary)
        }
        Text(
            label,
            color = if (enabled) TextPrimary else TextTertiary,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun PreviewCard(
    name: String,
    headline: String,
    locked: Boolean,
    rows: List<Pair<String, String>>,
    warnings: List<String>,
    hasNote: Boolean,
    onNote: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .padding(Dimens.SpaceLG),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXS)
    ) {
        Text(name, color = TextPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(headline, color = BrandCyan, style = MaterialTheme.typography.bodySmall)
        if (locked) {
            InfoBanner(text = stringResource(R.string.import_locked_profile), tone = BannerTone.WARNING)
        }
        rows.forEach { (label, value) -> TechnicalRow(label, value) }
        warnings.forEach { warning ->
            Text(warning, color = Warning, style = MaterialTheme.typography.labelSmall)
        }
        if (hasNote) {
            TextButton(onClick = onNote) {
                Text(stringResource(R.string.import_creator_note), color = BrandCyan)
            }
        }
    }
}

@Composable
private fun TechnicalRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Text(label, color = TextTertiary, style = MaterialTheme.typography.labelSmall)
        Text(
            value,
            color = TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
