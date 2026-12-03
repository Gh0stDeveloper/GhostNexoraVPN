@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.text.KeyboardOptions
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.IncomingImport
import com.ghostnexora.vpn.ui.IncomingImportBus
import com.ghostnexora.vpn.ui.screens.importexport.ImportExportViewModel
import com.ghostnexora.vpn.ui.theme.NeonRed
import com.ghostnexora.vpn.ui.theme.TextSecondary

/**
 * When a configuration is opened or shared from another app, this dialog comes
 * up over the home screen, asks for the password if the file is encrypted, and
 * imports the profile directly — without routing the user to the Import screen.
 */
@Composable
fun IncomingImportDialog(
    onNotice: (String, Boolean) -> Unit,
    viewModel: ImportExportViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val incoming by IncomingImportBus.pending.collectAsState()
    val state by viewModel.importState.collectAsState()

    var active by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(true) }
    var confirmed by remember { mutableStateOf(false) }

    LaunchedEffect(incoming) {
        when (val item = IncomingImportBus.consume()) {
            is IncomingImport.File -> {
                viewModel.resetImport(); password = ""; confirmed = false; active = true
                viewModel.onFilePicked(item.uri)
            }
            is IncomingImport.Text -> {
                viewModel.resetImport(); password = ""; confirmed = false; active = true
                viewModel.onTextProvided(item.text)
            }
            null -> Unit
        }
    }

    // Preview ready and no password needed: import straight away.
    LaunchedEffect(state.previewProfiles, state.passwordRequired, state.isLoading, active) {
        if (active && !confirmed && !state.isLoading &&
            !state.passwordRequired && state.previewProfiles.isNotEmpty()
        ) {
            confirmed = true
            viewModel.confirmImport(merge = true)
        }
    }

    LaunchedEffect(state.importSuccess) {
        if (active && state.importSuccess) {
            val count = state.importedCount
            viewModel.clearImportMessage()
            viewModel.resetImport()
            active = false
            onNotice(context.getString(R.string.import_home_done, count), true)
        }
    }

    if (!active) return

    AlertDialog(
        onDismissRequest = { active = false; viewModel.resetImport() },
        icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.import_home_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(
                        if (state.passwordRequired) R.string.import_password_required
                        else R.string.import_home_body
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                if (state.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (state.passwordRequired) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.import_password_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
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
                state.error?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall, color = NeonRed)
                }
            }
        },
        confirmButton = {
            if (state.passwordRequired) {
                TextButton(
                    enabled = password.isNotEmpty() && !state.isLoading,
                    onClick = {
                        viewModel.setImportPassword(password)
                        viewModel.retryEncryptedImport()
                    }
                ) { Text(stringResource(R.string.import_unlock)) }
            }
        },
        dismissButton = {
            TextButton(onClick = { active = false; viewModel.resetImport() }) {
                Text(stringResource(R.string.settings_cancel))
            }
        }
    )
}
