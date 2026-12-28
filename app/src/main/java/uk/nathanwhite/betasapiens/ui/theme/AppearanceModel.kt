package uk.nathanwhite.betasapiens.ui.theme

import kotlin.math.pow
import kotlin.math.roundToInt

/** Pure appearance model: no Android dependency so every rule is unit-testable on the JVM. */

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "Système"), LIGHT("light", "Clair"), DARK("dark", "Sombre");

    companion object { fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM }
}

enum class BetaPalette(val key: String, val label: String) {
    INDIGO("indigo", "Indigo"), EMERALD("emerald", "Émeraude"), CORAL("coral", "Corail"),
    LAVENDER("lavender", "Lavande"), OCEAN("ocean", "Océan"), MONO("mono", "Monochrome"),
    SUNSET("sunset", "Coucher de soleil"), FOREST("forest", "Forêt"), MIDNIGHT("midnight", "Minuit"),
    ROSE("rose", "Rose"), AMBER("amber", "Ambre"), MINT("mint", "Menthe");

    companion object { fun fromKey(key: String?): BetaPalette = entries.firstOrNull { it.key == key } ?: INDIGO }
}

enum class CornerStyle(val key: String, val label: String, val smallDp: Int, val mediumDp: Int, val largeDp: Int) {
    COMPACT("compact", "Compact", 6, 10, 16),
    STANDARD("standard", "Standard", 10, 16, 24),
    ROUNDED("rounded", "Arrondi", 16, 24, 32);

    companion object { fun fromKey(key: String?): CornerStyle = entries.firstOrNull { it.key == key } ?: STANDARD }
}

enum class Density(val key: String, val label: String, val pagePaddingDp: Int, val itemSpacingDp: Int, val cardPaddingDp: Int) {
    COMPACT("compact", "Compact", 12, 8, 12),
    COMFORTABLE("comfortable", "Confortable", 16, 12, 16);

    companion object { fun fromKey(key: String?): Density = entries.firstOrNull { it.key == key } ?: COMFORTABLE }
}

enum class TextScale(val key: String, val label: String, val factor: Float) {
    SMALL("small", "Petit", 0.9f),
    NORMAL("normal", "Normal", 1f),
    LARGE("large", "Grand", 1.15f);

    companion object { fun fromKey(key: String?): TextScale = entries.firstOrNull { it.key == key } ?: NORMAL }
}

enum class CardStyle(val key: String, val label: String) {
    FILLED("filled", "Remplies"), OUTLINED("outlined", "Contour"), ELEVATED("elevated", "Élevées");

    companion object { fun fromKey(key: String?): CardStyle = entries.firstOrNull { it.key == key } ?: FILLED }
}

