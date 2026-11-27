package com.stocksim.app.ui.theme

import androidx.compose.ui.graphics.Color

// Light, restrained "iOS finance" palette. Every UI colour must come from these
// tokens or the MaterialTheme colour scheme; literal colours in screens are a bug.
val Background = Color(0xFFFFFFFF)
val Surface = Color(0xFFF7F8FA)
val SurfaceRaised = Color(0xFFFFFFFF)
val Outline = Color(0xFFEDEFF3)
val TextPrimary = Color(0xFF0B1220)
val TextSecondary = Color(0xFF6B7280)
val TextTertiary = Color(0xFFA3AAB8)
val Accent = Color(0xFF0A84FF)
val AccentSoft = Color(0x140A84FF)

// Price direction colours. Which one means "up" depends on PriceColorMode.
val RedUp = Color(0xFFE5484D)
val GreenUp = Color(0xFF16A34A)

// Dark theme placeholders (reserved, not wired into the first release).
val DarkBackground = Color(0xFF0B0F14)
val DarkSurface = Color(0xFF151A21)
val DarkOutline = Color(0xFF232A33)
val DarkTextPrimary = Color(0xFFF2F4F8)
val DarkTextSecondary = Color(0xFF9AA4B2)
