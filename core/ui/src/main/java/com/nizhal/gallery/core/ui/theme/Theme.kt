package com.nizhal.gallery.core.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nizhal.gallery.core.datastore.ColorPreset
import com.nizhal.gallery.core.datastore.ThemeMode

@Immutable
data class NizhalExtendedColors(
    val isDark: Boolean = false,
    val isAmoled: Boolean = false,
    val secondarySurface: Color = MaterialPurple_SurfaceVariant,
    val cardSurface: Color = MaterialPurple_Surface,
    val dividerColor: Color = MaterialPurple_OutlineVariant,
    val reduceAnimations: Boolean = false
)

val LocalNizhalColors = staticCompositionLocalOf { NizhalExtendedColors() }

private val MaterialPurpleLightColorScheme = lightColorScheme(
    primary = MaterialPurple_Primary,
    onPrimary = MaterialPurple_OnPrimary,
    primaryContainer = MaterialPurple_PrimaryContainer,
    onPrimaryContainer = MaterialPurple_OnPrimaryContainer,
    secondary = MaterialPurple_Secondary,
    onSecondary = MaterialPurple_OnSecondary,
    secondaryContainer = MaterialPurple_SecondaryContainer,
    onSecondaryContainer = MaterialPurple_OnSecondaryContainer,
    tertiary = MaterialPurple_Tertiary,
    onTertiary = MaterialPurple_OnTertiary,
    tertiaryContainer = MaterialPurple_TertiaryContainer,
    onTertiaryContainer = MaterialPurple_OnTertiaryContainer,
    error = MaterialPurple_Error,
    onError = MaterialPurple_OnError,
    errorContainer = MaterialPurple_ErrorContainer,
    onErrorContainer = MaterialPurple_OnErrorContainer,
    background = MaterialPurple_Background,
    onBackground = MaterialPurple_OnBackground,
    surface = MaterialPurple_Surface,
    onSurface = MaterialPurple_OnSurface,
    surfaceVariant = MaterialPurple_SurfaceVariant,
    onSurfaceVariant = MaterialPurple_OnSurfaceVariant,
    outline = MaterialPurple_Outline,
    outlineVariant = MaterialPurple_OutlineVariant,
    inverseSurface = MaterialPurple_InverseSurface,
    inverseOnSurface = MaterialPurple_InverseOnSurface,
    inversePrimary = MaterialPurple_InversePrimary,
    surfaceTint = MaterialPurple_SurfaceTint,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF3EDF7),
    surfaceContainerHigh = Color(0xFFECE6F0),
    surfaceContainerHighest = Color(0xFFE6E0E9)
)

private val MaterialPurpleDarkColorScheme = darkColorScheme(
    primary = MaterialPurple_Dark_Primary,
    onPrimary = MaterialPurple_Dark_OnPrimary,
    primaryContainer = MaterialPurple_Dark_PrimaryContainer,
    onPrimaryContainer = MaterialPurple_Dark_OnPrimaryContainer,
    secondary = MaterialPurple_Dark_Secondary,
    onSecondary = MaterialPurple_Dark_OnSecondary,
    secondaryContainer = MaterialPurple_Dark_SecondaryContainer,
    onSecondaryContainer = MaterialPurple_Dark_OnSecondaryContainer,
    tertiary = MaterialPurple_Dark_Tertiary,
    onTertiary = MaterialPurple_Dark_OnTertiary,
    tertiaryContainer = MaterialPurple_Dark_TertiaryContainer,
    onTertiaryContainer = MaterialPurple_Dark_OnTertiaryContainer,
    error = MaterialPurple_Dark_Error,
    onError = MaterialPurple_Dark_OnError,
    errorContainer = MaterialPurple_Dark_ErrorContainer,
    onErrorContainer = MaterialPurple_Dark_OnErrorContainer,
    background = MaterialPurple_Dark_Background,
    onBackground = MaterialPurple_Dark_OnBackground,
    surface = MaterialPurple_Dark_Surface,
    onSurface = MaterialPurple_Dark_OnSurface,
    surfaceVariant = MaterialPurple_Dark_SurfaceVariant,
    onSurfaceVariant = MaterialPurple_Dark_OnSurfaceVariant,
    outline = MaterialPurple_Dark_Outline,
    outlineVariant = MaterialPurple_Dark_OutlineVariant,
    inverseSurface = MaterialPurple_Dark_InverseSurface,
    inverseOnSurface = MaterialPurple_Dark_InverseOnSurface,
    inversePrimary = MaterialPurple_Dark_InversePrimary,
    surfaceTint = MaterialPurple_Dark_SurfaceTint,
    surfaceContainerLowest = Color(0xFF0F0D13),
    surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F26),
    surfaceContainerHigh = Color(0xFF2B2930),
    surfaceContainerHighest = Color(0xFF36343B)
)