data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val palette: BetaPalette = BetaPalette.INDIGO,
    val dynamicColor: Boolean = false,
    val useCustomAccent: Boolean = false,
    val customAccent: String = DEFAULT_ACCENT,
    val cornerStyle: CornerStyle = CornerStyle.STANDARD,
    val density: Density = Density.COMFORTABLE,
    val textScale: TextScale = TextScale.NORMAL,
    val cardStyle: CardStyle = CardStyle.FILLED,
    val showNavigationLabels: Boolean = true,
    val animationsEnabled: Boolean = true,
    val advancedColorsEnabled: Boolean = false,
    val customColors: CustomThemeColors = CustomThemeColors(),
) {
    companion object {
        const val DEFAULT_ACCENT = "#3157D5"

        fun fromKeys(
            themeMode: String?, palette: String?, dynamicColor: Boolean, useCustomAccent: Boolean,
            customAccent: String?, cornerStyle: String?, density: String?, textScale: String?,
            cardStyle: String?, showNavigationLabels: Boolean, animationsEnabled: Boolean,
            advancedColorsEnabled: Boolean = false,
            customPrimary: String? = null, customSecondary: String? = null, customTertiary: String? = null,
            customBackground: String? = null, customSurface: String? = null, customOutline: String? = null,
            customText: String? = null,
        ): AppearanceSettings = AppearanceSettings(
            themeMode = ThemeMode.fromKey(themeMode),
            palette = BetaPalette.fromKey(palette),
            dynamicColor = dynamicColor,
            useCustomAccent = useCustomAccent,
            customAccent = customAccent?.takeIf { BetaColorUtil.parseHex(it) != null } ?: DEFAULT_ACCENT,
            cornerStyle = CornerStyle.fromKey(cornerStyle),
            density = Density.fromKey(density),
            textScale = TextScale.fromKey(textScale),
            cardStyle = CardStyle.fromKey(cardStyle),
            showNavigationLabels = showNavigationLabels,
            animationsEnabled = animationsEnabled,
            advancedColorsEnabled = advancedColorsEnabled,
            customColors = CustomThemeColors(
                primary = customPrimary ?: CustomThemeColors.DEFAULT_PRIMARY,
                secondary = customSecondary ?: CustomThemeColors.DEFAULT_SECONDARY,
                tertiary = customTertiary ?: CustomThemeColors.DEFAULT_TERTIARY,
                background = customBackground ?: CustomThemeColors.DEFAULT_BACKGROUND,
                surface = customSurface ?: CustomThemeColors.DEFAULT_SURFACE,
                outline = customOutline ?: CustomThemeColors.DEFAULT_OUTLINE,
                text = customText ?: CustomThemeColors.DEFAULT_TEXT,
            ).sanitized(),
        )
    }
}

data class CustomThemeColors(
    val primary: String = DEFAULT_PRIMARY,
    val secondary: String = DEFAULT_SECONDARY,
    val tertiary: String = DEFAULT_TERTIARY,
    val background: String = DEFAULT_BACKGROUND,
    val surface: String = DEFAULT_SURFACE,
    val outline: String = DEFAULT_OUTLINE,
    val text: String = DEFAULT_TEXT,
) {
    fun sanitized(): CustomThemeColors {
        fun valid(value: String, fallback: String) = value.uppercase().takeIf { BetaColorUtil.parseHex(it) != null } ?: fallback
        return CustomThemeColors(
            primary = valid(primary, DEFAULT_PRIMARY),
            secondary = valid(secondary, DEFAULT_SECONDARY),
            tertiary = valid(tertiary, DEFAULT_TERTIARY),
            background = valid(background, DEFAULT_BACKGROUND),
            surface = valid(surface, DEFAULT_SURFACE),
            outline = valid(outline, DEFAULT_OUTLINE),
            text = valid(text, DEFAULT_TEXT),
        )
    }

    companion object {
        const val DEFAULT_PRIMARY = "#3157D5"
        const val DEFAULT_SECONDARY = "#267066"
        const val DEFAULT_TERTIARY = "#8B4A24"
        const val DEFAULT_BACKGROUND = "#F8F9FF"
        const val DEFAULT_SURFACE = "#FFFFFF"
        const val DEFAULT_OUTLINE = "#74777F"
        const val DEFAULT_TEXT = "#191C20"
    }
}

object BetaColorUtil {
    const val WHITE = 0xFFFFFFFF
    const val BLACK = 0xFF000000

    fun parseHex(value: String?): Long? {
        if (value == null || !value.matches(Regex("^#[0-9A-Fa-f]{6}$"))) return null
        return 0xFF000000 or value.substring(1).toLong(16)
    }

    fun toHex(argb: Long): String = "#%06X".format(argb and 0xFFFFFF)

    fun relativeLuminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF).toDouble() / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun contrastRatio(a: Long, b: Long): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val lighter = maxOf(la, lb)
        val darker = minOf(la, lb)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** White or black, whichever contrasts more; the winner is always >= sqrt(21) ≈ 4.58. */
    fun bestOn(argb: Long): Long = if (contrastRatio(argb, WHITE) >= contrastRatio(argb, BLACK)) WHITE else BLACK

    /** Preferred tone if it passes WCAG AA on the background, otherwise the guaranteed fallback. */
    fun textOn(background: Long, preferred: Long): Long =
        if (contrastRatio(background, preferred) >= 4.5) preferred else bestOn(background)

    /** Linear per-channel mix; [towardWeight] is the weight of [toward] in 0..1. */
    fun mix(base: Long, toward: Long, towardWeight: Double): Long {
        fun channel(shift: Int): Long {
            val a = (base shr shift) and 0xFF
            val b = (toward shr shift) and 0xFF
            return ((a * (1 - towardWeight) + b * towardWeight).roundToInt().coerceIn(0, 255)).toLong()
        }
        return 0xFF000000 or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}

