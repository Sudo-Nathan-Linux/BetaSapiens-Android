package uk.nathanwhite.betasapiens.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp

val BetaShapes = Shapes(
    small = RoundedCornerShape(10),
    medium = RoundedCornerShape(18),
    large = RoundedCornerShape(28),
)

/**
 * The interface is written in French whatever the device language, so the text locale is pinned:
 * Android otherwise hyphenates with the system locale's patterns and cannot split French words.
 */
private val french = LocaleList("fr-FR")

/**
 * French subject names are long and the calendar columns are narrow, so the default line breaker
 * used to split words anywhere: "Histoire-Géographie" rendered as "Histoire-Géog / raphie" and
 * "Mathématiques" as "Mathématiqu / es". Automatic hyphenation breaks on syllables and marks the
 * break with a hyphen; paragraph-level breaking then balances the remaining lines of running text.
 */
private fun TextStyle.hyphenated() = copy(hyphens = Hyphens.Auto, localeList = french)

private fun TextStyle.flowing() =
    copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph, localeList = french)

private val base = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
)

val BetaTypography = base.copy(
    displayLarge = base.displayLarge.hyphenated(),
    displayMedium = base.displayMedium.hyphenated(),
    displaySmall = base.displaySmall.hyphenated(),
    headlineLarge = base.headlineLarge.hyphenated(),
    headlineMedium = base.headlineMedium.hyphenated(),
    headlineSmall = base.headlineSmall.hyphenated(),
    titleLarge = base.titleLarge.hyphenated(),
    titleMedium = base.titleMedium.hyphenated(),
    titleSmall = base.titleSmall.hyphenated(),
    // Running text is the only place worth paying for the higher-quality breaker.
    bodyLarge = base.bodyLarge.flowing(),
    bodyMedium = base.bodyMedium.flowing(),
    bodySmall = base.bodySmall.flowing(),
    labelLarge = base.labelLarge.hyphenated(),
    labelMedium = base.labelMedium.hyphenated(),
    labelSmall = base.labelSmall.hyphenated(),
)
