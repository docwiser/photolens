package com.photolens.ui

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Photo : Screen("photo/{photoId}?uri={uri}") {
        fun createRoute(photoId: Long? = null, uri: String? = null): String {
            val encodedUri = uri?.let { URLEncoder.encode(it, StandardCharsets.UTF_8.toString()) } ?: ""
            return "photo/${photoId ?: -1}?uri=$encodedUri"
        }
    }
    object Settings : Screen("settings")
    object ModelConfig : Screen("model_config")
    object About : Screen("about")
    object HelpSupport : Screen("help_support")
    object PrivacyPolicy : Screen("privacy_policy")
    object Terms : Screen("terms")
    object OssLicenses : Screen("oss_licenses")
    object List : Screen("list/{collectionName}") {
        fun createRoute(collectionName: String): String {
            val encodedName = URLEncoder.encode(collectionName, StandardCharsets.UTF_8.toString())
            return "list/$encodedName"
        }
    }
    object Ask : Screen("ask?uri={uri}") {
        fun createRoute(uri: String): String {
            val encodedUri = URLEncoder.encode(uri, StandardCharsets.UTF_8.toString())
            return "ask?uri=$encodedUri"
        }
    }
}
