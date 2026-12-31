package com.bumustudios.dualcam.ui.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.bumustudios.dualcam.R

/**
 * The open-source attributions.
 *
 * Apache 2.0 section 4(a) requires that anyone receiving the software also receives a copy of the
 * licence, and the SIL Open Font License requires its own text to travel with the font. Shipping
 * the files in `assets/` satisfies the letter of both; surfacing them here is what makes them
 * something a user can actually reach, which is the point of the requirement.
 *
 * The licence bodies are read from assets **only when a section is opened**. They are a couple of
 * hundred lines each and nobody opens this screen twice, so paying that cost up front — on the
 * main thread, during composition — would be the one way to make an attribution screen a
 * performance problem.
 */

/** One shipped component and the terms it arrives under. */
private data class Attribution(val component: String, val terms: String)

private val ATTRIBUTIONS = listOf(
    Attribution("Jetpack Compose, AndroidX, Material 3, CameraX", "Apache License 2.0"),
    Attribution("Outfit typeface", "SIL Open Font License 1.1"),
    // Google's SDKs are not open source and carry no licence text we may redistribute; they are
    // listed because they ship inside the app, and their terms live at the URL below.
    Attribution(
        "Play Billing, Play In-App Review, Play In-App Updates, Google Play services base",
        "Google APIs Terms of Service — developers.google.com/terms",
    ),
    Attribution("Kotlin, kotlinx.coroutines, Guava listenablefuture", "Apache License 2.0"),
    // The sample picture on the first screen is made of two photographs, both dedicated to the public domain (docs/ASSETS.md).
    Attribution(
        "First screen picture: \"The Wind off the mountain\" and \"Brewer Street photographer\", from Unsplash by way of Wikimedia Commons",
        "CC0 1.0 Universal, public domain dedication — creativecommons.org/publicdomain/zero/1.0",
    ),
)

/** The licence bodies bundled in `assets/licenses/`, keyed by the name shown in the list. */
private val LICENCE_TEXTS = listOf(
    "Apache License 2.0" to "licenses/Apache-2.0.txt",
    "SIL Open Font License 1.1" to "licenses/OFL-1.1.txt",
)

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var openTitle by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(fraction = 0.85f),
        ) {
            Column {
                Text(
                    text = stringResource(R.string.about_licenses),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp),
                )
                Text(
                    text = stringResource(R.string.about_licenses_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )

                LazyColumn(modifier = Modifier.weight(1f).padding(top = 12.dp)) {
                    items(ATTRIBUTIONS) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.component) },
                            supportingContent = { Text(entry.terms) },
                        )
                    }

                    item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

                    items(LICENCE_TEXTS) { (title, asset) ->
                        val isOpen = openTitle == title
                        ListItem(
                            headlineContent = { Text(title) },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        if (isOpen) R.string.about_licenses_hide
                                        else R.string.about_licenses_show
                                    )
                                )
                            },
                            modifier = Modifier.clickable(role = Role.Button) {
                                openTitle = if (isOpen) null else title
                            },
                        )
                        if (isOpen) {
                            // Read on open, not on composition of the list.
                            val body = remember(asset) {
                                runCatching {
                                    context.assets.open(asset).bufferedReader().use { it.readText() }
                                }.getOrElse { "" }
                            }
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 12.dp, bottom = 12.dp),
                ) {
                    Text(stringResource(R.string.about_licenses_close))
                }
            }
        }
    }
}

