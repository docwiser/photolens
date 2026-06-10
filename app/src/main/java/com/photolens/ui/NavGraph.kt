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
import com.photolens.ui.screens.markdown.MarkdownScreen
import com.photolens.ui.screens.modelconfig.ModelConfigScreen
import com.photolens.ui.screens.photo.PhotoScreen
import com.photolens.ui.screens.settings.SettingsScreen
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.photolens.R
import com.photolens.ui.screens.list.ListScreen

// FIX: Removed duplicate import of MarkdownScreen that caused a compile error.

@Composable
fun PhotoLensNavGraph(
    sharedUri: Uri? = null,
    sharedUris: List<Uri> = emptyList(),
    navigateToAsk: Boolean = false,
    navigateToModelConfig: Boolean = false,
    onSharedUriHandled: () -> Unit = {}
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    LaunchedEffect(sharedUri, sharedUris, navigateToAsk, navigateToModelConfig) {
        if (sharedUri != null) {
            if (navigateToAsk) {
                navController.navigate(Screen.Ask.createRoute(sharedUri.toString()))
            } else {
                navController.navigate(Screen.Photo.createRoute(uri = sharedUri.toString()))
            }
            onSharedUriHandled()
        } else if (sharedUris.isNotEmpty()) {
            navController.navigate(Screen.List.createRoute("Shared Photos"))
            onSharedUriHandled()
        } else if (navigateToModelConfig) {
            navController.navigate(Screen.ModelConfig.route)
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
            route = Screen.List.route,
            arguments = listOf(navArgument("collectionName") { type = NavType.StringType })
        ) { backStackEntry ->
            val collectionName = backStackEntry.arguments?.getString("collectionName") ?: ""
            ListScreen(
                collectionName = collectionName,
                onPhotoClick = { photoId ->
                    navController.navigate(Screen.Photo.createRoute(photoId))
                },
                onBack = { navController.popBackStack() }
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
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) }
            )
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

        composable(Screen.PrivacyPolicy.route) {
            MarkdownScreen(
                title = "Privacy Policy",
                resId = R.raw.privacy,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.Terms.route) {
            MarkdownScreen(
                title = "Terms and Conditions",
                resId = R.raw.terms,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Screen.OssLicenses.route) {
            LaunchedEffect(Unit) {
                context.startActivity(Intent(context, OssLicensesMenuActivity::class.java))
                navController.popBackStack()
            }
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
