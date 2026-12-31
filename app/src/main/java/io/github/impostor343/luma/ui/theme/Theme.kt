package io.github.impostor343.luma.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.model.AccentPreset
import io.github.impostor343.luma.data.model.ColorMixPreset
import io.github.impostor343.luma.data.model.FontScalePreset
import io.github.impostor343.luma.data.model.FontStylePreset
import io.github.impostor343.luma.data.model.ThemeMode
import io.github.impostor343.luma.ui.components.LocalReducedMotion
import io.github.impostor343.luma.ui.components.rememberSystemReducedMotion

data class LumaExtendedColors(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val cardBg: Color,
    val cardSoftBg: Color,
    val cardBorder: Color,
    val divider: Color,
    val heroSageBg: Color,
    val sleepCardBg: Color,
    val quoteCardBg: Color,
    val stoneButtonBg: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val starGold: Color,
    val dustyBlue: Color,
    val mutedOrange: Color,
    val subtleLavender: Color,
    val teal: Color = LumaPrecisionTeal,
    val coral: Color = LumaPrecisionCoral,
    val softPink: Color = LumaSoftPink,
    val neutralGrey: Color = LumaNeutralGrey
)

val LocalLumaColors = staticCompositionLocalOf {
    LumaExtendedColors(
        isDark = false,
        bgTop = LumaPorcelainCanvas,
        bgMid = LumaPorcelainCanvas,
        bgBottom = LumaPorcelainCanvas,
        cardBg = LumaPorcelainCard,
        cardSoftBg = LumaPorcelainSurfaceVariant,
        cardBorder = LumaPorcelainOutline,
        divider = LumaPorcelainOutline.copy(alpha = 0.70f),
        heroSageBg = LumaPorcelainCard,
        sleepCardBg = LumaPorcelainCard,
        quoteCardBg = LumaPorcelainCard,
        stoneButtonBg = LumaPorcelainSurfaceVariant,
        success = LumaEmerald,
        warning = LumaWarmOrange,
        danger = LumaDangerRed,
        starGold = LumaPrecisionAmber,
        dustyBlue = LumaRoyalBlue,
        mutedOrange = LumaWarmOrange,
        subtleLavender = LumaViolet
    )
}

val LumaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private fun luminanceOf(c: Color): Float =
    0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

/** High-contrast architectural ink chosen from surface luminance. */
fun inkOn(surface: Color): Color =
    if (luminanceOf(surface) > 0.48f) LumaPorcelainInk else LumaObsidianInk

private fun ensureDarkLegible(color: Color, isDark: Boolean): Color {
    if (!isDark) return color
    val lum = luminanceOf(color)
    return if (lum < 0.26f) lerp(color, Color(0xFFE2E8F0), 0.46f) else color
}

private fun ensureLightLegible(color: Color, isDark: Boolean): Color {
    if (isDark) return color
    val lum = luminanceOf(color)
    return if (lum > 0.60f) lerp(color, Color(0xFF101216), 0.36f) else color
}

