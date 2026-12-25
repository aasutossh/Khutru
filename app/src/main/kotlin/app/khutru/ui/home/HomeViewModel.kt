package app.khutru.ui.home

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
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
import app.khutru.logFirst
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
import app.khutru.ui.i18n.t

/** [counted]: in my totals (not someone else's money; a family member's shared account only if I count it). */
data class AccountRow(val account: AccountEntity, val balance: Long, val shared: Boolean = false, val counted: Boolean = !account.excludeFromReports)

/** One row of Home's spending summary: a top-level category or a person. */
data class SpendRow(val id: String?, val name: String, val amount: Long, val color: Int? = null)

/** This month's spending for Home: the total, the same days of last month, and its split by category and by person. */
data class SpendSummary(val monthStart: java.time.LocalDate, val spent: Long, val lastMonthSameDays: Long,
    val byCategory: List<SpendRow>, val byPerson: List<SpendRow>)

data class HomeState(
    val accounts: List<AccountRow> = emptyList(),
    /** Archived accounts (not loans: those are under Loans → Settled), to open and restore. */
    val archived: List<AccountEntity> = emptyList(),
    val available: Long = 0,
    val netWorth: Long = 0,
    /** Owed on borrowed loans (positive). Home shows net worth without it first, as a home loan with no house recorded
     *  would otherwise sink the whole figure. */
    val loansOwed: Long = 0,
    /** Owed to me by people I paid for, in the home currency (part of [netWorth]). */
    val owedToMe: Long = 0,
    val trend:List<app.khutru.core.report.FlowBucket> = emptyList(),
    val monthIncome: Long = 0,
    val monthExpense: Long = 0,
    /** Balances in currencies other than the home currency (not summed until FX rates exist). */
    val otherCurrencies: List<Pair<String, Long>> = emptyList(),
    val due: List<TxnWithLines> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    /** False until the database has answered, so "No accounts yet" does not flash on start. */
    val loaded: Boolean = false,
    /** This month's spending per day (index 0 = the 1st), for the daily-spending calendar. */
    val daily: List<Long> = emptyList(),
    /** Today's day of the month (1-based), so later days draw empty. */
    val dayOfMonth: Int = 0,
    /** Money in own accounts that are not locked funds (home currency). */
    val have: Long = 0,
    /** Locked funds (SSF, CIT…). */
    val locked: Long = 0,
    /** What is owed: loans and credit cards (a positive number). */
    val owe: Long = 0,
    /** Whether anything at all has been recorded (for Getting started). */
    val anyEntries: Boolean = false,
    /** This month's likely double entries: the same kind, account, amount and title on the same day. */
    val duplicates: List<DuplicateGroup> = emptyList(),
)

/** Entries that look entered twice ([count] of them), e.g. a bank SMS added by hand as well. */
data class DuplicateGroup(val title: String, val amount: Long, val accountId: String, val day: LocalDate, val count: Int)

/** Pure, so it can be tested: groups [entries] that share kind, account, amount, title and day. Transfers are left out. */
fun findDuplicates(entries: List<app.khutru.data.db.TxnEntity>, zone: ZoneId): List<DuplicateGroup> =
    entries.asSequence().filter { it.type == TxnType.EXPENSE || it.type == TxnType.INCOME }
        .groupBy { t -> listOf(t.type, t.accountId, t.amount, t.title.trim().lowercase(), java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate()) }
        .filterValues { it.size > 1 }
        .map { (_, v) -> val t = v.first(); DuplicateGroup(t.title.ifBlank { app.khutru.ui.i18n.t("Entry") }, t.amount, t.accountId,
            java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate(), v.size) }
        .sortedByDescending { it.day }

