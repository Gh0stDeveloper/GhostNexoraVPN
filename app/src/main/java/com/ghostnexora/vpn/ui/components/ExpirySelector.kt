package com.ghostnexora.vpn.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.res.stringResource
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.ChipSelector
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SwitchRow
import com.ghostnexora.vpn.ui.theme.TextSecondary
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

private const val DAY_MS = 24L * 60L * 60L * 1000L
private const val CUSTOM = -1

/** Expiry quick options in days; [CUSTOM] opens the date and time pickers. */
private val PRESETS = listOf(1, 3, 7, 15, 30, CUSTOM)

/**
 * Expiry of an exported file. [expiresAt] is in epoch milliseconds; 0 means
 * the file never expires.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpirySelector(
    expiresAt: Long,
    onChange: (Long) -> Unit,
    enabled: Boolean = true
) {
    var preset by rememberSaveable { mutableStateOf(7) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    var pickedDateUtc by rememberSaveable { mutableStateOf(0L) }

    Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
        SwitchRow(
            title = stringResource(R.string.export_expiry),
            subtitle = if (expiresAt > 0) {
                stringResource(R.string.export_expiry_at, formatExpiry(expiresAt))
            } else {
                stringResource(R.string.export_expiry_desc)
            },
            checked = expiresAt > 0,
            enabled = enabled,
            onCheckedChange = { on ->
                preset = 7
                onChange(if (on) System.currentTimeMillis() + 7 * DAY_MS else 0L)
            }
        )
        if (expiresAt > 0) {
            val customLabel = stringResource(R.string.export_expiry_custom)
            val context = LocalContext.current
            ChipSelector(
                options = PRESETS,
                selected = preset,
                label = { days ->
                    if (days == CUSTOM) customLabel
                    else context.resources.getQuantityString(R.plurals.export_expiry_days, days, days)
                },
                onSelect = { days ->
                    preset = days
                    if (days == CUSTOM) pickDate = true
                    else onChange(System.currentTimeMillis() + days * DAY_MS)
                }
            )
            OutlinedButton(onClick = { pickDate = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Event, contentDescription = null)
                Text(
                    stringResource(R.string.export_expiry_pick),
                    modifier = Modifier.padding(start = Dimens.SpaceSM)
                )
            }
            Text(
                stringResource(R.string.export_expiry_note),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }

    if (pickDate) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = (if (expiresAt > 0) expiresAt else System.currentTimeMillis()).toUtcDate()
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickedDateUtc = dateState.selectedDateMillis ?: 0L
                    pickDate = false
                    if (pickedDateUtc > 0) pickTime = true
                }) { Text(stringResource(R.string.btn_next)) }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    if (pickTime) {
        val initial = Calendar.getInstance().apply {
            timeInMillis = if (expiresAt > 0) expiresAt else System.currentTimeMillis()
        }
        val timeState = rememberTimePickerState(
            initialHour = initial.get(Calendar.HOUR_OF_DAY),
            initialMinute = initial.get(Calendar.MINUTE)
        )
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(stringResource(R.string.export_expiry_time)) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    preset = CUSTOM
                    onChange(combine(pickedDateUtc, timeState.hour, timeState.minute))
                }) { Text(stringResource(R.string.btn_accept)) }
            },
            dismissButton = {
                TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }
}

fun formatExpiry(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))

/** The date picker works with UTC midnights. */
private fun Long.toUtcDate(): Long {
    val local = Calendar.getInstance().apply { timeInMillis = this@toUtcDate }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun combine(utcDate: Long, hour: Int, minute: Int): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcDate }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), hour, minute)
    }.timeInMillis
}
