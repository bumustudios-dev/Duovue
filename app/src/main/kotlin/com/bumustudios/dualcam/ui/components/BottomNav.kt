package com.bumustudios.dualcam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.ui.Routes

private data class NavTab(
    val route: String,
    val icon: ImageVector,
    val labelRes: Int,
)

// The Tools tab lists the studio's other (Google Play) apps, so the F-Droid build leaves it out.
private val Tabs = listOfNotNull(
    NavTab(Routes.CAMERA, Icons.Rounded.PhotoCamera, R.string.nav_camera),
    NavTab(Routes.GALLERY, Icons.Rounded.PhotoLibrary, R.string.nav_gallery),
    NavTab(Routes.TOOLS, Icons.Rounded.Apps, R.string.nav_tools).takeIf { com.bumustudios.dualcam.BuildConfig.PLAY_BILLING },
    NavTab(Routes.SETTINGS, Icons.Rounded.Settings, R.string.nav_settings),
)

/** The destinations that show the bottom bar. Everything else is a detail screen. */
val TabRoutes: Set<String> = Tabs.map { it.route }.toSet()

/**
 * The design's persistent bottom navigation.
 *
 * It sits above the ad banner rather than below it, which is both what the design shows and
 * the safer arrangement: the bar becomes a physical divider between the content a user is
 * tapping and the banner, so a mis-timed tap lands on a nav item rather than an ad.
 *
 * Each tab is a `selectable` with [Role.Tab], so a screen reader announces "Gallery, tab, 2 of 4,
 * selected" instead of reading three unlabelled buttons.
 */
@Composable
fun AppBottomNav(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tabs.forEach { tab ->
                val selected = currentRoute == tab.route
                val label = stringResource(tab.labelRes)
                val tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { if (!selected) onNavigate(tab.route) },
                        )
                        // Min height rather than fixed: at the largest text setting the label
                        // grows and a hard height would clip its descenders.
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        // The label below is read instead; describing the icon too would make
                        // the reader say everything twice.
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
