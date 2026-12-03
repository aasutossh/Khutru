package app.khutru.ui.more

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
import app.khutru.ui.Routes
import app.khutru.ui.components.SectionHeader

/** A destination listed on the More tab. Feature screens register here as they are built. */
data class MoreEntry(val section: String, val title: String, val subtitle: String, val icon: ImageVector, val route: String)

val moreEntries: List<MoreEntry> = listOf(
    MoreEntry("Planning", "Cash-flow forecast", "Money left after upcoming bills, EMIs and salary", Icons.AutoMirrored.Filled.TrendingUp, Routes.FORECAST),
    MoreEntry("Planning", "Salary, SSF & CIT", "Record payday with fund contributions and tax", Icons.Filled.Work, Routes.SALARY),
    MoreEntry("Planning", "Loans", "EMI, friend loans, money you lent", Icons.Filled.Handshake, Routes.LOANS),
    MoreEntry("Planning", "Budgets", "Monthly, yearly and festival budgets", Icons.Filled.Savings, Routes.BUDGETS),
    MoreEntry("Planning", "Recurring payments", "Rent, EMI, bills: shown as Due, you post them", Icons.Filled.EventRepeat, Routes.RECURRING),
    MoreEntry("Planning", "Categories", "Add, rename, archive or merge", Icons.Filled.Category, Routes.CATEGORIES),
    MoreEntry("Planning", "People", "Who spent it: family members for \"Spent by\"", Icons.Filled.People, Routes.PEOPLE),
    MoreEntry("Capture", "SMS inbox", "Bank SMS waiting for review", Icons.Filled.Sms, Routes.INBOX),
    MoreEntry("Data", "Sync & family", "Your own Supabase project: several phones, shared accounts", Icons.Filled.Sync, Routes.SYNC),
    MoreEntry("Data", "Backup & restore", "Save everything to one file, or restore it", Icons.Filled.Backup, Routes.BACKUP),
    MoreEntry("Data", "Import from Cashew", "Bring over accounts, categories and history", Icons.Filled.FileOpen, Routes.CASHEW),
    MoreEntry("Settings", "Appearance", "Theme, colours, calendar, digits", Icons.Filled.Palette, Routes.APPEARANCE),
    MoreEntry("Settings", "Security", "App lock, hide in recent apps", Icons.Filled.Lock, Routes.SECURITY),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(onNavigate: (String) -> Unit, contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(title = { Text("More", fontWeight = FontWeight.Bold) })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            moreEntries.groupBy { it.section }.forEach { (section, entries) ->
                SectionHeader(section)
                entries.forEach { e ->
                    ListItem(
                        modifier = Modifier.clickable { onNavigate(e.route) },
                        leadingContent = { Icon(e.icon, null) },
                        headlineContent = { Text(e.title) },
                        supportingContent = { Text(e.subtitle) },
                    )
                }
            }
        }
    }
}
