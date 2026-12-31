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

    private val folders = mapOf(
        "en" to "values", "tr" to "values-tr", "es" to "values-es", "pt" to "values-pt", "ar" to "values-ar",
        "my" to "values-my", "th" to "values-th", "vi" to "values-vi", "fil" to "values-fil", "id" to "values-in",
    )

    private fun strings(folder: String): Map<String, String> =
        Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(File("src/main/res/$folder/strings.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

    private fun holders(text: String) = Regex("%\\d\\$[sd]").findAll(text).map { it.value }.sorted().toList()

    /** A language in the picker, in the system list and in the build must be the same ten. */
    @Test
    fun theTenLanguagesAreListedEverywhere() {
        val build = File("build.gradle.kts").readText()
        val picker = com.bumustudios.dualcam.data.AppLanguage.entries.mapNotNull { it.tag }.toSet()
        org.junit.Assert.assertEquals(folders.keys, picker)
        for ((tag, folder) in folders) {
            assertTrue(tag, declaration.contains("android:name=\"$tag\""))
            assertTrue(folder, File("src/main/res/$folder/strings.xml").exists())
            assertTrue(tag, build.contains("\"${folder.substringAfter("values-", "en")}\""))
        }
    }

    /** Every text exists in every language with the same placeholders: a missing %1$d crashes at use. */
    @Test
    fun everyLanguageHasEveryTextWithTheSamePlaceholders() {
        val english = strings("values")
        assertTrue(english.size > 400)
        for (folder in folders.values) {
            val other = strings(folder)
            org.junit.Assert.assertEquals(folder, english.keys, other.keys)
            for ((key, text) in english) org.junit.Assert.assertEquals("$folder $key", holders(text), holders(other.getValue(key)))
        }
    }
}
