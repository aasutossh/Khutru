package app.khutru.ui.more

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.khutru.BuildConfig
import app.khutru.KhutruApp
import app.khutru.data.SampleData
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.Routes
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.txn.CompactSearchField
import kotlinx.coroutines.launch

/** A destination listed on the More tab. [keywords] are extra words search should find it by. */
data class MoreEntry(val section: String, val title: String, val subtitle: String, val icon: ImageVector, val route: String, val keywords: String = "")

/** A single setting or feature inside a screen, so search can jump straight to it ("dark", "fingerprint", "TDS"). */
data class SettingHit(val title: String, val where: String, val route: String, val keywords: String = "")

private const val SAMPLE = "action:sample"

/** Tool groups, in the order the More tab shows them as tiles. */
private val TOOL_SECTIONS = listOf("Plan ahead", "Money owed", "Save time", "Organise")
private const val SETTINGS = "Settings"
private const val DATA = "Your data"

val moreEntries: List<MoreEntry> = listOf(
    MoreEntry("Plan ahead", "Budgets", "Set limits and see what's left", Icons.Filled.Savings, Routes.BUDGETS, "limit dashain tihar festival monthly yearly"),
    MoreEntry("Plan ahead", "Bills & subscriptions", "Rent, bills, Netflix: shown when due", Icons.Filled.EventRepeat, Routes.RECURRING, "recurring subscription netflix rent bill repeat"),
    MoreEntry("Plan ahead", "Salary & tax", "Payday, SSF, CIT and income tax", Icons.Filled.Work, Routes.SALARY, "tds income tax pay day payslip bonus ssf cit"),
    MoreEntry("Plan ahead", "Forecast", "Money left after upcoming bills", Icons.AutoMirrored.Filled.TrendingUp, Routes.FORECAST, "cash-flow future projection runs short"),
    MoreEntry("Money owed", "Loans & EMIs", "Bank loans, money lent or borrowed", Icons.Filled.Handshake, Routes.LOANS, "borrow lend emi interest friend"),
    MoreEntry("Save time", "Bank SMS inbox", "Bank SMS waiting for a tap", Icons.Filled.Sms, Routes.INBOX, "message bank scan"),
    MoreEntry("Save time", "Quick entries", "One tap for things you add often", Icons.Filled.Bolt, Routes.QUICK, "template shortcut favourite tea bus"),
    MoreEntry("Save time", "Auto-categorise rules", "\"Bhatbhateni\" → Groceries", Icons.Filled.AutoFixHigh, Routes.RULES, "rule automatic category ignore spam"),
    MoreEntry("Organise", "Tags & trips", "What each trip or event cost", Icons.Filled.Tag, Routes.TAGS, "trip travel wedding event project label hashtag"),
    MoreEntry("Organise", "People", "Who spent it in the family", Icons.Filled.People, Routes.PEOPLE, "family spouse spent by"),
    MoreEntry("Organise", "Family sharing", "Share chosen accounts with family", Icons.Filled.FamilyRestroom, Routes.FAMILY, "invite join share household spouse code"),
    MoreEntry("Organise", "Categories", "Add, rename, archive or merge", Icons.Filled.Category, Routes.CATEGORIES),
    MoreEntry("Organise", "Year in review", "Earned, spent and saved this year", Icons.Filled.Insights, Routes.YEAR, "fiscal fy annual sankey money flow summary shrawan asar"),
    MoreEntry(SETTINGS, "Features", "Switch off what you don't use", Icons.Filled.ToggleOn, Routes.FEATURES, "disable hide turn off simplify modules"),
    MoreEntry(SETTINGS, "Quick add steps", "Which questions a new entry asks", Icons.Filled.FormatListNumbered, Routes.ADD_STEPS,
        "prompt step title category amount fast add immediately new entry"),
    MoreEntry(SETTINGS, "Appearance", "Theme, colours, calendar, digits", Icons.Filled.Palette, Routes.APPEARANCE, "dark light"),
    MoreEntry(SETTINGS, "Security", "App lock, hide in recent apps", Icons.Filled.Lock, Routes.SECURITY, "fingerprint pin"),
    MoreEntry(DATA, "Backup & restore", "Save everything to one file, or restore it", Icons.Filled.Backup, Routes.BACKUP, "export json file"),
    MoreEntry(DATA, "Sync", "Use Khutru on several phones", Icons.Filled.Sync, Routes.SYNC, "supabase cloud share sign in"),
    MoreEntry(DATA, "Import from Cashew", "Bring over accounts, categories and history", Icons.Filled.FileOpen, Routes.CASHEW, "migrate"),
    MoreEntry(DATA, "Sample data", "Try the app with a made-up household", Icons.Filled.Science, SAMPLE, "demo example test"),
)

