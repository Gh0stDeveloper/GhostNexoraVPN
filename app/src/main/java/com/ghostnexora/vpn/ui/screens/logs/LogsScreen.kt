package com.ghostnexora.vpn.ui.screens.logs

import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.components.GhostSnackbarHost
import androidx.compose.material.icons.outlined.Description
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.HeaderAction
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ghostnexora.vpn.ui.components.VpnLogConsole
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderNormal
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.NeonCyan
import com.ghostnexora.vpn.ui.theme.NeonRed
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.backgroundGradient
import kotlinx.coroutines.launch

@Composable
fun LogsScreen(
    onOpenMenu: () -> Unit = {},
    viewModel: LogsViewModel = hiltViewModel()
) {
    val logs by viewModel.logs.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { viewModel.exportLogs(it, logs) } }

    val copiedLogsMessage = stringResource(R.string.logs_copied)
    fun copyText(text: String, message: String = copiedLogsMessage) {
        clipboard.setText(AnnotatedString(text))
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    if (state.showClearDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClearDialog,
            title = { Text(stringResource(R.string.logs_clear)) },
            text = { Text(stringResource(R.string.logs_clear_message)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmClearLogs) {
                    Text(stringResource(R.string.btn_delete), color = NeonRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissClearDialog) { Text(stringResource(R.string.btn_cancel_action)) }
            }
        )
    }

    Scaffold(
        snackbarHost = { GhostSnackbarHost(snackbarHostState) },
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.nav_logs),
                icon = Icons.Outlined.Description,
                chip = stringResource(R.string.logs_count, logs.size),
                actions = {
                    HeaderAction(
                        icon = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.logs_copy),
                        onClick = { copyText(viewModel.exportLogsAsText(logs), copiedLogsMessage) },
                        container = com.ghostnexora.vpn.ui.theme.PrimaryContainer,
                        tint = com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
                    )
                    HeaderAction(
                        icon = Icons.Filled.SaveAlt,
                        contentDescription = stringResource(R.string.logs_export),
                        onClick = { exportLauncher.launch(LogsViewModel.suggestedFileName()) },
                        container = com.ghostnexora.vpn.ui.theme.SecondaryContainer,
                        tint = com.ghostnexora.vpn.ui.theme.OnSecondaryContainer
                    )
                    HeaderAction(
                        icon = Icons.Filled.DeleteSweep,
                        contentDescription = stringResource(R.string.logs_clear),
                        onClick = viewModel::requestClearLogs
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Dimens.SpaceMD),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            VpnLogConsole(
                logs = logs,
                modifier = Modifier.fillMaxWidth().weight(1f),
                maxHeight = null
            )
        }
    }
}
