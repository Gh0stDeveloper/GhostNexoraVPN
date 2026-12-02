package com.ghostnexora.vpn.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.NavRow
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SwitchRow
import com.ghostnexora.vpn.ui.theme.ValueRow

@Composable
internal fun SettingsSection(
    title: String,
    icon: ImageVector = Icons.Outlined.Settings,
    content: @Composable () -> Unit
) {
    SectionCard(title = title, icon = icon) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) { content() }
    }
}

@Composable
internal fun SwitchSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SwitchRow(title = title, subtitle = subtitle, checked = checked, onCheckedChange = onCheckedChange)
}

@Composable
internal fun ListSetting(
    title: String,
    value: String,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    NavRow(title = title, value = value, icon = icon, onClick = onClick)
}

@Composable
internal fun InfoRow(
    title: String,
    value: String
) {
    ValueRow(title = title, value = value)
}
