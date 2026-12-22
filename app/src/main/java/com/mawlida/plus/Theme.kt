package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Blue = Color(0xFF0B5FA5)
val BlueDeep = Color(0xFF083D6B)
val Gold = Color(0xFFC9A227)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class ThemePrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun get(): ThemeMode = try {
        ThemeMode.valueOf(p.getString("theme", ThemeMode.SYSTEM.name)!!)
    } catch (e: Exception) { ThemeMode.SYSTEM }
    fun set(m: ThemeMode) { p.edit().putString("theme", m.name).apply() }
}

private val LightScheme = lightColorScheme(
    primary = Blue, onPrimary = Color.White,
    secondary = Gold, onSecondary = Color(0xFF241B00),
    tertiary = Gold,
    background = Color(0xFFF5F8FC), onBackground = Color(0xFF111A24),
    surface = Color.White, onSurface = Color(0xFF111A24),
    surfaceVariant = Color(0xFFE4ECF5), onSurfaceVariant = Color(0xFF3B4A5A),
    error = Color(0xFFB3261E)
)

// Dark mode: black and gold.
private val DarkScheme = darkColorScheme(
    primary = Color(0xFFE6C75A), onPrimary = Color(0xFF1A1400),
    secondary = Color(0xFFC9A227), onSecondary = Color(0xFF1A1400),
    tertiary = Color(0xFFE6C75A),
    background = Color(0xFF0A0A0A), onBackground = Color(0xFFF2EBD8),
    surface = Color(0xFF151515), onSurface = Color(0xFFF2EBD8),
    surfaceVariant = Color(0xFF242018), onSurfaceVariant = Color(0xFFC9BE9E),
    outline = Color(0xFF6B5E2E),
    error = Color(0xFFF2B8B5)
)

@Composable
fun GeneratorTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * FontState.scale)) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = styledTypography(FontState.fontFamily(), FontState.bold),
            content = content
        )
    }
}

/** Font choices kept on this device: size, boldness and typeface. */
object FontState {
    var scale by mutableFloatStateOf(1f)
    var bold by mutableStateOf(false)
    var family by mutableStateOf("default")

    val families = listOf("default" to "الخط الافتراضي", "tajawal" to "تجوال", "almarai" to "المرائي", "amiri" to "أميري (نسخ)")

    fun load(c: Context) {
        val p = c.getSharedPreferences("ui", Context.MODE_PRIVATE)
        scale = p.getFloat("font_scale", 1f).coerceIn(0.8f, 1.5f)
        bold = p.getBoolean("font_bold", false)
        family = p.getString("font_family", "default") ?: "default"
    }
    fun save(c: Context) {
        c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit()
            .putFloat("font_scale", scale).putBoolean("font_bold", bold).putString("font_family", family).apply()
    }
    fun reset(c: Context) { scale = 1f; bold = false; family = "default"; save(c) }

    fun fontFamily(): FontFamily? = when (family) {
        "tajawal" -> FontFamily(Font(R.font.tajawal_regular, FontWeight.Normal), Font(R.font.tajawal_bold, FontWeight.Bold))
        "almarai" -> FontFamily(Font(R.font.almarai_regular, FontWeight.Normal), Font(R.font.almarai_bold, FontWeight.Bold))
        "amiri" -> FontFamily(Font(R.font.amiri_regular, FontWeight.Normal), Font(R.font.amiri_bold, FontWeight.Bold))
        else -> null
    }
}

private fun TextStyle.styled(f: FontFamily?, bold: Boolean): TextStyle =
    copy(fontFamily = f ?: fontFamily, fontWeight = if (bold) FontWeight.Bold else fontWeight)

private fun styledTypography(f: FontFamily?, bold: Boolean): Typography {
    val d = Typography()
    return Typography(
        displayLarge = d.displayLarge.styled(f, bold), displayMedium = d.displayMedium.styled(f, bold), displaySmall = d.displaySmall.styled(f, bold),
        headlineLarge = d.headlineLarge.styled(f, bold), headlineMedium = d.headlineMedium.styled(f, bold), headlineSmall = d.headlineSmall.styled(f, bold),
        titleLarge = d.titleLarge.styled(f, bold), titleMedium = d.titleMedium.styled(f, bold), titleSmall = d.titleSmall.styled(f, bold),
        bodyLarge = d.bodyLarge.styled(f, bold), bodyMedium = d.bodyMedium.styled(f, bold), bodySmall = d.bodySmall.styled(f, bold),
        labelLarge = d.labelLarge.styled(f, bold), labelMedium = d.labelMedium.styled(f, bold), labelSmall = d.labelSmall.styled(f, bold)
    )
}
