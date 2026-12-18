package com.bumustudios.dualcam.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bumustudios.dualcam.R

/**
 * Outfit, the typeface the design is drawn in. Shipped as a single variable font
 * (`res/font/outfit.ttf`, ~110 kB) rather than four static cuts, which would have cost
 * roughly the same again for weights the layout uses sparingly.
 *
 * Variable axes are honoured from API 26. On 24–25 every entry resolves to the file's default
 * instance and Compose synthesises the heavier weights, so headings stay heavier than body
 * text but are not true Outfit Bold. That is a deliberate trade for two API levels that are
 * now a fraction of a percent of devices.
 *
 * Licensed under the SIL Open Font License 1.1; the licence ships in `assets/licenses/OFL-1.1.txt`,
 * which the licence requires to accompany the font.
 */
@OptIn(ExperimentalTextApi::class)
private fun outfit(weight: Int) = Font(
    resId = R.font.outfit,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val OutfitFamily = FontFamily(
    outfit(400),
    outfit(500),
    outfit(600),
    outfit(700),
)

/*
 * The ramp is transcribed from the design rather than from the Material defaults, so the sizes
 * look arbitrary next to a stock theme — they are not. Each role below is pinned to a specific
 * element in the home screen mock, noted in the comment, and every other screen reuses those
 * roles instead of inventing new sizes.
 *
 * Negative tracking on the large weights is part of Outfit's intended setting; without it the
 * headings read looser than the design.
 */
val AppTypography = Typography(
    // Not used by the layout, kept proportional so a future large heading has somewhere to go.
    displayLarge = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 44.sp, lineHeight = 52.sp, letterSpacing = (-1).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 36.sp, lineHeight = 44.sp, letterSpacing = (-0.7).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp,
    ),

    // "What do you want to do?"
    headlineLarge = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = (-0.3).sp,
    ),

    // Conversion card title.
    titleLarge = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.3).sp,
    ),
    // Section header ("Previous jobs") and the app name in the header.
    titleMedium = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W700,
        fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.3).sp,
    ),
    // Row titles — a file name in a list.
    titleSmall = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W600,
        fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = (-0.1).sp,
    ),

    // "Convert your files quickly and easily."
    bodyLarge = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W400,
        fontSize = 15.sp, lineHeight = 22.sp,
    ),
    // Card subtitle.
    bodyMedium = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W400,
        fontSize = 13.sp, lineHeight = 18.sp,
    ),
    // Timestamps, sizes, secondary metadata.
    bodySmall = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W400,
        fontSize = 12.sp, lineHeight = 16.sp,
    ),

    // Buttons.
    labelLarge = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W600,
        fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
    ),
    // "See all", inline text actions, the type chip on a job row.
    labelMedium = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W600,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp,
    ),
    // Bottom navigation labels, the app's strapline.
    labelSmall = TextStyle(
        fontFamily = OutfitFamily, fontWeight = FontWeight.W500,
        fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp,
    ),
)
