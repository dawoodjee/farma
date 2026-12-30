package app.farma.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Crop green from the Fi project, with the warm, calm surfaces of Mii and Notes. */
object FarmaColors {
    val Green = Color(0xFF16A34A)
    val GreenDark = Color(0xFF0F7A36)
    val GreenDeep = Color(0xFF14532D)
    val GreenSoft = Color(0xFFDCEFE1)
    val GreenMist = Color(0xFFEAF5EC)
    val Page = Color(0xFFFAFCF7)
    val Surface = Color(0xFFFFFFFF)
    val Card = Color(0xFFF3F8F0)
    val Side = Color(0xFFF0F5EC)
    val Ink = Color(0xFF1C2A1F)
    val Quiet = Color(0xFF5D6B5F)
    val Faint = Color(0xFF8A968B)
    val Line = Color(0xFFE1E8DE)
    val Amber = Color(0xFF9A5B07)
    val AmberSoft = Color(0xFFFDF1D8)
    val Red = Color(0xFFB42318)
    val RedSoft = Color(0xFFFDE7E3)
    val Blue = Color(0xFF245C9C)
    val BlueSoft = Color(0xFFE7F0FA)
}

private val FarmaTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 36.sp,
        lineHeight = 40.sp, letterSpacing = (-1.0).sp, color = FarmaColors.Ink
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp,
        lineHeight = 35.sp, letterSpacing = (-0.8).sp, color = FarmaColors.Ink
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 25.sp,
        lineHeight = 30.sp, letterSpacing = (-0.5).sp, color = FarmaColors.Ink
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
        lineHeight = 25.sp, letterSpacing = (-0.2).sp, color = FarmaColors.Ink
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
        lineHeight = 21.sp, color = FarmaColors.Ink
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp,
        lineHeight = 23.sp, color = FarmaColors.Ink
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp,
        lineHeight = 20.sp, color = FarmaColors.Quiet
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        lineHeight = 18.sp, color = FarmaColors.Ink
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp,
        lineHeight = 16.sp, color = FarmaColors.Quiet
    )
)

private val FarmaShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(30.dp)
)

private val FarmaColorsScheme = lightColorScheme(
    primary = FarmaColors.Green,
    onPrimary = Color.White,
    primaryContainer = FarmaColors.GreenSoft,
    onPrimaryContainer = FarmaColors.GreenDeep,
    secondary = FarmaColors.GreenDeep,
    onSecondary = Color.White,
    secondaryContainer = FarmaColors.GreenMist,
    onSecondaryContainer = FarmaColors.GreenDeep,
    background = FarmaColors.Page,
    onBackground = FarmaColors.Ink,
    surface = FarmaColors.Surface,
    onSurface = FarmaColors.Ink,
    surfaceVariant = FarmaColors.Card,
    onSurfaceVariant = FarmaColors.Quiet,
    outline = FarmaColors.Line,
    outlineVariant = FarmaColors.Line,
    error = FarmaColors.Red,
    onError = Color.White,
    errorContainer = FarmaColors.RedSoft,
    onErrorContainer = FarmaColors.Red,
    surfaceContainerLow = FarmaColors.Page,
    surfaceContainer = FarmaColors.Card,
    surfaceContainerHigh = FarmaColors.Side,
    surfaceContainerHighest = FarmaColors.Side
)

@Composable
fun FarmaTheme(content: @Composable () -> Unit) {
    // Farma is deliberately light-only for outdoor legibility and a consistent calm look.
    @Suppress("UNUSED_VARIABLE") val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = FarmaColorsScheme,
        typography = FarmaTypography,
        shapes = FarmaShapes,
        content = content
    )
}
