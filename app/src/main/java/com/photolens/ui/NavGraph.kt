package com.photolens.ui

import android.net.Uri
import androidx.compose.runtime.*
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.photolens.ui.Screen
import com.photolens.ui.screens.about.AboutScreen
import com.photolens.ui.screens.ask.AskScreen
import com.photolens.ui.screens.helpsupport.HelpSupportScreen
import com.photolens.ui.screens.home.HomeScreen
import com.photolens.ui.screens.modelconfig.ModelConfigScreen
import com.photolens.ui.screens.photo.PhotoScreen
import com.photolens.ui.screens.settings.SettingsScreen

@Composable
fun PhotoLensNavGraph(
    sharedUri: Uri? = null,
    onSharedUriHandled: () -> Unit = {}
) {
    val navController = rememberNavController()

    // Handle incoming shared URI
    LaunchedEffect(sharedUri) {
        sharedUri?.let { uri ->
            navController.navigate(Screen.Photo.createRoute(uri = uri.toString()))
            onSharedUriHandled()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Home.route
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                onPhotoClick = { photoId ->
                    navController.navigate(Screen.Photo.createRoute(photoId))
                },
                onNavigate = { route ->
                    navController.navigate(route)
                },
                onAsk = { uri ->
                    navController.navigate(Screen.Ask.createRoute(uri))
                }
            )
        }

        composable(
            route = Screen.Photo.route,
            arguments = listOf(
                navArgument("photoId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("uri") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) {
            PhotoScreen(
                onBack = { navController.popBackStack() },
                onAsk = { uri ->
                    navController.navigate(Screen.Ask.createRoute(uri))
                },
                onPhotoClick = { photoId ->
                    navController.navigate(Screen.Photo.createRoute(photoId))
                }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.ModelConfig.route) {
            ModelConfigScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) }
            )
        }

        composable(Screen.About.route) {
            AboutScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.HelpSupport.route) {
            HelpSupportScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Screen.Ask.route,
            arguments = listOf(
                navArgument("uri") { type = NavType.StringType }
            )
        ) {
            AskScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) }
            )
        }
    }
}
