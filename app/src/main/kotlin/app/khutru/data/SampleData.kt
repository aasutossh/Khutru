package app.khutru.data

import androidx.room.withTransaction
import app.khutru.AppContainer
import app.khutru.core.calendar.toBsDate
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.BudgetEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.LoanEntity
import app.khutru.data.db.PersonEntity
import app.khutru.data.db.RecurringRuleEntity
import app.khutru.data.db.TxnSource
import app.khutru.data.db.TxnType
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * A realistic Kathmandu household's last four months, so a new user (or a tester) can see every screen with data.
 * Everything it creates is marked and can be removed in one go; the user's own entries are never touched.
 */
class SampleData(private val c: AppContainer) {
    private val zone get() = ZoneId.systemDefault()
    private val db get() = c.db

    suspend fun present(): Boolean = db.accounts().get(BANK) != null && db.accounts().get(BANK)?.deleted == false

    suspend fun load(today: LocalDate = LocalDate.now(zone)) {
        if (present()) return
        val user = c.session.userId()
        val r = Random(2083)
        val cats = db.categories().all()
        // Older installs have the earlier default names, so a renamed category is found by what it used to be called.
        fun cat(name: String): String? = (listOf(name) + DefaultCategories.formerNames[name].orEmpty())
            .firstNotNullOfOrNull { n -> cats.firstOrNull { it.name == n }?.id }
        fun ms(d: LocalDate, h: Int = 12, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        // Entries never sit later than now, so today's sample dinner does not sort above what the user adds this morning.
        val latest = System.currentTimeMillis() - 60_000
        // A time later today moves back before now, keeping the day's order (later stays later) and spread out.
        fun past(d: LocalDate, h: Int = 12, m: Int = 0) = ms(d, h, m).let { t ->
            if (t <= latest) t else latest - (24 * 60 - (h * 60 + m)) * 20_000L
        }
        fun rs(x: Int) = x * 100L
        fun acc(id: String, name: String, subtype: AccountSubtype, opening: Long, kind: AccountKind = AccountKind.NORMAL, inst: String? = null,
                hint: String? = null, locked: Boolean = false, limit: Long? = null, statementDay: Int? = null, dueDay: Int? = null) =
            AccountEntity(id = id, ownerId = user, name = name, kind = kind, subtype = subtype, openingBalance = opening, institution = inst,
                accountHint = hint, locked = locked, creditLimit = limit, statementDay = statementDay, dueDay = dueDay, notes = NOTE,
                createdAt = 0, updatedAt = 0, createdBy = user, updatedBy = user)
        val start = today.minusDays(120)
        // The phone's own "Me" (made at startup), so there is never a second one.
        val me = c.people.ensureMe()

        db.withTransaction {
            c.accounts.save(acc(CASH, "Cash", AccountSubtype.CASH, rs(6_000)))
            c.accounts.save(acc(BANK, "NIC Asia Savings", AccountSubtype.BANK, rs(85_000), inst = "NIC Asia Bank", hint = "2345"))
            c.accounts.save(acc(WALLET, "eSewa", AccountSubtype.WALLET, rs(2_500), inst = "eSewa", hint = "9841"))
            c.accounts.save(acc(CARD, "Global IME Card", AccountSubtype.OTHER, 0, kind = AccountKind.CREDIT_CARD, inst = "Global IME Bank",
                hint = "4321", limit = rs(100_000), statementDay = 25, dueDay = 10))
            c.accounts.save(acc(SSF, "SSF", AccountSubtype.RETIREMENT_FUND, rs(120_000), locked = true))

            db.people().upsert(PersonEntity(SPOUSE, user, "Sita", 1, null, 0, 0, user, user))

            suspend fun spend(d: LocalDate, account: String, amount: Long, title: String, category: String?, by: String? = null, h: Int = 12) =
                c.txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = account, amount = amount, date = past(d, h, r.nextInt(60)), title = title,
                    lines = listOf(LineDraft(cat(category ?: ""), amount)), spentBy = by, source = TxnSource.MANUAL, sourceRef = REF))
            suspend fun earn(d: LocalDate, account: String, amount: Long, title: String, category: String, ref: String = REF) =
                c.txns.save(TxnDraft(type = TxnType.INCOME, accountId = account, amount = amount, date = past(d, 10), title = title,
                    lines = listOf(LineDraft(cat(category), amount)), source = TxnSource.MANUAL, sourceRef = ref))
            suspend fun move(d: LocalDate, from: String, to: String, amount: Long, title: String, ref: String = REF) =
                c.txns.save(TxnDraft(type = TxnType.TRANSFER, accountId = from, toAccountId = to, amount = amount, date = past(d, 11), title = title,
                    source = TxnSource.MANUAL, sourceRef = ref))

            var d = start
            while (!d.isAfter(today)) {
                val bs = d.toBsDate()
                val who = if (r.nextInt(3) == 0) SPOUSE else me
                if (bs.day == 1) {
                    // Recorded the way the Salary screen records it, so tax and "salary received?" pick it up.
                    val ref = c.salary.refFor(d)
                    earn(d, BANK, rs(125_000), "Salary", "Salary", ref)
                    move(d, BANK, SSF, rs(13_750), "SSF contribution", "$ref:SSF")
                    c.txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = BANK, amount = rs(4_200), date = past(d, 11), title = "Income tax (TDS)",
                        lines = listOf(LineDraft(cat(DefaultCategories.INCOME_TAX), rs(4_200))), sourceRef = "$ref:tds"))
                }
                if (bs.day == 2) spend(d, CASH, rs(3_000), "Milk (monthly)", "Milk & Dairy", SPOUSE, 7)
                if (bs.day == 2) spend(d, BANK, rs(4_000), "Sent to Ama-Buwa", "Family support", me)
                if (bs.day == 3) spend(d, WALLET, rs(1_100 + r.nextInt(1_300)), "NEA electricity", "Electricity (NEA)")
                if (bs.day == 4) move(d, BANK, WALLET, rs(6_000), "Load eSewa")
                if (bs.day == 7 || bs.day == 21) move(d, BANK, CASH, rs(10_000), "ATM withdrawal")
                if (bs.day == 12) spend(d, WALLET, rs(500), "Ncell recharge", "Mobile & Data")
                if (bs.day == 15) spend(d, BANK, rs(4_500), "School fee", "School fee", SPOUSE)
                if (bs.day == 20 && bs.month % 2 == 0) spend(d, CASH, rs(1_910), "Gas cylinder", "Gas cylinder", SPOUSE)
                if (d.dayOfMonth == 10 && d.isAfter(start.plusDays(20))) move(d, BANK, CARD, rs(9_000 + r.nextInt(6_000)), "Card bill")
                // Everyday spending.
                if (r.nextInt(7) < 1) spend(d, if (r.nextBoolean()) BANK else CARD, rs(700 + r.nextInt(2_400)),
                    listOf("Bhatbhateni", "Big Mart", "Salesberry").random(r), "Groceries", who, 18)
                if (r.nextInt(7) < 3) spend(d, CASH, rs(150 + r.nextInt(250)), listOf("Momo", "Chowmein", "Samosa & tea").random(r), "Momo & Khaja", who, 16)
                if (r.nextInt(7) < 4) spend(d, CASH, rs(40 + r.nextInt(100)), "Tea", "Tea & Coffee", me, 10)
                if (r.nextInt(7) < 2) spend(d, CASH, rs(300 + r.nextInt(700)), "Vegetables", "Vegetables & Fruits", SPOUSE, 8)
                if (r.nextInt(14) == 0) spend(d, BANK, rs(1_500 + r.nextInt(1_200)), "Fuel", "Fuel", me, 9)
                if (r.nextInt(10) == 0) spend(d, WALLET, rs(200 + r.nextInt(400)), "Pathao", "Taxi & Ride app", who, 19)
                if (r.nextInt(20) == 0) spend(d, CARD, rs(1_500 + r.nextInt(8_000)), "Daraz order", "Household items", who, 21)
                if (r.nextInt(25) == 0) spend(d, BANK, rs(2_000 + r.nextInt(4_000)), "Restaurant dinner", "Restaurant", me, 20)
                if (r.nextInt(30) == 0) spend(d, CASH, rs(300 + r.nextInt(1_500)), "Pharmacy", "Medicine", who, 17)
                if (r.nextInt(30) == 0) spend(d, CASH, rs(300), "Haircut", "Haircut & Salon", me, 15)
                // Dashain and Tihar (Ashwin end – Kartik).
                if (bs.month == 6 && bs.day in 24..26 || bs.month == 7 && bs.day in 1..3) {
                    spend(d, BANK, rs(4_000 + r.nextInt(8_000)), "Dashain shopping", "Dashain", who)
                    if (bs.day == 1) spend(d, CASH, rs(15_000), "Tika dakshina", "Tika & Dakshina", me)
                }
                if (bs.month == 7 && bs.day in 18..20) spend(d, CASH, rs(2_000 + r.nextInt(3_000)), "Tihar", "Tihar", who)
                d = d.plusDays(1)
            }

            // Rent, internet and two subscriptions, with their past payments linked.
            suspend fun rule(id: String, name: String, account: String, amount: Long, category: String, anchor: LocalDate, sub: Boolean = false) {
                c.recurring.save(RecurringRuleEntity(id = id, ownerId = user, name = name, freq = "MONTHLY", calendar = "BS",
                    anchorDate = ms(anchor), remindDaysBefore = 2,
                    templateJson = c.recurring.encode(TxnTemplate(TxnType.EXPENSE, account, amount = amount, title = name,
                        lines = listOf(TemplateLine(cat(category), amount)), subscription = sub)),
                    createdAt = 0, updatedAt = 0, createdBy = user, updatedBy = user))
                val dates = app.khutru.core.recurrence.Recurrence.occurrences(c.recurring.ruleOf(db.recurring().get(id)!!), anchor, today.minusDays(1))
                dates.forEachIndexed { i, x ->
                    if (i == 1 && id == RENT) return@forEachIndexed // one missing payment, to show the flag
                    val t = c.txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = account, amount = amount, date = past(x.plusDays(r.nextLong(0, 3))),
                        title = name, lines = listOf(LineDraft(cat(category), amount)), source = TxnSource.MANUAL, sourceRef = REF))
                    c.txns.linkRecurring(t, id, x.toEpochDay())
                }
            }
            val firstOf = start.toBsDate().let { app.khutru.core.calendar.BsDate(it.year, it.month, 5).toLocalDate() }.let { if (it.isBefore(start)) it.plusDays(30) else it }
            rule(RENT, "House rent", BANK, rs(25_000), "Rent", firstOf)
            rule(INTERNET, "WorldLink internet", WALLET, rs(1_650), "Internet", firstOf.plusDays(5))
            rule(NETFLIX, "Netflix", CARD, rs(1_200), "Subscriptions", firstOf.plusDays(8), sub = true)
            rule(SPOTIFY, "Spotify", CARD, rs(299), "Subscriptions", firstOf.plusDays(12), sub = true)

            // A home loan with four EMIs paid.
            val loanStart = today.minusMonths(5).plusDays(10)
            c.loans.create(LoanEntity(id = LOAN, accountId = "", direction = "BORROWED", counterparty = "Nabil Bank home loan",
                principal = rs(2_500_000), startDate = ms(loanStart), firstDueDate = ms(loanStart.plusMonths(1)), interestType = "REDUCING",
                annualRateBp = 1_050, tenureMonths = 120, linkedAccountId = BANK, createdAt = 0, updatedAt = 0, createdBy = user, updatedBy = user),
                "NPR", recordDisbursement = false)
            for (k in 4 downTo 1) c.loans.recordPayment(LOAN, BANK, loanStart.plusMonths(5L - k), rs(12_400), rs(21_300))

            // Two monthly budgets.
            // A budget counts the whole top-level category (on older installs "Groceries" is a child of Food & Groceries).
            fun ids(vararg names: String) = names.mapNotNull(::cat).map { id -> cats.first { it.id == id }.parentId ?: id }.distinct()
                .joinToString(",", "[", "]") { "\"$it\"" }
            c.budgets.save(BudgetEntity(id = BUDGET_FOOD, ownerId = user, name = "Food", period = "MONTH", amount = rs(30_000),
                categoryIds = ids("Groceries", "Dining Out"), createdAt = 0, updatedAt = 0, createdBy = user, updatedBy = user))
            c.budgets.save(BudgetEntity(id = BUDGET_TRANSPORT, ownerId = user, name = "Transport", period = "MONTH", amount = rs(6_000),
                categoryIds = ids("Transport"), createdAt = 0, updatedAt = 0, createdBy = user, updatedBy = user))
        }
        if (c.salary.profile.first().gross == 0L) c.salary.save(SalaryProfile(gross = rs(125_000), bankAccountId = BANK, ssf = true,
            ssfAccountId = SSF, payDay = 1, payCalendar = "BS"))
        c.recurring.generateDue(today)
    }

    /**
     * Debug builds: [count] extra entries spread over [years] years on the sample accounts, to check the app stays fast
     * with a heavy user's history. Not synced (marked clean) and removed with a hard delete.
     */
    suspend fun loadStress(count: Int = 50_000, years: Int = 5, today: LocalDate = LocalDate.now(zone)) {
        if (!present()) load(today)
        val me = c.people.ensureMe()
        val cats = db.categories().all()
        val leaves = cats.filter { c -> c.type == app.khutru.data.db.CategoryType.EXPENSE && cats.none { it.parentId == c.id } }.map { it.id }
        val income = cats.filter { it.type == app.khutru.data.db.CategoryType.INCOME }.map { it.id }
        val rnd = java.util.Random(42)
        val titles = listOf("Groceries", "Momo", "Tea", "Bus fare", "Fuel", "Vegetables", "Milk", "Pharmacy", "Lunch", "Taxi", "Recharge", "Daraz order")
        val start = today.minusYears(years.toLong())
        val days = java.time.temporal.ChronoUnit.DAYS.between(start, today).toInt()
        val user = "stress"
        fun rs(x: Long) = x * 100L
        fun ms(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
        (0 until count).chunked(2_000).forEach { chunk ->
            val txns = ArrayList<app.khutru.data.db.TxnEntity>(chunk.size); val lines = ArrayList<app.khutru.data.db.TxnLineEntity>(chunk.size)
            for (i in chunk) {
                val d = start.plusDays(rnd.nextInt(days + 1).toLong())
                val isIncome = rnd.nextInt(40) == 0
                val amount = if (isIncome) rs(5_000L + rnd.nextInt(60_000)) else rs((Math.exp(rnd.nextGaussian() * 1.1 + 6.0)).toLong().coerceIn(10, 80_000))
                val id = "stress-$i"; val at = ms(d, 8 + rnd.nextInt(12))
                val account = listOf(CASH, BANK, WALLET, CARD)[rnd.nextInt(4)].let { if (isIncome) BANK else it }
                txns += app.khutru.data.db.TxnEntity(id, if (isIncome) TxnType.INCOME else TxnType.EXPENSE, account, amount = amount, date = at,
                    title = if (isIncome) "Freelance" else titles[rnd.nextInt(titles.size)], sourceRef = "stress:$i",
                    spentBy = if (!isIncome && rnd.nextBoolean()) me else null,
                    createdAt = at, updatedAt = at, createdBy = user, updatedBy = user, dirty = false)
                lines += app.khutru.data.db.TxnLineEntity("$id-l", id, if (isIncome) income.randomOrNull(kotlin.random.Random(i)) else leaves[rnd.nextInt(leaves.size)],
                    amount, createdAt = at, updatedAt = at, createdBy = user, updatedBy = user, dirty = false)
            }
            db.withTransaction { db.sample().insertTxns(txns); db.sample().insertLines(lines) }
        }
    }

    suspend fun stressCount(): Int = db.sample().stressCount()
    suspend fun removeStress() = db.withTransaction { db.sample().deleteStressLines(); db.sample().deleteStressTxns() }

    /** Removes everything [load] created (soft delete, so it also leaves synced copies). */
    suspend fun remove() {
        if (c.salary.profile.first().bankAccountId == BANK) c.salary.save(SalaryProfile())
        val accounts = db.accounts().observeAll().first().filter { it.notes == NOTE }.map { it.id }.toMutableList()
        db.loans().get(LOAN)?.let { accounts += it.accountId }
        db.sample().removeTxns(REF, accounts, now())
        db.sample().removeAccounts(accounts, now())
        db.sample().removeLoans(now()); db.sample().removeRules(now()); db.sample().removeBudgets(now()); db.sample().removePeople(now())
    }

    companion object {
        const val NOTE = "Sample data"
        const val REF = "sample:"
        const val CASH = "sample-cash"; const val BANK = "sample-bank"; const val WALLET = "sample-esewa"
        const val CARD = "sample-card"; const val SSF = "sample-ssf"
        const val SPOUSE = "sample-sita"
        const val RENT = "sample-rent"; const val INTERNET = "sample-internet"; const val NETFLIX = "sample-netflix"; const val SPOTIFY = "sample-spotify"
        const val LOAN = "sample-loan"; const val BUDGET_FOOD = "sample-budget-food"; const val BUDGET_TRANSPORT = "sample-budget-transport"
    }
}
