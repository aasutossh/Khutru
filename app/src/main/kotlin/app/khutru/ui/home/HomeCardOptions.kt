package app.khutru.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.core.calendar.DateRange
import app.khutru.data.BudgetCard
import app.khutru.data.db.AccountKind
import app.khutru.ui.components.Display
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDateRangePickerDialog
import app.khutru.ui.components.KField
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.KSheetOption
import app.khutru.ui.components.KSheetOptions
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import app.khutru.ui.reports.BalanceLine
import app.khutru.ui.reports.entriesRoute

/**
 * Home's "Balance over time" card: the chosen accounts' total day by day as a line (see [HomeViewModel.balanceLine]).
 * Dragging across reads off a day; a tap opens that day's entries, or the account when the line is one account.
 */
@Composable
internal fun BalanceLineWidget(vm: HomeViewModel, layout: HomeLayout, accountNames: Map<String, String>,
                               onOpenAccount: (String) -> Unit, onOpenEntries: (String) -> Unit) {
    val s by vm.balanceLine.collectAsStateWithLifecycle()
    val series = s ?: return
    val d = LocalDisplay.current
    val ccy = d.currency(series.currency)
    val o = layout.balanceLine()
    val who = when {
        series.accountId != null -> accountNames[series.accountId] ?: tCount(1, "{0} account", "{0} accounts")
        o.accounts == null -> t("Everyday accounts")
        else -> tCount(series.accountCount, "{0} account", "{0} accounts")
    }
    KCard {
        val last = series.balances.lastOrNull()
        KCardTitle(t("Balance over time"), periodLabel(o, series.range, d) + " · " + who, action = last?.let { l ->
            {
                Column(horizontalAlignment = Alignment.End) {
                    Text(d.money(l, ccy, compact = true), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = if (l < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
                    val change = l - series.balances.first()
                    if (series.balances.size > 1 && change != 0L) Text((if (change > 0) "+" else "−") + d.money(kotlin.math.abs(change), ccy, compact = true),
                        style = MaterialTheme.typography.labelMedium, color = if (change > 0) MoneyColors.income() else MoneyColors.expense())
                }
            }
        })
        if (series.balances.isEmpty()) {
            Text(t("No accounts to show. Choose them in Edit home."), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@KCard
        }
        BalanceLine(series.dates, series.balances, ccy) { i ->
            val day = series.dates[i]
            series.accountId?.let(onOpenAccount) ?: onOpenEntries(entriesRoute(d.date(day), DateRange(day, day)))
        }
    }
}

/** "Past 30 days", "Mangsir 2083", "5 Kartik – 5 Mangsir". */
private fun periodLabel(o: BalanceLineOptions, range: DateRange, d: Display): String = when (o.time) {
    LineTime.MONTH -> d.month(range.start)
    LineTime.DAYS -> t("Past {0} days", o.days)
    LineTime.MONTHS -> t("Past {0} months", o.months)
    LineTime.RANGE -> d.shortDate(range.start) + " – " + d.shortDate(range.endInclusive)
}

/** A card's options (the ⋮ in Edit home). Each change is saved at once, so Home behind follows along. */
@Composable
internal fun CardOptionsSheet(
    w: HomeWidget, layout: HomeLayout, accounts: List<AccountRow>, budgets: List<BudgetCard>,
    onChange: (HomeLayout) -> Unit, onDismiss: () -> Unit,
) {
    fun save(m: Map<String, String>) = onChange(layout.withOptions(w, m))
    KSheet(title = t(w.title), onDismiss = onDismiss, primaryLabel = t("Done"), onPrimary = onDismiss) {
        when (w) {
            HomeWidget.BALANCE_LINE -> BalanceLineOptionsBody(layout.balanceLine(), accounts) { save(it.toMap()) }
            HomeWidget.CATEGORIES -> CategoryOptionsBody(layout.categoryOptions()) { save(it.toMap()) }
            HomeWidget.RECENT -> RecentOptionsBody(layout.recentOptions()) { save(it.toMap()) }
            HomeWidget.ACCOUNTS -> AccountsOptionsBody(layout.accountsOptions(), accounts) { save(it.toMap()) }
            HomeWidget.BUDGETS -> BudgetsOptionsBody(layout.budgetsOptions(), budgets) { save(it.toMap()) }
            else -> {}
        }
    }
}

@Composable
private fun OptionHeading(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 4.dp), style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary)

/** Tick boxes for picking several of [items] (id to name). */
@Composable
private fun TickList(items: List<Pair<String, String>>, chosen: Set<String>, onChange: (Set<String>) -> Unit) {
    Column {
        items.forEach { (id, name) ->
            val on = id in chosen
            fun flip() = onChange(if (on) chosen - id else chosen + id)
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Checkbox) { flip() }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(on, { flip() })
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A whole number typed in, saved as soon as it is a number from 1 to [max]. */
@Composable
private fun NumberField(value: Int, label: String, max: Int, onValue: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    KField(text, { s ->
        text = s.filter { it.isDigit() }.take(4)
        text.toIntOrNull()?.takeIf { it >= 1 }?.let { onValue(it.coerceAtMost(max)) }
    }, label, number = true, hint = if (text.toIntOrNull()?.takeIf { it >= 1 } == null) t("Type a number from 1") else null)
}

@Composable
private fun BalanceLineOptionsBody(o: BalanceLineOptions, accounts: List<AccountRow>, set: (BalanceLineOptions) -> Unit) {
    val d = LocalDisplay.current
    OptionHeading(t("Accounts"))
    val everyday = accounts.filter { BalanceSeries.everyday(it.account, d.home.code) }.map { it.account.id }.toSet()
    KToggleRow(t("All everyday accounts"), o.accounts == null,
        // Switching off starts from the accounts the line already adds up, to untick from there.
        { all -> set(o.copy(accounts = if (all) null else everyday)) },
        subtitle = t("Not cards, loans, locked funds or money held for others"))
    o.accounts?.let { chosen ->
        TickList(accounts.map { it.account.id to it.account.name }, chosen) { set(o.copy(accounts = it)) }
    }
    OptionHeading(t("Time"))
    var picking by remember { mutableStateOf(false) }
    KSheetOptions {
        KSheetOption(t("This month"), o.time == LineTime.MONTH, { set(o.copy(time = LineTime.MONTH)) })
        KSheetOption(t("Past days"), o.time == LineTime.DAYS, { set(o.copy(time = LineTime.DAYS)) }, detail = t("{0} days", o.days))
        KSheetOption(t("Past months"), o.time == LineTime.MONTHS, { set(o.copy(time = LineTime.MONTHS)) }, detail = t("{0} months", o.months))
        KSheetOption(t("Date range"), o.time == LineTime.RANGE, {
            if (o.from == null) picking = true else set(o.copy(time = LineTime.RANGE))
        }, detail = o.from?.let { f -> d.shortDate(f) + " – " + d.shortDate(o.to ?: java.time.LocalDate.now()) })
    }
    when (o.time) {
        LineTime.DAYS -> NumberField(o.days, t("Number of days"), BalanceLineOptions.MAX_DAYS) { set(o.copy(days = it)) }
        LineTime.MONTHS -> NumberField(o.months, t("Number of months"), BalanceLineOptions.MAX_MONTHS) { set(o.copy(months = it)) }
        LineTime.RANGE -> OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) { Text(t("Change dates")) }
        LineTime.MONTH -> {}
    }
    if (picking) {
        val today = java.time.LocalDate.now()
        KDateRangePickerDialog(o.from ?: today.minusDays(29), o.to ?: today, onDismiss = { picking = false }) { a, b ->
            picking = false
            set(o.copy(time = LineTime.RANGE, from = a, to = b))
        }
    }
}

@Composable
private fun CategoryOptionsBody(o: CategoryOptions, set: (CategoryOptions) -> Unit) {
    OptionHeading(t("Show"))
    KChoiceChips(listOf(false to t("Spending"), true to t("Money in")), o.income, { set(o.copy(income = it)) })
    OptionHeading(t("Time"))
    KSheetOptions {
        KSheetOption(t("This month"), o.period == SummaryPeriod.MONTH, { set(o.copy(period = SummaryPeriod.MONTH)) })
        KSheetOption(t("Last 30 days"), o.period == SummaryPeriod.DAYS_30, { set(o.copy(period = SummaryPeriod.DAYS_30)) })
        KSheetOption(t("This year"), o.period == SummaryPeriod.YEAR, { set(o.copy(period = SummaryPeriod.YEAR)) })
    }
}

@Composable
private fun RecentOptionsBody(o: RecentOptions, set: (RecentOptions) -> Unit) {
    OptionHeading(t("How many"))
    KChoiceChips(RecentOptions.COUNTS.map { it to tCount(it, "{0} entry", "{0} entries") }, o.count, { set(o.copy(count = it)) })
    KToggleRow(t("Hide transfers"), o.hideTransfers, { set(o.copy(hideTransfers = it)) },
        subtitle = t("Money moved between your own accounts"))
}

@Composable
private fun AccountsOptionsBody(o: AccountsOptions, accounts: List<AccountRow>, set: (AccountsOptions) -> Unit) {
    val features = app.khutru.settings.LocalFeatures.current
    val list = accounts.filter { features[app.khutru.settings.Feature.LOANS] || it.account.kind != AccountKind.LOAN }
    OptionHeading(t("Accounts"))
    KToggleRow(t("All accounts"), o.accounts == null, { all -> set(o.copy(accounts = if (all) null else list.map { it.account.id }.toSet())) })
    o.accounts?.let { chosen -> TickList(list.map { it.account.id to it.account.name }, chosen) { set(o.copy(accounts = it)) } }
    OptionHeading(t("Order"))
    KSheetOptions {
        KSheetOption(t("Your order"), o.sort == AccountSort.ORDER, { set(o.copy(sort = AccountSort.ORDER)) })
        KSheetOption(t("Name"), o.sort == AccountSort.NAME, { set(o.copy(sort = AccountSort.NAME)) })
        KSheetOption(t("Balance, largest first"), o.sort == AccountSort.BALANCE, { set(o.copy(sort = AccountSort.BALANCE)) })
    }
}

@Composable
private fun BudgetsOptionsBody(o: BudgetsOptions, budgets: List<BudgetCard>, set: (BudgetsOptions) -> Unit) {
    if (budgets.isEmpty()) {
        Text(t("No budgets yet."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    KToggleRow(t("The first three"), o.budgets == null, { first -> set(o.copy(budgets = if (first) null else budgets.take(3).map { it.budget.id }.toSet())) },
        subtitle = t("Switch off to choose which budgets show"))
    o.budgets?.let { chosen -> TickList(budgets.map { it.budget.id to it.budget.name }, chosen) { set(o.copy(budgets = it)) } }
}
