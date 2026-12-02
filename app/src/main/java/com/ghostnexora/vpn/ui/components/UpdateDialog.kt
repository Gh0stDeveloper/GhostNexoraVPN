package com.ghostnexora.vpn.ui.components

import com.ghostnexora.vpn.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SecurityUpdateGood
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.update.UpdateUiState

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onUpdateNow: () -> Unit
) {
    val busy = state.downloading || state.installing
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Filled.SecurityUpdateGood, contentDescription = null) },
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(stringResource(R.string.update_installed), style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${state.currentVersion} (${state.currentVersionCode})",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column {
                        Text(stringResource(R.string.update_available), style = MaterialTheme.typography.labelMedium)
                        Text(
                            buildString {
                                append(state.latestVersion.ifBlank { stringResource(R.string.update_new_release) })
                                if (state.latestVersionCode > 0) append(" (${state.latestVersionCode})")
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(
                    stringResource(R.string.update_explanation)
                )
                if (state.needsInstallPermission) {
                    Text(
                        stringResource(R.string.update_permission),
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (state.downloading) {
                    LinearProgressIndicator(
                        progress = { state.downloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(stringResource(R.string.update_downloading_progress, state.downloadProgress))
                }
                if (state.releaseNotes.isNotBlank()) {
                    Text(stringResource(R.string.update_notes), fontWeight = FontWeight.SemiBold)
                    Text(state.releaseNotes, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = onUpdateNow, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(
                    when {
                        state.needsInstallPermission -> stringResource(R.string.update_allow)
                        state.downloading -> stringResource(R.string.update_downloading)
                        state.installing -> stringResource(R.string.update_opening)
                        else -> stringResource(R.string.update_install)
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.update_later))
            }
        }
    )
}
