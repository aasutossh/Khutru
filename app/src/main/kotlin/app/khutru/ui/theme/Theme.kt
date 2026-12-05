package app.khutru.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.PaletteSource
import app.khutru.settings.ThemeMode
import com.materialkolor.rememberDynamicColorScheme

private val presetSeedsEn: List<Pair<String, Color>> = listOf(
    "Indigo" to Color(0xFF4B57C8),
    "Terracotta" to Color(0xFFC8642D),
    "Himalaya" to Color(0xFF2F6FB0),
    "Rhododendron" to Color(0xFFC62E4A),
    "Tea garden" to Color(0xFF3C8D4F),
    "Marigold" to Color(0xFFE59E1A),
    "Prayer flag" to Color(0xFF6B4FBB),
    "Slate" to Color(0xFF4F5B66),
)

/** Preset seed colours offered in Settings → Appearance, named in the app's language; any custom colour is also allowed. */
val PresetSeeds: List<Pair<String, Color>>
    get() = if (!app.khutru.ui.i18n.Lang.nepali) presetSeedsEn else presetSeedsEn.map { (n, c) -> app.khutru.ui.i18n.t(n) to c }

@Composable
fun KhutruTheme(settings: AppearanceSettings, nepali: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val useDynamic = settings.paletteSource == PaletteSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = if (useDynamic) {
        val ctx = LocalContext.current
        val base = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        if (dark && settings.amoledBlack) base.copy(background = Color.Black, surface = Color.Black) else base
    } else {
        rememberDynamicColorScheme(
            seedColor = Color(settings.seedColor),
            isDark = dark,
            isAmoled = dark && settings.amoledBlack,
        )
    }
    // Soft style: a warm light-grey page with white cards on it (in light mode), and big rounded corners.
    val soft = if (dark) scheme else scheme.copy(
        background = Page, surface = Page,
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFFBFAF8),
        surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    )
    MaterialTheme(colorScheme = soft, typography = if (nepali) KhutruTypographyNe else KhutruTypography,
        shapes = KhutruShapes, content = content)
}

/** The page behind the cards in light mode. */
val Page = Color(0xFFF5F3F0)

val KhutruShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)
