package uk.nathanwhite.betasapiens.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class BetaLayoutTokens(
    val pagePadding: Int = 16,
    val itemSpacing: Int = 12,
    val cardPadding: Int = 16,
    val cardStyle: CardStyle = CardStyle.FILLED,
    val animationsEnabled: Boolean = true,
)

val LocalBetaLayout = staticCompositionLocalOf { BetaLayoutTokens() }

// Palette values are 32-bit ARGB stored in a Long. Color(ULong) expects Compose's
// internal packed 64-bit format and corrupts the color-space bits; use the ARGB overload.
internal fun Long.color() = Color(this)

private fun PaletteScheme.toColorScheme(dark: Boolean): ColorScheme {
    val common: ColorScheme = if (dark) darkColorScheme() else lightColorScheme()
    return common.copy(
        primary = primary.color(), onPrimary = onPrimary.color(),
        primaryContainer = primaryContainer.color(), onPrimaryContainer = onPrimaryContainer.color(),
        inversePrimary = inversePrimary.color(), secondary = secondary.color(), onSecondary = onSecondary.color(),
        secondaryContainer = secondaryContainer.color(), onSecondaryContainer = onSecondaryContainer.color(),
        tertiary = tertiary.color(), onTertiary = onTertiary.color(), tertiaryContainer = tertiaryContainer.color(),
        onTertiaryContainer = onTertiaryContainer.color(), error = error.color(), onError = onError.color(),
        errorContainer = errorContainer.color(), onErrorContainer = onErrorContainer.color(),
        background = background.color(), onBackground = onBackground.color(), surface = surface.color(),
        onSurface = onSurface.color(), surfaceVariant = surfaceVariant.color(), onSurfaceVariant = onSurfaceVariant.color(),
        outline = outline.color(), outlineVariant = outlineVariant.color(), surfaceContainerLowest = surfaceContainerLowest.color(),
        surfaceContainerLow = surfaceContainerLow.color(), surfaceContainer = surfaceContainer.color(),
        surfaceContainerHigh = surfaceContainerHigh.color(), surfaceContainerHighest = surfaceContainerHighest.color(),
        inverseSurface = inverseSurface.color(), inverseOnSurface = inverseOnSurface.color(),
    )
}

private fun ColorScheme.withAccent(hex: String, dark: Boolean): ColorScheme {
    val parsed = BetaColorUtil.parseHex(hex) ?: return this
    val tones = BetaAccent.tones(parsed, dark)
    return copy(
        primary = tones.primary.color(), onPrimary = tones.onPrimary.color(),
        primaryContainer = tones.container.color(), onPrimaryContainer = tones.onContainer.color(),
    )
}

private fun scaledTypography(scale: Float): Typography {
    fun TextStyle.scaled() = copy(fontSize = (fontSize.value * scale).sp, lineHeight = (lineHeight.value * scale).sp)
    return BetaTypography.copy(
        displayLarge = BetaTypography.displayLarge.scaled(), displayMedium = BetaTypography.displayMedium.scaled(),
        displaySmall = BetaTypography.displaySmall.scaled(), headlineLarge = BetaTypography.headlineLarge.scaled(),
        headlineMedium = BetaTypography.headlineMedium.scaled(), headlineSmall = BetaTypography.headlineSmall.scaled(),
        titleLarge = BetaTypography.titleLarge.scaled(), titleMedium = BetaTypography.titleMedium.scaled(),
        titleSmall = BetaTypography.titleSmall.scaled(), bodyLarge = BetaTypography.bodyLarge.scaled(),
        bodyMedium = BetaTypography.bodyMedium.scaled(), bodySmall = BetaTypography.bodySmall.scaled(),
        labelLarge = BetaTypography.labelLarge.scaled(), labelMedium = BetaTypography.labelMedium.scaled(),
        labelSmall = BetaTypography.labelSmall.scaled(),
    )
}

@Composable
fun BetaSapiensTheme(
    appearance: AppearanceSettings = AppearanceSettings(),
    content: @Composable () -> Unit,
) {
    val dark = when (appearance.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    var colors = when {
        appearance.advancedColorsEnabled ->
            BetaPalettes.scheme(appearance.palette, dark).withCustom(appearance.customColors).toColorScheme(dark)
        appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> BetaPalettes.scheme(appearance.palette, dark).toColorScheme(dark)
    }
    if (appearance.useCustomAccent && !appearance.dynamicColor && !appearance.advancedColorsEnabled) {
        colors = colors.withAccent(appearance.customAccent, dark)
    }
    val corners = appearance.cornerStyle
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(corners.smallDp.dp),
        small = RoundedCornerShape(corners.smallDp.dp),
        medium = RoundedCornerShape(corners.mediumDp.dp),
        large = RoundedCornerShape(corners.largeDp.dp),
        extraLarge = RoundedCornerShape((corners.largeDp + 4).dp),
    )
    val density = appearance.density
    androidx.compose.runtime.CompositionLocalProvider(
        LocalBetaLayout provides BetaLayoutTokens(
            pagePadding = density.pagePaddingDp,
            itemSpacing = density.itemSpacingDp,
            cardPadding = density.cardPaddingDp,
            cardStyle = appearance.cardStyle,
            animationsEnabled = appearance.animationsEnabled,
        ),
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = scaledTypography(appearance.textScale.factor),
            shapes = shapes,
            content = content,
        )
    }
}
