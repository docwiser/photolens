package com.photolens.ui

import android.content.Intent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity
import com.photolens.R
import com.photolens.ui.screens.about.AboutScreen
import com.photolens.ui.screens.ask.AskScreen
import com.photolens.ui.screens.helpsupport.HelpSupportScreen
import com.photolens.ui.screens.home.HomeScreen
import com.photolens.ui.screens.list.ListScreen
import com.photolens.ui.screens.markdown.MarkdownScreen
import com.photolens.ui.screens.modelconfig.ModelConfigScreen
import com.photolens.ui.screens.photo.PhotoScreen
import com.photolens.ui.screens.settings.SettingsScreen

/** A navigation request coming from outside the graph (e.g. a photo shared into the app). */
sealed interface ExternalNav {
    data class OpenPhoto(val photoId: Long) : ExternalNav
    data class OpenList(val name: String) : ExternalNav
}

@Composable
fun PhotoLensNavGraph(
    externalNav: ExternalNav? = null,
    onExternalNavHandled: () -> Unit = {}
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    LaunchedEffect(externalNav) {
        when (externalNav) {
            is ExternalNav.OpenPhoto -> navController.navigate(Screen.Photo.createRoute(externalNav.photoId))
            is ExternalNav.OpenList -> navController.navigate(Screen.List.createRoute(externalNav.name))
            null -> return@LaunchedEffect
        }
        onExternalNavHandled()
    }

    NavHost(navController = navController, startDestination = Screen.Home.route) {
        composable(Screen.Home.route) {
            HomeScreen(
                onPhotoClick = { navController.navigate(Screen.Photo.createRoute(it)) },
                onNavigate = { navController.navigate(it) },
                onAsk = { ids -> navController.navigate(Screen.Ask.createRoute(ids)) }
            )
        }

        composable(
            route = Screen.List.route,
            arguments = listOf(
                navArgument("collectionName") { type = NavType.StringType },
                navArgument("secure") { type = NavType.BoolType; defaultValue = false }
            )
        ) {
            ListScreen(
                onPhotoClick = { navController.navigate(Screen.Photo.createRoute(it)) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.Photo.route,
            arguments = listOf(navArgument("photoId") { type = NavType.LongType })
        ) {
            PhotoScreen(
                onBack = { navController.popBackStack() },
                onAsk = { ids -> navController.navigate(Screen.Ask.createRoute(ids)) },
                onPhotoClick = { navController.navigate(Screen.Photo.createRoute(it)) }
            )
        }

        composable(
            route = Screen.Ask.route,
            arguments = listOf(navArgument("ids") { type = NavType.StringType; defaultValue = "" })
        ) {
            AskScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { navController.navigate(it) }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
        }
        composable(Screen.ModelConfig.route) {
            ModelConfigScreen(onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
        }
        composable(Screen.About.route) { AboutScreen(onBack = { navController.popBackStack() }) }
        composable(Screen.HelpSupport.route) { HelpSupportScreen(onBack = { navController.popBackStack() }) }
        composable(Screen.PrivacyPolicy.route) {
            MarkdownScreen(title = "Privacy Policy", resId = R.raw.privacy, onBack = { navController.popBackStack() })
        }
        composable(Screen.Terms.route) {
            MarkdownScreen(title = "Terms and Conditions", resId = R.raw.terms, onBack = { navController.popBackStack() })
        }
        composable(Screen.OssLicenses.route) {
            LaunchedEffect(Unit) {
                context.startActivity(Intent(context, OssLicensesMenuActivity::class.java))
                navController.popBackStack()
            }
        }
    }
}
