package app.khutru.ui.more

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import app.khutru.KhutruApp
import app.khutru.data.SampleData
import app.khutru.ui.Routes
import app.khutru.ui.txn.CompactSearchField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.khutru.ui.components.SectionHeader

/** A destination listed on the More tab. [keywords] are extra words search should find it by. */
data class MoreEntry(val section: String, val title: String, val subtitle: String, val icon: ImageVector, val route: String, val keywords: String = "")

/** A single setting or feature inside a screen, so search can jump straight to it ("dark", "fingerprint", "TDS"). */
data class SettingHit(val title: String, val where: String, val route: String, val keywords: String = "")

private const val SAMPLE = "action:sample"

val moreEntries: List<MoreEntry> = listOf(
    MoreEntry("Plan", "Cash-flow forecast", "Money left after upcoming bills, EMIs and salary", Icons.AutoMirrored.Filled.TrendingUp, Routes.FORECAST, "future projection runs short"),
    MoreEntry("Plan", "Salary, SSF & CIT", "Record payday with fund contributions and tax", Icons.Filled.Work, Routes.SALARY, "tds income tax pay day payslip bonus"),
    MoreEntry("Plan", "Loans", "EMI, friend loans, money you lent", Icons.Filled.Handshake, Routes.LOANS, "borrow lend emi interest"),
    MoreEntry("Plan", "Budgets", "Monthly, yearly and festival budgets", Icons.Filled.Savings, Routes.BUDGETS, "limit dashain tihar"),
    MoreEntry("Plan", "Recurring payments", "Rent, bills and subscriptions: shown as Due, you post them", Icons.Filled.EventRepeat, Routes.RECURRING, "subscription netflix rent bill repeat"),
    MoreEntry("Plan", "Year in review", "Fiscal year: earned, spent, saved, and where it went", Icons.Filled.Insights, Routes.YEAR, "fiscal fy annual sankey money flow summary shrawan asar"),
    MoreEntry("Organise", "Tags", "Trips, events and projects: what each one cost", Icons.Filled.Tag, Routes.TAGS, "trip travel wedding event project label hashtag"),
    MoreEntry("Organise", "Categories", "Add, rename, archive or merge", Icons.Filled.Category, Routes.CATEGORIES),
    MoreEntry("Organise", "Quick entries", "One-tap entries for things you add often", Icons.Filled.Bolt, Routes.QUICK, "template shortcut favourite tea bus"),
    MoreEntry("Organise", "Auto-categorise rules", "\"Contains Bhatbhateni → Groceries\", ignore offers", Icons.Filled.AutoFixHigh, Routes.RULES, "rule automatic category ignore spam"),
    MoreEntry("Organise", "People", "Who spent it: family members for \"Spent by\"", Icons.Filled.People, Routes.PEOPLE, "family spouse spent by"),
    MoreEntry("Plan", "SMS inbox", "Bank SMS waiting for review", Icons.Filled.Sms, Routes.INBOX, "message bank scan"),
    MoreEntry("Data", "Family", "Invite family, share chosen accounts with them", Icons.Filled.FamilyRestroom, Routes.FAMILY, "invite join share household spouse code"),
    MoreEntry("Data", "Sync", "Your own Supabase project: several phones, backups in the cloud", Icons.Filled.Sync, Routes.SYNC, "supabase cloud share sign in"),
    MoreEntry("Data", "Backup & restore", "Save everything to one file, or restore it", Icons.Filled.Backup, Routes.BACKUP, "export json file"),
    MoreEntry("Data", "Import from Cashew", "Bring over accounts, categories and history", Icons.Filled.FileOpen, Routes.CASHEW, "migrate"),
    MoreEntry("Data", "Sample data", "Try every screen with a made-up household; remove it in one tap", Icons.Filled.Science, SAMPLE, "demo example test"),
    MoreEntry("Settings", "Features", "Switch off what you don't use: SSF, loans, budgets…", Icons.Filled.ToggleOn, Routes.FEATURES, "disable hide turn off simplify modules"),
    MoreEntry("Settings", "Appearance", "Theme, colours, calendar, digits", Icons.Filled.Palette, Routes.APPEARANCE, "dark light"),
    MoreEntry("Settings", "Security", "App lock, hide in recent apps", Icons.Filled.Lock, Routes.SECURITY, "fingerprint pin"),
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
    SettingHit("App lock", "Security", Routes.SECURITY, "fingerprint biometric pin password"),
    SettingHit("Hide in recent apps", "Security", Routes.SECURITY, "screenshot recents"),
    SettingHit("SMS scan period", "SMS inbox", Routes.INBOX, "days old messages 30 90"),
    SettingHit("Pay day and calendar", "Salary", Routes.SALARY, "salary date last day"),
    SettingHit("Income tax (TDS) and SSF", "Salary", Routes.SALARY, "slab cit retirement insurance"),
    SettingHit("Subscriptions", "Recurring payments", Routes.RECURRING, "netflix spotify monthly cost"),
    SettingHit("Sign in and sync now", "Sync", Routes.SYNC, "supabase account email"),
    SettingHit("Restore from a backup file", "Backup & restore", Routes.BACKUP, "import json"),
    SettingHit("Merge categories", "Categories", Routes.CATEGORIES, "combine duplicate"),
)