private val OceanBlueLightColorScheme = lightColorScheme(
    primary = OceanBlue_Primary,
    onPrimary = OceanBlue_OnPrimary,
    primaryContainer = OceanBlue_PrimaryContainer,
    onPrimaryContainer = OceanBlue_OnPrimaryContainer,
    secondary = OceanBlue_Secondary,
    onSecondary = OceanBlue_OnSecondary,
    secondaryContainer = OceanBlue_SecondaryContainer,
    onSecondaryContainer = OceanBlue_OnSecondaryContainer,
    tertiary = OceanBlue_Tertiary,
    onTertiary = OceanBlue_OnTertiary,
    tertiaryContainer = OceanBlue_TertiaryContainer,
    onTertiaryContainer = OceanBlue_OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = OceanBlue_Background,
    onBackground = OceanBlue_OnBackground,
    surface = OceanBlue_Surface,
    onSurface = OceanBlue_OnSurface,
    surfaceVariant = OceanBlue_SurfaceVariant,
    onSurfaceVariant = OceanBlue_OnSurfaceVariant,
    outline = OceanBlue_Outline,
    outlineVariant = OceanBlue_OutlineVariant
)

private val OceanBlueDarkColorScheme = darkColorScheme(
    primary = OceanBlue_Dark_Primary,
    onPrimary = OceanBlue_Dark_OnPrimary,
    primaryContainer = OceanBlue_Dark_PrimaryContainer,
    onPrimaryContainer = OceanBlue_Dark_OnPrimaryContainer,
    secondary = OceanBlue_Dark_Secondary,
    onSecondary = OceanBlue_Dark_OnSecondary,
    secondaryContainer = OceanBlue_Dark_SecondaryContainer,
    onSecondaryContainer = OceanBlue_Dark_OnSecondaryContainer,
    tertiary = OceanBlue_Dark_Tertiary,
    onTertiary = OceanBlue_Dark_OnTertiary,
    tertiaryContainer = OceanBlue_Dark_TertiaryContainer,
    onTertiaryContainer = OceanBlue_Dark_OnTertiaryContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = OceanBlue_Dark_Background,
    onBackground = OceanBlue_Dark_OnBackground,
    surface = OceanBlue_Dark_Surface,
    onSurface = OceanBlue_Dark_OnSurface,
    surfaceVariant = OceanBlue_Dark_SurfaceVariant,
    onSurfaceVariant = OceanBlue_Dark_OnSurfaceVariant,
    outline = OceanBlue_Dark_Outline,
    outlineVariant = OceanBlue_Dark_OutlineVariant
)