/** Next payday and what should land in the bank. */
data class Payday(val date: LocalDate, val takeHome: Long, val tax: Long, val currency: String)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val t0 = System.nanoTime().also { app.khutru.startupMark("home view model") }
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
                    val ne = app.khutru.ui.i18n.Lang.nepali
                    SalaryPrompt(if (p.payCalendar == "AD") today.month.getDisplayName(java.time.format.TextStyle.FULL,
                            if (ne) java.util.Locale.forLanguageTag("ne-NP") else java.util.Locale.ENGLISH)
                        else app.khutru.core.calendar.BsNames.monthName(app.khutru.core.calendar.BsDate.fromLocalDate(today).month,
                            if (ne) app.khutru.core.calendar.CalendarLanguage.NE else app.khutru.core.calendar.CalendarLanguage.EN),
                        split.netTakeHome - tax, tax, c.settings.display.first().homeCurrency)
                }
            }
            .logFirst("home salary prompt", t0)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val salaryMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun salaryReceived() = viewModelScope.launch {
        salaryMessage.value = try {
            c.salary.record(c.salary.profile.first(), LocalDate.now(zone)); t("Salary recorded: income, SSF/CIT and tax entries added.")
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
        val due: List<TxnWithLines>, val cats: List<CategoryEntity>,
        /** Entry headers (no lines) for the 6-month trend and this month's totals: cheap even with years of history. */
        val headers: List<app.khutru.data.db.TxnEntity>,
        /** My own "Owed to me" accounts: their balances are money people owe me. */
        val owedIds: Set<String> = emptySet(),
    )

    // Recent entries have their own flow (recentEntries), sized by the card's options.
    private val inputs = combine(
        combine(c.accounts.accounts.logFirst("home accounts", t0), c.accounts.balances.logFirst("home balances", t0),
            c.txns.due.logFirst("home due", t0)) { a, b, d -> Triple(a, b, d) },
        c.categories.categories.logFirst("home cats", t0),
        c.db.txns().observePostedSince(trendFrom).logFirst("home 200 days", t0),
        c.owed.accountIds,
    ) { (a, b, d), cats, h, owed -> Inputs(a, b, d, cats, h, owed) }

    /** Rows per top-level category (sub-categories added into their top one), largest first. */
    private fun topLevelRows(amounts: List<app.khutru.data.db.KeyAmount>, allCats: List<CategoryEntity>): List<SpendRow> {
        val byId = allCats.associateBy { it.id }
        fun top(id: String?): CategoryEntity? { var x = id?.let { byId[it] } ?: return null; var g = 0; while (x.parentId != null && g++ < 8) x = byId[x.parentId] ?: break; return x }
        return amounts.groupBy { top(it.groupId)?.id }.map { (id, v) ->
            val cat = id?.let { byId[it] }
            SpendRow(id, cat?.name ?: t("Uncategorised"), v.sumOf { it.amount }, cat?.color)
        }.sortedByDescending { it.amount }
    }

    val budgets: StateFlow<List<app.khutru.data.BudgetCard>> = c.budgets.cards(c.categories.categories).logFirst("home budgets", t0)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Running savings goals, soonest first. */
    val goals: StateFlow<List<app.khutru.data.GoalView>> = c.goals.views.map { l -> l.filter { !it.goal.archived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val inboxCount: StateFlow<Int> = c.capture.inbox.map { it.size }.logFirst("home inbox", t0)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Home's headline: what was spent this month, and on what / by whom. Summed in SQL, so cheap at any size. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val spend: StateFlow<SpendSummary?> = c.settings.display.map { it.calendar to it.homeCurrency }.distinctUntilChanged()
        .flatMapLatest { (cal, ccy) ->
            val today = LocalDate.now(zone)
            val first = if (cal == app.khutru.core.calendar.CalendarMode.BS)
                app.khutru.core.calendar.BsDate.fromLocalDate(today).firstDayOfMonth().toLocalDate() else today.withDayOfMonth(1)
            val prevFirst = if (cal == app.khutru.core.calendar.CalendarMode.BS)
                app.khutru.core.calendar.BsDate.fromLocalDate(first.minusDays(1)).firstDayOfMonth().toLocalDate() else first.minusMonths(1)
            fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val days = java.time.temporal.ChronoUnit.DAYS.between(first, today)
            val nowFrom = ms(first); val nowTo = ms(today.plusDays(1)) - 1
            val prevTo = minOf(ms(prevFirst.plusDays(days + 1)), nowFrom) - 1
            val dao = c.db.txns()
            combine(dao.observeSpendByCategory(nowFrom, nowTo, ccy), dao.observeSpendByPerson(nowFrom, nowTo, ccy),
                dao.observeSpendByPerson(ms(prevFirst), prevTo, ccy), c.categories.categories, c.people.spenders) { cats, ppl, prev, allCats, people ->
                val catRows = topLevelRows(cats, allCats)
                val names = people.associate { it.id to it.name }
                // One person: nobody to compare, so no per-person rows.
                val personRows = if (people.isEmpty()) emptyList() else ppl.map { SpendRow(it.groupId, it.groupId?.let { k -> names[k] ?: t("Removed person") } ?: t("Not set"), it.amount) }
                    .sortedWith(compareBy({ it.id == null }, { -it.amount }))
                SpendSummary(first, ppl.sumOf { it.amount }, prev.sumOf { it.amount }, catRows, personRows)
            }
        }.logFirst("home spend", t0).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val born = System.nanoTime()
    // Hiding amounts is drawing only (Display masks them): it must not rebuild Home's data.
    val state: StateFlow<HomeState> = combine(inputs, c.settings.display.map { it.copy(privacyMode = false) }.distinctUntilChanged(), c.sync.state, c.settings.sharedInTotals, c.accounts.mineIds) { i, display, sync, inTotals, mine -> app.khutru.perf("home ${i.headers.size} headers, ${(System.nanoTime() - born) / 1_000_000} ms after open") {
        val accounts = i.accounts; val balances = i.balances; val due = i.due; val cats = i.cats
        val bal = balances.associate { it.accountId to it.balance }
        val active = accounts.filter { !it.archived }
        // Accounts a family member shared with this user are marked, so they are not mistaken for one's own.
        // Someone else's money (an account held for another person, or a family member's own) stays out of my totals
        // unless I count it (Edit account, per phone). Signed out, every account here is mine.
        val rows = active.map {
            val shared = sync.signedIn && it.ownerId != sync.userId
            val mineHere = !sync.signedIn || it.id in mine
            AccountRow(it, bal[it.id] ?: it.openingBalance, shared = shared, counted = !it.excludeFromReports && (mineHere || it.id in inTotals))
        }
        val home = display.homeCurrency
        val homeRows = rows.filter { it.account.currency == home }
        val available = homeRows.filter { it.counted && !it.account.locked && it.account.kind == AccountKind.NORMAL }.sumOf { it.balance }
        // Money people owe me sits in the hidden owed account (no row of its own): it is still mine.
        val owedToMe = balances.filter { it.accountId in i.owedIds && app.khutru.data.OwedRepository.currencyOf(it.accountId) == home }
            .sumOf { it.balance }
        val netWorth = homeRows.filter { it.counted }.sumOf { it.balance } + owedToMe
        val today = LocalDate.now(zone)
        val firstOfMonth = if (display.calendar == app.khutru.core.calendar.CalendarMode.BS)
            app.khutru.core.calendar.BsDate.fromLocalDate(today).firstDayOfMonth().toLocalDate() else today.withDayOfMonth(1)
        val monthStart = firstOfMonth.atStartOfDay(zone).toInstant().toEpochMilli()
        val month = i.headers.filter { it.date >= monthStart }
        val homeIds = homeRows.filter { !it.account.excludeFromReports }.map { it.account.id }.toSet()
        val monthDays = if (display.calendar == app.khutru.core.calendar.CalendarMode.BS)
            app.khutru.core.calendar.BsDate.fromLocalDate(today).lengthOfMonth() else today.lengthOfMonth()
        val daily = LongArray(monthDays)
        month.filter { it.type == TxnType.EXPENSE && it.accountId in homeIds }.forEach { t ->
            val day = java.time.temporal.ChronoUnit.DAYS.between(firstOfMonth, java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate()).toInt()
            if (day in 0 until monthDays) daily[day] += t.amount
        }
        val own = homeRows.filter { it.counted }
        HomeState(
            daily = daily.toList(),
            dayOfMonth = java.time.temporal.ChronoUnit.DAYS.between(firstOfMonth, today).toInt() + 1,
            have = own.filter { !it.account.locked && it.balance > 0 }.sumOf { it.balance },
            locked = own.filter { it.account.locked }.sumOf { it.balance },
            owe = -own.filter { !it.account.locked && it.balance < 0 }.sumOf { it.balance },
            anyEntries = i.headers.isNotEmpty(),
            accounts = rows,
            archived = accounts.filter { it.archived && it.kind != AccountKind.LOAN },
            available = available,
            netWorth = netWorth,
            owedToMe = owedToMe,
            duplicates = findDuplicates(month, zone),
            loansOwed = -homeRows.filter { it.counted && it.account.kind == AccountKind.LOAN && it.balance < 0 }.sumOf { it.balance },
            trend = app.khutru.data.CashFlowTrend.monthly(i.headers,
                homeRows.filter { !it.account.locked && it.account.kind == AccountKind.NORMAL && !it.account.excludeFromReports }.map { it.account.id }.toSet(),
                app.khutru.core.calendar.PeriodCalculator(display.calendar), today, zone),
            monthIncome = month.filter { it.type == TxnType.INCOME && it.accountId in homeIds }.sumOf { it.amount },
            monthExpense = month.filter { it.type == TxnType.EXPENSE && it.accountId in homeIds }.sumOf { it.amount },
            otherCurrencies = rows.filter { it.account.currency != home }.groupBy { it.account.currency }
                .map { (ccy, list) -> ccy to list.sumOf { it.balance } },
            due = due,
            categories = cats.associateBy { it.id },
            accountNames = accounts.associate { it.id to it.name },
            accountCurrency = accounts.associate { it.id to it.currency },
            loaded = true,
        ) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    /** The dashboard's widgets: order and which are shown. */
    val layout: StateFlow<HomeLayout> = c.settings.homeLayout.map { HomeLayout.parse(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout.DEFAULT)
    fun setLayout(l: HomeLayout) = viewModelScope.launch { c.settings.setHomeLayout(l.encode()) }

    // Calendar and home currency only: hiding amounts (or any other display switch) must not rebuild the cards below.
    private val calendarAndCurrency = c.settings.display.map { it.calendar to it.homeCurrency }.distinctUntilChanged()
    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * Balance over time: the chosen accounts' total at the end of each day of the chosen period (≤ 120 points). From
     * the balance before the first day (summed in SQL) plus that period's entry headers, worked out off the main thread.
     */
    val balanceLine: StateFlow<BalanceSeries?> = combine(layout.map { it.balanceLine() }.distinctUntilChanged(), calendarAndCurrency) { o, cc -> o to cc }
        .flatMapLatest { (o, cc) ->
            val (cal, home) = cc
            val range = o.range(LocalDate.now(zone), cal)
            val from = ms(range.start)
            combine(c.accounts.accounts, c.db.accounts().observeBalancesBefore(from), c.db.txns().observePostedSince(from),
                c.sync.state.map { it.signedIn }.distinctUntilChanged(),
                combine(c.settings.sharedInTotals, c.accounts.mineIds) { a, b -> a + b }) { all, before, txns, signedIn, counted ->
                // By default the line is my money: someone else's account only if I count it.
                val accts = if (o.accounts != null || !signedIn) all else all.filter { it.id in counted }
                app.khutru.perf("home balance line ${txns.size} entries") {
                    BalanceSeries.build(o, accts, before.associate { it.accountId to it.balance }, txns, home, range, zone)
                }
            }
        }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .logFirst("home balance line", t0).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Where it went" with its options: the period, and spending or money in, by top-level category. */
    data class CategoryCard(val range: app.khutru.core.calendar.DateRange, val income: Boolean, val rows: List<SpendRow>)

    val categoryCard: StateFlow<CategoryCard?> = combine(layout.map { it.categoryOptions() }.distinctUntilChanged(), calendarAndCurrency) { o, cc -> o to cc }
        .flatMapLatest { (o, cc) ->
            val (cal, ccy) = cc
            val today = LocalDate.now(zone)
            val range = o.range(today, cal)
            // As it comes (this month's spending), the summary Home already has is reused: no second query.
            if (o == CategoryOptions()) spend.map { s -> s?.let { CategoryCard(app.khutru.core.calendar.DateRange(it.monthStart, today), false, it.byCategory) } }
            else combine(c.db.txns().observeByCategory(ms(range.start), ms(range.endInclusive.plusDays(1)) - 1, ccy, if (o.income) "INCOME" else "EXPENSE"),
                c.categories.categories) { amounts, cats -> CategoryCard(range, o.income, topLevelRows(amounts, cats)) }
        }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Recent entries, as many as the card's options ask for, transfers left out when it says so. Null until loaded. */
    val recentEntries: StateFlow<List<TxnWithLines>?> = layout.map { it.recentOptions() }.distinctUntilChanged()
        .flatMapLatest { o ->
            // Extra rows when transfers are left out, so the card still fills up after they are dropped.
            c.db.txns().observeLatest(recentFrom, if (o.hideTransfers) o.count * 3 else o.count)
                .map { l -> (if (o.hideTransfers) l.filter { it.txn.type != TxnType.TRANSFER } else l).take(o.count) }
        }
        .logFirst("home latest", t0).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Getting started" card: hidden once dismissed. */
    val gettingStartedHidden: StateFlow<Boolean> = c.settings.gettingStartedHidden
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun hideGettingStarted() = viewModelScope.launch { c.settings.setGettingStartedHidden() }
    // From the budgets already worked out for the widget, not a second pass over the month's entries.
    val budgetCount: StateFlow<Int> = budgets.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val salarySetUp: StateFlow<Boolean> = c.salary.profile.map { it.gross > 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The tag new entries get now (a trip, a wedding…) with its running totals; null when none is active. */
    val activeTag: StateFlow<app.khutru.data.db.TagSummary?> =
        combine(c.tags.activeTagId, c.tags.totalsIn(0, Long.MAX_VALUE)) { id, all -> id?.let { all.firstOrNull { t -> t.tagId == it } } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Next payday with take-home after tax; null until a salary is set up. */
    // Only what the date needs (calendar, currency): hiding amounts must not reload the card (it vanished for a moment).
    val payday: StateFlow<Payday?> = combine(c.salary.profile,
        c.settings.display.map { it.copy(privacyMode = false) }.distinctUntilChanged(), salaryTick) { p, disp, _ -> p to disp }
        .mapLatest { (p, disp) ->
            if (p.gross <= 0) null else runCatching {
                val today = LocalDate.now(zone)
                var date = c.salary.payDate(p, today)
                if (date.isBefore(today) || c.salary.alreadyRecorded(today, p.payCalendar)) {
                    // Next month: from the 1st of this month, 32 days always lands in the next one.
                    val first = if (p.payCalendar == "AD") today.withDayOfMonth(1)
                        else app.khutru.core.calendar.BsDate.fromLocalDate(today).firstDayOfMonth().toLocalDate()
                    date = c.salary.payDate(p, first.plusDays(32))
                }
                val tax = c.salary.taxFor(p, date)
                Payday(date, c.salary.split(p, preview = true).netTakeHome - tax, tax, disp.homeCurrency)
            }.getOrNull()
        }.logFirst("home payday", t0).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun post(id: String) = viewModelScope.launch { c.txns.post(id) }
    fun skip(id: String) = viewModelScope.launch { c.txns.skip(id) }
    fun addAgain(id: String) = viewModelScope.launch {
        c.txns.duplicate(id)?.let { copy -> app.khutru.ui.components.Notices.undoable(t("Added again")) { c.txns.delete(copy) } }
    }
    fun delete(id: String) = viewModelScope.launch {
        val chargeId = c.txns.chargeFor(id)?.txn?.id
        c.txns.delete(id); c.txns.saveCharge(id, null, "")
        val shareIds = c.owed.deleteShares(id)
        app.khutru.ui.components.Notices.undoable(t("Deleted")) { c.txns.restore(id); chargeId?.let { c.txns.restore(it) }; shareIds.forEach { c.txns.restore(it) } }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { HomeViewModel(container()) } }
    }
}
