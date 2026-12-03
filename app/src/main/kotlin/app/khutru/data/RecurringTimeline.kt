package app.khutru.data

import app.khutru.core.recurrence.Recurrence
import app.khutru.core.recurrence.RecurrenceRule
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnWithLines
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class PaymentState { PAID, DUE, SKIPPED, MISSING, UPCOMING }

/** One scheduled payment of a rule and the entry that pays it, if any. */
data class ScheduledPayment(val date: LocalDate, val state: PaymentState, val entry: TxnEntity?)

/** An existing entry that looks like the payment for [date]. */
data class PaymentMatch(val date: LocalDate, val entry: TxnWithLines, val score: Int)

object RecurringTimeline {
    /** Id the schedule gives the DUE entry it creates for [date] (same on every phone). */
    fun dueId(ruleId: String, date: LocalDate): String = UUID.nameUUIDFromBytes("rec-$ruleId-$date".toByteArray()).toString()

    /**
     * Every scheduled payment from the first one up to today, plus the next [upcoming] ones, newest last (at most the
     * last [maxPast] past ones). An entry belongs to a payment by its occurrence day; older entries without one are
     * matched by the schedule's own id, then to the nearest unclaimed payment.
     */
    fun build(rule: RecurrenceRule, ruleId: String, entries: List<TxnEntity>, today: LocalDate, zone: ZoneId,
              upcoming: Int = 1, maxPast: Int = 120): List<ScheduledPayment> {
        val past = Recurrence.occurrences(rule, rule.anchor, today).takeLast(maxPast)
        val future = Recurrence.series(rule, today.plusDays(1)).take(upcoming).toList()
        val dates = (past + future).distinct()
        val claimed = HashMap<LocalDate, TxnEntity>()
        val rest = ArrayList<TxnEntity>()
        for (e in entries) {
            val d = e.occurrence?.let(LocalDate::ofEpochDay) ?: dates.firstOrNull { dueId(ruleId, it) == e.id }
            if (d != null && d in dates && d !in claimed) claimed[d] = e else rest += e
        }
        for (e in rest.sortedBy { it.date }) {
            val day = Instant.ofEpochMilli(e.date).atZone(zone).toLocalDate()
            dates.filter { it !in claimed }.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(it, day)) }?.let { claimed[it] = e }
        }
        return dates.map { d ->
            val e = claimed[d]
            val state = when {
                e == null -> if (d.isBefore(today)) PaymentState.MISSING else PaymentState.UPCOMING
                e.status == TxnStatus.POSTED -> PaymentState.PAID
                e.status == TxnStatus.SKIPPED -> PaymentState.SKIPPED
                else -> PaymentState.DUE
            }
            ScheduledPayment(d, state, e)
        }
    }

    /**
     * Best existing entry for each missing payment, each entry used at most once. A match must be the same kind of
     * entry within [windowDays] of the date and within 25% of [amount]; same account, same category and a similar
     * title make it stronger.
     */
    fun suggest(missing: List<LocalDate>, candidates: List<TxnWithLines>, accountId: String, amount: Long,
                categoryIds: Set<String?>, title: String, windowDays: Long, zone: ZoneId): List<PaymentMatch> {
        val words = words(title)
        val scored = missing.flatMap { d ->
            candidates.mapNotNull { c ->
                val day = Instant.ofEpochMilli(c.txn.date).atZone(zone).toLocalDate()
                val gap = kotlin.math.abs(ChronoUnit.DAYS.between(d, day))
                if (gap > windowDays || amount <= 0) return@mapNotNull null
                val diff = kotlin.math.abs(c.txn.amount - amount).toDouble() / amount
                if (diff > 0.25) return@mapNotNull null
                var score = 40 - (diff * 100).toInt() - gap.toInt()
                if (c.txn.accountId == accountId) score += 20
                if (c.lines.any { !it.deleted && it.categoryId in categoryIds && it.categoryId != null }) score += 25
                if (words.isNotEmpty() && words.intersect(words(c.txn.title)).isNotEmpty()) score += 25
                PaymentMatch(d, c, score)
            }
        }.sortedByDescending { it.score }
        val usedDates = HashSet<LocalDate>(); val usedEntries = HashSet<String>()
        return scored.filter { m -> m.date !in usedDates && m.entry.txn.id !in usedEntries && usedDates.add(m.date) && usedEntries.add(m.entry.txn.id) }
            .sortedBy { it.date }
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
}