/** Complete color roles for one palette in one mode, as ARGB longs. */
data class PaletteScheme(
    val primary: Long, val onPrimary: Long, val primaryContainer: Long, val onPrimaryContainer: Long, val inversePrimary: Long,
    val secondary: Long, val onSecondary: Long, val secondaryContainer: Long, val onSecondaryContainer: Long,
    val tertiary: Long, val onTertiary: Long, val tertiaryContainer: Long, val onTertiaryContainer: Long,
    val error: Long, val onError: Long, val errorContainer: Long, val onErrorContainer: Long,
    val background: Long, val onBackground: Long, val surface: Long, val onSurface: Long,
    val surfaceVariant: Long, val onSurfaceVariant: Long, val outline: Long, val outlineVariant: Long,
    val surfaceContainerLowest: Long, val surfaceContainerLow: Long, val surfaceContainer: Long,
    val surfaceContainerHigh: Long, val surfaceContainerHighest: Long,
    val inverseSurface: Long, val inverseOnSurface: Long,
)

fun PaletteScheme.withCustom(input: CustomThemeColors): PaletteScheme {
    val colors = input.sanitized()
    fun parsed(value: String) = BetaColorUtil.parseHex(value)!!
    val primary = parsed(colors.primary)
    val secondary = parsed(colors.secondary)
    val tertiary = parsed(colors.tertiary)
    val background = parsed(colors.background)
    val surface = parsed(colors.surface)
    val outline = parsed(colors.outline)
    val preferredText = parsed(colors.text)
    val onBackground = BetaColorUtil.textOn(background, preferredText)
    val onSurface = BetaColorUtil.textOn(surface, preferredText)
    fun container(seed: Long) = BetaColorUtil.mix(seed, surface, 0.82)
    fun onContainer(value: Long) = BetaColorUtil.textOn(value, preferredText)
    val primaryContainer = container(primary)
    val secondaryContainer = container(secondary)
    val tertiaryContainer = container(tertiary)
    val surfaceVariant = BetaColorUtil.mix(surface, secondary, 0.10)
    return copy(
        primary = primary, onPrimary = BetaColorUtil.bestOn(primary),
        primaryContainer = primaryContainer, onPrimaryContainer = onContainer(primaryContainer),
        inversePrimary = BetaColorUtil.mix(primary, BetaColorUtil.bestOn(primary), 0.35),
        secondary = secondary, onSecondary = BetaColorUtil.bestOn(secondary),
        secondaryContainer = secondaryContainer, onSecondaryContainer = onContainer(secondaryContainer),
        tertiary = tertiary, onTertiary = BetaColorUtil.bestOn(tertiary),
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = onContainer(tertiaryContainer),
        background = background, onBackground = onBackground,
        surface = surface, onSurface = onSurface,
        surfaceVariant = surfaceVariant, onSurfaceVariant = BetaColorUtil.textOn(surfaceVariant, preferredText),
        outline = outline, outlineVariant = BetaColorUtil.mix(outline, surface, 0.56),
        surfaceContainerLowest = BetaColorUtil.mix(surface, background, 0.15),
        surfaceContainerLow = BetaColorUtil.mix(surface, background, 0.30),
        surfaceContainer = BetaColorUtil.mix(surface, background, 0.45),
        surfaceContainerHigh = BetaColorUtil.mix(surface, background, 0.60),
        surfaceContainerHighest = BetaColorUtil.mix(surface, background, 0.74),
        inverseSurface = onSurface,
        inverseOnSurface = surface,
    )
}

