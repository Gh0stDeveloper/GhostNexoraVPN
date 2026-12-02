package com.ghostnexora.vpn.ui.theme

import androidx.compose.ui.graphics.Color

// ══════════════════════════════════════════════════════════════════════════
// GHOST NEXORA VPN — PALETTE
//
// AMOLED black base with cool, slightly blue-tinted surfaces. The brand
// accent is a cyan; violet is the secondary accent used in gradients. State
// colors (connected, connecting, error) are reserved for connection status
// and validation so they keep their meaning across the app.
//
// Contrast on #000000: TextPrimary 19:1, TextSecondary 9.6:1,
// TextTertiary 5.1:1, Brand 12:1, Success 10:1, Warning 12:1, Danger 7.5:1.
// ══════════════════════════════════════════════════════════════════════════

// ── Brand ─────────────────────────────────────────────────────────────────
val BrandCyan         = Color(0xFF3EE6F5)
val BrandCyanDim      = Color(0xFF1FA9B6)
val BrandViolet       = Color(0xFF8B7CFF)
val BrandVioletDim    = Color(0xFF5B4FC7)

// ── Semantic states ───────────────────────────────────────────────────────
val Success           = Color(0xFF34E39A)
val SuccessDim        = Color(0xFF1E9E6A)
val Warning           = Color(0xFFFFC548)
val Danger            = Color(0xFFFF6B6B)
val DangerDim         = Color(0xFFC7383F)
val Info              = Color(0xFF6FB6FF)

// ── Backgrounds and surfaces ──────────────────────────────────────────────
val BackgroundDeep    = Color(0xFF000000)   // Root background (AMOLED)
val BackgroundDark    = Color(0xFF000000)   // Main background
val SurfaceDark       = Color(0xFF0A0D12)   // Sheets, drawer, bars
val SurfaceVariant    = Color(0xFF10141B)   // Cards and containers
val SurfaceElevated   = Color(0xFF1A202A)   // Raised elements, selected chips
val SurfaceDim        = Color(0xFF0D1117)   // Inputs and subtle wells

// ── Legacy accent names (kept so every screen inherits the new palette) ──
val NeonCyan          = BrandCyan
val NeonCyanDim       = BrandCyanDim
val NeonCyanGlow      = Color(0x403EE6F5)
val NeonBlue          = Info
val NeonBlueDark      = Color(0xFF3A7BC8)
val NeonGreen         = Success
val NeonGreenDim      = SuccessDim
val NeonGreenGlow     = Color(0x4034E39A)
val NeonAmber         = Warning
val NeonRed           = Danger
val NeonRedDim        = DangerDim
val NeonRedGlow       = Color(0x40FF6B6B)
val NeonPurple        = BrandViolet

// ── Text ──────────────────────────────────────────────────────────────────
val TextPrimary       = Color(0xFFF3F6FA)
val TextSecondary     = Color(0xFFA6B0BF)
val TextTertiary      = Color(0xFF768194)
val TextDisabled      = Color(0xFF3D4552)
val TextOnAccent      = Color(0xFF00171A)

// ── Borders and dividers ──────────────────────────────────────────────────
val BorderSubtle      = Color(0xFF1C222C)
val BorderNormal      = Color(0xFF2B3340)
val BorderAccent      = BrandCyan

// ── Connection states ─────────────────────────────────────────────────────
val StateConnected    = Success
val StateConnecting   = Warning
val StateDisconnected = TextSecondary
val StateError        = Danger

// ── Material 3 color scheme tokens (dark) ─────────────────────────────────
val Md3Primary              = BrandCyan
val Md3OnPrimary            = TextOnAccent
val Md3PrimaryContainer     = Color(0xFF0B3A40)
val Md3OnPrimaryContainer   = Color(0xFFB7F6FC)

val Md3Secondary            = BrandViolet
val Md3OnSecondary          = Color(0xFF140D3D)
val Md3SecondaryContainer   = Color(0xFF241D55)
val Md3OnSecondaryContainer = Color(0xFFDCD6FF)

val Md3Tertiary             = Success
val Md3OnTertiary           = Color(0xFF00261A)
val Md3TertiaryContainer    = Color(0xFF0D3B2A)
val Md3OnTertiaryContainer  = Color(0xFFB8F5DA)

val Md3Error                = Danger
val Md3OnError              = Color(0xFF3B0508)
val Md3ErrorContainer       = Color(0xFF5A1418)
val Md3OnErrorContainer     = Color(0xFFFFDAD6)

val Md3Background           = BackgroundDark
val Md3OnBackground         = TextPrimary
val Md3Surface              = SurfaceDark
val Md3OnSurface            = TextPrimary
val Md3SurfaceVariant       = SurfaceVariant
val Md3OnSurfaceVariant     = TextSecondary
val Md3Outline              = BorderNormal
val Md3OutlineVariant       = BorderSubtle
val Md3InverseSurface       = Color(0xFFE6EAF0)
val Md3InverseOnSurface     = Color(0xFF12161C)
val Md3InversePrimary       = BrandCyanDim
val Md3SurfaceTint          = BrandCyan
val Md3Scrim                = Color(0xFF000000)
