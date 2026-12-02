package com.ghostnexora.vpn.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// ══════════════════════════════════════════════════════════════════════════
// GHOST NEXORA VPN — COLOR SCHEME OSCURO
// ══════════════════════════════════════════════════════════════════════════

/** Builds the dark scheme from the current tonal tokens and user accent. */
private fun ghostColorScheme() = darkColorScheme(
    primary                = BrandCyan,
    onPrimary              = TextOnAccent,
    primaryContainer       = PrimaryContainer,
    onPrimaryContainer     = OnPrimaryContainer,

    secondary              = OnSecondaryContainer,
    onSecondary            = Color(0xFF283141),
    secondaryContainer     = SecondaryContainer,
    onSecondaryContainer   = OnSecondaryContainer,

    tertiary               = BrandViolet,
    onTertiary             = Color(0xFF432848),
    tertiaryContainer      = TertiaryContainer,
    onTertiaryContainer    = OnTertiaryContainer,

    error                  = Danger,
    onError                = Color(0xFF690005),
    errorContainer         = DangerDim,
    onErrorContainer       = Color(0xFFFFDAD6),

    background             = BackgroundDark,
    onBackground           = TextPrimary,

    surface                = BackgroundDark,
    onSurface              = TextPrimary,
    surfaceVariant         = SurfaceDim,
    onSurfaceVariant       = TextSecondary,

    outline                = BorderNormal,
    outlineVariant         = Color(0xFF2E3137),
    inverseSurface         = Color(0xFFE3E3EA),
    inverseOnSurface       = Color(0xFF2F3036),
    inversePrimary         = PrimaryContainer,
    surfaceTint            = Color.Transparent,
    scrim                  = Color(0xFF000000),
    surfaceDim             = BackgroundDark,
    surfaceBright          = SurfaceElevated,
    surfaceContainerLowest = BackgroundDark,
    surfaceContainerLow    = SurfaceDark,
    surfaceContainer       = SurfaceVariant,
    surfaceContainerHigh   = SurfaceVariant,
    surfaceContainerHighest = SurfaceDim
)

// ══════════════════════════════════════════════════════════════════════════
// COMPOSABLE PRINCIPAL DEL TEMA
// ══════════════════════════════════════════════════════════════════════════

/**
 * Tema global de Ghost Nexora VPN.
 *
 * @param darkTheme   Fuerza el tema oscuro; por defecto siempre oscuro.
 * @param dynamicColor Si es true y Android 12+, usa colores del sistema
 *                     (deshabilitado por defecto para mantener la identidad neon).
 * @param content     Contenido Compose anidado.
 */
@Composable
fun GhostNexoraTheme(
    darkTheme: Boolean = true, // La app es siempre oscura por diseño
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        // Dynamic Color (Material You) — deshabilitado por defecto
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            dynamicDarkColorScheme(context)
        }
        // Siempre oscuro; reads UiPreferences so it follows accent/AMOLED changes.
        else -> ghostColorScheme()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GhostTypography,
        shapes = GhostShapes,
        content = content
    )
}

// ══════════════════════════════════════════════════════════════════════════
// EXTENSIONES DE ACCESO RÁPIDO
// Permite usar MaterialTheme.ghostColors.* en cualquier Composable
// ══════════════════════════════════════════════════════════════════════════

/**
 * Acceso rápido a colores neon personalizados fuera del color scheme de M3.
 * Uso: MaterialTheme.ghostColors.neonGreen
 */
object GhostColors {
    val neonCyan        get() = NeonCyan
    val neonCyanDim     get() = NeonCyanDim
    val neonCyanGlow    get() = NeonCyanGlow
    val neonBlue        get() = NeonBlue
    val neonGreen       get() = NeonGreen
    val neonGreenDim    get() = NeonGreenDim
    val neonGreenGlow   get() = NeonGreenGlow
    val neonRed         get() = NeonRed
    val neonRedGlow     get() = NeonRedGlow
    val neonAmber       get() = NeonAmber
    val neonPurple      get() = NeonPurple
    val backgroundDeep  get() = BackgroundDeep
    val surfaceElevated get() = SurfaceElevated
    val surfaceDim      get() = SurfaceDim
    val borderAccent    get() = BorderAccent
    val borderSubtle    get() = BorderSubtle
    val textPrimary     get() = TextPrimary
    val textSecondary   get() = TextSecondary
    val textTertiary    get() = TextTertiary
    val textOnAccent    get() = TextOnAccent

    // Estados de conexión
    val connected       get() = StateConnected
    val connecting      get() = StateConnecting
    val disconnected    get() = StateDisconnected
    val error           get() = StateError
}

val MaterialTheme.ghostColors: GhostColors
    get() = GhostColors
