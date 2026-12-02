@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.compatibility

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SectionShape
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning

enum class CompatibilityStatus(@StringRes val labelRes: Int) {
    CI_VERIFIED(R.string.compat_status_ci),
    DEVICE_PENDING(R.string.compat_status_device),
    EXPERIMENTAL(R.string.compat_status_experimental),
    NOT_AVAILABLE(R.string.compat_status_missing)
}

data class CompatibilityEntry(
    val family: String,
    val mode: String,
    val transports: String,
    val status: CompatibilityStatus,
    @StringRes val noteRes: Int,
    @StringRes val modeRes: Int? = null
)

private val compatibilityEntries = listOf(
    CompatibilityEntry("SSH", "Conexión directa", "Password · TCP", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_1, R.string.compat_name_direct),
    CompatibilityEntry("SSH", "SSH + SSL", "TLS 1.2/1.3 · SNI", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_2, null),
    CompatibilityEntry("SSH", "SSH + Payload", "HTTP 200/101 · payload", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_3, null),
    CompatibilityEntry("SSH", "SSH + SSL + Payload", "TLS → payload → SSH", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_4, null),
    CompatibilityEntry("SSH", "SSH + Proxy", "HTTP CONNECT · SOCKS5", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_5, null),
    CompatibilityEntry("Xray", "VLESS", "TCP · WS · gRPC · XHTTP · HTTPUpgrade · mKCP", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_6, null),
    CompatibilityEntry("Xray", "VMess", "TCP · WS · gRPC · XHTTP · TLS", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_7, null),
    CompatibilityEntry("Xray", "Trojan", "TCP · WS · gRPC · TLS/REALITY", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_8, null),
    CompatibilityEntry("Xray", "Shadowsocks", "TCP · UDP · ss://", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_9, null),
    CompatibilityEntry("Xray", "Proxy HTTPS", "HTTP CONNECT / TLS", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_10, null),
    CompatibilityEntry("Xray", "SOCKS5 + TLS", "SOCKS5 / TLS", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_11, null),
    CompatibilityEntry("Xray", "Hysteria2", "QUIC · UDP · TLS · Salamander", CompatibilityStatus.EXPERIMENTAL, R.string.compat_note_12, null),
    CompatibilityEntry("DNS", "DNSTT + Xray", "UDP DNS · DoT · DoH", CompatibilityStatus.DEVICE_PENDING, R.string.compat_note_13, null),
    CompatibilityEntry("Core", "TUN Android", "IPv4 · IPv4 + IPv6", CompatibilityStatus.CI_VERIFIED, R.string.compat_note_14, null),
    CompatibilityEntry("App", "Split tunneling", "allowed · disallowed apps", CompatibilityStatus.CI_VERIFIED, R.string.compat_note_15, null)
)

@Composable
fun CompatibilityScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.compat_title), fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(R.string.compat_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        },
        containerColor = androidx.compose.ui.graphics.Color.Transparent
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            items(compatibilityEntries) { entry -> CompatibilityCard(entry) }
        }
    }
}

@Composable
private fun CompatibilityCard(entry: CompatibilityEntry) {
    val statusColor = when (entry.status) {
        CompatibilityStatus.CI_VERIFIED -> Success
        CompatibilityStatus.DEVICE_PENDING -> Warning
        CompatibilityStatus.EXPERIMENTAL -> BrandViolet
        CompatibilityStatus.NOT_AVAILABLE -> TextTertiary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .padding(Dimens.SpaceLG),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXS)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.modeRes?.let { stringResource(it) } ?: entry.mode,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(entry.family, color = TextTertiary, style = MaterialTheme.typography.labelSmall)
            }
            StatusBadge(stringResource(entry.status.labelRes), statusColor)
        }
        Text(entry.transports, color = BrandCyan, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(entry.noteRes), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatusBadge(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color
    )
}
