package com.seif.netmeter

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val WifiColor = Color(0xFF2DD4BF)
val MobileColor = Color(0xFFFFA24C)
val Accent = Color(0xFF6C8CFF)

val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private fun ts(size: Int, w: FontWeight, lh: Int = 0) =
    TextStyle(fontFamily = Poppins, fontWeight = w, fontSize = size.sp, lineHeight = (if (lh == 0) size + 6 else lh).sp)

val AppTypography = Typography(
    displayLarge = ts(44, FontWeight.Bold, 52),
    headlineMedium = ts(26, FontWeight.Bold, 34),
    titleLarge = ts(20, FontWeight.SemiBold, 28),
    titleMedium = ts(16, FontWeight.SemiBold, 22),
    bodyLarge = ts(15, FontWeight.Normal, 22),
    bodyMedium = ts(13, FontWeight.Normal, 19),
    bodySmall = ts(11, FontWeight.Normal, 16),
    labelLarge = ts(13, FontWeight.Medium, 18),
    labelMedium = ts(12, FontWeight.Medium, 16),
)

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color.White,
    background = Color(0xFF0A0E1A), onBackground = Color(0xFFEAEFFB),
    surface = Color(0xFF0A0E1A), onSurface = Color(0xFFEAEFFB),
    surfaceVariant = Color(0xFF151B2E), onSurfaceVariant = Color(0xFF9AA6C4),
    outline = Color(0xFF2A3350),
)
private val Light = lightColorScheme(
    primary = Color(0xFF4A6BE8), onPrimary = Color.White,
    background = Color(0xFFF4F6FC), onBackground = Color(0xFF111729),
    surface = Color(0xFFF4F6FC), onSurface = Color(0xFF111729),
    surfaceVariant = Color(0xFFFFFFFF), onSurfaceVariant = Color(0xFF5E6985),
    outline = Color(0xFFD9DEEE),
)

@Composable
fun NetMeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
        content = content,
    )
}
