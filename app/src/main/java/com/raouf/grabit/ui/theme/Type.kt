package com.raouf.grabit.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.raouf.grabit.R

/** Names of screens and sections. */
val DisplayFont = FontFamily(Font(R.font.redhat_display_bold, FontWeight.Bold), Font(R.font.redhat_display_extrabold, FontWeight.ExtraBold))

val TextFont = FontFamily(
    Font(R.font.redhat_text_regular, FontWeight.Normal), Font(R.font.redhat_text_medium, FontWeight.Medium),
    Font(R.font.redhat_text_semibold, FontWeight.SemiBold), Font(R.font.redhat_text_bold, FontWeight.Bold),
)

val SpaceMonoFont = FontFamily(Font(R.font.spacemono_regular, FontWeight.Normal), Font(R.font.spacemono_bold, FontWeight.Bold))

private fun display(size: Int, line: Int, spacing: Double, weight: FontWeight = FontWeight.Bold) =
    TextStyle(fontFamily = DisplayFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

/** Figures all have the same width, so that a changing speed or percentage does not make the line dance. */
private fun text(size: Int, line: Int, weight: FontWeight, spacing: TextUnit = 0.sp) = TextStyle(
    fontFamily = TextFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing, fontFeatureSettings = "tnum",
)

val GrabitTypography = Typography(
    headlineLarge = display(32, 38, -0.6, FontWeight.ExtraBold),
    headlineMedium = display(26, 32, -0.4, FontWeight.ExtraBold),
    headlineSmall = display(22, 28, -0.2),
    titleLarge = display(20, 26, -0.1),
    titleMedium = text(15, 20, FontWeight.SemiBold),
    titleSmall = text(14, 19, FontWeight.SemiBold),
    bodyLarge = text(16, 24, FontWeight.Normal),
    bodyMedium = text(14, 20, FontWeight.Normal),
    bodySmall = text(13, 18, FontWeight.Normal),
    labelLarge = text(14, 19, FontWeight.SemiBold),
    labelMedium = text(13, 17, FontWeight.Medium),
    labelSmall = text(12, 16, FontWeight.Medium),
)
