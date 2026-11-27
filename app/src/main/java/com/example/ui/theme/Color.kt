package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// =============================================================================
// PalaNG / PNG Dual-Theme Palette
// Light Theme: Crisp White + Pumpkin Yellow (زرد کدو حلوایی) + Gray Leopard BG
// Dark Theme:  Optimized Deep Obsidian + Warm Pumpkin Gold + Crisp Legibility
// =============================================================================

// Pumpkin Yellow Brand Accents
val PumpkinPrimary = Color(0xFFF5820D)          // Vibrant Pumpkin Yellow
val PumpkinBright = Color(0xFFFF9F1C)           // Warm Pumpkin Gold (Dark mode highlight)
val PumpkinDeep = Color(0xFFC25900)             // High-contrast Pumpkin for light mode text/icons
val PumpkinTextLight = Color(0xFF9A3412)        // AAA contrast burnt pumpkin on white
val PumpkinContainerLight = Color(0xFFFFF1DB)   // Soft warm pumpkin tint
val PumpkinBorderLight = Color(0xFFF6B96D)      // Crisp pumpkin outline on light
val PumpkinContainerDark = Color(0xFF382208)    // Deep pumpkin container on obsidian

// Light Mode Surfaces & Crisp High-Contrast Ink
val LightBg = Color(0xFFFFFFFF)
val LightCardSurface = Color(0xF5FFFFFF)        // 96% crisp white over gray leopard pattern
val LightCardElevated = Color(0xFFF8FAFC)
val LightCardHigh = Color(0xFFF1F5F9)
val LightBorder = Color(0xFFCBD5E1)
val LightTextPrimary = Color(0xFF0F172A)        // Near-black slate ink
val LightTextSecondary = Color(0xFF334155)      // High-contrast dark slate
val LightTextMuted = Color(0xFF475569)          // Clear readable muted ink
val LightTerminalBg = Color(0xFFF8FAFC)

// Dark Mode Surfaces & High-Contrast Crisp Text
val DarkBg = Color(0xFF0B0E14)
val DarkCardSurface = Color(0xED141A24)         // 93% obsidian card over subtle leopard pattern
val DarkCardElevated = Color(0xFF1C2433)
val DarkCardHigh = Color(0xFF242F42)
val DarkBorder = Color(0xFF334155)
val DarkTextPrimary = Color(0xFFF8FAFC)         // Pure soft white
val DarkTextSecondary = Color(0xFFCBD5E1)       // High-contrast silver
val DarkTextMuted = Color(0xFF94A3B8)           // Clear slate
val DarkTerminalBg = Color(0xFF0F141D)

// Semantic Status Colors — Light Mode (Darker for 7:1+ contrast on white)
val StatusConnectedLight = Color(0xFF047857)
val StatusConnectedBgLight = Color(0xFFD1FAE5)
val StatusConnectingLight = Color(0xFFC25900)
val StatusErrorLight = Color(0xFFBE123C)
val StatusErrorBgLight = Color(0xFFFFE4E6)
val StatusInfoLight = Color(0xFF0369A1)

// Semantic Status Colors — Dark Mode (Luminous for 7:1+ contrast on dark)
val StatusConnectedDark = Color(0xFF34D399)
val StatusConnectedBgDark = Color(0xFF063B2B)
val StatusConnectingDark = Color(0xFFFFB84D)
val StatusErrorDark = Color(0xFFFB7185)
val StatusErrorBgDark = Color(0xFF45121F)
val StatusInfoDark = Color(0xFF38BDF8)