data class AccentTones(val primary: Long, val onPrimary: Long, val container: Long, val onContainer: Long)

object BetaAccent {
    val PRESETS = listOf("#3157D5", "#00897B", "#E4572E", "#8E5AD8", "#0277BD", "#C2185B", "#5D4037", "#455A64")

    fun tones(accent: Long, dark: Boolean): AccentTones {
        val u = BetaColorUtil
        return if (!dark) {
            val container = u.mix(accent, u.WHITE, 0.84)
            AccentTones(
                primary = accent,
                onPrimary = u.bestOn(accent),
                container = container,
                onContainer = u.textOn(container, u.mix(accent, u.BLACK, 0.55)),
            )
        } else {
            val primary = u.mix(accent, u.WHITE, 0.42)
            val container = u.mix(accent, u.BLACK, 0.52)
            AccentTones(
                primary = primary,
                onPrimary = u.bestOn(primary),
                container = container,
                onContainer = u.textOn(container, u.mix(accent, u.WHITE, 0.82)),
            )
        }
    }
}

object BetaPalettes {
    private data class Seeds(val primary: Long, val secondary: Long, val tertiary: Long, val neutral: Long)

    private val seeds = mapOf(
        BetaPalette.INDIGO to Seeds(0xFF3658D4, 0xFF006960, 0xFF9A4522, 0xFF5A5F75),
        BetaPalette.EMERALD to Seeds(0xFF157F4C, 0xFF3A656F, 0xFF6E5C00, 0xFF52605A),
        BetaPalette.CORAL to Seeds(0xFFC0442C, 0xFF8A4F42, 0xFF00696B, 0xFF665C58),
        BetaPalette.LAVENDER to Seeds(0xFF7355C7, 0xFF615B71, 0xFF934A63, 0xFF605E6C),
        BetaPalette.OCEAN to Seeds(0xFF00658E, 0xFF4B626F, 0xFF56507B, 0xFF546067),
        BetaPalette.MONO to Seeds(0xFF44474F, 0xFF595D66, 0xFF33363E, 0xFF5C5F66),
        BetaPalette.SUNSET to Seeds(0xFFB84A24, 0xFF8A5A00, 0xFF8D4161, 0xFF685B55),
        BetaPalette.FOREST to Seeds(0xFF286B3A, 0xFF52634F, 0xFF3D6473, 0xFF586258),
        BetaPalette.MIDNIGHT to Seeds(0xFF4F5FC7, 0xFF615B71, 0xFF75546F, 0xFF5F5E69),
        BetaPalette.ROSE to Seeds(0xFFA83C67, 0xFF75565F, 0xFF815520, 0xFF665A5E),
        BetaPalette.AMBER to Seeds(0xFF8A5B00, 0xFF6B5D3F, 0xFF74546F, 0xFF625E55),
        BetaPalette.MINT to Seeds(0xFF007A68, 0xFF4A635D, 0xFF5D5B7D, 0xFF57615E),
    )

    private const val ERROR_SEED = 0xFFBA1A1A

    fun scheme(palette: BetaPalette, dark: Boolean): PaletteScheme {
        val s = seeds.getValue(palette)
        return if (dark) darkScheme(s) else lightScheme(s)
    }