/** The feature each screen belongs to; screens of switched-off features are hidden from More and its search. */
private val routeFeature = mapOf(
    Routes.SALARY to app.khutru.settings.Feature.SALARY, Routes.LOANS to app.khutru.settings.Feature.LOANS,
    Routes.BUDGETS to app.khutru.settings.Feature.BUDGETS, Routes.RECURRING to app.khutru.settings.Feature.RECURRING,
    Routes.FORECAST to app.khutru.settings.Feature.FORECAST, Routes.PEOPLE to app.khutru.settings.Feature.SPENT_BY,
    Routes.TAGS to app.khutru.settings.Feature.TAGS, Routes.QUICK to app.khutru.settings.Feature.QUICK,
    Routes.INBOX to app.khutru.settings.Feature.SMS,
)

private val SETTINGS_SECTIONS = setOf("Data", "Settings")

/** Settings and data tools, moved off the More list to keep it short. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var sampleDialog by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { if (it == SAMPLE) sampleDialog = true else onNavigate(it) }
    androidx.compose.material3.Scaffold(topBar = {
        TopAppBar(navigationIcon = { androidx.compose.material3.IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Settings") })
    }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            SectionHeader("App")
            moreEntries.filter { it.section == "Settings" }.forEach { EntryRow(it, open) }
            SectionHeader("Your data")
            moreEntries.filter { it.section == "Data" }.forEach { EntryRow(it, open) }
        }
    }
    if (sampleDialog) SampleDataDialog { sampleDialog = false }
}

private fun String.matches(q: String) = q.split(' ').filter { it.isNotBlank() }.all { contains(it, ignoreCase = true) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(onNavigate: (String) -> Unit, contentPadding: PaddingValues) {
    // Starts empty each time More is opened, so an old search never hides the list.
    var query by remember { mutableStateOf("") }
    var sampleDialog by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { if (it == SAMPLE) sampleDialog = true else onNavigate(it) }
    val features = app.khutru.settings.LocalFeatures.current
    fun on(route: String) = routeFeature[route]?.let { features[it] } ?: true
    val moreEntries = moreEntries.filter { on(it.route) }
    val settingHits = settingHits.filter { on(it.route) }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(title = { Text("More", fontWeight = FontWeight.Bold) })
        CompactSearchField(query, { query = it }, placeholder = "Search settings and tools", autoFocus = false,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val q = query.trim()
            if (q.isEmpty()) {
                // Everyday tools here; app settings and data (sync, backup, imports) live on one Settings page.
                moreEntries.filter { it.section !in SETTINGS_SECTIONS }.groupBy { it.section }.forEach { (section, entries) ->
                    SectionHeader(section)
                    entries.forEach { e -> EntryRow(e, open) }
                }
                SectionHeader("App")
                EntryRow(MoreEntry("App", "Settings", "Appearance, security, features, sync, family, backup", Icons.Filled.Settings, Routes.SETTINGS), open)
            } else {
                // Title matches first, so "salary" opens Salary rather than the forecast that mentions salary.
                val entries = moreEntries.filter { "${it.title} ${it.subtitle} ${it.keywords}".matches(q) }.sortedBy { if (it.title.matches(q)) 0 else 1 }
                val hits = settingHits.filter { "${it.title} ${it.where} ${it.keywords}".matches(q) }
                entries.forEach { e -> EntryRow(e, open) }
                hits.forEach { h ->
                    val icon = moreEntries.firstOrNull { it.route == h.route }?.icon ?: Icons.Filled.Settings
                    ListItem(
                        modifier = Modifier.clickable { open(h.route) },
                        leadingContent = { Icon(icon, null) },
                        headlineContent = { Text(h.title) },
                        supportingContent = { Text("In ${h.where}") },
                    )
                }
                if (entries.isEmpty() && hits.isEmpty()) Text("Nothing matches \"$q\".", Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (sampleDialog) SampleDataDialog { sampleDialog = false }
}

@Composable
private fun EntryRow(e: MoreEntry, open: (String) -> Unit) = ListItem(
    modifier = Modifier.clickable { open(e.route) },
    leadingContent = { Icon(e.icon, null) },
    headlineContent = { Text(e.title) },
    supportingContent = { Text(e.subtitle) },
)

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
                if (app.khutru.BuildConfig.DEBUG) {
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
