package app.khutru.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest

data class AccountRow(val account: AccountEntity, val balance: Long, val shared: Boolean = false)

data class HomeState(
    val accounts: List<AccountRow> = emptyList(),
    val available: Long = 0,
    val netWorth: Long = 0,
    val trend: List<app.khutru.core.report.FlowBucket> = emptyList(),
    val monthIncome: Long = 0,
    val monthExpense: Long = 0,
    /** Balances in currencies other than the home currency (not summed until FX rates exist). */
    val otherCurrencies: List<Pair<String, Long>> = emptyList(),
    val due: List<TxnWithLines> = emptyList(),
    val recent: List<TxnWithLines> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    /** "Salary for Mangsir received?" on Home; null when there is nothing to ask. */
    data class SalaryPrompt(val month: String, val takeHome: Long, val tax: Long, val currency: String)
    private val salaryTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    val salaryPrompt: kotlinx.coroutines.flow.StateFlow<SalaryPrompt?> =
        combine(c.salary.profile, salaryTick, c.txns.due) { p, _, _ -> p }
            .mapLatest { p ->
                if (!c.salary.shouldAsk(p)) null else {
                    val today = LocalDate.now(zone)
                    val split = c.salary.split(p)
                    val tax = c.salary.taxFor(p, today)
                    SalaryPrompt(if (p.payCalendar == "AD") today.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
                        else app.khutru.core.calendar.BsNames.monthName(app.khutru.core.calendar.BsDate.fromLocalDate(today).month),
                        split.netTakeHome - tax, tax, c.settings.display.first().homeCurrency)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val salaryMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun salaryReceived() = viewModelScope.launch {
        salaryMessage.value = try {
            c.salary.record(c.salary.profile.first(), LocalDate.now(zone)); "Salary recorded: income, SSF/CIT and tax entries added."
        } catch (e: app.khutru.data.SalaryException) { e.message }
        salaryTick.value++
    }

    fun salaryNotYet() = viewModelScope.launch {
        val p = c.salary.profile.first()
        c.salary.save(p.copy(snoozedUntil = LocalDate.now(zone).plusDays(1).toEpochDay()))
    }

    private val zone = ZoneId.systemDefault()
    private val recentFrom = LocalDate.now(zone).minusDays(40).atStartOfDay(zone).toInstant().toEpochMilli()
    private val trendFrom = LocalDate.now(zone).minusDays(200).atStartOfDay(zone).toInstant().toEpochMilli()

    private data class Inputs(
        val accounts: List<AccountEntity>, val balances: List<app.khutru.data.db.AccountBalance>,
        val due: List<TxnWithLines>, val recent: List<TxnWithLines>, val cats: List<CategoryEntity>,
        /** Entry headers (no lines) for the 6-month trend and this month's totals: cheap even with years of history. */
        val headers: List<app.khutru.data.db.TxnEntity>,
    )

    private val inputs = combine(
        combine(c.accounts.accounts, c.accounts.balances, c.txns.due) { a, b, d -> Triple(a, b, d) },
        c.db.txns().observeLatest(recentFrom, 8), c.categories.categories, c.db.txns().observePostedSince(trendFrom),
    ) { (a, b, d), r, cats, h -> Inputs(a, b, d, r, cats, h) }

    val budgets: StateFlow<List<app.khutru.data.BudgetCard>> = c.budgets.cards(c.categories.categories)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val inboxCount: StateFlow<Int> = c.capture.inbox.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val born = System.nanoTime()
    val state: StateFlow<HomeState> = combine(inputs, c.settings.display, c.sync.state) { i, display, sync -> app.khutru.perf("home ${i.headers.size} headers, ${(System.nanoTime() - born) / 1_000_000} ms after open") {
        val accounts = i.accounts; val balances = i.balances; val due = i.due; val cats = i.cats
        val recent = i.recent
        val bal = balances.associate { it.accountId to it.balance }
        val active = accounts.filter { !it.archived }
        // Accounts a family member shared with this user are marked, so they are not mistaken for one's own.
        val rows = active.map { AccountRow(it, bal[it.id] ?: it.openingBalance, shared = sync.signedIn && it.ownerId != sync.userId) }
        val home = display.homeCurrency
        val homeRows = rows.filter { it.account.currency == home }
        val available = homeRows.filter { !it.account.locked && it.account.kind == AccountKind.NORMAL }.sumOf { it.balance }
        val netWorth = homeRows.sumOf { it.balance }
        val today = LocalDate.now(zone)
        val firstOfMonth = if (display.calendar == app.khutru.core.calendar.CalendarMode.BS)
            app.khutru.core.calendar.BsDate.fromLocalDate(today).firstDayOfMonth().toLocalDate() else today.withDayOfMonth(1)
        val monthStart = firstOfMonth.atStartOfDay(zone).toInstant().toEpochMilli()
        val month = i.headers.filter { it.date >= monthStart }
        val homeIds = homeRows.map { it.account.id }.toSet()
        HomeState(
            accounts = rows,
            available = available,
            netWorth = netWorth,
            trend = app.khutru.data.CashFlowTrend.monthly(i.headers,
                homeRows.filter { !it.account.locked && it.account.kind == AccountKind.NORMAL }.map { it.account.id }.toSet(),
                app.khutru.core.calendar.PeriodCalculator(display.calendar), today, zone),
            monthIncome = month.filter { it.type == TxnType.INCOME && it.accountId in homeIds }.sumOf { it.amount },
            monthExpense = month.filter { it.type == TxnType.EXPENSE && it.accountId in homeIds }.sumOf { it.amount },
            otherCurrencies = rows.filter { it.account.currency != home }.groupBy { it.account.currency }
                .map { (ccy, list) -> ccy to list.sumOf { it.balance } },
            due = due,
            recent = recent.take(8),
            categories = cats.associateBy { it.id },
            accountNames = accounts.associate { it.id to it.name },
            accountCurrency = accounts.associate { it.id to it.currency },
        ) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun post(id: String) = viewModelScope.launch { c.txns.post(id) }
    fun skip(id: String) = viewModelScope.launch { c.txns.skip(id) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { HomeViewModel(container()) } }
    }
}
