package com.bumustudios.dualcam.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * Duovue 3.0: one dark look, taken from the app icon (lime ring, white second lens, near-black ground).
 * A camera app is dark; the gallery, the settings and the Pro page are the same room, not a white office next door.
 * Contrast (WCAG) is noted where a colour carries text. docs/KARAR-3.md section 6 has the table.
 */

/** The page. */
val DuoBg = Color(0xFF0B0D10)
/** Cards and sheets, and one step up for a control on a card. */
val DuoSurface = Color(0xFF161A20)
val DuoSurfaceHigh = Color(0xFF1F242C)
/** Hairlines inside a card. */
val DuoLine = Color(0xFF2A313B)
/** Outlines that must be seen as a shape (3.8:1 on a card). */
val DuoOutline = Color(0xFF6B7684)
/** Text: 17.7:1 on the page, 15.9:1 on a card. */
val DuoText = Color(0xFFF3F5EE)
/** Second text: 8.7:1 on the page, 7.8:1 on a card. */
val DuoMuted = Color(0xFFA7AEB8)
/** The brand lime: selected things and the one main button of a screen. 14.6:1 on the page. */
val DuoLime = Color(0xFFB8F23E)
/** Text and icons on lime: 13.9:1. */
val DuoInk = Color(0xFF10160A)
/** Recording. 6.3:1 on the page. */
val DuoRed = Color(0xFFFF5A4F)
/** Warnings. 11.4:1 on a card. */
val DuoAmber = Color(0xFFFFC857)
/** The dark glass under text that sits on the picture; white on it is at least 4.7:1 over a white picture. */
val DuoGlass = Color(0x940B0D10)
val DuoGlassLine = Color(0x24FFFFFF)