    private fun lightScheme(s: Seeds): PaletteScheme {
        val u = BetaColorUtil
        fun container(seed: Long) = u.mix(seed, u.WHITE, 0.84)
        fun onContainer(seed: Long) = u.textOn(container(seed), u.mix(seed, u.BLACK, 0.55))
        val surface = u.mix(s.neutral, u.WHITE, 0.965)
        val surfaceVariant = u.mix(s.neutral, u.WHITE, 0.85)
        return PaletteScheme(
            primary = s.primary, onPrimary = u.bestOn(s.primary),
            primaryContainer = container(s.primary), onPrimaryContainer = onContainer(s.primary),
            inversePrimary = u.mix(s.primary, u.WHITE, 0.60),
            secondary = s.secondary, onSecondary = u.bestOn(s.secondary),
            secondaryContainer = container(s.secondary), onSecondaryContainer = onContainer(s.secondary),
            tertiary = s.tertiary, onTertiary = u.bestOn(s.tertiary),
            tertiaryContainer = container(s.tertiary), onTertiaryContainer = onContainer(s.tertiary),
            error = ERROR_SEED, onError = u.bestOn(ERROR_SEED),
            errorContainer = container(ERROR_SEED), onErrorContainer = onContainer(ERROR_SEED),
            background = surface, onBackground = u.mix(s.neutral, u.BLACK, 0.87),
            surface = surface, onSurface = u.mix(s.neutral, u.BLACK, 0.87),
            surfaceVariant = surfaceVariant, onSurfaceVariant = u.textOn(surfaceVariant, u.mix(s.neutral, u.BLACK, 0.60)),
            outline = s.neutral, outlineVariant = u.mix(s.neutral, u.WHITE, 0.72),
            surfaceContainerLowest = u.WHITE,
            surfaceContainerLow = u.mix(s.neutral, u.WHITE, 0.95),
            surfaceContainer = u.mix(s.neutral, u.WHITE, 0.925),
            surfaceContainerHigh = u.mix(s.neutral, u.WHITE, 0.90),
            surfaceContainerHighest = u.mix(s.neutral, u.WHITE, 0.875),
            inverseSurface = u.mix(s.neutral, u.BLACK, 0.80), inverseOnSurface = u.mix(s.neutral, u.WHITE, 0.93),
        )
    }

    private fun darkScheme(s: Seeds): PaletteScheme {
        val u = BetaColorUtil
        fun tone(seed: Long) = u.mix(seed, u.WHITE, 0.42)
        fun container(seed: Long) = u.mix(seed, u.BLACK, 0.52)
        fun onContainer(seed: Long) = u.textOn(container(seed), u.mix(seed, u.WHITE, 0.82))
        val surface = u.mix(s.neutral, u.BLACK, 0.93)
        val surfaceVariant = u.mix(s.neutral, u.BLACK, 0.55)
        return PaletteScheme(
            primary = tone(s.primary), onPrimary = u.bestOn(tone(s.primary)),
            primaryContainer = container(s.primary), onPrimaryContainer = onContainer(s.primary),
            inversePrimary = s.primary,
            secondary = tone(s.secondary), onSecondary = u.bestOn(tone(s.secondary)),
            secondaryContainer = container(s.secondary), onSecondaryContainer = onContainer(s.secondary),
            tertiary = tone(s.tertiary), onTertiary = u.bestOn(tone(s.tertiary)),
            tertiaryContainer = container(s.tertiary), onTertiaryContainer = onContainer(s.tertiary),
            error = tone(ERROR_SEED), onError = u.bestOn(tone(ERROR_SEED)),
            errorContainer = container(ERROR_SEED), onErrorContainer = onContainer(ERROR_SEED),
            background = surface, onBackground = u.mix(s.neutral, u.WHITE, 0.88),
            surface = surface, onSurface = u.mix(s.neutral, u.WHITE, 0.88),
            surfaceVariant = surfaceVariant, onSurfaceVariant = u.textOn(surfaceVariant, u.mix(s.neutral, u.WHITE, 0.70)),
            outline = u.mix(s.neutral, u.WHITE, 0.45), outlineVariant = u.mix(s.neutral, u.BLACK, 0.35),
            surfaceContainerLowest = u.mix(s.neutral, u.BLACK, 0.95),
            surfaceContainerLow = u.mix(s.neutral, u.BLACK, 0.91),
            surfaceContainer = u.mix(s.neutral, u.BLACK, 0.885),
            surfaceContainerHigh = u.mix(s.neutral, u.BLACK, 0.855),
            surfaceContainerHighest = u.mix(s.neutral, u.BLACK, 0.82),
            inverseSurface = u.mix(s.neutral, u.WHITE, 0.90), inverseOnSurface = u.mix(s.neutral, u.BLACK, 0.80),
        )
    }
}