val settingHits: List<SettingHit> = listOf(
    SettingHit("Theme: system, light or dark", "Appearance", Routes.APPEARANCE, "dark mode night"),
    SettingHit("Pure black dark mode", "Appearance", Routes.APPEARANCE, "amoled oled battery"),
    SettingHit("Match wallpaper colours", "Appearance", Routes.APPEARANCE, "material you dynamic"),
    SettingHit("Custom colour", "Appearance", Routes.APPEARANCE, "accent hue palette"),
    SettingHit("Calendar: Nepali (BS) or English (AD)", "Appearance", Routes.APPEARANCE, "bikram sambat date gregorian"),
    SettingHit("Home currency", "Appearance", Routes.APPEARANCE, "npr usd inr money"),
    SettingHit("Devanagari digits", "Appearance", Routes.APPEARANCE, "nepali numbers"),
    SettingHit("Nepali month names", "Appearance", Routes.APPEARANCE, "shrawan saun"),
    SettingHit("Privacy mode: hide amounts", "Appearance", Routes.APPEARANCE, "hide balance blur"),
    SettingHit("Add immediately after the last step", "Quick add steps", Routes.ADD_STEPS, "save new entry prompt"),
    SettingHit("App lock","Security", Routes.SECURITY, "fingerprint biometric pin password"),
    SettingHit("Hide in recent apps", "Security", Routes.SECURITY, "screenshot recents"),
    SettingHit("SMS scan period", "Bank SMS inbox", Routes.INBOX, "days old messages 30 90"),
    SettingHit("Pay day and calendar", "Salary & tax", Routes.SALARY, "salary date last day"),
    SettingHit("Income tax (TDS) and SSF", "Salary & tax", Routes.SALARY, "slab cit retirement insurance"),
    SettingHit("Subscriptions", "Bills & subscriptions", Routes.RECURRING, "netflix spotify monthly cost"),
    SettingHit("Sign in and sync now", "Sync", Routes.SYNC, "supabase account email"),
    SettingHit("Restore from a backup file", "Backup & restore", Routes.BACKUP, "import json"),
    SettingHit("Merge categories", "Categories", Routes.CATEGORIES, "combine duplicate"),
)

/** The feature each screen belongs to; screens of switched-off features are hidden from More and its search. */
private val routeFeature = mapOf(
    Routes.SALARY to Feature.SALARY, Routes.LOANS to Feature.LOANS,
    Routes.BUDGETS to Feature.BUDGETS, Routes.RECURRING to Feature.RECURRING,
    Routes.FORECAST to Feature.FORECAST, Routes.PEOPLE to Feature.SPENT_BY,
    Routes.TAGS to Feature.TAGS, Routes.QUICK to Feature.QUICK,
    Routes.INBOX to Feature.SMS,
)

/** Settings and data tools (also listed at the bottom of the More tab). */
@Composable
fun SettingsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var sampleDialog by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { if (it == SAMPLE) sampleDialog = true else onNavigate(it) }
    KPage(title = "Settings", onBack = onBack) {
        settingsCards(moreEntries, open)
    }
    if (sampleDialog) SampleDataDialog { sampleDialog = false }
}

/** The "Settings" and "Your data" cards of KNavRows. */
private fun LazyListScope.settingsCards(entries: List<MoreEntry>, open: (String) -> Unit) {
    listOf(SETTINGS, DATA).forEach { section ->
        val rows = entries.filter { it.section == section }
        if (rows.isEmpty()) return@forEach
        item(key = "label-$section") { KSectionLabel(section) }
        item(key = "card-$section") { EntryCard(rows, open) }
    }
}

private fun String.matches(q: String) = q.split(' ').filter { it.isNotBlank() }.all { contains(it, ignoreCase = true) }