private val EmeraldGreenLightColorScheme = lightColorScheme(
    primary = EmeraldGreen_Primary,
    onPrimary = EmeraldGreen_OnPrimary,
    primaryContainer = EmeraldGreen_PrimaryContainer,
    onPrimaryContainer = EmeraldGreen_OnPrimaryContainer,
    secondary = EmeraldGreen_Secondary,
    onSecondary = EmeraldGreen_OnSecondary,
    secondaryContainer = EmeraldGreen_SecondaryContainer,
    onSecondaryContainer = EmeraldGreen_OnSecondaryContainer,
    tertiary = EmeraldGreen_Tertiary,
    onTertiary = EmeraldGreen_OnTertiary,
    tertiaryContainer = EmeraldGreen_TertiaryContainer,
    onTertiaryContainer = EmeraldGreen_OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = EmeraldGreen_Background,
    onBackground = EmeraldGreen_OnBackground,
    surface = EmeraldGreen_Surface,
    onSurface = EmeraldGreen_OnSurface,
    surfaceVariant = EmeraldGreen_SurfaceVariant,
    onSurfaceVariant = EmeraldGreen_OnSurfaceVariant,
    outline = EmeraldGreen_Outline,
    outlineVariant = EmeraldGreen_OutlineVariant
)

private val EmeraldGreenDarkColorScheme = darkColorScheme(
    primary = EmeraldGreen_Dark_Primary,
    onPrimary = EmeraldGreen_Dark_OnPrimary,
    primaryContainer = EmeraldGreen_Dark_PrimaryContainer,
    onPrimaryContainer = EmeraldGreen_Dark_OnPrimaryContainer,
    secondary = EmeraldGreen_Dark_Secondary,
    onSecondary = EmeraldGreen_Dark_OnSecondary,
    secondaryContainer = EmeraldGreen_Dark_SecondaryContainer,
    onSecondaryContainer = EmeraldGreen_Dark_OnSecondaryContainer,
    tertiary = EmeraldGreen_Dark_Tertiary,
    onTertiary = EmeraldGreen_Dark_OnTertiary,
    tertiaryContainer = EmeraldGreen_Dark_TertiaryContainer,
    onTertiaryContainer = EmeraldGreen_Dark_OnTertiaryContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = EmeraldGreen_Dark_Background,
    onBackground = EmeraldGreen_Dark_OnBackground,
    surface = EmeraldGreen_Dark_Surface,
    onSurface = EmeraldGreen_Dark_OnSurface,
    surfaceVariant = EmeraldGreen_Dark_SurfaceVariant,
    onSurfaceVariant = EmeraldGreen_Dark_OnSurfaceVariant,
    outline = EmeraldGreen_Dark_Outline,
    outlineVariant = EmeraldGreen_Dark_OutlineVariant
)

private val SunsetOrangeLightColorScheme = lightColorScheme(
    primary = SunsetOrange_Primary,
    onPrimary = SunsetOrange_OnPrimary,
    primaryContainer = SunsetOrange_PrimaryContainer,
    onPrimaryContainer = SunsetOrange_OnPrimaryContainer,
    secondary = SunsetOrange_Secondary,
    onSecondary = SunsetOrange_OnSecondary,
    secondaryContainer = SunsetOrange_SecondaryContainer,
    onSecondaryContainer = SunsetOrange_OnSecondaryContainer,
    tertiary = SunsetOrange_Tertiary,
    onTertiary = SunsetOrange_OnTertiary,
    tertiaryContainer = SunsetOrange_TertiaryContainer,
    onTertiaryContainer = SunsetOrange_OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = SunsetOrange_Background,
    onBackground = SunsetOrange_OnBackground,
    surface = SunsetOrange_Surface,
    onSurface = SunsetOrange_OnSurface,
    surfaceVariant = SunsetOrange_SurfaceVariant,
    onSurfaceVariant = SunsetOrange_OnSurfaceVariant,
    outline = SunsetOrange_Outline,
    outlineVariant = SunsetOrange_OutlineVariant
)

