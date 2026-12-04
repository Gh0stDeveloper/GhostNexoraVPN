package com.ghostnexora.vpn.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.R

// ══════════════════════════════════════════════════════════════════════════
// GHOST NEXORA VPN — SCREEN CHROME
// Header, decorative background and navigation rows shared by the screens.
// ══════════════════════════════════════════════════════════════════════════

/**
 * Large screen header: tonal icon tile, title and an optional chip below the
 * title. Handles the status bar inset itself.
 */
@Composable
fun ScreenHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    chip: String? = null,
    iconContainer: Color = SecondaryContainer,
    iconTint: Color = OnSecondaryContainer,
    iconPainter: androidx.compose.ui.graphics.painter.Painter? = null,
    showLeadingIcon: Boolean = true,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = Dimens.ScreenPadding, end = Dimens.SpaceSM, top = Dimens.SpaceMD, bottom = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                    tint = TextPrimary
                )
            }
            Box(Modifier.size(Dimens.SpaceXS))
        } else if (showLeadingIcon) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(iconContainer),
                contentAlignment = Alignment.Center
            ) {
                if (iconPainter != null) {
                    Icon(iconPainter, contentDescription = null, tint = iconTint, modifier = Modifier.size(26.dp))
                } else {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(26.dp))
                }
            }
            Box(Modifier.size(Dimens.SpaceLG))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!chip.isNullOrBlank()) {
                HeaderChip(chip)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Small rounded label used under headers and inside cards. */
@Composable
fun HeaderChip(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = PrimaryContainer,
    content: Color = OnPrimaryContainer
) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = content,
        maxLines = 1
    )
}

/** Circular tonal icon button used as a header action. */
@Composable
fun HeaderAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    container: Color = TertiaryContainer,
    tint: Color = OnTertiaryContainer
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .size(48.dp)
            .clip(RoundedCornerShape(50))
            .background(container)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint)
    }
}

/**
 * Decorative shapes behind the content. They drift slowly (a full cycle takes
 * about half a minute) and only the draw phase is invalidated, so the screen
 * content is not recomposed. With animations disabled they stay still.
 */
@Composable
fun DecorativeBackground(modifier: Modifier = Modifier) {
    val shape = if (UiPreferences.amoled) Color(0xFF0D0E11) else Color(0xFF1C1F25)
    val outline = if (UiPreferences.amoled) Color(0xFF15171B) else Color(0xFF22262D)
    val phase: State<Float> = if (UiPreferences.animations) {
        rememberInfiniteTransition(label = "background").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(32_000, easing = LinearEasing), RepeatMode.Restart),
            label = "background-phase"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = phase.value
        val w = size.width
        val h = size.height
        fun drift(seed: Float, amplitude: Float) = Offset(
            sin(t + seed) * w * amplitude,
            cos(t * 0.8f + seed) * w * amplitude
        )
        drawCircle(shape, radius = w * 0.2f, center = Offset(w * 0.52f, h * 0.06f) + drift(0f, 0.05f))
        drawCircle(shape, radius = w * 0.26f, center = Offset(w * 1.02f, h * 0.2f) + drift(1.7f, 0.04f))
        rotate(degrees = 18f + sin(t) * 10f, pivot = Offset(w * 0.12f, h * 0.72f)) {
            drawRoundRect(
                outline,
                topLeft = Offset(w * 0.04f, h * 0.66f) + drift(3.1f, 0.03f),
                size = Size(w * 0.2f, w * 0.2f),
                cornerRadius = CornerRadius(w * 0.05f),
                style = Stroke(width = 3.dp.toPx())
            )
        }
        rotate(degrees = -12f + cos(t) * 8f, pivot = Offset(w * 0.8f, h * 0.8f)) {
            drawRoundRect(
                shape,
                topLeft = Offset(w * 0.66f, h * 0.74f) + drift(4.4f, 0.03f),
                size = Size(w * 0.3f, w * 0.26f),
                cornerRadius = CornerRadius(w * 0.09f)
            )
        }
        drawCircle(shape, radius = w * 0.1f, center = Offset(w * 0.5f, h * 0.5f) + drift(5.2f, 0.06f))
    }
}

/**
 * Tonal navigation row: icon tile, title, optional subtitle and a chevron.
 * Used for settings entries that open a screen or a dialog.
 */
@Composable
fun NavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    tint: Color = BrandCyan,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceMD)
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PrimaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = OnPrimaryContainer, modifier = Modifier.size(22.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) TextPrimary else TextDisabled
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        if (value != null) {
            Text(value, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextTertiary)
    }
}

/** Read-only key/value row inside a section. */
@Composable
fun ValueRow(title: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(SurfaceDim)
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = TextSecondary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = TextPrimary, fontWeight = FontWeight.Medium)
    }
}
