package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// =============================================================================
// Jasper AI — Obsidian & iOS 26 Liquid Glass Monochrome Color System
// Derived directly from the Jasper HTML design system (#131315 dark canvas).
// =============================================================================

// Core Dark Surfaces & Backgrounds
val JasperBackground = Color(0xFF131315)              // Primary Obsidian surface / background
val JasperSplashBackground = Color(0xFFFFFFFF)        // Splash video pure white matte matching MP4 background
val JasperMidnightNavy = Color(0xFF0E0E10)            // Deepest surface dim / container lowest
val JasperSurface = Color(0xFF131315)                 // Base surface
val JasperSurfaceDim = Color(0xFF0E0E10)              // Dimmed surface
val JasperSurfaceContainerLowest = Color(0xFF0E0E10)
val JasperSurfaceVariant = Color(0xFF1B1B1D)          // surface-container-low
val JasperSurfaceContainerLow = Color(0xFF1B1B1D)
val JasperSurfaceContainer = Color(0xFF201F21)        // surface-container
val JasperSurfaceContainerHigh = Color(0xFF2A2A2C)    // surface-container-high (icon badges, nested rows)
val JasperSurfaceContainerHighest = Color(0xFF353437) // surface-container-highest (unchecked switch track)
val JasperSurfaceBright = Color(0xFF39393B)

// Borders & Hairline Dividers
val JasperOutline = Color(0xFF2E2E32)                 // outline-variant (hairline row dividers)
val JasperOutlineVariant = Color(0xFF71717A)          // outline

// Ambient Lighting & iOS 26 Liquid Glass Stops
val JasperSpotlightGlow = Color(0xFFFFFFFF)           // Soft monochrome white ambient bloom
val JasperRayTint = Color(0xFFF4F4F5)
val JasperGlassGradientTop = Color(0x1CFFFFFF)        // rgba(255,255,255,0.11)
val JasperGlassGradientBottom = Color(0x08FFFFFF)     // rgba(255,255,255,0.03)
val JasperGlassBorder = Color(0x24FFFFFF)             // rgba(255,255,255,0.14)
val JasperGlassHighlight = Color(0x38FFFFFF)          // rgba(255,255,255,0.22) inset specular top edge

val JasperGlassPillGradientTop = Color(0x24FFFFFF)    // rgba(255,255,255,0.14)
val JasperGlassPillGradientBottom = Color(0x0DFFFFFF) // rgba(255,255,255,0.05)
val JasperGlassPillBorder = Color(0x2EFFFFFF)         // rgba(255,255,255,0.18)
val JasperGlassPillHighlight = Color(0x47FFFFFF)      // rgba(255,255,255,0.28) inset specular top edge

val JasperGlassSurface = Color(0xFF201F21)            // Elevated card fallback tint
val JasperGlassElevated = Color(0xFF2A2A2C)           // Elevated nested card tint
val JasperGlassChip = Color(0xFF2A2A2C)               // Glass chip / pill fallback tint
val JasperGlassCrimsonBorder = Color(0x2EFFFFFF)
val JasperGlassTealBorder = Color(0x24FFFFFF)

// Monochrome Primary / Secondary / Tertiary Accents
val JasperPrimary = Color(0xFFFFFFFF)                 // Crisp pure white primary CTA & user bubble
val JasperOnPrimary = Color(0xFF131315)               // Obsidian ink on white primary surface
val JasperPrimaryContainer = Color(0xFF27272A)
val JasperOnPrimaryContainer = Color(0xFFE5E1E4)

val JasperSecondary = Color(0xFFC9C6C7)
val JasperOnSecondary = Color(0xFF1B1B1D)
val JasperSecondaryContainer = Color(0xFF303034)
val JasperOnSecondaryContainer = Color(0xFFE5E1E4)

val JasperTertiary = Color(0xFFFFFFFF)
val JasperOnTertiary = Color(0xFF131315)
val JasperTertiaryContainer = Color(0xFF2A2A2C)
val JasperOnTertiaryContainer = Color(0xFFF4F4F5)

// Compatibility monochrome tokens (zero blue/teal/crimson color casts)
val JasperCrimson = Color(0xFFFFFFFF)
val JasperOnCrimson = Color(0xFF131315)
val JasperCrimsonContainer = Color(0xFF27272A)
val JasperBurgundy = Color(0xFF0E0E10)
val JasperCrimsonGlow = Color(0xFFFFFFFF)

val JasperTeal = Color(0xFFF4F4F5)
val JasperTealDeep = Color(0xFF1B1B1D)
val JasperTealContainer = Color(0xFF2A2A2C)
val JasperCyanEdge = Color(0xFFA1A1AA)
val JasperAccent = Color(0xFFFFFFFF)

// Typography Ink Tokens
val JasperTextPrimary = Color(0xFFF4F4F5)             // dark-on-surface
val JasperTextSecondary = Color(0xFFA1A1AA)           // dark-on-surface-variant
val JasperTextMuted = Color(0xFF71717A)               // dark-outline muted hint

// Composer & Chat Message Tokens
val JasperComposerSurface = Color(0xFF201F21)
val JasperComposerBorder = Color(0x24FFFFFF)
val JasperComposerBorderFocused = Color(0x47FFFFFF)
val JasperComposerText = Color(0xFFF4F4F5)
val JasperComposerPlaceholder = Color(0xFFA1A1AA)

val JasperCodeBackground = Color(0xFF0E0E10)
val JasperUserBubble = Color(0xFFFFFFFF)              // Pure white user bubble from jasper_chat.html
val JasperUserBubbleText = Color(0xFF131315)          // Dark obsidian ink inside user bubble

// Semantic Status & Destructive Colors
val JasperError = Color(0xFFE5484D)                   // Destructive / stop red (#E5484D)
val JasperOnError = Color(0xFF181818)
val JasperErrorContainer = Color(0xFF2A181A)
val JasperOnErrorContainer = Color(0xFFFDECEC)

val JasperSuccess = Color(0xFF4ADE80)
val JasperSuccessContainer = Color(0xFF15261D)
val JasperWarning = Color(0xFFFBBF24)
val JasperWarningContainer = Color(0xFF292112)