private val SunsetOrangeDarkColorScheme = darkColorScheme(
    primary = SunsetOrange_Dark_Primary,
    onPrimary = SunsetOrange_Dark_OnPrimary,
    primaryContainer = SunsetOrange_Dark_PrimaryContainer,
    onPrimaryContainer = SunsetOrange_Dark_OnPrimaryContainer,
    secondary = SunsetOrange_Dark_Secondary,
    onSecondary = SunsetOrange_Dark_OnSecondary,
    secondaryContainer = SunsetOrange_Dark_SecondaryContainer,
    onSecondaryContainer = SunsetOrange_Dark_OnSecondaryContainer,
    tertiary = SunsetOrange_Dark_Tertiary,
    onTertiary = SunsetOrange_Dark_OnTertiary,
    tertiaryContainer = SunsetOrange_Dark_TertiaryContainer,
    onTertiaryContainer = SunsetOrange_Dark_OnTertiaryContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = SunsetOrange_Dark_Background,
    onBackground = SunsetOrange_Dark_OnBackground,
    surface = SunsetOrange_Dark_Surface,
    onSurface = SunsetOrange_Dark_OnSurface,
    surfaceVariant = SunsetOrange_Dark_SurfaceVariant,
    onSurfaceVariant = SunsetOrange_Dark_OnSurfaceVariant,
    outline = SunsetOrange_Dark_Outline,
    outlineVariant = SunsetOrange_Dark_OutlineVariant
)

private val RosePinkLightColorScheme = lightColorScheme(
    primary = RosePink_Primary,
    onPrimary = RosePink_OnPrimary,
    primaryContainer = RosePink_PrimaryContainer,
    onPrimaryContainer = RosePink_OnPrimaryContainer,
    secondary = RosePink_Secondary,
    onSecondary = RosePink_OnSecondary,
    secondaryContainer = RosePink_SecondaryContainer,
    onSecondaryContainer = RosePink_OnSecondaryContainer,
    tertiary = RosePink_Tertiary,
    onTertiary = RosePink_OnTertiary,
    tertiaryContainer = RosePink_TertiaryContainer,
    onTertiaryContainer = RosePink_OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = RosePink_Background,
    onBackground = RosePink_OnBackground,
    surface = RosePink_Surface,
    onSurface = RosePink_OnSurface,
    surfaceVariant = RosePink_SurfaceVariant,
    onSurfaceVariant = RosePink_OnSurfaceVariant,
    outline = RosePink_Outline,
    outlineVariant = RosePink_OutlineVariant
)

private val RosePinkDarkColorScheme = darkColorScheme(
    primary = RosePink_Dark_Primary,
    onPrimary = RosePink_Dark_OnPrimary,
    primaryContainer = RosePink_Dark_PrimaryContainer,
    onPrimaryContainer = RosePink_Dark_OnPrimaryContainer,
    secondary = RosePink_Dark_Secondary,
    onSecondary = RosePink_Dark_OnSecondary,
    secondaryContainer = RosePink_Dark_SecondaryContainer,
    onSecondaryContainer = RosePink_Dark_OnSecondaryContainer,
    tertiary = RosePink_Dark_Tertiary,
    onTertiary = RosePink_Dark_OnTertiary,
    tertiaryContainer = RosePink_Dark_TertiaryContainer,
    onTertiaryContainer = RosePink_Dark_OnTertiaryContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = RosePink_Dark_Background,
    onBackground = RosePink_Dark_OnBackground,
    surface = RosePink_Dark_Surface,
    onSurface = RosePink_Dark_OnSurface,
    surfaceVariant = RosePink_Dark_SurfaceVariant,
    onSurfaceVariant = RosePink_Dark_OnSurfaceVariant,
    outline = RosePink_Dark_Outline,
    outlineVariant = RosePink_Dark_OutlineVariant
)

private val MonochromeLightColorScheme = lightColorScheme(
    primary = Monochrome_Primary,
    onPrimary = Monochrome_OnPrimary,
    primaryContainer = Monochrome_PrimaryContainer,
    onPrimaryContainer = Monochrome_OnPrimaryContainer,
    secondary = Monochrome_Secondary,
    onSecondary = Monochrome_OnSecondary,
    secondaryContainer = Monochrome_SecondaryContainer,
    onSecondaryContainer = Monochrome_OnSecondaryContainer,
    tertiary = Monochrome_Tertiary,
    onTertiary = Monochrome_OnTertiary,
    tertiaryContainer = Monochrome_TertiaryContainer,
    onTertiaryContainer = Monochrome_OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Monochrome_Background,
    onBackground = Monochrome_OnBackground,
    surface = Monochrome_Surface,
    onSurface = Monochrome_OnSurface,
    surfaceVariant = Monochrome_SurfaceVariant,
    onSurfaceVariant = Monochrome_OnSurfaceVariant,
    outline = Monochrome_Outline,
    outlineVariant = Monochrome_OutlineVariant
)

