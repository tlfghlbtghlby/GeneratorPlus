package com.mawlida.plus

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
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

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF7DB8EC), onPrimary = Color(0xFF00243F),
    secondary = Color(0xFFE6C75A), onSecondary = Color(0xFF241B00),
    tertiary = Color(0xFFE6C75A),
    background = Color(0xFF0C141D), onBackground = Color(0xFFE3EAF2),
    surface = Color(0xFF14202C), onSurface = Color(0xFFE3EAF2),
    surfaceVariant = Color(0xFF223344), onSurfaceVariant = Color(0xFFB4C2D1),
    error = Color(0xFFF2B8B5)
)

@Composable
fun GeneratorTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
}
