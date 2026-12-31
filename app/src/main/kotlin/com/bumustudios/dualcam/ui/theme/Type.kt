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

/**
 * Languages whose letters Outfit does not have (checked against the font's character set: no Arabic, no Thai, no Myanmar,
 * no Devanagari, and of Vietnamese only a few letters). They use the phone's own font for the whole UI. Mixing Outfit with
 * a fallback inside one word looks broken, so it is all or nothing per language.
 */
private val SystemFontLanguages = setOf("ar", "vi", "th", "my", "hi")
/** Scripts with marks stacked above and below the line need taller lines. */
private val TallLanguages = setOf("th", "my", "hi")

/** True when [language] is set in Outfit: only then capitals and letter spacing are used as a style. */
fun usesOutfit(language: String): Boolean = language !in SystemFontLanguages

/**
 * The type ramp. Titles 600, labels 500 to 600, body 400. Sizes: 31 (first screen), 28, 24, 22 (screen title), 19 (sheet
 * title), 17, 15.5 (row), 14 to 15 (body), 12.5 (second line), 11 (the smallest: tool labels).
 */
fun typographyFor(language: String): Typography {
    val family = if (usesOutfit(language)) OutfitFamily else FontFamily.Default
    val tall = if (language in TallLanguages) 1.18f else 1f
    val tight = usesOutfit(language)
    fun style(size: Float, line: Float, weight: Int, spacing: Float = 0f) = TextStyle(
        fontFamily = family, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = (line * tall).sp,
        letterSpacing = (if (tight) spacing else 0f).sp,
    )
    return Typography(
        displayLarge = style(44f, 52f, 600, -1f),
        displayMedium = style(36f, 44f, 600, -0.7f),
        displaySmall = style(31f, 37f, 600, -0.4f),
        headlineLarge = style(28f, 34f, 600, -0.3f),
        headlineMedium = style(24f, 30f, 600, -0.2f),
        headlineSmall = style(22f, 28f, 600, -0.2f),
        titleLarge = style(19f, 25f, 600, -0.1f),
        titleMedium = style(17f, 23f, 600),
        titleSmall = style(15.5f, 21f, 500),
        bodyLarge = style(15f, 22f, 400),
        bodyMedium = style(14f, 20f, 400),
        bodySmall = style(12.5f, 17f, 400),
        labelLarge = style(15f, 20f, 600),
        labelMedium = style(12.5f, 17f, 500),
        labelSmall = style(11f, 14f, 500),
    )
}

/** The ramp in Outfit, for the few places outside a composition's theme. */
val AppTypography = typographyFor("en")
