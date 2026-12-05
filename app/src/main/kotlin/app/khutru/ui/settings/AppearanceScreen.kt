package app.khutru.ui.settings

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.khutru.KhutruApp
import app.khutru.core.calendar.CalendarMode
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.DisplaySettings
import app.khutru.settings.PaletteSource
import app.khutru.settings.ThemeMode
import app.khutru.ui.accounts.CurrencyField
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.i18n.t
import app.khutru.ui.theme.PresetSeeds
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as KhutruApp).container.settings
    val a by settings.appearance.collectAsState(AppearanceSettings())
    val disp by settings.display.collectAsState(DisplaySettings())
    val scope = rememberCoroutineScope()
    var customOpen by remember { mutableStateOf(false) }
    val d = LocalDisplay.current

    KPage(title = t("Appearance"), onBack = onBack) {
        item(key = "theme") {
            KCard {
                KCardTitle(t("Theme"))
                KChoiceChips(listOf(ThemeMode.SYSTEM to t("Same as phone"), ThemeMode.LIGHT to t("Light"), ThemeMode.DARK to t("Dark")),
                    a.themeMode, { m -> scope.launch { settings.setThemeMode(m) } })
                KToggleRow(t("Pure black dark mode"), a.amoledBlack, { v -> scope.launch { settings.setAmoledBlack(v) } },
                    subtitle = t("Saves battery on AMOLED screens"))
            }
        }
        item(key = "colours") {
            KCard {
                KCardTitle(t("Colour"))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    KToggleRow(t("Match wallpaper"), a.paletteSource == PaletteSource.DYNAMIC, { v ->
                        scope.launch { settings.setPaletteSource(if (v) PaletteSource.DYNAMIC else PaletteSource.SEED) }
                    }, subtitle = t("Colours from your wallpaper"))
                    KDivider()
                }
                FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PresetSeeds.forEach { (name, color) ->
                        Swatch(color, t(name), selected = a.paletteSource == PaletteSource.SEED && a.seedColor == color.toArgb()) {
                            scope.launch { settings.setPaletteSource(PaletteSource.SEED); settings.setSeedColor(color.toArgb()) }
                        }
                    }
                    val isCustom = a.paletteSource == PaletteSource.SEED && PresetSeeds.none { it.second.toArgb() == a.seedColor }
                    Swatch(if (isCustom) Color(a.seedColor) else MaterialTheme.colorScheme.surfaceVariant, t("Custom"), selected = isCustom, label = "+") {
                        customOpen = true
                    }
                }
            }
        }
        // The whole app in Nepali (words, month and day names) or English; Nepali turns on Devanagari digits too, which
        // can still be switched back below.
        item(key = "language") {
            KCard {
                KCardTitle(t("Language"))
                KChoiceChips(listOf(false to "English", true to "नेपाली"), disp.nepaliLanguage, { ne ->
                    scope.launch { settings.setNepaliLanguage(ne); settings.setDevanagariDigits(ne) }
                })
            }
        }
        item(key = "dates") {
            KCard {
                KCardTitle(t("Dates"), t("Today: {0}", d.date(LocalDate.now())) + "  ·  " + d.altDate(LocalDate.now()))
                KChoiceChips(listOf(CalendarMode.BS to t("Nepali (BS)"), CalendarMode.AD to t("English (AD)")),
                    disp.calendar, { m -> scope.launch { settings.setCalendar(m) } })
                KToggleRow(t("Devanagari digits"), disp.devanagariDigits, { v -> scope.launch { settings.setDevanagariDigits(v) } },
                    subtitle = t("रु. १,२३,४५६ instead of Rs. 1,23,456"))
            }
        }
        item(key = "money") {
            KCard {
                KCardTitle(t("Money"))
                CurrencyField(disp.homeCurrency, t("Home currency"), Modifier.fillMaxWidth()) { code ->
                    scope.launch { settings.setHomeCurrency(code) }
                }
                Text(t("Totals, budgets and reports count accounts in this currency."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KDivider()
                KToggleRow(t("Privacy mode"), disp.privacyMode, { v -> scope.launch { settings.setPrivacyMode(v) } },
                    subtitle = t("Hide amounts on screen"))
            }
        }
    }

    if (customOpen) CustomColorDialog(Color(a.seedColor), onDismiss = { customOpen = false }) { c ->
        scope.launch { settings.setPaletteSource(PaletteSource.SEED); settings.setSeedColor(c.toArgb()) }
        customOpen = false
    }
}

@Composable
private fun Swatch(color: Color, name: String, selected: Boolean, label: String? = null, onClick: () -> Unit) {
    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(color)
                .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                .semantics { contentDescription = name }
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            if (selected) Icon(Icons.Filled.Check, null, tint = Color.White)
            else if (label != null) Text(label, style = MaterialTheme.typography.titleLarge)
        }
        Text(name, style = MaterialTheme.typography.labelSmall)
    }
}

/** Hue / saturation / lightness sliders: simple, works on every Android version. */
@Composable
private fun CustomColorDialog(initial: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val hsl = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(initial.toArgb(), it) }
    var h by remember { mutableFloatStateOf(hsl[0]) }
    var s by remember { mutableFloatStateOf(hsl[1]) }
    var l by remember { mutableFloatStateOf(hsl[2].coerceIn(0.25f, 0.65f)) }
    val color = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, s, l)))
    app.khutru.ui.components.KSheet(t("Custom colour"), onDismiss = onDismiss, primaryLabel = t("Use colour"), onPrimary = { onPick(color) }) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.large).background(color))
            Text(t("Hue")); Slider(h, { h = it }, valueRange = 0f..360f)
            Text(t("Saturation")); Slider(s, { s = it }, valueRange = 0.2f..1f)
            Text(t("Lightness")); Slider(l, { l = it }, valueRange = 0.25f..0.65f)
        }
    }
}