@Composable
fun LumaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.EUCALYPTUS,
    fontScalePreset: FontScalePreset = FontScalePreset.MEDIUM,
    fontScaleMultiplier: Float = fontScalePreset.scale,
    autoFontScaling: Boolean = true,
    fontStylePreset: FontStylePreset = FontStylePreset.LUMA,
    colorMixPreset: ColorMixPreset = ColorMixPreset.NONE,
    reducedMotionOverride: Boolean = false,
    birthdayThemeActive: Boolean = false,
    birthdayThemeSubtle: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val (defaultPrimary, defaultSecondary, defaultTertiary) = refinedAccentTriple(accentPreset, isDark)
    val mix = colorMixPreset.colors.map { parseHexColor(it) }
    val hasMix = mix.isNotEmpty()

    val rawPrimary = mix.getOrNull(0) ?: defaultPrimary
    val rawSecondary = mix.getOrNull(1) ?: (if (mix.size == 1) rawPrimary else defaultSecondary)
    val rawTertiary = mix.getOrNull(2) ?: defaultTertiary

    val basePrimary = if (hasMix) ensureLightLegible(ensureDarkLegible(rawPrimary, isDark), isDark) else defaultPrimary
    val baseSecondary = if (hasMix) ensureLightLegible(ensureDarkLegible(rawSecondary, isDark), isDark) else defaultSecondary
    val baseTertiary = if (hasMix) ensureLightLegible(ensureDarkLegible(rawTertiary, isDark), isDark) else defaultTertiary

    val bdayPrimary = if (isDark) BirthdayDarkPrimary else BirthdayLightPrimary
    val bdaySecondary = if (isDark) BirthdayDarkSecondary else BirthdayLightSecondary
    val bdayTertiary = if (isDark) BirthdayDarkTertiary else BirthdayLightTertiary

    val primary = when {
        birthdayThemeActive && !birthdayThemeSubtle -> bdayPrimary
        birthdayThemeActive && birthdayThemeSubtle -> lerp(basePrimary, bdayPrimary, 0.55f)
        else -> basePrimary
    }
    val secondary = when {
        birthdayThemeActive && !birthdayThemeSubtle -> bdaySecondary
        birthdayThemeActive && birthdayThemeSubtle -> lerp(baseSecondary, bdaySecondary, 0.45f)
        else -> baseSecondary
    }
    val tertiary = when {
        birthdayThemeActive && !birthdayThemeSubtle -> bdayTertiary
        birthdayThemeActive && birthdayThemeSubtle -> lerp(baseTertiary, bdayTertiary, 0.40f)
        else -> baseTertiary
    }

    val useFullBirthdaySurfaces = birthdayThemeActive && !birthdayThemeSubtle
    val canvas = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkCanvas else BirthdayLightCanvas
        isDark -> LumaObsidianCanvas
        else -> LumaPorcelainCanvas
    }
    val card = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkCard else BirthdayLightCard
        isDark -> LumaObsidianCard
        else -> LumaPorcelainCard
    }
    val surfaceVariant = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkSurfaceVariant else BirthdayLightSurfaceVariant
        isDark -> LumaObsidianSurfaceVariant
        else -> LumaPorcelainSurfaceVariant
    }
    val outline = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkOutline else BirthdayLightOutline
        birthdayThemeActive && birthdayThemeSubtle -> lerp(if (isDark) LumaObsidianOutline else LumaPorcelainOutline, bdayPrimary, 0.25f)
        isDark -> LumaObsidianOutline
        else -> LumaPorcelainOutline
    }
    val outlineVariant = outline.copy(alpha = if (isDark) 0.65f else 0.70f)
    val ink = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkInk else BirthdayLightInk
        isDark -> LumaObsidianInk
        else -> LumaPorcelainInk
    }
    val muted = when {
        useFullBirthdaySurfaces -> if (isDark) BirthdayDarkMuted else BirthdayLightMuted
        isDark -> LumaObsidianMuted
        else -> LumaPorcelainMuted
    }

    val primaryContainer = primary.copy(alpha = if (isDark) 0.18f else 0.11f)
    val secondaryContainer = secondary.copy(alpha = if (isDark) 0.18f else 0.11f)
    val tertiaryContainer = tertiary.copy(alpha = if (isDark) 0.18f else 0.11f)

    val errorColor = if (isDark) LumaObsidianError else LumaPorcelainError
    val onErrorColor = if (isDark) LumaObsidianOnError else Color.White

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = primary,
            onPrimary = canvas,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = canvas,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = secondary,
            tertiary = tertiary,
            onTertiary = canvas,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = tertiary,
            background = canvas,
            onBackground = ink,
            surface = card,
            onSurface = ink,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = muted,
            surfaceContainerLowest = if (useFullBirthdaySurfaces) BirthdayDarkCanvas else LumaObsidianContainerLowest,
            surfaceContainerLow = if (useFullBirthdaySurfaces) lerp(BirthdayDarkCanvas, BirthdayDarkCard, 0.4f) else LumaObsidianContainerLow,
            surfaceContainer = if (useFullBirthdaySurfaces) BirthdayDarkCard else LumaObsidianContainerDefault,
            surfaceContainerHigh = if (useFullBirthdaySurfaces) BirthdayDarkSurfaceVariant else LumaObsidianContainerHigh,
            surfaceContainerHighest = if (useFullBirthdaySurfaces) lerp(BirthdayDarkSurfaceVariant, BirthdayDarkOutline, 0.5f) else LumaObsidianContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            error = errorColor,
            onError = onErrorColor
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = secondary,
            tertiary = tertiary,
            onTertiary = Color.White,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = tertiary,
            background = canvas,
            onBackground = ink,
            surface = card,
            onSurface = ink,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = muted,
            surfaceContainerLowest = if (useFullBirthdaySurfaces) BirthdayLightCard else LumaPorcelainContainerLowest,
            surfaceContainerLow = if (useFullBirthdaySurfaces) lerp(BirthdayLightCard, BirthdayLightCanvas, 0.5f) else LumaPorcelainContainerLow,
            surfaceContainer = if (useFullBirthdaySurfaces) BirthdayLightCanvas else LumaPorcelainContainerDefault,
            surfaceContainerHigh = if (useFullBirthdaySurfaces) BirthdayLightSurfaceVariant else LumaPorcelainContainerHigh,
            surfaceContainerHighest = if (useFullBirthdaySurfaces) lerp(BirthdayLightSurfaceVariant, BirthdayLightOutline, 0.4f) else LumaPorcelainContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            error = errorColor,
            onError = onErrorColor
        )
    }

    val extended = LumaExtendedColors(
        isDark = isDark,
        bgTop = canvas,
        bgMid = canvas,
        bgBottom = canvas,
        cardBg = card,
        cardSoftBg = if (useFullBirthdaySurfaces) surfaceVariant else if (isDark) LumaObsidianContainerLow else LumaPorcelainContainerLow,
        cardBorder = outline.copy(alpha = 0.85f),
        divider = outline.copy(alpha = 0.55f),
        heroSageBg = card,
        sleepCardBg = card,
        quoteCardBg = card,
        stoneButtonBg = surfaceVariant,
        success = LumaEmerald,
        warning = LumaWarmOrange,
        danger = errorColor,
        starGold = if (birthdayThemeActive) bdayPrimary else LumaPrecisionAmber,
        dustyBlue = if (isDark) Color(0xFF60A5FA) else LumaRoyalBlue,
        mutedOrange = if (isDark) Color(0xFFFB923C) else LumaWarmOrange,
        subtleLavender = if (birthdayThemeActive) bdayTertiary else if (isDark) LumaLavender else LumaViolet,
        teal = if (isDark) Color(0xFF2DD4BF) else LumaPrecisionTeal,
        coral = if (birthdayThemeActive) bdaySecondary else if (isDark) Color(0xFFFB7185) else LumaPrecisionCoral,
        softPink = if (isDark) Color(0xFFF472B6) else LumaSoftPink,
        neutralGrey = LumaNeutralGrey
    )

    val systemReducedMotion = rememberSystemReducedMotion()
    val baseDensity = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val screenAutoFactor = if (autoFontScaling) {
        when {
            screenWidthDp < 340 -> 0.90f
            screenWidthDp < 375 -> 0.95f
            screenWidthDp >= 600 -> 1.04f
            else -> 1.00f
        }
    } else 1.0f
    // Normalize LocalDensity.fontScale to 1.0f so typography's effectiveScale is the single source of truth
    // (prevents compounding system fontScale * preset * screenAutoFactor up to 2.3x and crushing narrow rows!).
    val safeSystemScale = if (autoFontScaling) baseDensity.fontScale.coerceIn(0.85f, 1.25f) else 1.0f
    val appliedDensity = Density(density = baseDensity.density, fontScale = 1.0f)
    val effectiveScale = (fontScaleMultiplier.coerceIn(0.80f, 1.25f) * safeSystemScale * screenAutoFactor)
        .coerceIn(0.80f, 1.32f)

    CompositionLocalProvider(
        LocalDensity provides appliedDensity,
        LocalLumaColors provides extended,
        LocalReducedMotion provides (systemReducedMotion || reducedMotionOverride),
        LocalContentColor provides ink
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = lumaTypography(effectiveScale, fontStylePreset),
            shapes = LumaShapes,
            content = content
        )
    }
}
