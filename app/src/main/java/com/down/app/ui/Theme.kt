package com.down.app.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.down.app.R

/** Pilihan tampilan: ikut sistem, selalu terang, atau selalu gelap. */
enum class ThemeMode {
    System,
    Light,
    Dark;

    companion object {
        fun fromId(id: String): ThemeMode = when (id) {
            "light" -> Light
            "dark" -> Dark
            else -> System
        }
    }

    val id: String
        get() = when (this) {
            System -> "system"
            Light -> "light"
            Dark -> "dark"
        }
}

// Palet "digital lavender": ungu elektrik sebagai warna utama, mint dan peach
// sebagai aksen. Kontras teks tetap dijaga buat mode terang dan gelap.
private val LightColors = lightColorScheme(
    primary = Color(0xFF5B3DF5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DFFF),
    onPrimaryContainer = Color(0xFF190064),
    secondary = Color(0xFF00897B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB9F2E4),
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFFE85D3D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD1),
    onTertiaryContainer = Color(0xFF3A0B00),
    background = Color(0xFFFBF8FF),
    onBackground = Color(0xFF1B1726),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF1B1726),
    surfaceVariant = Color(0xFFEDE7F6),
    onSurfaceVariant = Color(0xFF49445C),
    outline = Color(0xFF7A7490),
    outlineVariant = Color(0xFFCBC4DE),
    inverseSurface = Color(0xFF302C40),
    inverseOnSurface = Color(0xFFF4EFFA),
    inversePrimary = Color(0xFFC9BCFF),
    surfaceDim = Color(0xFFDCD6E8),
    surfaceBright = Color(0xFFFBF8FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2FC),
    surfaceContainer = Color(0xFFF1ECF9),
    surfaceContainerHigh = Color(0xFFEBE5F5),
    surfaceContainerHighest = Color(0xFFE5DEF0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFC9BCFF),
    onPrimary = Color(0xFF2E1D8F),
    primaryContainer = Color(0xFF4330C9),
    onPrimaryContainer = Color(0xFFE6DFFF),
    secondary = Color(0xFF6FE7C8),
    onSecondary = Color(0xFF00382E),
    secondaryContainer = Color(0xFF005144),
    onSecondaryContainer = Color(0xFFB9F2E4),
    tertiary = Color(0xFFFFB4A0),
    onTertiary = Color(0xFF5A1800),
    tertiaryContainer = Color(0xFF7A2A10),
    onTertiaryContainer = Color(0xFFFFDAD1),
    background = Color(0xFF0E0C15),
    onBackground = Color(0xFFE8E3F2),
    surface = Color(0xFF0E0C15),
    onSurface = Color(0xFFE8E3F2),
    surfaceVariant = Color(0xFF262132),
    onSurfaceVariant = Color(0xFFC9C3DA),
    outline = Color(0xFF948EA8),
    outlineVariant = Color(0xFF49445C),
    inverseSurface = Color(0xFFE8E3F2),
    inverseOnSurface = Color(0xFF302C40),
    inversePrimary = Color(0xFF5B3DF5),
    surfaceDim = Color(0xFF0E0C15),
    surfaceBright = Color(0xFF353041),
    surfaceContainerLowest = Color(0xFF09070F),
    surfaceContainerLow = Color(0xFF16131F),
    surfaceContainer = Color(0xFF1B1826),
    surfaceContainerHigh = Color(0xFF262132),
    surfaceContainerHighest = Color(0xFF312B3D),
)

private val DownShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val DownTypography = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(lineHeight = 20.sp),
)

@Composable
fun ThemeMode.resolveDark(): Boolean = when (this) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/**
 * WebView memilih light/dark dari atribut theme `android:isLightTheme`, bukan dari
 * warna Compose. Tempel style kecil ini ke theme Activity supaya konten web ikut
 * tema app - termasuk prefers-color-scheme dan algorithmic darkening.
 */
fun Activity.applyWebContentTheme(dark: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    theme.applyStyle(if (dark) R.style.WebDark else R.style.WebLight, true)
}

@Composable
fun DownTheme(
    themeMode: ThemeMode = ThemeMode.System,
    content: @Composable () -> Unit,
) {
    val darkTheme = themeMode.resolveDark()
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = DownShapes,
        typography = DownTypography,
        content = content,
    )
}
