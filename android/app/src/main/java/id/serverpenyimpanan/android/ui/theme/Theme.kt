package id.serverpenyimpanan.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import id.serverpenyimpanan.android.data.settings.FontChoice
import id.serverpenyimpanan.android.data.settings.FontSettings
import id.serverpenyimpanan.android.data.settings.UiStyle

/** Gaya tampilan aktif, untuk layar yang tata letaknya ikut berubah (mis. menu bawah). */
val LocalUiStyle = staticCompositionLocalOf { UiStyle.SISTEM }

private val Brand = Color(0xFF1565C0)

private val LightColors = lightColorScheme(
    primary = Brand,
    secondary = Color(0xFF00897B),
    tertiary = Color(0xFF6D4C41),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF90CAF9),
    secondary = Color(0xFF80CBC4),
    tertiary = Color(0xFFBCAAA4),
)

// ---------- A. Bersih & terang ----------
private val BersihLight = lightColorScheme(
    primary = Color(0xFF1F5EDC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EEFF),
    onPrimaryContainer = Color(0xFF0A2A6B),
    secondary = Color(0xFF0E8A6A),
    secondaryContainer = Color(0xFFD7F2E6),
    tertiary = Color(0xFF7A3FD1),
    tertiaryContainer = Color(0xFFE3DBFF),
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF141824),
    surface = Color(0xFFF7F8FC),
    onSurface = Color(0xFF141824),
    surfaceVariant = Color(0xFFE9ECF4),
    onSurfaceVariant = Color(0xFF5A6275),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F2F8),
    surfaceContainerHighest = Color(0xFFE9ECF4),
    outline = Color(0xFF6B7385),
    outlineVariant = Color(0xFFE3E6EF),
)

private val BersihDark = darkColorScheme(
    primary = Color(0xFFAFC6FF),
    onPrimary = Color(0xFF0A2A6B),
    primaryContainer = Color(0xFF1E3E8C),
    onPrimaryContainer = Color(0xFFE8EEFF),
    secondary = Color(0xFF7ED8B6),
    tertiary = Color(0xFFCDB8FF),
)

// ---------- B. Gelap modern ----------
private val GelapColors = darkColorScheme(
    primary = Color(0xFF3DD9B3),
    onPrimary = Color(0xFF0E1014),
    primaryContainer = Color(0xFF16473C),
    onPrimaryContainer = Color(0xFFB8F5E4),
    secondary = Color(0xFF8AB4FF),
    onSecondary = Color(0xFF0E1014),
    secondaryContainer = Color(0xFF26324A),
    tertiary = Color(0xFFF5B84A),
    onTertiary = Color(0xFF0E1014),
    background = Color(0xFF0E1014),
    onBackground = Color(0xFFEEF1F5),
    surface = Color(0xFF0E1014),
    onSurface = Color(0xFFEEF1F5),
    surfaceVariant = Color(0xFF222833),
    onSurfaceVariant = Color(0xFFA3ACBA),
    surfaceContainerLowest = Color(0xFF0A0C0F),
    surfaceContainerLow = Color(0xFF171B22),
    surfaceContainer = Color(0xFF1A1E25),
    surfaceContainerHigh = Color(0xFF1F242C),
    surfaceContainerHighest = Color(0xFF262C36),
    outline = Color(0xFF8A93A2),
    outlineVariant = Color(0xFF262C36),
)

// ---------- C. Galeri dulu ----------
private val GaleriLight = lightColorScheme(
    primary = Color(0xFFC4501F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFBE3D7),
    onPrimaryContainer = Color(0xFF5A1E05),
    secondary = Color(0xFF2F6F5E),
    secondaryContainer = Color(0xFFD5EBE2),
    tertiary = Color(0xFF3D5AFE),
    background = Color(0xFFF6F3EE),
    onBackground = Color(0xFF1E1B18),
    surface = Color(0xFFF6F3EE),
    onSurface = Color(0xFF1E1B18),
    surfaceVariant = Color(0xFFEAE4DA),
    onSurfaceVariant = Color(0xFF5E564D),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFFBF9F6),
    surfaceContainerHigh = Color(0xFFF1ECE5),
    surfaceContainerHighest = Color(0xFFEAE4DA),
    outline = Color(0xFF7A7067),
    outlineVariant = Color(0xFFE2DBD0),
)

