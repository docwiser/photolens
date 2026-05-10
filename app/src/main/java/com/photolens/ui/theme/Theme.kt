package com.photolens.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.photolens.data.model.AccentColor
import com.photolens.data.model.AppTheme

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF82B1FF),
    onPrimary = Color(0xFF003258),
    surface = Color(0xFF0F1923),
    background = Color(0xFF0F1923)
)

private val AmoleColorScheme = darkColorScheme(
    primary = Color(0xFF82B1FF),
    onPrimary = Color(0xFF003258),
    surface = Color(0xFF000000),
    background = Color(0xFF000000)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF005FAF),
    onPrimary = Color(0xFFFFFFFF),
    surface = Color(0xFFFAFCFF),
    background = Color(0xFFFAFCFF)
)

@Composable
fun PhotoLensTheme(
    appTheme: AppTheme = AppTheme.SYSTEM,
    accentColor: AccentColor = AccentColor.DYNAMIC,
    content: @Composable () -> Unit
) {
    val darkTheme = when (appTheme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK, AppTheme.AMOLED -> true
    }

    val dynamicColor = accentColor == AccentColor.DYNAMIC

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalView.current.context
            if (darkTheme) {
                val base = dynamicDarkColorScheme(context)
                if (appTheme == AppTheme.AMOLED) base.copy(surface = Color.Black, background = Color.Black) else base
            } else dynamicLightColorScheme(context)
        }
        darkTheme -> {
            val base = if (appTheme == AppTheme.AMOLED) AmoleColorScheme else DarkColorScheme
            applyAccent(base, accentColor, darkTheme)
        }
        else -> applyAccent(LightColorScheme, accentColor, darkTheme)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}

private fun applyAccent(base: ColorScheme, accent: AccentColor, isDark: Boolean): ColorScheme {
    val color = when(accent) {
        AccentColor.BLUE -> Color(0xFF2196F3)
        AccentColor.GREEN -> Color(0xFF4CAF50)
        AccentColor.PURPLE -> Color(0xFF9C27B0)
        AccentColor.ORANGE -> Color(0xFFFF9800)
        AccentColor.RED -> Color(0xFFF44336)
        AccentColor.DYNAMIC -> base.primary // Should not reach here
    }
    
    return if (isDark) {
        base.copy(primary = color, onPrimaryContainer = color.copy(alpha = 0.2f))
    } else {
        base.copy(primary = color, primaryContainer = color.copy(alpha = 0.1f))
    }
}