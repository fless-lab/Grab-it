package com.raouf.grabit.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Bottle green and saffron. Saffron means "this is moving" or "press here", and nothing else.
private val Bottle = Color(0xFF0E211B)
private val Saffron = Color(0xFFFFC145)
private val SaffronInk = Color(0xFF231A00)

val DarkColors = darkColorScheme(
    primary = Saffron, onPrimary = SaffronInk,
    primaryContainer = Color(0xFF45411F), onPrimaryContainer = Color(0xFFFFE2A3),
    secondary = Color(0xFFA5BDB2), onSecondary = Bottle,
    secondaryContainer = Color(0xFF2B4A3F), onSecondaryContainer = Color(0xFFEDF4EE),
    background = Bottle, onBackground = Color(0xFFF1F5EE),
    surface = Color(0xFF173029), onSurface = Color(0xFFF1F5EE),
    surfaceVariant = Color(0xFF214036), onSurfaceVariant = Color(0xFFA5BDB2),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(0xFF0B1B16), surfaceContainerLow = Color(0xFF173029),
    surfaceContainer = Color(0xFF1B372F), surfaceContainerHigh = Color(0xFF1F3D34), surfaceContainerHighest = Color(0xFF27483D),
    outline = Color(0xFF3B5B4F), outlineVariant = Color(0xFF284439),
    error = Color(0xFFFF8F78), onError = Color(0xFF3D0B02), errorContainer = Color(0xFF4A231C), onErrorContainer = Color(0xFFFFDAD2),
    inverseSurface = Color(0xFFF1F5EE), inverseOnSurface = Bottle, inversePrimary = Color(0xFF7A5700),
)

val LightColors = lightColorScheme(
    primary = Color(0xFF0E5A45), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDC93), onPrimaryContainer = Color(0xFF2C2000),
    secondary = Color(0xFF4C6259), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E4DB), onSecondaryContainer = Color(0xFF10291F),
    background = Color(0xFFEDF3EF), onBackground = Color(0xFF10211B),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF10211B),
    surfaceVariant = Color(0xFFDDE8E2), onSurfaceVariant = Color(0xFF4C6259),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FBF9),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFF8FBF9), surfaceContainerHighest = Color(0xFFDDE8E2),
    outline = Color(0xFF9DB3A9), outlineVariant = Color(0xFFCBDAD2),
    error = Color(0xFFB3331F), onError = Color.White, errorContainer = Color(0xFFFFDDD6), onErrorContainer = Color(0xFF3D0B02),
    inverseSurface = Color(0xFF173029), inverseOnSurface = Color(0xFFF1F5EE), inversePrimary = Saffron,
)

/** Needs attention but is not a failure: readable on both themes. */
val ColorScheme.warning: Color get() = if (background.luminance() < 0.5f) Color(0xFFFFA466) else Color(0xFF94480A)

// The sites' own colours, for their shortcuts in the browser
val SourceFacebook = Color(0xFF1877F2)
val SourceInstagram = Color(0xFFE4405F)
val SourceTiktok = Color(0xFF00F2EA)
val SourceTwitter = Color(0xFF1DA1F2)
