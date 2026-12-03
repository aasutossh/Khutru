package app.khutru.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle

private val base = Typography()

/** Tabular figures everywhere so amounts line up in lists and tables. */
private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

val KhutruTypography = Typography(
    displayLarge = base.displayLarge.tabular(),
    displayMedium = base.displayMedium.tabular(),
    displaySmall = base.displaySmall.tabular(),
    headlineLarge = base.headlineLarge.tabular(),
    headlineMedium = base.headlineMedium.tabular(),
    headlineSmall = base.headlineSmall.tabular(),
    titleLarge = base.titleLarge.tabular(),
    titleMedium = base.titleMedium.tabular(),
    titleSmall = base.titleSmall.tabular(),
    bodyLarge = base.bodyLarge.tabular(),
    bodyMedium = base.bodyMedium.tabular(),
    bodySmall = base.bodySmall.tabular(),
    labelLarge = base.labelLarge.tabular(),
    labelMedium = base.labelMedium.tabular(),
    labelSmall = base.labelSmall.tabular(),
)
