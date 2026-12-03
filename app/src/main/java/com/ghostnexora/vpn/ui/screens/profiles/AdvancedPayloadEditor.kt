package com.ghostnexora.vpn.ui.screens.profiles

import com.ghostnexora.vpn.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.NeonAmber
import com.ghostnexora.vpn.ui.theme.NeonCyan
import com.ghostnexora.vpn.ui.theme.NeonGreen
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.util.PayloadContext
import com.ghostnexora.vpn.util.PayloadEngine
import com.ghostnexora.vpn.util.PayloadTemplate
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.unit.sp
import com.ghostnexora.vpn.ui.theme.SurfaceDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.TextTertiary

/** Variables of the payload syntax; they are protocol tokens, not translated text. */
private const val PAYLOAD_TOKENS =
    "[host] [port] [host_port] [sni] [proxy] [proxy_port] [crlf] [lf] [cr] [split] [delay=500] [rotate] [random]"

@Composable
fun AdvancedPayloadEditor(
    payload: String,
    host: String,
    port: Int,
    sni: String,
    proxyHost: String,
    proxyPort: Int,
    onPayloadChange: (String) -> Unit
) {
    val validation = remember(payload) { PayloadEngine.validate(payload) }
    val preview = remember(payload, host, port, sni, proxyHost, proxyPort) {
        runCatching {
            PayloadEngine.compile(
                raw = payload,
                context = PayloadContext(
                    host = host.ifBlank { "example.com" },
                    port = port.coerceIn(1, 65535),
                    sni = sni.ifBlank { host.ifBlank { "example.com" } },
                    proxyHost = proxyHost,
                    proxyPort = proxyPort
                ),
                deterministicSeed = 1L
            )
        }.getOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceVariant, RoundedCornerShape(16.dp))
            .padding(Dimens.SpaceMD),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Text(stringResource(R.string.payload_editor_title), color = TextPrimary, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.payload_editor_hint),
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        var showGenerator by rememberSaveable { mutableStateOf(false) }
        Button(onClick = { showGenerator = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.AutoFixHigh, contentDescription = null)
            Text(stringResource(R.string.payload_generator_open), modifier = Modifier.padding(start = Dimens.SpaceSM))
        }
        if (showGenerator) {
            PayloadGeneratorSheet(
                onDismiss = { showGenerator = false },
                onApply = { generated ->
                    onPayloadChange(generated)
                    showGenerator = false
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PayloadTemplate.entries.forEach { template ->
                AssistChip(
                    onClick = { onPayloadChange(PayloadEngine.template(template)) },
                    label = { Text(template.label) }
                )
            }
        }

        Text(
            stringResource(R.string.payload_editor_field),
            color = TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = payload,
            onValueChange = onPayloadChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp),
            minLines = 8,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 22.sp
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = SurfaceDark,
                unfocusedContainerColor = SurfaceDark,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = BrandCyan,
                unfocusedBorderColor = BorderSubtle
            ),
            shape = RoundedCornerShape(14.dp)
        )
        Text(
            PAYLOAD_TOKENS,
            color = TextTertiary,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
        )

        validation.errors.forEach { error ->
            Text(error, color = NeonAmber, style = MaterialTheme.typography.bodySmall)
        }
        validation.warnings.forEach { warning ->
            Text(warning, color = NeonAmber, style = MaterialTheme.typography.labelSmall)
        }
        if (validation.isValid && preview != null) {
            Text(
                stringResource(R.string.payload_editor_valid, preview.segmentCount, preview.totalDelayMs),
                color = NeonGreen,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}