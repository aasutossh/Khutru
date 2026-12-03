package app.khutru.data

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CashFlowTrendTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 15)
    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000
    private fun t(id: String, type: TxnType, from: String, amt: Long, d: LocalDate, to: String? = null, status: TxnStatus = TxnStatus.POSTED) =
        TxnEntity(id = id, type = type, accountId = from, toAccountId = to, amount = amt, date = ms(d), status = status,
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun countsOnlyMoneyCrossingTheAccountSet() {
        val txns = listOf(
            t("1", TxnType.INCOME, "bank", 1000, today),
            t("2", TxnType.EXPENSE, "bank", 300, today),
            t("3", TxnType.TRANSFER, "bank", 200, today, to = "wallet"),   // inside the set: ignored
            t("4", TxnType.TRANSFER, "bank", 150, today, to = "card"),     // leaves the set: out
            t("5", TxnType.ADJUSTMENT, "bank", 999, today),                 // correction: ignored
            t("6", TxnType.EXPENSE, "bank", 50, today, status = TxnStatus.DUE), // not posted: ignored
            t("7", TxnType.INCOME, "other", 70, today),                     // other account: ignored
            t("8", TxnType.EXPENSE, "wallet", 40, today.minusMonths(1)),
        )
        val b = CashFlowTrend.monthly(txns, setOf("bank", "wallet"), PeriodCalculator(CalendarMode.AD), today, zone, months = 3)
        assertEquals(3, b.size)
        assertEquals(LocalDate.of(2026, 12, 1), b.last().period.start)
        assertEquals(1000L, b.last().income); assertEquals(450L, b.last().expense)
        assertEquals(0L, b[1].income); assertEquals(40L, b[1].expense)
        assertEquals(0L, b[0].income + b[0].expense)
    }

    @Test fun singleAccountSeesTransfersBothWays() {
        val txns = listOf(t("1", TxnType.TRANSFER, "bank", 200, today, to = "wallet"))
        val p = PeriodCalculator(CalendarMode.AD)
        assertEquals(200L, CashFlowTrend.monthly(txns, setOf("wallet"), p, today, zone, 1).single().income)
        assertEquals(200L, CashFlowTrend.monthly(txns, setOf("bank"), p, today, zone, 1).single().expense)
    }
}
