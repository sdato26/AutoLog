package com.autolog.app.ui.theme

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autolog.app.R

private val LightColors = lightColorScheme(
    primary = BluePrimary,
    onPrimary = CardSurface,
    primaryContainer = BlueContainer,
    onPrimaryContainer = OnBlueContainer,
    secondary = BluePrimaryDark,
    onSecondary = CardSurface,
    secondaryContainer = BlueContainer,
    onSecondaryContainer = OnBlueContainer,
    tertiary = Color(0xFF176844),
    tertiaryContainer = Color(0xFFE0F5E9),
    onTertiaryContainer = Color(0xFF115535),
    surfaceTint = BluePrimary,
    surfaceContainerLowest = CardSurface,
    surfaceContainerLow = CardSurface,
    surfaceContainer = ScreenBackground,
    surfaceContainerHigh = CardSurface,
    surfaceContainerHighest = SurfaceVariant,
    background = ScreenBackground,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF7C879A),
    outlineVariant = BorderLight,
    error = ErrorRed,
    onError = CardSurface,
    errorContainer = ErrorContainer,
    onErrorContainer = ErrorRed
)

private val DarkColors = darkColorScheme(
    primary = DarkBluePrimary,
    onPrimary = Color(0xFF092758),
    primaryContainer = DarkBlueContainer,
    onPrimaryContainer = DarkOnBlueContainer,
    secondary = DarkBluePrimary,
    onSecondary = Color(0xFF092758),
    secondaryContainer = DarkBlueContainer,
    onSecondaryContainer = DarkOnBlueContainer,
    tertiary = Color(0xFF88DEAF),
    tertiaryContainer = Color(0xFF153B31),
    onTertiaryContainer = Color(0xFF9AE6C0),
    surfaceTint = DarkBluePrimary,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceVariant,
    surfaceContainerHighest = Color(0xFF303A49),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = Color(0xFF808DA2),
    outlineVariant = DarkBorder,
    error = DarkErrorRed,
    onError = Color(0xFF550D16),
    errorContainer = Color(0xFF50232B),
    onErrorContainer = Color(0xFFFFC5C6)
)

private val fontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

private val interFamily = FontFamily(
    Font(googleFont = GoogleFont("Inter"), fontProvider = fontProvider, weight = FontWeight.Normal),
    Font(googleFont = GoogleFont("Inter"), fontProvider = fontProvider, weight = FontWeight.Medium),
    Font(googleFont = GoogleFont("Inter"), fontProvider = fontProvider, weight = FontWeight.SemiBold),
    Font(googleFont = GoogleFont("Inter"), fontProvider = fontProvider, weight = FontWeight.Bold)
)

private val appShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private fun inter(size: Int, line: Int, weight: FontWeight, tracking: Float) = TextStyle(
    fontFamily = interFamily,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = tracking.sp
)

private val appTypography = run {
    val base = Typography()
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = interFamily),
        displayMedium = base.displayMedium.copy(fontFamily = interFamily),
        displaySmall = base.displaySmall.copy(fontFamily = interFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = interFamily),
        headlineMedium = inter(32, 38, FontWeight.Bold, -0.8f),
        headlineSmall = inter(26, 32, FontWeight.Bold, -0.6f),
        titleLarge = inter(22, 28, FontWeight.Bold, -0.4f),
        titleMedium = inter(18, 24, FontWeight.SemiBold, -0.25f),
        titleSmall = inter(15, 21, FontWeight.SemiBold, -0.1f),
        bodyLarge = inter(16, 24, FontWeight.Normal, 0f),
        bodyMedium = inter(14, 21, FontWeight.Normal, 0f),
        bodySmall = inter(13, 18, FontWeight.Normal, 0f),
        labelLarge = inter(15, 20, FontWeight.SemiBold, 0f),
        labelMedium = inter(13, 18, FontWeight.Medium, 0f),
        labelSmall = inter(12, 16, FontWeight.Medium, 0.1f)
    )
}

@Composable
fun AutoLogTheme(
    darkTheme: Boolean = when (ThemeController.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    },
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = appTypography,
        shapes = appShapes,
        content = content
    )
}
