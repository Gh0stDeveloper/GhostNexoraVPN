@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.ControlShape
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.util.AppIcon

/** Dialog that lets the user preview and choose the launcher icon. */
@Composable
fun AppIconDialog(
    current: AppIcon,
    onPick: (AppIcon) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_app_icon)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
            ) {
                Text(
                    stringResource(R.string.settings_app_icon_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                AppIcon.entries.forEach { icon ->
                    AppIconRow(icon = icon, selected = icon == current) { onPick(icon) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_close)) } }
    )
}

@Composable
private fun AppIconRow(
    icon: AppIcon,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .then(if (selected) Modifier.border(2.dp, BrandCyan, ControlShape) else Modifier)
            .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Image(
            painter = painterResource(icon.preview),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
        )
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(icon.labelRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                stringResource(icon.descRes),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        if (selected) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = BrandCyan)
        } else {
            Box(Modifier.size(24.dp))
        }
    }
}
