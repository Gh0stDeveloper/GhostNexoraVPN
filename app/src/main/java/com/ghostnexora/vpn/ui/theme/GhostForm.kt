@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// ══════════════════════════════════════════════════════════════════════════
// GHOST NEXORA VPN — FORM AND LAYOUT COMPONENTS
// Shared building blocks for editors and settings screens.
// ══════════════════════════════════════════════════════════════════════════

val SectionShape = RoundedCornerShape(28.dp)
val ControlShape = RoundedCornerShape(20.dp)
val PillShape = RoundedCornerShape(50)

/**
 * Large tonal container with a colored icon and title, used to group related
 * fields and rows. Inner rows use [SurfaceDim] so they stand out without borders.
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accent: Color = BrandCyan,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .padding(Dimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                Box(Modifier.size(Dimens.SpaceMD))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
        content()
    }
}

@Composable
fun ghostFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandCyan,
    unfocusedBorderColor = Color.Transparent,
    disabledBorderColor = Color.Transparent,
    errorBorderColor = Danger,
    focusedLabelColor = BrandCyan,
    unfocusedLabelColor = TextSecondary,
    cursorColor = BrandCyan,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    disabledTextColor = TextDisabled,
    focusedContainerColor = SurfaceDim,
    unfocusedContainerColor = SurfaceDim,
    disabledContainerColor = SurfaceDark,
    errorContainerColor = SurfaceDim,
    focusedSupportingTextColor = TextSecondary,
    unfocusedSupportingTextColor = TextTertiary,
    errorSupportingTextColor = Danger
)

/** Text field with the app styling, helper text and inline error. */
@Composable
fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    helper: String? = null,
    error: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    monospace: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val supportingMessage = error ?: helper
    val supporting: (@Composable () -> Unit)? = if (supportingMessage != null) {
        { Text(supportingMessage) }
    } else {
        null
    }
    val placeholderContent: (@Composable () -> Unit)? = if (placeholder != null) {
        { Text(placeholder, color = TextTertiary) }
    } else {
        null
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholderContent,
        supportingText = supporting,
        isError = error != null,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines,
        enabled = enabled,
        textStyle = if (monospace) {
            MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
        } else {
            MaterialTheme.typography.bodyLarge
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        trailingIcon = trailingIcon,
        shape = ControlShape,
        colors = ghostFieldColors(),
        modifier = modifier.fillMaxWidth()
    )
}

/** Small uppercase caption placed above a group of controls. */
@Composable
fun FieldCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = TextTertiary,
        fontWeight = FontWeight.SemiBold
    )
}

/**
 * Equal-width row of pill buttons for two to four mutually exclusive options
 * with short labels. The selected pill is outlined with the accent color.
 */
@Composable
fun <T> SegmentedSelector(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true }
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val isEnabled = enabled(option)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(PillShape)
                    .background(if (isSelected) PrimaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                    .border(
                        if (isSelected) 2.dp else 1.dp,
                        if (isSelected) BrandCyan else BorderNormal,
                        PillShape
                    )
                    .selectable(
                        selected = isSelected,
                        enabled = isEnabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(option) }
                    )
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label(option),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    color = when {
                        !isEnabled -> TextDisabled
                        isSelected -> BrandCyan
                        else -> TextPrimary
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** Wrapping group of selectable chips for longer option lists. */
@Composable
fun <T> ChipSelector(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXS)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                leadingIcon = if (isSelected) {
                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
                shape = RoundedCornerShape(12.dp),
                border = null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = SurfaceDim,
                    labelColor = TextSecondary,
                    selectedContainerColor = PrimaryContainer,
                    selectedLabelColor = OnPrimaryContainer,
                    selectedLeadingIconColor = OnPrimaryContainer
                )
            )
        }
    }
}

/** Read-only dropdown for picking one value from a list. */
@Composable
fun <T> DropdownField(
    label: String,
    options: List<T>,
    selected: T,
    display: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    helper: String? = null,
    description: ((T) -> String?)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = display(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            supportingText = if (helper != null) {
                { Text(helper) }
            } else {
                null
            },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = ControlShape,
            colors = ghostFieldColors(),
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(SurfaceElevated)
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                display(option),
                                color = if (option == selected) BrandCyan else TextPrimary
                            )
                            description?.invoke(option)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

/**
 * Tonal row with a title, optional description and a trailing switch. The
 * whole row is the touch target and turns accent-tinted while enabled.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(if (checked && enabled) PrimaryContainer else SurfaceDim)
            .selectable(
                selected = checked,
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    !enabled -> TextDisabled
                    checked -> OnPrimaryContainer
                    else -> TextPrimary
                },
                fontWeight = FontWeight.SemiBold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (checked && enabled) OnPrimaryContainer.copy(alpha = 0.8f) else TextSecondary
                )
            }
        }
        GhostSwitch(checked = checked, enabled = enabled)
    }
}

/** Switch with a check mark in the thumb, styled for the tonal palette. */
@Composable
fun GhostSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: ((Boolean) -> Unit)? = null) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = if (checked) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else {
            null
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = PrimaryContainer,
            checkedIconColor = OnPrimaryContainer,
            checkedTrackColor = BrandCyan,
            checkedBorderColor = BrandCyan,
            uncheckedThumbColor = TextTertiary,
            uncheckedTrackColor = SurfaceVariant,
            uncheckedBorderColor = TextTertiary
        )
    )
}

enum class BannerTone { INFO, WARNING, ERROR, SUCCESS }

/** Inline message with an icon; the tone is conveyed by text and icon, not color alone. */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: BannerTone = BannerTone.INFO,
    title: String? = null
) {
    val (color, icon) = when (tone) {
        BannerTone.INFO -> Info to Icons.Outlined.Info
        BannerTone.WARNING -> Warning to Icons.Outlined.WarningAmber
        BannerTone.ERROR -> Danger to Icons.Outlined.ErrorOutline
        BannerTone.SUCCESS -> Success to Icons.Filled.Check
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.28f), ControlShape)
            .padding(Dimens.SpaceMD),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = color)
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

/** Collapsible block for advanced options. */
@Composable
fun ExpandableBlock(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "expand-rotation")
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .heightIn(min = 52.dp)
                .padding(horizontal = Dimens.SpaceMD, vertical = Dimens.SpaceSM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                }
            }
            Icon(
                Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.rotate(rotation)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier.padding(
                    start = Dimens.SpaceMD,
                    end = Dimens.SpaceMD,
                    bottom = Dimens.SpaceMD
                ),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD),
                content = content
            )
        }
    }
}

/** Selectable card with a radio indicator, title and description. */
@Composable
fun OptionCard(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(if (selected) PrimaryContainer else SurfaceDim)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .border(2.dp, if (selected) BrandCyan else BorderNormal, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(BrandCyan)
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) TextPrimary else TextDisabled,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

/** Square-cornered checkbox styled for the dark palette. */
@Composable
fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier, locked: Boolean = false) {
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) BrandCyan else Color.Transparent)
            .border(2.dp, if (selected) BrandCyan else if (locked) Warning else BorderNormal, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = TextOnAccent, modifier = Modifier.size(15.dp))
    }
}