private val MonochromeDarkColorScheme = darkColorScheme(
    primary = Monochrome_Dark_Primary,
    onPrimary = Monochrome_Dark_OnPrimary,
    primaryContainer = Monochrome_Dark_PrimaryContainer,
    onPrimaryContainer = Monochrome_Dark_OnPrimaryContainer,
    secondary = Monochrome_Dark_Secondary,
    onSecondary = Monochrome_Dark_OnSecondary,
    secondaryContainer = Monochrome_Dark_SecondaryContainer,
    onSecondaryContainer = Monochrome_Dark_OnSecondaryContainer,
    tertiary = Monochrome_Dark_Tertiary,
    onTertiary = Monochrome_Dark_OnTertiary,
    tertiaryContainer = Monochrome_Dark_TertiaryContainer,
    onTertiaryContainer = Monochrome_Dark_OnTertiaryContainer,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Monochrome_Dark_Background,
    onBackground = Monochrome_Dark_OnBackground,
    surface = Monochrome_Dark_Surface,
    onSurface = Monochrome_Dark_OnSurface,
    surfaceVariant = Monochrome_Dark_SurfaceVariant,
    onSurfaceVariant = Monochrome_Dark_OnSurfaceVariant,
    outline = Monochrome_Dark_Outline,
    outlineVariant = Monochrome_Dark_OutlineVariant
)

private val extendedPresetSeeds: Map<ColorPreset, Color> = mapOf(
    ColorPreset.CRIMSON_RED to CrimsonRed_Primary,
    ColorPreset.CORAL_BLOSSOM to CoralBlossom_Primary,
    ColorPreset.AMBER_GOLD to AmberGold_Primary,
    ColorPreset.LIME_MOSS to LimeMoss_Primary,
    ColorPreset.TEAL_CYAN to TealCyan_Primary,
    ColorPreset.SKY_AZURE to SkyAzure_Primary,
    ColorPreset.INDIGO_NIGHT to IndigoNight_Primary,
    ColorPreset.LAVENDER_MIST to LavenderMist_Primary,
    ColorPreset.PLUM_BERRY to PlumBerry_Primary,
    ColorPreset.CHOCOLATE_ESPRESSO to ChocolateEspresso_Primary,
    ColorPreset.SLATE_GRAPHITE to SlateGraphite_Primary
)

fun getColorPresetSeedColor(preset: ColorPreset): Color = when (preset) {
    ColorPreset.MATERIAL_PURPLE, ColorPreset.DYNAMIC -> MaterialPurple_Primary
    ColorPreset.OCEAN_BLUE -> OceanBlue_Primary
    ColorPreset.EMERALD_GREEN -> EmeraldGreen_Primary
    ColorPreset.SUNSET_ORANGE -> SunsetOrange_Primary
    ColorPreset.ROSE_PINK -> RosePink_Primary
    ColorPreset.MONOCHROME -> Monochrome_Primary
    else -> extendedPresetSeeds[preset] ?: MaterialPurple_Primary
}

fun getLightColorScheme(preset: ColorPreset): ColorScheme = when (preset) {
    ColorPreset.MATERIAL_PURPLE, ColorPreset.DYNAMIC -> MaterialPurpleLightColorScheme
    ColorPreset.OCEAN_BLUE -> OceanBlueLightColorScheme
    ColorPreset.EMERALD_GREEN -> EmeraldGreenLightColorScheme
    ColorPreset.SUNSET_ORANGE -> SunsetOrangeLightColorScheme
    ColorPreset.ROSE_PINK -> RosePinkLightColorScheme
    ColorPreset.MONOCHROME -> MonochromeLightColorScheme
    else -> buildCustomLightColorScheme(extendedPresetSeeds[preset] ?: MaterialPurple_Primary)
}

