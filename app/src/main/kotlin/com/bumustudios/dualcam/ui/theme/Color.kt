package com.bumustudios.dualcam.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * Palette adapted from the BumuStudios Figma design for the home screen.
 *
 * The design's own tokens, kept verbatim where they are used as fills:
 *   brand        #5B6BF8      brand-dark   #3A4BD4      brand-light  #EEF0FF
 *   violet       #8B5CF6      surface      #F5F6FA      card         #FFFFFF
 *   border       #E8EAF0      ink          #1A1D2E      muted        #9098B0
 *   success      #22C55E      success bg   #F0FDF4
 *
 * One deliberate departure: the design's muted grey #9098B0 measures 2.67:1 against the
 * #F5F6FA page — fine for a decorative rule, far below the 4.5:1 that body text needs, and
 * it was being used for card subtitles. [MutedInk] below keeps the same blue-grey character
 * at 4.87:1. #9098B0 survives as [DecorInk] for non-text marks only.
 */

// ---------------------------------------------------------------- brand constants
/** Card gradient start. Also the primary. */
val BrandIndigo = Color(0xFF5B6BF8)

/** Card gradient end. */
val BrandViolet = Color(0xFF8B5CF6)

/** Pressed state of the gradient card. */
val BrandIndigoPressed = Color(0xFF4A5AE8)
val BrandVioletPressed = Color(0xFF7A4BE0)

/** Non-text decoration only — dots, hairlines, disabled glyphs. Never a label. */
val DecorInk = Color(0xFF9098B0)

// ---------------------------------------------------------------- light
val LightPrimary = BrandIndigo
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFEEF0FF)
val LightOnPrimaryContainer = Color(0xFF262F8F)
val LightInversePrimary = Color(0xFFB9C0FF)

val LightSecondary = BrandViolet
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFF1EBFE)
val LightOnSecondaryContainer = Color(0xFF45237F)

/** Tertiary carries "finished / saved", which the design shows in green. */
val LightTertiary = Color(0xFF1B9D4B)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFEAFBF0)
val LightOnTertiaryContainer = Color(0xFF0E5D2C)

val LightError = Color(0xFFB3261E)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFCE9E7)
val LightOnErrorContainer = Color(0xFF7B1B15)

val LightBackground = Color(0xFFF5F6FA)
val LightOnBackground = Color(0xFF1A1D2E)
val LightSurface = Color(0xFFF5F6FA)
val LightOnSurface = Color(0xFF1A1D2E)

val LightSurfaceVariant = Color(0xFFE8EAF0)

/** The readable muted ink. 4.87:1 on the page, 5.6:1 on a white card. */
val LightOnSurfaceVariant = Color(0xFF626C86)

val LightInverseSurface = Color(0xFF2A2E3F)
val LightInverseOnSurface = Color(0xFFF1F2F7)

val LightOutline = Color(0xFF767E93)
val LightOutlineVariant = Color(0xFFE8EAF0)

val LightSurfaceBright = Color(0xFFFFFFFF)
val LightSurfaceDim = Color(0xFFDDE0E9)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)

/** The design's card white. Every raised card in the layout uses this. */
val LightSurfaceContainerLow = Color(0xFFFFFFFF)
val LightSurfaceContainer = Color(0xFFFFFFFF)
val LightSurfaceContainerHigh = Color(0xFFF7F8FC)
val LightSurfaceContainerHighest = Color(0xFFEEF0F6)

// ---------------------------------------------------------------- dark
/*
 * The design ships light only. This palette keeps its identity rather than inverting it
 * mechanically: the ground picks up the same blue bias, cards sit one step above the page
 * exactly as the white-on-grey pairing does in light, and the brand lightens just enough to
 * stay legible on a dark ground while the gradient card keeps its saturation.
 */
val DarkPrimary = Color(0xFF9FA8FF)
val DarkOnPrimary = Color(0xFF141B5C)
val DarkPrimaryContainer = Color(0xFF2C3480)
val DarkOnPrimaryContainer = Color(0xFFE0E3FF)
val DarkInversePrimary = BrandIndigo

val DarkSecondary = Color(0xFFC4A8FF)
val DarkOnSecondary = Color(0xFF321063)
val DarkSecondaryContainer = Color(0xFF4A2A8C)
val DarkOnSecondaryContainer = Color(0xFFEDE2FF)

val DarkTertiary = Color(0xFF5FD98D)
val DarkOnTertiary = Color(0xFF06371A)
val DarkTertiaryContainer = Color(0xFF14512C)
val DarkOnTertiaryContainer = Color(0xFFC6F5D8)

val DarkError = Color(0xFFF2B8B5)
val DarkOnError = Color(0xFF601410)
val DarkErrorContainer = Color(0xFF8C1D18)
val DarkOnErrorContainer = Color(0xFFF9DEDC)

val DarkBackground = Color(0xFF101219)
val DarkOnBackground = Color(0xFFE5E7F0)
val DarkSurface = Color(0xFF101219)
val DarkOnSurface = Color(0xFFE5E7F0)

val DarkSurfaceVariant = Color(0xFF2A2F3D)
val DarkOnSurfaceVariant = Color(0xFFA8B1C6)

val DarkInverseSurface = Color(0xFFE5E7F0)
val DarkInverseOnSurface = Color(0xFF1A1D2E)

val DarkOutline = Color(0xFF7A8398)
val DarkOutlineVariant = Color(0xFF272C39)

val DarkSurfaceBright = Color(0xFF2B3040)
val DarkSurfaceDim = Color(0xFF0A0C12)
val DarkSurfaceContainerLowest = Color(0xFF0A0C12)

/** The dark counterpart of the design's white card. */
val DarkSurfaceContainerLow = Color(0xFF181B25)
val DarkSurfaceContainer = Color(0xFF1B1F2A)
val DarkSurfaceContainerHigh = Color(0xFF222633)
val DarkSurfaceContainerHighest = Color(0xFF2A2F3D)
