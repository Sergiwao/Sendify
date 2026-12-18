package com.sendify.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sendify.model.AccentTheme

data class AccentPalette(
    val primaryDark: Color,
    val primaryLight: Color,
    val onPrimaryDark: Color,
    val portalRim: Color,
    val portalSpark: Color,
    val portalCore: Color
)

object SendifyColors {
    // Apple System Dark
    val DarkCanvas = Color(0xFF000000)
    val DarkSurface = Color(0xFF1C1C1E)
    val DarkSurfaceElevated = Color(0xFF2C2C2E)
    val DarkHairline = Color(0x17FFFFFF)
    val DarkLabelPrimary = Color(0xFFFFFFFF)
    val DarkLabelSecondary = Color(0xFF8E8E93)

    // Apple System Light
    val LightCanvas = Color(0xFFF2F2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceElevated = Color(0xFFE5E5EA)
    val LightHairline = Color(0x14000000)
    val LightLabelPrimary = Color(0xFF000000)
    val LightLabelSecondary = Color(0xFF6C6C70)

    // Default Accent (Amber)
    val AccentAmber = Color(0xFFFF9F0A)
    val AccentAmberLight = Color(0xFFD97706)
    val PortalGold = Color(0xFFFFB340)
    val PortalAmber = Color(0xFFFF6D00)
    val PortalCore = Color(0xFFFFF4D6)

    // Semantic (used sparingly)
    val TrustGreen = Color(0xFF30D158)
    val DangerRed = Color(0xFFFF453A)

    fun paletteFor(theme: AccentTheme): AccentPalette = when (theme) {
        AccentTheme.AMBER -> AccentPalette(
            primaryDark = Color(0xFFFF9F0A),
            primaryLight = Color(0xFFD97706),
            onPrimaryDark = Color(0xFF120B00),
            portalRim = Color(0xFFFF6D00),
            portalSpark = Color(0xFFFFB340),
            portalCore = Color(0xFFFFF4D6)
        )
        AccentTheme.SAPPHIRE -> AccentPalette(
            primaryDark = Color(0xFF0A84FF),
            primaryLight = Color(0xFF007AFF),
            onPrimaryDark = Color.White,
            portalRim = Color(0xFF0A84FF),
            portalSpark = Color(0xFF64D2FF),
            portalCore = Color(0xFFE5F6FF)
        )
        AccentTheme.EMERALD -> AccentPalette(
            primaryDark = Color(0xFF30D158),
            primaryLight = Color(0xFF248A3D),
            onPrimaryDark = Color(0xFF001A08),
            portalRim = Color(0xFF24B450),
            portalSpark = Color(0xFF63E6BE),
            portalCore = Color(0xFFE6FFF2)
        )
        AccentTheme.AMETHYST -> AccentPalette(
            primaryDark = Color(0xFFBF5AF2),
            primaryLight = Color(0xFF9F3ED5),
            onPrimaryDark = Color.White,
            portalRim = Color(0xFFA855F7),
            portalSpark = Color(0xFFDA8FFF),
            portalCore = Color(0xFFF6E8FF)
        )
    }
}

val LocalAccentPalette = staticCompositionLocalOf {
    SendifyColors.paletteFor(AccentTheme.AMBER)
}

private val AppleTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.6).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun SendifyTheme(
    darkTheme: Boolean = true,
    accentTheme: AccentTheme = AccentTheme.AMBER,
    content: @Composable () -> Unit
) {
    val palette = SendifyColors.paletteFor(accentTheme)

    val colors = if (darkTheme) {
        darkColorScheme(
            primary = palette.primaryDark,
            onPrimary = palette.onPrimaryDark,
            primaryContainer = palette.primaryDark.copy(alpha = 0.16f),
            onPrimaryContainer = palette.primaryDark,
            secondary = SendifyColors.DarkLabelSecondary,
            onSecondary = Color.White,
            background = SendifyColors.DarkCanvas,
            onBackground = SendifyColors.DarkLabelPrimary,
            surface = SendifyColors.DarkSurface,
            onSurface = SendifyColors.DarkLabelPrimary,
            surfaceVariant = SendifyColors.DarkSurfaceElevated,
            onSurfaceVariant = SendifyColors.DarkLabelSecondary,
            outline = SendifyColors.DarkHairline,
            outlineVariant = SendifyColors.DarkHairline,
            error = SendifyColors.DangerRed
        )
    } else {
        lightColorScheme(
            primary = palette.primaryLight,
            onPrimary = Color.White,
            primaryContainer = palette.primaryLight.copy(alpha = 0.14f),
            onPrimaryContainer = palette.primaryLight,
            secondary = SendifyColors.LightLabelSecondary,
            onSecondary = Color.White,
            background = SendifyColors.LightCanvas,
            onBackground = SendifyColors.LightLabelPrimary,
            surface = SendifyColors.LightSurface,
            onSurface = SendifyColors.LightLabelPrimary,
            surfaceVariant = SendifyColors.LightSurfaceElevated,
            onSurfaceVariant = SendifyColors.LightLabelSecondary,
            outline = SendifyColors.LightHairline,
            outlineVariant = SendifyColors.LightHairline,
            error = SendifyColors.DangerRed
        )
    }

    CompositionLocalProvider(LocalAccentPalette provides palette) {
        MaterialTheme(
            colorScheme = colors,
            typography = AppleTypography,
            content = content
        )
    }
}
