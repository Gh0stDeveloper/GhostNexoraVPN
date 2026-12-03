package com.ghostnexora.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostnexora.vpn.ui.theme.Dimens

/** Visual tone of an alert pill. */
enum class ToastTone { SUCCESS, ERROR, INFO }

/**
 * Rounded status pill shared by every alert in the app. Dark tonal background,
 * a coloured icon and white text, so that all notices read as one family
 * instead of plain system snackbars.
 */
@Composable
fun StatusPill(
    text: String,
    tone: ToastTone,
    modifier: Modifier = Modifier
) {
    val background: Color
    val accent: Color
    val icon: ImageVector
    when (tone) {
        ToastTone.SUCCESS -> {
            background = Color(0xFF123C25); accent = Color(0xFF5FE39B); icon = Icons.Filled.CheckCircle
        }
        ToastTone.ERROR -> {
            background = Color(0xFF3C1715); accent = Color(0xFFFF8A80); icon = Icons.Filled.ErrorOutline
        }
        ToastTone.INFO -> {
            background = Color(0xFF15232E); accent = Color(0xFF6FD3E0); icon = Icons.Filled.Info
        }
    }
    Row(
        modifier = modifier
            .widthIn(max = 480.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(background)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
            .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceMD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSM)
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

/**
 * Snackbar host that renders every message as a [StatusPill]. Drop-in
 * replacement for `SnackbarHost`, so all screens share the same alert design.
 */
@Composable
fun GhostSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(hostState, modifier = modifier) { data ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.SpaceLG, vertical = Dimens.SpaceSM),
            contentAlignment = Alignment.Center
        ) {
            StatusPill(text = data.visuals.message, tone = toneFor(data.visuals.message))
        }
    }
}

/** Infers a tone from the message wording so errors read red and the rest branded. */
private fun toneFor(message: String): ToastTone {
    val m = message.lowercase()
    val error = listOf(
        "error", "inválid", "invalid", "fall", "falló", "no se pudo", "no se ha",
        "deneg", "expir", "incorrect", "vacía", "requiere", "no válid"
    )
    val success = listOf(
        "guardad", "import", "export", "conectad", "listo", "éxito", "exito",
        "actualiz", "copiad", "eliminad", "borrad", "restablec", "aplicad", "añadid", "agregad"
    )
    return when {
        error.any { it in m } -> ToastTone.ERROR
        success.any { it in m } -> ToastTone.SUCCESS
        else -> ToastTone.INFO
    }
}

/** Bottom status pill shown when a connection succeeds or fails. */
@Composable
fun ConnectionToast(
    toast: ConnectionToastInfo?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        val current = toast ?: return@AnimatedVisibility
        StatusPill(
            text = current.text,
            tone = if (current.success) ToastTone.SUCCESS else ToastTone.ERROR
        )
    }
}

/** Text and tone of the connection toast. */
data class ConnectionToastInfo(val text: String, val success: Boolean)
