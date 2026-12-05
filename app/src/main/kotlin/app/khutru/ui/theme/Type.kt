package app.khutru.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.khutru.R

/** DM Sans (variable font, SIL Open Font License: licenses/DM-Sans-OFL.txt), one instance per weight used. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun dmSans(weight: Int) = Font(R.font.dm_sans, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val DmSans = FontFamily(dmSans(400), dmSans(500), dmSans(600), dmSans(700))

private val base = Typography()

/** DM Sans with tabular figures everywhere, so amounts line up in lists and tables. */
private fun TextStyle.k() = copy(fontFamily = DmSans, fontFeatureSettings = "tnum")

val KhutruTypography = Typography(
    displayLarge = base.displayLarge.k(),
    displayMedium = base.displayMedium.k(),
    displaySmall = base.displaySmall.k().copy(fontWeight = FontWeight.Bold),
    // Page titles ("Activity", "Reports"): large and bold, like the design.
    headlineLarge = base.headlineLarge.k().copy(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.k().copy(fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.k().copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.k().copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.k().copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.k(),
    bodyLarge = base.bodyLarge.k(),
    bodyMedium = base.bodyMedium.k(),
    bodySmall = base.bodySmall.k(),
    labelLarge = base.labelLarge.k(),
    labelMedium = base.labelMedium.k(),
    labelSmall = base.labelSmall.k(),
)

/**
 * In Nepali: the page titles without the tight letter spacing, which pulls Devanagari's joined letters apart and made
 * titles break in the middle of a word ("कारोबा / र").
 */
val KhutruTypographyNe: Typography = KhutruTypography.run {
    // Headings break lines "by phrase" (balanced), which splits Devanagari words; plain breaking keeps them whole.
    fun TextStyle.ne() = copy(letterSpacing = 0.sp, lineBreak = androidx.compose.ui.text.style.LineBreak.Simple)
    copy(displayLarge = displayLarge.ne(), displayMedium = displayMedium.ne(), displaySmall = displaySmall.ne(),
        headlineLarge = headlineLarge.ne(), headlineMedium = headlineMedium.ne(), headlineSmall = headlineSmall.ne(),
        titleLarge = titleLarge.ne(), titleMedium = titleMedium.ne(), titleSmall = titleSmall.ne())
}
