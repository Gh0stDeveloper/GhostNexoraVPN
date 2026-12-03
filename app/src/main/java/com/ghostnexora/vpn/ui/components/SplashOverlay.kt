package com.ghostnexora.vpn.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.BuildConfig
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.ui.theme.BackgroundDark
import com.ghostnexora.vpn.ui.theme.BrandCyan
import com.ghostnexora.vpn.ui.theme.DecorativeBackground
import com.ghostnexora.vpn.ui.theme.SurfaceDim
import com.ghostnexora.vpn.ui.theme.TextPrimary
import com.ghostnexora.vpn.ui.theme.TextSecondary
import com.ghostnexora.vpn.ui.theme.TextTertiary
import com.ghostnexora.vpn.ui.theme.UiPreferences
import com.ghostnexora.vpn.util.AppIconManager

/** Branded loading screen shown briefly when the app starts, built around the real app icon. */
@Composable
fun SplashOverlay() {
    val context = LocalContext.current
    // Show the launcher icon the user actually has enabled, so the splash matches the home screen.
    val appIcon = remember { AppIconManager.current(context) }

    val logo = remember { Animatable(if (UiPreferences.animations) 0.7f else 1f) }
    val content = remember { Animatable(if (UiPreferences.animations) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (UiPreferences.animations) {
            logo.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            content.animateTo(1f, tween(320))
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundDark),
        contentAlignment = Alignment.Center
    ) {
        DecorativeBackground()
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Image(
                painter = painterResource(appIcon.preview),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .scale(logo.value)
                    .size(112.dp)
                    .shadow(22.dp, RoundedCornerShape(30.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(30.dp))
            )
            Column(
                modifier = Modifier.alpha(content.value),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    stringResource(R.string.splash_tagline),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary
                )
                LinearProgressIndicator(
                    modifier = Modifier
                        .padding(top = 18.dp)
                        .width(120.dp)
                        .clip(RoundedCornerShape(50)),
                    color = BrandCyan,
                    trackColor = SurfaceDim
                )
            }
        }
        Text(
            "v${BuildConfig.VERSION_NAME}",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            style = MaterialTheme.typography.labelMedium,
            color = TextTertiary
        )
    }
}