@Composable
fun MoreScreen(onNavigate: (String) -> Unit, contentPadding: PaddingValues) {
    // Starts empty each time More is opened, so an old search never hides the list.
    var query by remember { mutableStateOf("") }
    var sampleDialog by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { if (it == SAMPLE) sampleDialog = true else onNavigate(it) }
    val features = LocalFeatures.current
    fun on(route: String) = routeFeature[route]?.let { features[it] } ?: true
    val moreEntries = moreEntries.filter { on(it.route) }
    val settingHits = settingHits.filter { on(it.route) }
    val q = query.trim()
    KPage(title = "More", contentPadding = contentPadding) {
        item(key = "search") {
            CompactSearchField(query, { query = it }, placeholder = "Search settings and tools", autoFocus = false,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (q.isEmpty()) {
            TOOL_SECTIONS.forEach { section ->
                val tiles = moreEntries.filter { it.section == section }
                if (tiles.isEmpty()) return@forEach
                item(key = "label-$section") { KSectionLabel(section) }
                tiles.chunked(2).forEachIndexed { i, pair ->
                    item(key = "tiles-$section-$i") {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { e -> Tile(e, Modifier.weight(1f).fillMaxHeight(), open) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            settingsCards(moreEntries, open)
        } else {
            // Title matches first, so "salary" opens Salary rather than the forecast that mentions salary.
            val entries = moreEntries.filter { "${it.title} ${it.subtitle} ${it.keywords}".matches(q) }.sortedBy { if (it.title.matches(q)) 0 else 1 }
            val hits = settingHits.filter { "${it.title} ${it.where} ${it.keywords}".matches(q) }
            if (entries.isEmpty() && hits.isEmpty()) item(key = "none") {
                Text("Nothing matches \"$q\".", Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else item(key = "results") {
                KCard {
                    entries.forEachIndexed { i, e ->
                        if (i > 0) KDivider()
                        KNavRow(e.title, e.subtitle, e.icon) { open(e.route) }
                    }
                    hits.forEachIndexed { i, h ->
                        if (i > 0 || entries.isNotEmpty()) KDivider()
                        val icon = moreEntries.firstOrNull { it.route == h.route }?.icon ?: Icons.Filled.Settings
                        KNavRow(h.title, "In ${h.where}", icon) { open(h.route) }
                    }
                }
            }
        }
    }
    if (sampleDialog) SampleDataDialog { sampleDialog = false }
}

/** One feature on the More tab: icon, name and what it does, as a rounded white tile. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(e: MoreEntry, modifier: Modifier, open: (String) -> Unit) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.combinedClickable { open(e.route) }.heightIn(min = 112.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IconBadge(e.icon, MaterialTheme.colorScheme.primary, size = 36.dp)
            Text(e.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(e.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EntryCard(entries: List<MoreEntry>, open: (String) -> Unit) = KCard {
    entries.forEachIndexed { i, e ->
        if (i > 0) KDivider()
        KNavRow(e.title, e.subtitle, e.icon) { open(e.route) }
    }
}

@Composable
private fun SampleDataDialog(onDismiss: () -> Unit) {
    val sample = (LocalContext.current.applicationContext as KhutruApp).container.let { remember(it) { SampleData(it) } }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val present by produceState<Boolean?>(null, busy) { value = sample.present() }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Sample data") },
        text = {
            Text(when {
                busy -> "Working…"
                present == true -> "The sample household is loaded (accounts marked \"Sample data\"). Remove it? Your own entries stay."
                else -> "Adds a made-up Kathmandu household: 5 accounts, four months of entries, rent and subscriptions, a home loan " +
                    "and two budgets. Your own data is not changed, and you can remove all of it here later."
            })
        },
        confirmButton = {
            TextButton(enabled = !busy && present != null, onClick = {
                busy = true
                scope.launch { if (present == true) sample.remove() else sample.load(); busy = false; onDismiss() }
            }) { Text(if (present == true) "Remove sample data" else "Add sample data") }
        },
        dismissButton = {
            Row {
                // Debug builds only: a heavy user's history, to check speed.
                if (BuildConfig.TEST_TOOLS) {
                    val stress by produceState(0, busy) { value = sample.stressCount() }
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch { if (stress > 0) sample.removeStress() else sample.loadStress(); busy = false; onDismiss() }
                    }) { Text(if (stress > 0) "Remove $stress test entries" else "Add 50,000 test entries") }
                }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
