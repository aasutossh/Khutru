package app.khutru.ui.settings

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.SectionHeader
import app.khutru.ui.theme.PresetSeeds
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as KhutruApp).container.settings
    val a by settings.appearance.collectAsState(AppearanceSettings())
    val disp by settings.display.collectAsState(DisplaySettings())
    val scope = rememberCoroutineScope()
    var customOpen by remember { mutableStateOf(false) }
    val d = LocalDisplay.current

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Appearance") },
        )
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())) {
            SectionHeader("Theme")
            val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                modes.forEachIndexed { i, (m, label) ->
                    SegmentedButton(selected = a.themeMode == m, onClick = { scope.launch { settings.setThemeMode(m) } },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(label) }
                }
            }
            ListItem(
                modifier = Modifier.toggleable(value = a.amoledBlack, role = Role.Switch, onValueChange = { v -> scope.launch { settings.setAmoledBlack(v) } }),
                headlineContent = { Text("Pure black dark mode") },
                supportingContent = { Text("Saves battery on AMOLED screens") },
                trailingContent = { Switch(a.amoledBlack, null) },
            )

            SectionHeader("Colours")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ListItem(
                modifier = Modifier.toggleable(value = a.paletteSource == PaletteSource.DYNAMIC, role = Role.Switch, onValueChange = { v ->
                    scope.launch { settings.setPaletteSource(if (v) PaletteSource.DYNAMIC else PaletteSource.SEED) }
                }),
                headlineContent = { Text("Match wallpaper") },
                supportingContent = { Text("Use Material You colours from your wallpaper") },
                trailingContent = {
                    Switch(a.paletteSource == PaletteSource.DYNAMIC, null)
                },
            )
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PresetSeeds.forEach { (name, color) ->
                    Swatch(color, name, selected = a.paletteSource == PaletteSource.SEED && a.seedColor == color.toArgb()) {
                        scope.launch { settings.setPaletteSource(PaletteSource.SEED); settings.setSeedColor(color.toArgb()) }
                    }
                }
                val isCustom = a.paletteSource == PaletteSource.SEED && PresetSeeds.none { it.second.toArgb() == a.seedColor }
                Swatch(if (isCustom) Color(a.seedColor) else MaterialTheme.colorScheme.surfaceVariant, "Custom", selected = isCustom, label = "+") {
                    customOpen = true
                }
            }

            SectionHeader("Dates & numbers")
            val cals = listOf(CalendarMode.BS to "Bikram Sambat (BS)", CalendarMode.AD to "Gregorian (AD)")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                cals.forEachIndexed { i, (m, label) ->
                    SegmentedButton(selected = disp.calendar == m, onClick = { scope.launch { settings.setCalendar(m) } },
                        shape = SegmentedButtonDefaults.itemShape(i, cals.size)) { Text(label) }
                }
            }
            Text("Today: " + d.date(LocalDate.now()) + "  ·  " + d.altDate(LocalDate.now()),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            app.khutru.ui.accounts.CurrencyField(disp.homeCurrency, "Home currency", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { code ->
                scope.launch { settings.setHomeCurrency(code) }
            }
            Text("Totals, budgets and reports count accounts in this currency.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ListItem(
                modifier = Modifier.toggleable(value = disp.nepaliLanguage, role = Role.Switch, onValueChange = { v -> scope.launch { settings.setNepaliLanguage(v) } }),
                headlineContent = { Text("Nepali month names") },
                supportingContent = { Text("साउन instead of Shrawan") },
                trailingContent = { Switch(disp.nepaliLanguage, null) },
            )
            ListItem(
                modifier = Modifier.toggleable(value = disp.devanagariDigits, role = Role.Switch, onValueChange = { v -> scope.launch { settings.setDevanagariDigits(v) } }),
                headlineContent = { Text("Devanagari digits") },
                supportingContent = { Text("रु. १,२३,४५६ instead of Rs. 1,23,456") },
                trailingContent = { Switch(disp.devanagariDigits, null) },
            )
            ListItem(
                modifier = Modifier.toggleable(value = disp.privacyMode, role = Role.Switch, onValueChange = { v -> scope.launch { settings.setPrivacyMode(v) } }),
                headlineContent = { Text("Privacy mode") },
                supportingContent = { Text("Hide amounts on screen") },
                trailingContent = { Switch(disp.privacyMode, null) },
            )
            Spacer(Modifier.height(32.dp))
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.medium).background(color))
                Text("Hue"); Slider(h, { h = it }, valueRange = 0f..360f)
                Text("Saturation"); Slider(s, { s = it }, valueRange = 0.2f..1f)
                Text("Lightness"); Slider(l, { l = it }, valueRange = 0.25f..0.65f)
                Row { Text("The whole app palette is generated from this colour.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color) }) { Text("Use") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