fun getDarkColorScheme(preset: ColorPreset): ColorScheme = when (preset) {
    ColorPreset.MATERIAL_PURPLE, ColorPreset.DYNAMIC -> MaterialPurpleDarkColorScheme
    ColorPreset.OCEAN_BLUE -> OceanBlueDarkColorScheme
    ColorPreset.EMERALD_GREEN -> EmeraldGreenDarkColorScheme
    ColorPreset.SUNSET_ORANGE -> SunsetOrangeDarkColorScheme
    ColorPreset.ROSE_PINK -> RosePinkDarkColorScheme
    ColorPreset.MONOCHROME -> MonochromeDarkColorScheme
    else -> buildCustomDarkColorScheme(extendedPresetSeeds[preset] ?: MaterialPurple_Primary)
}

/**
 * Applies true-black OLED surface hierarchy onto any dark accent [ColorScheme].
 */
fun ColorScheme.toAmoledBlackScheme(): ColorScheme = copy(
    background = AmoledBlack_Background,
    onBackground = AmoledBlack_OnBackground,
    surface = AmoledBlack_Surface,
    onSurface = AmoledBlack_OnSurface,
    surfaceVariant = AmoledBlack_Card,
    onSurfaceVariant = AmoledBlack_OnSurfaceVariant,
    surfaceContainerLowest = AmoledBlack_Background,
    surfaceContainerLow = AmoledBlack_SurfaceLow,
    surfaceContainer = AmoledBlack_SurfaceMedium,
    surfaceContainerHigh = AmoledBlack_Card,
    surfaceContainerHighest = Color(0xFF1A1A1E),
    outline = AmoledBlack_Outline,
    outlineVariant = AmoledBlack_OutlineVariant,
    surfaceTint = Color.Transparent
)

fun buildCustomLightColorScheme(seedColor: Color): ColorScheme {
    val onPrimary = if (seedColor.luminance() > 0.45f) Color(0xFF141218) else Color.White
    val container = lerp(seedColor, Color.White, 0.82f)
    val onContainer = lerp(seedColor, Color.Black, 0.65f)
    return lightColorScheme(
        primary = seedColor,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = lerp(seedColor, Color(0xFF625B71), 0.45f),
        onSecondary = Color.White,
        secondaryContainer = lerp(seedColor, Color.White, 0.88f),
        onSecondaryContainer = onContainer,
        tertiary = lerp(seedColor, Color(0xFF7D5260), 0.5f),
        onTertiary = Color.White,
        error = ErrorLight,
        onError = OnErrorLight,
        errorContainer = ErrorContainerLight,
        onErrorContainer = OnErrorContainerLight,
        background = MaterialPurple_Background,
        onBackground = MaterialPurple_OnBackground,
        surface = MaterialPurple_Surface,
        onSurface = MaterialPurple_OnSurface,
        surfaceVariant = lerp(seedColor, Color(0xFFE7E0EC), 0.85f),
        onSurfaceVariant = MaterialPurple_OnSurfaceVariant,
        outline = MaterialPurple_Outline,
        outlineVariant = MaterialPurple_OutlineVariant,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = lerp(Color(0xFFFAF9FD), seedColor, 0.04f),
        surfaceContainer = lerp(Color(0xFFF5F3FA), seedColor, 0.06f),
        surfaceContainerHigh = lerp(Color(0xFFEFEBF5), seedColor, 0.08f),
        surfaceContainerHighest = lerp(Color(0xFFE9E4F0), seedColor, 0.10f)
    )
}

