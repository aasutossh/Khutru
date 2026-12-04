package app.khutru.ui.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.khutru.data.db.AccountKind
import app.khutru.ui.components.AmountText
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.components.SectionHeader
import app.khutru.ui.components.colorOf
import app.khutru.ui.txn.TxnRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddAccount: () -> Unit,
    onOpenAccount: (String) -> Unit,
    onOpenTxn: (String) -> Unit,
    onSeeAllActivity: () -> Unit,
    onTogglePrivacy: () -> Unit,
    contentPadding: PaddingValues,
    onOpenInbox: () -> Unit = {},
    onOpenBudgets: () -> Unit = {},
    onOpenBudget: (String) -> Unit = {},
    onOpenSalary: () -> Unit = {},
    onOpenFocus: (kind: String, id: String) -> Unit = { _, _ -> },
    onOpenReports: () -> Unit = {},
    vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val inboxCount by vm.inboxCount.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val salary = vm.salaryPrompt.collectAsStateWithLifecycle().value.takeIf { features[app.khutru.settings.Feature.SALARY] }
    val salaryMsg by vm.salaryMessage.collectAsStateWithLifecycle()
    val d = LocalDisplay.current

    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(
            title = { Text("Khutru", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = onTogglePrivacy) {
                    Icon(if (d.settings.privacyMode) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Privacy mode")
                }
            },
        )
        val AccountItem: @Composable (AccountRow) -> Unit = { row ->
                val a = row.account
                val tint = colorOf(a.color, MaterialTheme.colorScheme.primary)
                ListItem(
                    modifier = Modifier.clickable { onOpenAccount(a.id) },
                    leadingContent = { IconBadge(KIcons.forAccount(a.kind, a.subtype), tint) },
                    headlineContent = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        val parts = buildList {
                            if (row.shared) add("Shared with you")
                            a.institution?.let { add(it) }
                            if (a.locked) add("Locked")
                            if (a.kind == AccountKind.CREDIT_CARD && a.creditLimit != null)
                                add("Available " + d.money(a.creditLimit + row.balance, d.currency(a.currency), compact = true))
                        }
                        if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 1)
                    },
                    trailingContent = {
                        Text(d.money(row.balance, d.currency(a.currency)), style = MaterialTheme.typography.titleMedium,
                            color = if (row.balance < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
                    },
                )
                if (a.kind == AccountKind.CREDIT_CARD && a.creditLimit != null && a.creditLimit > 0) {
                    val used = (-row.balance).coerceAtLeast(0).toFloat() / a.creditLimit
                    LinearProgressIndicator(progress = { used.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp, bottom = 8.dp))
                }
            }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item { SpendCard(vm.spend.collectAsStateWithLifecycle().value, state, onOpenFocus, onOpenReports) }

            salary?.let { sp -> item(key = "salary") {
                androidx.compose.material3.Card(
                    colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).animateItem(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("${sp.month} salary received?", style = MaterialTheme.typography.titleSmall)
                        Text("Take-home ${d.money(sp.takeHome, d.currency(sp.currency))}" + (if (sp.tax > 0) " after ${d.money(sp.tax, d.currency(sp.currency))} tax" else "") +
                            ". Records the salary, SSF/CIT and tax.", style = MaterialTheme.typography.bodySmall)
                        androidx.compose.foundation.layout.Row {
                            androidx.compose.material3.Button(onClick = vm::salaryReceived) { Text("Received") }
                            TextButton(onClick = vm::salaryNotYet) { Text("Not yet") }
                            TextButton(onClick = onOpenSalary) { Text("Bonus / change") }
                        }
                    }
                }
            } }
            salaryMsg?.let { m -> item {
                Text(m, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                androidx.compose.runtime.LaunchedEffect(m) { kotlinx.coroutines.delay(4000); vm.salaryMessage.value = null }
            } }

            if (inboxCount > 0 && features[app.khutru.settings.Feature.SMS]) item {
                androidx.compose.material3.Card(
                    onClick = onOpenInbox,
                    colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Sms, null)
                        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
                        Text("$inboxCount bank SMS to review", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }

            if (state.due.isNotEmpty() && features[app.khutru.settings.Feature.RECURRING]) {
                item { SectionHeader("Due (${state.due.size})") }
                items(state.due, key = { "due-" + it.txn.id }) { t ->
                    androidx.compose.foundation.layout.Box(Modifier.animateItem()) { DueRow(
                        title = t.txn.title.ifBlank { "Recurring" },
                        subtitle = d.date(t.txn.date),
                        amount = { AmountText(t.txn.amount, t.txn.type, d.currency(state.accountCurrency[t.txn.accountId])) },
                        onPost = { vm.post(t.txn.id) }, onSkip = { vm.skip(t.txn.id) }, onOpen = { onOpenTxn(t.txn.id) },
                    ) }
                }
            }

            if (budgets.isNotEmpty() && features[app.khutru.settings.Feature.BUDGETS]) {
                item { SectionHeader("Budgets", action = { TextButton(onClick = onOpenBudgets) { Text("All") } }) }
                items(budgets.filter { it.progress.status != app.khutru.core.budget.BudgetStatus.ENDED }.take(3), key = { "b-" + it.budget.id }) { b ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        app.khutru.ui.budgets.BudgetCardView(b) { onOpenBudget(b.budget.id) }
                    }
                }
            }

            item { SectionHeader("Accounts", action = { TextButton(onClick = onAddAccount) { Text("Add") } }) }
            if (state.accounts.isEmpty() && state.loaded) {
                item {
                    EmptyState(Icons.Filled.AccountBalanceWallet, "No accounts yet",
                        "Add your cash, bank, eSewa or Khalti accounts to start tracking.",
                        action = { FilledTonalButton(onClick = onAddAccount) { Text("Add account") } })
                }
            }
            val visible = state.accounts.filter { features[app.khutru.settings.Feature.LOANS] || it.account.kind != AccountKind.LOAN }
            val (theirs, mine) = visible.partition { it.account.excludeFromReports }
            items(mine, key = { it.account.id }) { row -> AccountItem(row) }
            if (theirs.isNotEmpty()) {
                item {
                    SectionHeader("Held for others")
                    Text("Family members' money you look after: not counted in your spending.", Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(theirs, key = { it.account.id }) { row -> AccountItem(row) }
            }

            if (state.trend.isNotEmpty()) item {
                app.khutru.ui.reports.CashFlowTrendCard(state.trend, LocalDisplay.current.home, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            item { SectionHeader("Recent", action = { TextButton(onClick = onSeeAllActivity) { Text("See all") } }) }
            if (state.recent.isEmpty()) {
                item { Text("No transactions in the last 30 days.", Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(state.recent, key = { it.txn.id }) { t ->
                androidx.compose.foundation.layout.Box(Modifier.animateItem()) {
                    TxnRow(t, state.categories, state.accountNames, state.accountCurrency, onClick = { onOpenTxn(t.txn.id) })
                }
            }
        }
    }
}

/**
 * Home's headline: what was spent this month against the same days of last month, split by category or by person
 * (tap a row for its report). Balances are in the Accounts list below.
 */
@Composable
private fun SpendCard(s: SpendSummary?, state: HomeState, onOpenFocus: (String, String) -> Unit, onOpenReports: () -> Unit) {
    val d = LocalDisplay.current
    val features = app.khutru.settings.LocalFeatures.current
    // Worth a switch only when spending is split between at least two (people, or "not set").
    val showPeople = features[app.khutru.settings.Feature.SPENT_BY] && (s?.byPerson?.count { it.amount > 0 } ?: 0) >= 2
    var byPerson by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val onCard = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable(onClick = onOpenReports),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s == null) { Text("Spent this month", style = MaterialTheme.typography.labelLarge, color = onCard); return@Column }
            Text("Spent in " + d.month(s.monthStart), style = MaterialTheme.typography.labelLarge, color = onCard)
            Text(d.money(s.spent.rupees()), style = MaterialTheme.typography.displaySmall, color = onCard, fontWeight = FontWeight.Bold)
            val diff = s.spent - s.lastMonthSameDays
            if (s.lastMonthSameDays > 0) Text(
                (if (diff <= 0) "${d.money((-diff).rupees())} less" else "${d.money(diff.rupees())} more") + " than the same days last month",
                style = MaterialTheme.typography.bodyMedium, color = if (diff > 0) MoneyColors.expense() else onCard)
            if (state.monthIncome > 0) Text("Came in: " + d.money(state.monthIncome.rupees()), style = MaterialTheme.typography.bodySmall, color = onCard)
            val rows = (if (byPerson && showPeople) s.byPerson else s.byCategory).filter { it.amount > 0 }
            if (rows.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                if (showPeople) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chipColors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        labelColor = onCard)
                    androidx.compose.material3.FilterChip(!byPerson, { byPerson = false }, label = { Text("By category") }, colors = chipColors)
                    androidx.compose.material3.FilterChip(byPerson, { byPerson = true }, label = { Text("By person") }, colors = chipColors)
                }
                val shown = rows.take(4)
                val rest = rows.drop(4).sumOf { it.amount }
                val total = rows.sumOf { it.amount }.coerceAtLeast(1)
                (shown + if (rest > 0) listOf(SpendRow(null, "Everything else", rest)) else emptyList()).forEachIndexed { i, r ->
                    val kind = if (byPerson && showPeople) "person" else "category"
                    val canOpen = r.id != null && r.name != "Everything else"
                    Column(Modifier.fillMaxWidth().clickable(enabled = canOpen) { r.id?.let { onOpenFocus(kind, it) } }.padding(vertical = 4.dp)) {
                        Row {
                            Text(r.name, Modifier.weight(1f), color = onCard, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(d.money(r.amount.rupees()) + "  " + d.percent(r.amount.toDouble() / total), color = onCard, fontWeight = FontWeight.SemiBold)
                        }
                        val color = r.color?.let { androidx.compose.ui.graphics.Color(it) } ?: app.khutru.ui.reports.ChartPalette[i % app.khutru.ui.reports.ChartPalette.size]
                        androidx.compose.material3.LinearProgressIndicator(progress = { r.amount.toFloat() / total }, Modifier.fillMaxWidth().padding(top = 3.dp),
                            color = color, trackColor = onCard.copy(alpha = 0.12f), drawStopIndicator = {})
                    }
                }
            } else Text("Nothing spent yet this month.", style = MaterialTheme.typography.bodyMedium, color = onCard)
        }
    }
}


@Composable
private fun DueRow(title: String, subtitle: String, amount: @Composable () -> Unit, onPost: () -> Unit, onSkip: () -> Unit, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onOpen)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                amount()
            }
            OutlinedButton(onClick = onSkip) { Text("Skip") }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onPost) { Text("Post") }
        }
    }
}


/** Whole rupees for headline figures (paisa only add noise there). */
private fun Long.rupees(): Long = (this + 50) / 100 * 100