private val GaleriDark = darkColorScheme(
    primary = Color(0xFFFFB590),
    onPrimary = Color(0xFF5A1E05),
    primaryContainer = Color(0xFF7A3313),
    secondary = Color(0xFF94D3BE),
    background = Color(0xFF1A1714),
    surface = Color(0xFF1A1714),
)

private fun roundedShapes(small: Int, medium: Int, large: Int) = Shapes(
    extraSmall = RoundedCornerShape((small / 2).dp),
    small = RoundedCornerShape(small.dp),
    medium = RoundedCornerShape(medium.dp),
    large = RoundedCornerShape(large.dp),
    extraLarge = RoundedCornerShape((large + 8).dp),
)

private fun familyFor(choice: FontChoice): FontFamily = when (choice) {
    FontChoice.BAWAAN -> FontFamily.Default
    FontChoice.RINGKAS -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
    FontChoice.SERIF -> FontFamily.Serif
    FontChoice.MONO -> FontFamily.Monospace
    FontChoice.SAMBUNG -> FontFamily.Cursive
}

private fun TextUnit.scaled(f: Float): TextUnit = if (isSpecified) this * f else this

private fun TextStyle.adjust(family: FontFamily, factor: Float, bold: Boolean): TextStyle {
    val base = fontWeight ?: FontWeight.Normal
    val weight = if (bold) FontWeight((base.weight + 200).coerceAtMost(900)) else base
    return copy(
        fontFamily = family,
        fontSize = fontSize.scaled(factor),
        lineHeight = lineHeight.scaled(factor),
        fontWeight = weight,
    )
}

/** Typography Material 3 dengan jenis, ukuran, dan ketebalan huruf pilihan pengguna. */
fun typographyFor(font: FontSettings): Typography {
    val t = Typography()
    val family = familyFor(font.choice)
    val f = font.scale.factor
    val b = font.bold
    return Typography(
        displayLarge = t.displayLarge.adjust(family, f, b),
        displayMedium = t.displayMedium.adjust(family, f, b),
        displaySmall = t.displaySmall.adjust(family, f, b),
        headlineLarge = t.headlineLarge.adjust(family, f, b),
        headlineMedium = t.headlineMedium.adjust(family, f, b),
        headlineSmall = t.headlineSmall.adjust(family, f, b),
        titleLarge = t.titleLarge.adjust(family, f, b),
        titleMedium = t.titleMedium.adjust(family, f, b),
        titleSmall = t.titleSmall.adjust(family, f, b),
        bodyLarge = t.bodyLarge.adjust(family, f, b),
        bodyMedium = t.bodyMedium.adjust(family, f, b),
        bodySmall = t.bodySmall.adjust(family, f, b),
        labelLarge = t.labelLarge.adjust(family, f, b),
        labelMedium = t.labelMedium.adjust(family, f, b),
        labelSmall = t.labelSmall.adjust(family, f, b),
    )
}

@Composable
fun PenyimpananTheme(
    style: UiStyle = UiStyle.SISTEM,
    font: FontSettings = FontSettings(),
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors: ColorScheme = when (style) {
        UiStyle.SISTEM -> when {
            // Android 12+: warna mengikuti wallpaper (Material You).
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> DarkColors
            else -> LightColors
        }
        UiStyle.BERSIH -> if (dark) BersihDark else BersihLight
        UiStyle.GELAP -> GelapColors
        UiStyle.GALERI -> if (dark) GaleriDark else GaleriLight
    }
    val shapes = when (style) {
        UiStyle.SISTEM -> Shapes()
        UiStyle.BERSIH -> roundedShapes(10, 16, 20)
        UiStyle.GELAP -> roundedShapes(12, 18, 22)
        UiStyle.GALERI -> roundedShapes(8, 14, 18)
    }
    CompositionLocalProvider(LocalUiStyle provides style) {
        MaterialTheme(colorScheme = colors, shapes = shapes, typography = typographyFor(font), content = content)
    }
}
