package com.bumustudios.dualcam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * android:defaultLocale in locales_config.xml crashes the app at launch on Android 15 and 16 phones
 * with two or more languages that the app does not have (empty language list in the framework).
 */
class LocalesConfigTest {
    private val declaration = File("src/main/res/xml/locales_config.xml").readText()
        .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")

    @Test
    fun noDefaultLocale() = assertFalse(declaration.contains("defaultLocale"))

    @Test
    fun englishIsStillListed() = assertTrue(declaration.contains("android:name=\"en\""))
}
