package uk.nathanwhite.betasapiens.ui.theme

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceModelTest {
    @Test
    fun `theme gallery offers at least twelve distinct palettes`() {
        assertTrue(BetaPalette.entries.size >= 12)
        val lightPrimaries = BetaPalette.entries.map { BetaPalettes.scheme(it, dark = false).primary }
        assertEquals(lightPrimaries.size, lightPrimaries.toSet().size)
    }

    @Test
    fun `advanced colors replace every user-facing color role`() {
        val colors = CustomThemeColors(
            primary = "#123456",
            secondary = "#28705D",
            tertiary = "#8A4520",
            background = "#F5F7FA",
            surface = "#FFFFFF",
            outline = "#59636E",
            text = "#111820",
        )

        val scheme = BetaPalettes.scheme(BetaPalette.INDIGO, dark = false).withCustom(colors)

        assertEquals(0xFF123456, scheme.primary)
        assertEquals(0xFF28705D, scheme.secondary)
        assertEquals(0xFF8A4520, scheme.tertiary)
        assertEquals(0xFFF5F7FA, scheme.background)
        assertEquals(0xFFFFFFFF, scheme.surface)
        assertEquals(0xFF59636E, scheme.outline)
        assertEquals(0xFF111820, scheme.onSurface)
    }

    @Test
    fun `advanced colors reject malformed values and preserve readable text`() {
        val defaults = CustomThemeColors()
        val sanitized = CustomThemeColors(primary = "oops", surface = "#FFFFFF", text = "#FFFFFF").sanitized()
        assertEquals(defaults.primary, sanitized.primary)

        val scheme = BetaPalettes.scheme(BetaPalette.INDIGO, dark = false).withCustom(sanitized)
        assertTrue(BetaColorUtil.contrastRatio(scheme.surface, scheme.onSurface) >= 4.5)
    }

    @Test
    fun `argb longs become valid sRGB compose colors`() {
        val argb = 0xFF3658D4
        assertEquals(argb.toInt(), argb.color().toArgb())
    }

    @Test
    fun `invalid keys fall back to safe defaults`() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("banana"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))
        assertEquals(BetaPalette.INDIGO, BetaPalette.fromKey(null))
        assertEquals(BetaPalette.OCEAN, BetaPalette.fromKey("ocean"))
        assertEquals(CornerStyle.STANDARD, CornerStyle.fromKey(""))
        assertEquals(Density.COMFORTABLE, Density.fromKey("x"))
        assertEquals(TextScale.NORMAL, TextScale.fromKey("giant"))
        assertEquals(CardStyle.FILLED, CardStyle.fromKey("neon"))
    }

    @Test
    fun `text scale stays within accessible bounds and is ordered`() {
        val factors = TextScale.entries.map { it.factor }
        assertTrue(factors.all { it in 0.85f..1.3f })
        assertEquals(factors.sorted(), factors)
        assertEquals(1f, TextScale.NORMAL.factor)
    }

    @Test
    fun `corner styles grow monotonically`() {
        for (style in CornerStyle.entries) {
            assertTrue(style.smallDp < style.mediumDp)
            assertTrue(style.mediumDp < style.largeDp)
        }
        assertTrue(CornerStyle.COMPACT.mediumDp < CornerStyle.STANDARD.mediumDp)
        assertTrue(CornerStyle.STANDARD.mediumDp < CornerStyle.ROUNDED.mediumDp)
    }

    @Test
    fun `density provides usable spacing`() {
        for (density in Density.entries) {
            assertTrue(density.pagePaddingDp in 8..24)
            assertTrue(density.itemSpacingDp in 4..20)
            assertTrue(density.cardPaddingDp in 8..24)
        }
        assertTrue(Density.COMPACT.pagePaddingDp < Density.COMFORTABLE.pagePaddingDp)
    }

    @Test
    fun `settings sanitize rejects garbage without crashing`() {
        val settings = AppearanceSettings.fromKeys(
            themeMode = "??", palette = "!!", dynamicColor = true, useCustomAccent = true,
            customAccent = "not-a-color", cornerStyle = "zz", density = "zz", textScale = "zz",
            cardStyle = "zz", showNavigationLabels = false, animationsEnabled = false,
        )
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(BetaPalette.INDIGO, settings.palette)
        assertEquals(AppearanceSettings.DEFAULT_ACCENT, settings.customAccent)
        assertFalse(settings.showNavigationLabels)
        assertFalse(settings.animationsEnabled)
        assertTrue(settings.dynamicColor)
    }

    @Test
    fun `hex parsing accepts only six digit colors`() {
        assertEquals(0xFF3157D5, BetaColorUtil.parseHex("#3157D5"))
        assertEquals(0xFF000000, BetaColorUtil.parseHex("#000000"))
        assertNull(BetaColorUtil.parseHex("3157D5"))
        assertNull(BetaColorUtil.parseHex("#3157D"))
        assertNull(BetaColorUtil.parseHex("#GGGGGG"))
        assertNull(BetaColorUtil.parseHex(""))
        assertEquals("#3157D5", BetaColorUtil.toHex(0xFF3157D5))
    }

    @Test
    fun `contrast ratio matches known WCAG anchors`() {
        assertEquals(21.0, BetaColorUtil.contrastRatio(0xFFFFFFFF, 0xFF000000), 0.01)
        assertEquals(1.0, BetaColorUtil.contrastRatio(0xFF808080, 0xFF808080), 0.01)
        assertTrue(BetaColorUtil.contrastRatio(0xFFFFFFFF, 0xFF767676) >= 4.5)
    }

    @Test
    fun `palette primaries are really distinct between palettes`() {
        val lightPrimaries = BetaPalette.entries.map { BetaPalettes.scheme(it, dark = false).primary }
        val darkPrimaries = BetaPalette.entries.map { BetaPalettes.scheme(it, dark = true).primary }
        assertEquals(lightPrimaries.size, lightPrimaries.toSet().size)
        assertEquals(darkPrimaries.size, darkPrimaries.toSet().size)
    }

    @Test
    fun `every palette keeps accessible contrast in both modes`() {
        for (palette in BetaPalette.entries) {
            for (dark in listOf(false, true)) {
                val s = BetaPalettes.scheme(palette, dark)
                val label = "${palette.key} dark=$dark"
                assertTrue("$label primary", BetaColorUtil.contrastRatio(s.primary, s.onPrimary) >= 4.5)
                assertTrue("$label primaryContainer", BetaColorUtil.contrastRatio(s.primaryContainer, s.onPrimaryContainer) >= 4.5)
                assertTrue("$label secondary", BetaColorUtil.contrastRatio(s.secondary, s.onSecondary) >= 4.5)
                assertTrue("$label secondaryContainer", BetaColorUtil.contrastRatio(s.secondaryContainer, s.onSecondaryContainer) >= 4.5)
                assertTrue("$label tertiaryContainer", BetaColorUtil.contrastRatio(s.tertiaryContainer, s.onTertiaryContainer) >= 4.5)
                assertTrue("$label background", BetaColorUtil.contrastRatio(s.background, s.onBackground) >= 4.5)
                assertTrue("$label surfaceVariant", BetaColorUtil.contrastRatio(s.surfaceVariant, s.onSurfaceVariant) >= 4.5)
                assertTrue("$label outline", BetaColorUtil.contrastRatio(s.surface, s.outline) >= 3.0)
                assertTrue("$label primary on surface", BetaColorUtil.contrastRatio(s.surface, s.primary) >= 3.0)
            }
        }
    }

    @Test
    fun `custom accent always yields accessible tones`() {
        val accents = listOf(0xFF000000, 0xFFFFFFFF, 0xFFFF0000, 0xFF3157D5, 0xFF77FF99, 0xFF808080, 0xFFFFEB3B)
        for (accent in accents) {
            for (dark in listOf(false, true)) {
                val tones = BetaAccent.tones(accent, dark)
                assertTrue("accent=$accent dark=$dark primary", BetaColorUtil.contrastRatio(tones.primary, tones.onPrimary) >= 4.5)
                assertTrue("accent=$accent dark=$dark container", BetaColorUtil.contrastRatio(tones.container, tones.onContainer) >= 4.5)
            }
        }
    }

    @Test
    fun `accent presets are valid and distinct`() {
        val parsed = BetaAccent.PRESETS.map { BetaColorUtil.parseHex(it) }
        assertTrue(parsed.none { it == null })
        assertEquals(parsed.size, parsed.toSet().size)
        assertTrue(BetaAccent.PRESETS.size >= 6)
    }
}
