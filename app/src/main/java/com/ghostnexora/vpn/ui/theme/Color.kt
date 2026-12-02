package com.ghostnexora.vpn.ui.theme

import androidx.compose.ui.graphics.Color

// ══════════════════════════════════════════════════════════════════════════
// GHOST NEXORA VPN — TONAL PALETTE
//
// Material 3 tonal dark scheme. Surfaces are layered grays instead of
// borders; the accent family is chosen by the user (UiPreferences.accent)
// and the AMOLED option switches the neutral layers to pure black.
//
// Every token is a getter that reads Compose state, so screens recompose
// with the new palette as soon as a preference changes.
// ══════════════════════════════════════════════════════════════════════════

private val amoled: Boolean get() = UiPreferences.amoled
private val accent: AccentColor get() = UiPreferences.accent

// ── Accent (user selectable) ─────────────────────────────────────────────
val BrandCyan: Color get() = accent.primary
val BrandCyanDim: Color get() = accent.container
val PrimaryContainer: Color get() = accent.container
val OnPrimaryContainer: Color get() = accent.onContainer
val TextOnAccent: Color get() = accent.onPrimary

// ── Fixed secondary and tertiary families ────────────────────────────────
val SecondaryContainer: Color get() = if (amoled) Color(0xFF262B36) else Color(0xFF3B4252)
val OnSecondaryContainer: Color get() = Color(0xFFDAE2F9)
val BrandViolet: Color get() = Color(0xFFE4BAE8)
val BrandVioletDim: Color get() = Color(0xFF5B3E62)
val TertiaryContainer: Color get() = if (amoled) Color(0xFF3E2944) else Color(0xFF5B3E62)
val OnTertiaryContainer: Color get() = Color(0xFFFFD6FE)

// ── Semantic states ───────────────────────────────────────────────────────
val Success: Color get() = Color(0xFF7FD99A)
val SuccessDim: Color get() = Color(0xFF2E6B45)
val Warning: Color get() = Color(0xFFF5C26B)
val Danger: Color get() = Color(0xFFFF8A80)
val DangerDim: Color get() = Color(0xFF8C1D18)
val Info: Color get() = Color(0xFF9CCAFF)

// ── Neutral layers ────────────────────────────────────────────────────────
val BackgroundDeep: Color get() = if (amoled) Color(0xFF000000) else Color(0xFF111318)
val BackgroundDark: Color get() = BackgroundDeep
/** Bars, drawer, dialogs and large section containers. */
val SurfaceDark: Color get() = if (amoled) Color(0xFF0E0F12) else Color(0xFF1B1E23)
/** Cards and section containers. */
val SurfaceVariant: Color get() = if (amoled) Color(0xFF111316) else Color(0xFF1E2126)
/** Rows, inputs and chips inside a section. */
val SurfaceDim: Color get() = if (amoled) Color(0xFF1B1D21) else Color(0xFF2A2D32)
/** Raised elements and selected neutral chips. */
val SurfaceElevated: Color get() = if (amoled) Color(0xFF24262A) else Color(0xFF34373C)

// ── Legacy accent names ───────────────────────────────────────────────────
val NeonCyan: Color get() = BrandCyan
val NeonCyanDim: Color get() = BrandCyanDim
val NeonCyanGlow: Color get() = BrandCyan.copy(alpha = 0.25f)
val NeonBlue: Color get() = Info
val NeonBlueDark: Color get() = Color(0xFF3A6EA5)
val NeonGreen: Color get() = Success
val NeonGreenDim: Color get() = SuccessDim
val NeonGreenGlow: Color get() = Success.copy(alpha = 0.25f)
val NeonAmber: Color get() = Warning
val NeonRed: Color get() = Danger
val NeonRedDim: Color get() = DangerDim
val NeonRedGlow: Color get() = Danger.copy(alpha = 0.25f)
val NeonPurple: Color get() = BrandViolet

// ── Text ──────────────────────────────────────────────────────────────────
val TextPrimary: Color get() = Color(0xFFE3E3EA)
val TextSecondary: Color get() = Color(0xFFC3C6D0)
val TextTertiary: Color get() = Color(0xFF8F929B)
val TextDisabled: Color get() = Color(0xFF5B5E66)

// ── Borders ───────────────────────────────────────────────────────────────
/** Tonal design: containers are separated by color, not by outlines. */
val BorderSubtle: Color get() = Color.Transparent
val BorderNormal: Color get() = Color(0xFF44474F)
val BorderAccent: Color get() = BrandCyan

// ── Connection states ─────────────────────────────────────────────────────
val StateConnected: Color get() = Success
val StateConnecting: Color get() = Warning
val StateDisconnected: Color get() = TextSecondary
val StateError: Color get() = Danger
