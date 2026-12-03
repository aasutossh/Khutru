package app.khutru.data

import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.core.report.FlowBucket
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Money into and out of a set of accounts per calendar month (BS or AD, per [periods]). */
object CashFlowTrend {
    /**
     * The last [months] months ending with the one containing [today]. Income/expense count fully; a transfer counts
     * only when it crosses the edge of [accountIds] (so moving money between them is neither in nor out); balance
     * corrections are not cash flow.
     */
    fun monthly(txns: List<TxnEntity>, accountIds: Set<String>, periods: PeriodCalculator, today: LocalDate, zone: ZoneId, months: Int = 6): List<FlowBucket> {
        var p = periods.periodContaining(today, PeriodType.MONTH)
        val list = mutableListOf(p)
        repeat(months - 1) { p = periods.previous(p); list.add(0, p) }
        val inc = LongArray(months); val exp = LongArray(months)
        for (t in txns) {
            if (t.deleted || t.status != TxnStatus.POSTED) continue
            val d = Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate()
            val i = list.indexOfFirst { !d.isBefore(it.start) && !d.isAfter(it.endInclusive) }
            if (i < 0) continue
            val fromIn = t.accountId in accountIds
            val toIn = t.toAccountId != null && t.toAccountId in accountIds
            when (t.type) {
                TxnType.INCOME -> if (fromIn) inc[i] += t.amount
                TxnType.EXPENSE -> if (fromIn) exp[i] += t.amount
                TxnType.TRANSFER -> when {
                    fromIn && !toIn -> exp[i] += t.amount
                    toIn && !fromIn -> inc[i] += t.toAmount ?: t.amount
                    else -> {}
                }
                TxnType.ADJUSTMENT -> {}
            }
        }
        return list.mapIndexed { i, per -> FlowBucket(per, inc[i], exp[i]) }
    }
}
