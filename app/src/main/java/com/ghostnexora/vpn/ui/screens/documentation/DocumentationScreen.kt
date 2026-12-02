@file:OptIn(ExperimentalMaterial3Api::class)

package com.ghostnexora.vpn.ui.screens.documentation

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.ConnectionMode
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.SectionShape
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.SurfaceVariant
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning

@Composable
fun DocumentationScreen(onBack: () -> Unit) {
    val supported = ConnectionMode.entries.filter(ConnectionMode::supported)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.docs_title)) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
        ) {
            DocBlock(Icons.Outlined.VerifiedUser, R.string.docs_connection_title, R.string.docs_connection_body, Success)
            DocBlock(Icons.Outlined.HealthAndSafety, R.string.docs_diagnostics_title, R.string.docs_diagnostics_body, BrandCyan)
            DocBlock(Icons.Outlined.FileDownload, R.string.docs_import_title, R.string.docs_import_body, BrandCyan)
            DocBlock(Icons.Outlined.Layers, R.string.docs_v2ray_title, R.string.docs_v2ray_body, BrandViolet)
            DocBlock(Icons.Outlined.Code, R.string.docs_payload_title, R.string.docs_payload_body, Warning)
            DocBlock(Icons.Outlined.Apps, R.string.docs_routing_title, R.string.docs_routing_body, BrandCyan)
            DocBlock(Icons.Outlined.Lock, R.string.docs_privacy_title, R.string.docs_privacy_body, Success)

            SectionCard(
                title = stringResource(R.string.docs_methods),
                subtitle = stringResource(R.string.docs_methods_hint),
                icon = Icons.Outlined.Layers,
                accent = BrandViolet
            ) {
                supported.forEach { mode ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceDim)
                            .padding(Dimens.SpaceMD),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(mode.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text(
                            stringResource(R.string.docs_fields, mode.requiredFields.joinToString(" · ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary
                        )
                    }
                }
            }

            DocBlock(Icons.Outlined.Checklist, R.string.docs_test_title, R.string.docs_test_body, BrandCyan)
            DocBlock(Icons.AutoMirrored.Outlined.MenuBook, R.string.docs_repo_title, R.string.docs_repo_body, Success)

            Spacer(Modifier.height(Dimens.Space3XL))
        }
    }
}

@Composable
private fun DocBlock(icon: ImageVector, @StringRes title: Int, @StringRes body: Int, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionShape)
            .background(SurfaceVariant)
            .border(1.dp, BorderSubtle, SectionShape)
            .padding(Dimens.SpaceLG),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(color.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
    }
}
