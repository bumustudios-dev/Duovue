package com.bumustudios.dualcam.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable

/** CAMERA is the start screen. Every other screen is reached from it and goes back to it; there is no bottom bar (3.0). TOOLS ("More apps") sits behind About. */
object Routes {
    const val CAMERA = "camera"
    const val GALLERY = "gallery"
    const val TOOLS = "tools"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val PRO = "pro"
    const val SUPPORT = "support"
}

@Composable
fun AppNavHost(
    navController: NavHostController,
    startDestination: String,
    camera: @Composable (onNavigate: (String) -> Unit) -> Unit,
    gallery: @Composable (onNavigate: (String) -> Unit) -> Unit,
    tools: @Composable (onNavigate: (String) -> Unit) -> Unit,
    settings: @Composable (onBack: () -> Unit, onNavigate: (String) -> Unit) -> Unit,
    about: @Composable (onBack: () -> Unit) -> Unit,
    pro: @Composable (onBack: () -> Unit) -> Unit,
    support: @Composable (onBack: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigate: (String) -> Unit = remember(navController) {
        { route ->
            if (route == Routes.CAMERA) navController.popBackStack(Routes.CAMERA, false)
            else if (route == Routes.ABOUT && navController.currentDestination?.route == Routes.TOOLS) navController.popBackStack()
            else if (navController.currentDestination?.route != route) navController.navigate(route) { launchSingleTop = true }
        }
    }
    val back: () -> Unit = remember(navController) { { navController.popBackStack() } }
    NavHost(navController = navController, startDestination = startDestination, modifier = modifier) {
        composable(Routes.CAMERA) { camera(navigate) }
        composable(Routes.GALLERY) { gallery(navigate) }
        composable(Routes.TOOLS) { tools(navigate) }
        composable(Routes.SETTINGS) { settings(back, navigate) }
        composable(Routes.ABOUT) { about(back) }
        composable(Routes.PRO) { pro(back) }
        composable(Routes.SUPPORT) { support(back) }
    }
}
