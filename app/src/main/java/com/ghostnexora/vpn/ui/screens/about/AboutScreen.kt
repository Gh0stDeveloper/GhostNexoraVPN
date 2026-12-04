package com.ghostnexora.vpn.ui.screens.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.BuildConfig
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.BorderSubtle
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.BrandViolet
import com.ghostnexora.vpn.ui.theme.ControlShape
import com.ghostnexora.vpn.ui.theme.Dimens
import com.ghostnexora.vpn.ui.theme.SectionCard
import com.ghostnexora.vpn.ui.theme.ScreenHeader
import com.ghostnexora.vpn.ui.theme.Success
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.Warning

private const val TELEGRAM_URL = "https://t.me/Gh0stDeveloper"
private const val EMAIL        = "ghostnexora@gmail.com"

@Composable
fun AboutScreen(onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val emailSubject = stringResource(R.string.about_email_subject)

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.nav_about),
            icon = Icons.Outlined.Info,
            onBack = onBack
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.SpaceSM),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceLG)
        ) {
            AboutHeader()

            SectionCard(
                title = stringResource(R.string.about_project_title),
                icon = Icons.Outlined.Info
            ) {
                Text(
                    stringResource(R.string.about_project_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            SectionCard(
                title = stringResource(R.string.about_capabilities_title),
                icon = Icons.Outlined.VerifiedUser,
                accent = Success
            ) {
                FeatureRow(Icons.Outlined.VpnLock, stringResource(R.string.about_feature_routing), stringResource(R.string.about_feature_routing_desc), BrandCyan)
                FeatureRow(Icons.Outlined.Lock, stringResource(R.string.about_feature_profiles), stringResource(R.string.about_feature_profiles_desc), Success)
                FeatureRow(Icons.Outlined.Sync, stringResource(R.string.about_feature_reconnect), stringResource(R.string.about_feature_reconnect_desc), Warning)
                FeatureRow(Icons.Outlined.Terminal, stringResource(R.string.about_feature_logs), stringResource(R.string.about_feature_logs_desc), BrandViolet)
            }

            SectionCard(
                title = stringResource(R.string.about_contact_title),
                icon = Icons.Outlined.Person,
                accent = BrandViolet
            ) {
                Text(
                    "Ghost Developer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    stringResource(R.string.about_developer_role),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(Dimens.SpaceXS))
                ContactRow(Icons.AutoMirrored.Filled.Send, "Telegram", "@Gh0stDeveloper") {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_URL)))
                }
                ContactRow(Icons.Filled.Email, stringResource(R.string.about_email), EMAIL) {
                    open(
                        Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:$EMAIL")
                            putExtra(Intent.EXTRA_SUBJECT, emailSubject)
                        }
                    )
                }
            }

            SectionCard(
                title = stringResource(R.string.about_studio_title),
                subtitle = stringResource(R.string.about_studio_subtitle),
                icon = Icons.Outlined.Apps,
                accent = BrandCyan
            ) {
                StudioAppRow(
                    iconRes = R.drawable.ic_studio_nexora_player,
                    name = stringResource(R.string.about_studio_player),
                    status = stringResource(R.string.about_studio_soon)
                )
                Spacer(Modifier.height(Dimens.SpaceXS))
                StudioAppRow(
                    iconRes = R.drawable.ic_studio_sp_decode,
                    name = stringResource(R.string.about_studio_decode),
                    status = stringResource(R.string.about_studio_soon)
                )
            }

            SectionCard(
                title = stringResource(R.string.about_technology_title),
                icon = Icons.Outlined.Widgets
            ) {
                TechChips(
                    listOf(
                        "Kotlin", "Jetpack Compose", "Material 3", "Hilt", "Room",
                        "DataStore", "Rust", "NDK/CMake"
                    )
                )
            }

            Spacer(Modifier.height(Dimens.SpaceXXL))
        }
    }
}

@Composable
private fun AboutHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.verticalGradient(listOf(BrandCyan.copy(alpha = 0.14f), BrandViolet.copy(alpha = 0.08f), Color.Transparent))
            )
            .border(1.dp, BrandCyan.copy(alpha = 0.18f), RoundedCornerShape(28.dp))
            .padding(vertical = Dimens.SpaceXXL, horizontal = Dimens.SpaceLG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Image(
            painter = painterResource(R.drawable.ic_app_preview_black),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(84.dp)
                .shadow(18.dp, RoundedCornerShape(24.dp), clip = false)
                .clip(RoundedCornerShape(24.dp))
        )
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = BrandCyan
        )
        Text(
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceDim)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, subtitle: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

@Composable
private fun StudioAppRow(iconRes: Int, name: String, status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .padding(Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
        )
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(status, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
        }
    }
}

@Composable
private fun ContactRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .border(1.dp, BorderSubtle, ControlShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(BrandCyan.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(value, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = TextTertiary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TechChips(items: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { item ->
            Text(
                item,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(BrandViolet.copy(alpha = 0.1f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                style = MaterialTheme.typography.labelMedium,
                color = BrandViolet
            )
        }
    }
}
