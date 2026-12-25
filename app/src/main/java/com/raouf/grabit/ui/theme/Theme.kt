package com.raouf.grabit.ui.theme

import com.raouf.grabit.R
import androidx.annotation.StringRes
import android.os.Build
import android.graphics.Color
import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** "Phone" follows the phone's own setting. */
enum class ThemeMode(@StringRes val label: Int) { PHONE(R.string.theme_auto), LIGHT(R.string.light), DARK(R.string.dark) }

@Composable
fun GrabitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // Each screen, or the bar at the bottom, draws behind the system bars itself
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GrabitTypography,
    ) {
        // Screens draw on plain backgrounds, not a Surface, and the default content color is black.
        CompositionLocalProvider(LocalContentColor provides colorScheme.onBackground, content = content)
    }
}
