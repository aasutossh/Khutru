package app.khutru.ui.accounts

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.material3.Button
import java.time.ZoneId
import java.time.LocalDate
import java.time.Instant
import app.khutru.core.loan.CreditCardCycle
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

/** A transaction with the account's balance right after it (cashbook / daybook view). */
data class LedgerRow(val txn: TxnWithLines, val balanceAfter: Long)

data class AccountDetailState(
    val account: AccountEntity? = null,
    val balance: Long = 0,
    val rows: List<LedgerRow> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val card: CardCycleInfo? = null,
    val trend: List<app.khutru.core.report.FlowBucket> = emptyList(),
    /** True when older entries exist before the months shown. */
    val hasOlder: Boolean = false,
    /** The rows after search, filters and sort; [rows] keeps them all for the balance. */
    val shown: List<LedgerRow> = emptyList(),
    val query: String = "",
    val filter: app.khutru.ui.txn.ActivityFilter = app.khutru.ui.txn.ActivityFilter(),
    val personFilter: String? = null,
    val sort: app.khutru.ui.txn.EntrySort = app.khutru.ui.txn.EntrySort.NEWEST,
    val choices: app.khutru.ui.txn.FilterChoices = app.khutru.ui.txn.FilterChoices(emptyMap(), emptyList(), emptyList(), emptyList()),
)

/** Credit card bill status from the statement/due days. Amounts are positive minor units owed. */
data class CardCycleInfo(
    val periodStart: LocalDate, val periodEnd: LocalDate, val spentThisPeriod: Long,
    val lastStatement: LocalDate, val statementOwed: Long, val paidSince: Long, val dueDate: LocalDate,
) {
    val leftToPay: Long get() = (statementOwed - paidSince).coerceAtLeast(0)
}

class AccountDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val accountId: String = checkNotNull(handle["id"])

    /** Months of entries listed; older history enters as the balance before them. "Show older" adds 12. */
    private val months = MutableStateFlow(12L)
    fun showOlder() = months.update { it + 12 }

    private val zone = ZoneId.systemDefault()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val window = months.flatMapLatest { m ->
        val from = LocalDate.now(zone).withDayOfMonth(1).minusMonths(m - 1).atStartOfDay(zone).toInstant().toEpochMilli()
        combine(c.txns.observeRange(accountId, from, Long.MAX_VALUE), c.db.accounts().observeBalancesBefore(from),
            c.db.txns().countBefore(accountId, from)) { t, b, older -> Triple(t, b.firstOrNull { it.accountId == accountId }?.balance, older > 0) }
    }

    /** Search, sort and filters on this account's entries. */
    private val search = MutableStateFlow("")
    private val filter = MutableStateFlow(app.khutru.ui.txn.ActivityFilter())
    private val person = MutableStateFlow<String?>(null)
    private val sort = MutableStateFlow(app.khutru.ui.txn.EntrySort.NEWEST)
    fun setSearch(q: String) { search.value = q }
    fun setFilter(f: app.khutru.ui.txn.ActivityFilter) { filter.value = f }
    fun setPerson(p: String?) { person.value = p }
    fun setSort(o: app.khutru.ui.txn.EntrySort) { sort.value = o }
    fun clearTools() { filter.value = app.khutru.ui.txn.ActivityFilter(); person.value = null; sort.value = app.khutru.ui.txn.EntrySort.NEWEST }
    private val tools = combine(search, filter, person, sort, app.khutru.ui.txn.filterLookups(c, filter)) { q, f, p, o, l -> Tools(q, f, p, o, l.first, l.second) }
    private data class Tools(val q: String, val f: app.khutru.ui.txn.ActivityFilter, val person: String?, val sort: app.khutru.ui.txn.EntrySort,
                             val tagged: Set<String>, val withReceipt: Set<String>)

    private val base: kotlinx.coroutines.flow.Flow<AccountDetailState> = combine(
        c.accounts.accounts, window, c.categories.categories, c.settings.display,
    ) { accs, (txns, before, hasOlder), cats, disp -> app.khutru.perf("account ${txns.size} entries") {
        val acc = accs.firstOrNull { it.id == accountId }
        // Running balance: walk oldest → newest from the balance before the window, then show newest first.
        var running = before ?: acc?.openingBalance ?: 0
        val start = running
        val asc = txns.sortedWith(compareBy({ it.txn.date }, { it.txn.createdAt }))
        val rows = asc.map { t ->
            running += signedFor(t, accountId)
            LedgerRow(t, running)
        }.asReversed()
        AccountDetailState(acc, running, rows, cats.associateBy { it.id }, accs.associate { it.id to it.name },
            accs.associate { it.id to it.currency }, null,
            app.khutru.data.CashFlowTrend.monthly(asc.map { it.txn }, setOf(accountId), app.khutru.core.calendar.PeriodCalculator(disp.calendar), LocalDate.now(zone), zone),
            hasOlder = hasOlder).let { st -> st.copy(card = acc?.let { cardInfo(it, asc, LocalDate.now(zone), start) }) }
    } }

    // Filtering runs on the rows already built, so typing or tapping a filter does not redo the running balance.
    val state: StateFlow<AccountDetailState> = combine(base, tools, c.people.spenders, c.tags.tags) { st, t, people, tags ->
        val f = t.f
        val known = st.categories.keys
        val catSet = app.khutru.ui.txn.ActivityFilter.categorySet(f.categories, st.categories.values.toList())
        val personNames = people.associate { it.id to it.name }
        val q = t.q.trim()
        val kept = st.rows.filter { r ->
            val x = r.txn.txn
            app.khutru.ui.txn.ActivityFilter.counted(r.txn, f, catSet, known, t.tagged, t.withReceipt) != null &&
                when (t.person) { null -> true; app.khutru.ui.txn.NOT_SET -> x.type == TxnType.EXPENSE && x.spentBy == null; else -> x.spentBy == t.person } &&
                (q.isEmpty() || (listOf(x.title, x.note ?: "", x.spentBy?.let { personNames[it] } ?: "", x.toAccountId?.let { st.accountNames[it] } ?: "") +
                    r.txn.lines.mapNotNull { l -> l.categoryId?.let { st.categories[it]?.name } }).any { it.contains(q, ignoreCase = true) })
        }
        val shown = when (t.sort) {
            app.khutru.ui.txn.EntrySort.NEWEST -> kept
            app.khutru.ui.txn.EntrySort.OLDEST -> kept.asReversed()
            app.khutru.ui.txn.EntrySort.LARGEST -> kept.sortedByDescending { it.txn.txn.amount }
            app.khutru.ui.txn.EntrySort.SMALLEST -> kept.sortedBy { it.txn.txn.amount }
        }
        st.copy(shown = shown, query = t.q, filter = f, personFilter = t.person, sort = t.sort,
            choices = app.khutru.ui.txn.FilterChoices(st.categories, emptyList(), people, tags))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountDetailState())

    fun correctBalance(target: Long, note: String?) = viewModelScope.launch {
        c.accounts.correctBalance(accountId, target, note, c.txns)
    }

    private fun cardInfo(a: AccountEntity, asc: List<TxnWithLines>, today: LocalDate, start: Long): CardCycleInfo? {
        if (a.kind != AccountKind.CREDIT_CARD) return null
        val cycle = CreditCardCycle(a.statementDay ?: return null, a.dueDay ?: return null)
        fun day(t: TxnWithLines) = Instant.ofEpochMilli(t.txn.date).atZone(zone).toLocalDate()
        val period = cycle.periodFor(today)
        val lastStatement = period.start.minusDays(1)
        val balanceAtStatement = start + asc.filter { !day(it).isAfter(lastStatement) }.sumOf { signedFor(it, a.id) }
        val after = asc.filter { day(it).isAfter(lastStatement) }
        return CardCycleInfo(
            periodStart = period.start, periodEnd = period.end,
            spentThisPeriod = after.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount },
            lastStatement = lastStatement, statementOwed = (-balanceAtStatement).coerceAtLeast(0),
            paidSince = after.filter { it.txn.type == TxnType.TRANSFER && it.txn.toAccountId == a.id }.sumOf { it.txn.toAmount ?: it.txn.amount },
            dueDate = cycle.dueDateFor(lastStatement),
        )
    }

    companion object {
        fun signedFor(t: TxnWithLines, accountId: String): Long {
            val x = t.txn
            return when (x.type) {
                TxnType.INCOME -> x.amount
                TxnType.EXPENSE -> -x.amount
                TxnType.ADJUSTMENT -> x.amount
                TxnType.TRANSFER -> if (x.toAccountId == accountId) (x.toAmount ?: x.amount) else -x.amount
            }
        }
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { AccountDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun AccountDetailScreen(
    onBack: () -> Unit, onEdit: (String) -> Unit, onOpenTxn: (String) -> Unit,
    onPayBill: (cardId: String, amount: Long) -> Unit = { _, _ -> },
    onReconcile: (String) -> Unit = {},
    /** Opens the Entries list for a ready route (Routes.entries). */
    onOpenEntries: (String) -> Unit = {},
    vm: AccountDetailViewModel = viewModel(factory = AccountDetailViewModel.Factory),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val a = s.account ?: return
    val ccy = d.currency(a.currency)
    var correcting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    // The search box shows only once the search icon (by Entries) is tapped.
    var searchOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    fun closeSearch() { vm.setSearch(""); searchOpen = false }
    androidx.activity.compose.BackHandler(enabled = searchOpen) { closeSearch() }
    val isCard = a.kind == AccountKind.CREDIT_CARD

    KPage(
        title = a.name,
        subtitle = a.institution,
        onBack = onBack,
        actions = {
            IconButton(onClick = { onEdit(a.id) }) { Icon(Icons.Filled.Edit, t("Edit account")) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, t("More actions")) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(t("Check against bank")) }, leadingIcon = { Icon(Icons.Filled.FactCheck, null) },
                        onClick = { menu = false; onReconcile(a.id) })
                    DropdownMenuItem(text = { Text(t("Correct balance")) }, leadingIcon = { Icon(Icons.Filled.Tune, null) },
                        onClick = { menu = false; correcting = true })
                }
            }
        },
    ) {
        item(key = "balance") {
            KCard {
                Text(if (isCard) t("Owed") else t("Balance"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(if (isCard) -s.balance else s.balance, ccy), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (isCard && a.creditLimit != null) {
                    Text(t("Available {0} of {1}", d.money(a.creditLimit + s.balance, ccy), d.money(a.creditLimit, ccy)),
                        style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.reconciledAt?.let { t("Checked against the bank {0}", d.date(it)) } ?: t("Not checked against the bank yet"),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { onReconcile(a.id) }) { Text(t("Check")) }
                }
            }
        }
        s.card?.let { cc ->
            item(key = "card-bill") {
                KCard {
                    val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), cc.dueDate)
                    if (cc.leftToPay > 0) {
                        KCardTitle(t("Bill due {0}", d.date(cc.dueDate)) + " · " +
                            (if (days >= 0) tCount(days.toInt(), "{0} day left", "{0} days left") else t("overdue")))
                        Text(t("Left to pay {0}", d.money(cc.leftToPay, ccy)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                            color = if (days < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
                        Text(t("Statement of {0}: {1}", d.date(cc.lastStatement), d.money(cc.statementOwed, ccy)) +
                            (if (cc.paidSince > 0) " · " + t("paid {0}", d.money(cc.paidSince, ccy)) else ""), style = MaterialTheme.typography.bodyMedium)
                    } else KCardTitle(t("Last statement is paid"), t("Statement of {0}", d.date(cc.lastStatement)))
                    Text(t("This cycle {0} – {1}: spent {2}", d.shortDate(cc.periodStart), d.shortDate(cc.periodEnd), d.money(cc.spentThisPeriod, ccy)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { onPayBill(a.id, if (cc.leftToPay > 0) cc.leftToPay else (-s.balance).coerceAtLeast(0)) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("Pay bill")) }
                }
            }
        }
        if (s.trend.isNotEmpty()) item(key = "trend") {
            // A month's bars open everything in and out of this account that month.
            app.khutru.ui.reports.CashFlowTrendCard(s.trend, ccy, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { b, _ ->
                onOpenEntries(app.khutru.ui.reports.entriesRoute(a.name + " · " + d.month(b.period.start), b.period.range, account = a.id))
            }
        }
        val tools = app.khutru.ui.txn.toolCount(s.filter, s.personFilter, s.sort)
        item(key = "entries-h") {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { KSectionLabel(t("Entries")) }
                if (s.rows.isNotEmpty()) {
                    app.khutru.ui.txn.SearchToggle(searchOpen, onOpen = { searchOpen = true }, onClose = ::closeSearch, label = t("Search {0}", a.name))
                    app.khutru.ui.txn.FilterButton(tools) { filtering = true }
                }
            }
        }
        if (s.rows.isNotEmpty() && searchOpen) item(key = "entries-search") {
            app.khutru.ui.txn.CompactSearchField(s.query, vm::setSearch, placeholder = t("Search {0}", a.name), autoFocus = s.query.isBlank(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (tools > 0) item(key = "entries-tools") {
            app.khutru.ui.txn.ActiveFilterChips(s.filter, s.personFilter, s.sort, s.choices, onOpen = { filtering = true },
                onFilter = vm::setFilter, onPerson = vm::setPerson, onSort = vm::setSort, onClear = vm::clearTools)
        }
        if (s.shown.isEmpty()) item(key = "entries-empty") {
            KCard {
                Text(if (s.rows.isEmpty()) t("No entries yet") else t("No entry matches"), style = MaterialTheme.typography.titleMedium)
            }
        }
        val last = s.shown.lastIndex
        itemsIndexed(s.shown, key = { _, r -> r.txn.txn.id }) { i, r ->
            // Rows sit in one long white card: rounded at the first and last row only.
            Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(
                topStart = if (i == 0) 24.dp else 0.dp, topEnd = if (i == 0) 24.dp else 0.dp,
                bottomStart = if (i == last) 24.dp else 0.dp, bottomEnd = if (i == last) 24.dp else 0.dp,
            )).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(top = if (i == 0) 8.dp else 0.dp, bottom = if (i == last) 8.dp else 0.dp)) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(surface = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                    TxnRow(r.txn, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(r.txn.txn.id) },
                        perspectiveAccountId = a.id)
                }
                Text(t("Balance {0}", d.money(r.balanceAfter, ccy)), Modifier.fillMaxWidth().padding(end = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End,
                    color = if (r.balanceAfter < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (s.hasOlder) item(key = "older") {
            TextButton(onClick = vm::showOlder, modifier = Modifier.fillMaxWidth().padding(8.dp)) { Text(t("Show older entries")) }
        }
    }

    // The account is fixed here, so no account filter.
    if (filtering) app.khutru.ui.txn.EntryFilterSheet(s.filter, s.personFilter, s.sort, s.choices, onDismiss = { filtering = false },
        onFilter = vm::setFilter, onPerson = vm::setPerson, onSort = vm::setSort, onClear = vm::clearTools, showAccount = false)
    if (correcting) CorrectBalanceDialog(
        currentLabel = d.money(s.balance, ccy),
        currencyCode = ccy.code,
        onDismiss = { correcting = false },
        onConfirm = { text, note ->
            val target = MoneyParser.parse(text, Currencies.find(a.currency) ?: Currencies.NPR)
            if (target != null) { vm.correctBalance(target, note); correcting = false }
        },
    )
}

@Composable
private fun CorrectBalanceDialog(currentLabel: String, currencyCode: String, onDismiss: () -> Unit, onConfirm: (String, String?) -> Unit) {
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    app.khutru.ui.components.KSheet(t("Correct balance"), onDismiss = onDismiss, primaryLabel = t("Correct"),
        primaryEnabled = text.isNotBlank(), unsaved = text.isNotEmpty() || note.isNotEmpty(),
        onPrimary = { onConfirm(text, note.ifBlank { null }) }) {
        Text(t("Khutru shows {0}. Enter the real balance; the difference is recorded as a correction, not as income or expense.", currentLabel),
            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(t("Actual balance ({0})", currencyCode)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text(t("Note (optional)")) }, singleLine = true)
    }
}
