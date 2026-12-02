package com.ghostnexora.vpn.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.ChipSelector
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.FieldCaption
import com.ghostnexora.vpn.ui.theme.FormField
import com.ghostnexora.vpn.ui.theme.OnPrimaryContainer
import com.ghostnexora.vpn.ui.theme.PrimaryContainer
import com.ghostnexora.vpn.ui.theme.SegmentedSelector
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.util.PayloadEngine
import com.ghostnexora.vpn.util.PayloadGenerator
import com.ghostnexora.vpn.util.PayloadHeader
import com.ghostnexora.vpn.util.PayloadInjection
import com.ghostnexora.vpn.util.PayloadMethod
import com.ghostnexora.vpn.util.PayloadSpec

/**
 * Payload generator: method, injection type, bug host, HTTP version and
 * headers. The result is written in the editable payload syntax.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PayloadGeneratorSheet(
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var method by rememberSaveable { mutableStateOf(PayloadMethod.CONNECT) }
    var injection by rememberSaveable { mutableStateOf(PayloadInjection.NORMAL) }
    var bugHost by rememberSaveable { mutableStateOf("") }
    var http11 by rememberSaveable { mutableStateOf(true) }
    var headerNames by rememberSaveable {
        mutableStateOf(setOf(PayloadHeader.HOST.name, PayloadHeader.CONNECTION.name).toList())
    }
    var userAgent by rememberSaveable { mutableStateOf(PayloadSpec.DEFAULT_USER_AGENT) }
    val headers = headerNames.map(PayloadHeader::valueOf).toSet()

    val generated = remember(method, injection, bugHost, http11, headers, userAgent) {
        PayloadGenerator.generate(PayloadSpec(method, injection, bugHost, http11, headers, userAgent))
    }
    val preview = remember(generated) { PayloadEngine.toVisiblePreview(generated) }
    val valid = remember(generated) { PayloadEngine.validate(generated).isValid }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
                .padding(bottom = Dimens.SpaceXXL),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            Text(
                stringResource(R.string.payload_generator_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                stringResource(R.string.payload_generator_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            FieldCaption(stringResource(R.string.payload_generator_method))
            ChipSelector(
                options = PayloadMethod.entries,
                selected = method,
                label = { it.name },
                onSelect = { method = it }
            )

            FieldCaption(stringResource(R.string.payload_generator_injection))
            val injectionLabels = PayloadInjection.entries.associateWith { injectionLabel(it) }
            ChipSelector(
                options = PayloadInjection.entries,
                selected = injection,
                label = { injectionLabels.getValue(it) },
                onSelect = { injection = it }
            )
            Text(injectionHint(injection), style = MaterialTheme.typography.bodySmall, color = TextSecondary)

            FormField(
                value = bugHost,
                onValueChange = { bugHost = it.trim() },
                label = stringResource(R.string.payload_generator_bug_host),
                placeholder = "bug.example.com",
                helper = stringResource(R.string.payload_generator_bug_host_hint)
            )

            FieldCaption(stringResource(R.string.payload_generator_version))
            SegmentedSelector(
                options = listOf(true, false),
                selected = http11,
                label = { if (it) "HTTP/1.1" else "HTTP/1.0" },
                onSelect = { http11 = it }
            )

            FieldCaption(stringResource(R.string.payload_generator_headers))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXS)
            ) {
                PayloadHeader.entries.forEach { header ->
                    val selected = header in headers
                    FilterChip(
                        selected = selected,
                        onClick = {
                            headerNames = if (selected) headerNames - header.name else headerNames + header.name
                        },
                        label = { Text(header.header) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PrimaryContainer,
                            selectedLabelColor = OnPrimaryContainer
                        )
                    )
                }
            }
            if (PayloadHeader.USER_AGENT in headers) {
                FormField(
                    value = userAgent,
                    onValueChange = { userAgent = it },
                    label = PayloadHeader.USER_AGENT.header,
                    singleLine = false
                )
            }

            FieldCaption(stringResource(R.string.payload_editor_preview))
            Text(
                preview,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDim, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = TextSecondary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.btn_cancel))
                }
                Button(
                    onClick = { onApply(generated) },
                    enabled = valid,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.payload_generator_apply))
                }
            }
        }
    }
}

@Composable
private fun injectionLabel(injection: PayloadInjection): String = stringResource(
    when (injection) {
        PayloadInjection.NORMAL -> R.string.payload_injection_normal
        PayloadInjection.FRONT_QUERY -> R.string.payload_injection_front_query
        PayloadInjection.BACK_QUERY -> R.string.payload_injection_back_query
        PayloadInjection.FRONT_INJECT -> R.string.payload_injection_front_inject
        PayloadInjection.BACK_INJECT -> R.string.payload_injection_back_inject
        PayloadInjection.SPLIT -> R.string.payload_injection_split
    }
)

@Composable
private fun injectionHint(injection: PayloadInjection): String = stringResource(
    when (injection) {
        PayloadInjection.NORMAL -> R.string.payload_injection_normal_hint
        PayloadInjection.FRONT_QUERY -> R.string.payload_injection_front_query_hint
        PayloadInjection.BACK_QUERY -> R.string.payload_injection_back_query_hint
        PayloadInjection.FRONT_INJECT -> R.string.payload_injection_front_inject_hint
        PayloadInjection.BACK_INJECT -> R.string.payload_injection_back_inject_hint
        PayloadInjection.SPLIT -> R.string.payload_injection_split_hint
    }
)
