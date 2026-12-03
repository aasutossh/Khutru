package app.khutru.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.PaletteSource
import app.khutru.settings.ThemeMode
import com.materialkolor.rememberDynamicColorScheme

/** Preset seed colours offered in Settings → Appearance; any custom colour is also allowed. */
val PresetSeeds: List<Pair<String, Color>> = listOf(
    "Terracotta" to Color(0xFFC8642D),
    "Himalaya" to Color(0xFF2F6FB0),
    "Rhododendron" to Color(0xFFC62E4A),
    "Tea garden" to Color(0xFF3C8D4F),
    "Marigold" to Color(0xFFE59E1A),
    "Prayer flag" to Color(0xFF6B4FBB),
    "Slate" to Color(0xFF4F5B66),
)

@Composable
fun KhutruTheme(settings: AppearanceSettings, content: @Composable () -> Unit) {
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
    MaterialTheme(colorScheme = scheme, typography = KhutruTypography, content = content)
}
