package com.photolens.ui

import android.net.Uri

/**
 * Navigation routes. Arguments are encoded exactly once here with [Uri.encode]; Navigation decodes
 * them once, so screens read them verbatim.
 */
sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Photo : Screen("photo/{photoId}") {
        fun createRoute(photoId: Long) = "photo/$photoId"
    }
    object Settings : Screen("settings")
    object ModelConfig : Screen("model_config")
    object About : Screen("about")
    object HelpSupport : Screen("help_support")
    object PrivacyPolicy : Screen("privacy_policy")
    object Terms : Screen("terms")
    object OssLicenses : Screen("oss_licenses")
    object List : Screen("list/{collectionName}?secure={secure}") {
        fun createRoute(collectionName: String, secure: Boolean = false) =
            "list/${Uri.encode(collectionName)}?secure=$secure"
    }
    object Ask : Screen("ask?ids={ids}") {
        fun createRoute(photoIds: kotlin.collections.List<Long>) = "ask?ids=${Uri.encode(photoIds.joinToString(","))}"
    }
}