fun buildCustomDarkColorScheme(seedColor: Color, amoled: Boolean = false): ColorScheme {
    val darkPrimary = lerp(seedColor, Color.White, 0.38f)
    val onPrimary = if (darkPrimary.luminance() > 0.45f) Color(0xFF1C1B1F) else Color.White
    val container = lerp(seedColor, Color.Black, 0.45f)
    val onContainer = lerp(seedColor, Color.White, 0.85f)
    val base = darkColorScheme(
        primary = darkPrimary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = lerp(darkPrimary, Color(0xFFCCC2DC), 0.45f),
        onSecondary = Color(0xFF211F26),
        secondaryContainer = lerp(container, Color(0xFF332D41), 0.5f),
        onSecondaryContainer = onContainer,
        tertiary = lerp(darkPrimary, Color(0xFFEFB8C8), 0.5f),
        onTertiary = Color(0xFF281920),
        error = ErrorDark,
        onError = OnErrorDark,
        errorContainer = ErrorContainerDark,
        onErrorContainer = OnErrorContainerDark,
        background = MaterialPurple_Dark_Background,
        onBackground = MaterialPurple_Dark_OnBackground,
        surface = MaterialPurple_Dark_Surface,
        onSurface = MaterialPurple_Dark_OnSurface,
        surfaceVariant = MaterialPurple_Dark_SurfaceVariant,
        onSurfaceVariant = MaterialPurple_Dark_OnSurfaceVariant,
        outline = MaterialPurple_Dark_Outline,
        outlineVariant = MaterialPurple_Dark_OutlineVariant,
        surfaceContainerLowest = lerp(Color(0xFF0F0D13), seedColor, 0.04f),
        surfaceContainerLow = lerp(Color(0xFF1B1920), seedColor, 0.06f),
        surfaceContainer = lerp(Color(0xFF211F26), seedColor, 0.08f),
        surfaceContainerHigh = lerp(Color(0xFF2B2931), seedColor, 0.10f),
        surfaceContainerHighest = lerp(Color(0xFF36343C), seedColor, 0.12f)
    )
    return if (amoled) base.toAmoledBlackScheme() else base
}

@Composable
fun NizhalTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    colorPreset: ColorPreset = ColorPreset.MATERIAL_PURPLE,
    customAccentColor: Color = MaterialPurple_Primary,
    customDarkSurface: Boolean = false,
    customAmoledSurface: Boolean = false,
    useDynamicColor: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()

    val isAmoled = themeMode == ThemeMode.AMOLED ||
        (themeMode == ThemeMode.CUSTOM && customAmoledSurface)

    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.AMOLED -> true
        ThemeMode.CUSTOM -> customDarkSurface || customAmoledSurface
    }

    val effectiveDynamic = (useDynamicColor || colorPreset == ColorPreset.DYNAMIC) &&
        themeMode != ThemeMode.CUSTOM &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val colorScheme: ColorScheme = when {
        effectiveDynamic -> {
            val dynamic = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (isAmoled) dynamic.toAmoledBlackScheme() else dynamic
        }
        themeMode == ThemeMode.CUSTOM -> {
            if (isDark) {
                buildCustomDarkColorScheme(customAccentColor, amoled = isAmoled)
            } else {
                buildCustomLightColorScheme(customAccentColor)
            }
        }
        isAmoled -> getDarkColorScheme(colorPreset).toAmoledBlackScheme()
        isDark -> getDarkColorScheme(colorPreset)
        else -> getLightColorScheme(colorPreset)
    }

    val extendedColors = NizhalExtendedColors(
        isDark = isDark,
        isAmoled = isAmoled,
        secondarySurface = if (isAmoled) AmoledBlack_SurfaceLow else colorScheme.surfaceContainerLow,
        cardSurface = if (isAmoled) AmoledBlack_Card else colorScheme.surfaceContainerHigh,
        dividerColor = if (isAmoled) AmoledBlack_OutlineVariant else colorScheme.outlineVariant,
        reduceAnimations = reduceAnimations
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        val activity = view.context as? Activity
        if (activity != null) {
            SideEffect {
                val insetsController = WindowCompat.getInsetsController(activity.window, view)
                insetsController.isAppearanceLightStatusBars = !isDark
                insetsController.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(LocalNizhalColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NizhalTypography,
            shapes = NizhalShapes,
            content = content
        )
    }
}
