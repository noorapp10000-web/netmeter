package com.seif.netmeter

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
val Tajawal = FontFamily(
    Font(R.font.tajawal_regular, FontWeight.Normal),
    Font(R.font.tajawal_medium, FontWeight.Medium),
    Font(R.font.tajawal_bold, FontWeight.SemiBold),
    Font(R.font.tajawal_bold, FontWeight.Bold),
)

private fun ts(fam: FontFamily, size: Int, w: FontWeight, lh: Int = 0) =
    TextStyle(fontFamily = fam, fontWeight = w, fontSize = size.sp, lineHeight = (if (lh == 0) size + 6 else lh).sp)

fun typographyFor(fam: FontFamily) = Typography(
    displayLarge = ts(fam, 44, FontWeight.Bold, 52),
    headlineMedium = ts(fam, 26, FontWeight.Bold, 34),
    titleLarge = ts(fam, 20, FontWeight.SemiBold, 28),
    titleMedium = ts(fam, 16, FontWeight.SemiBold, 22),
    bodyLarge = ts(fam, 15, FontWeight.Normal, 22),
    bodyMedium = ts(fam, 13, FontWeight.Normal, 19),
    bodySmall = ts(fam, 11, FontWeight.Normal, 16),
    labelLarge = ts(fam, 13, FontWeight.Medium, 18),
    labelMedium = ts(fam, 12, FontWeight.Medium, 16),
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

object ThemePref {
    var mode by androidx.compose.runtime.mutableStateOf(0) // 0 system, 1 light, 2 dark
    fun load(c: android.content.Context) { mode = c.getSharedPreferences("nm", 0).getInt("theme", 0) }
    fun set(c: android.content.Context, m: Int) { mode = m; c.getSharedPreferences("nm", 0).edit().putInt("theme", m).apply() }
}

@Composable
fun NetMeterTheme(content: @Composable () -> Unit) {
    val dark = when (ThemePref.mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val w = (view.context as? android.app.Activity)?.window
        if (w != null) {
            val ic = androidx.core.view.WindowCompat.getInsetsController(w, view)
            ic.isAppearanceLightStatusBars = !dark
            ic.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = typographyFor(if (Lang.rtl) Tajawal else Poppins),
        content = content,
    )
}
