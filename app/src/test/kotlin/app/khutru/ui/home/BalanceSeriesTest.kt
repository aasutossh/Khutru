package app.khutru.ui.home

import app.khutru.core.calendar.DateRange
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BalanceSeriesTest {
    private val zone = ZoneOffset.UTC
    private val start = LocalDate.of(2026, 11, 1)

    private fun acc(id: String, kind: AccountKind = AccountKind.NORMAL, locked: Boolean = false, currency: String = "NPR", opening: Long = 0) =
        AccountEntity(id = id, ownerId = "u", name = id, kind = kind, locked = locked, currency = currency, openingBalance = opening,
            createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")

    private fun txn(type: TxnType, acc: String, amount: Long, day: LocalDate, to: String? = null) =
        TxnEntity(id = "$type$acc$amount$day", type = type, accountId = acc, toAccountId = to, amount = amount,
            date = day.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")

    private val accounts = listOf(acc("cash"), acc("bank"), acc("loan", kind = AccountKind.LOAN), acc("ssf", locked = true), acc("usd", currency = "USD"))

    @Test fun runningBalanceOfEverydayAccountsDayByDay() {
        val range = DateRange(start, start.plusDays(4))
        val txns = listOf(
            txn(TxnType.EXPENSE, "cash", 100, start),
            txn(TxnType.INCOME, "bank", 1000, start.plusDays(2)),
            // Between two drawn accounts: no change. Into the loan (not drawn): money leaves.
            txn(TxnType.TRANSFER, "bank", 300, start.plusDays(3), to = "cash"),
            txn(TxnType.TRANSFER, "bank", 200, start.plusDays(3), to = "loan"),
            // Not drawn: a loan and a locked fund; and an entry after the range.
            txn(TxnType.EXPENSE, "loan", 999, start.plusDays(1)),
            txn(TxnType.INCOME, "ssf", 999, start.plusDays(1)),
            txn(TxnType.INCOME, "cash", 999, start.plusDays(5)),
        )
        val s = BalanceSeries.build(BalanceLineOptions(), accounts, mapOf("cash" to 500, "bank" to 1500), txns, "NPR", range, zone)
        assertEquals((0..4L).map { start.plusDays(it) }, s.dates)
        assertEquals(listOf(1900L, 1900, 2900, 2700, 2700), s.balances)
        assertEquals(2, s.accountCount)
        assertNull(s.accountId)
        assertEquals("NPR", s.currency)
    }

    @Test fun anArchivedAccountEmptiedIntoNewOnesKeepsTheLineSteady() {
        // "old" held everything, then was split into "nic" and "esewa" on day 2 and archived; "kept" was archived with money in it.
        val old = acc("old").copy(archived = true); val kept = acc("kept").copy(archived = true)
        val range = DateRange(start, start.plusDays(3))
        val txns = listOf(
            txn(TxnType.EXPENSE, "old", 100, start.plusDays(1)),
            txn(TxnType.TRANSFER, "old", 600, start.plusDays(2), to = "nic"),
            txn(TxnType.TRANSFER, "old", 300, start.plusDays(2), to = "esewa"),
        )
        val s = BalanceSeries.build(BalanceLineOptions(), listOf(old, kept, acc("nic"), acc("esewa")),
            mapOf("old" to 1000, "kept" to 5000), txns, "NPR", range, zone)
        assertEquals(listOf(1000L, 900, 900, 900), s.balances)
    }

    @Test fun oneChosenAccountIsNamedAndUsesItsOwnCurrency() {
        val range = DateRange(start, start)
        val s = BalanceSeries.build(BalanceLineOptions(accounts = setOf("usd")), accounts, emptyMap(),
            listOf(txn(TxnType.INCOME, "usd", 50, start)), "NPR", range, zone)
        assertEquals("usd", s.accountId)
        assertEquals("USD", s.currency)
        assertEquals(listOf(50L), s.balances)
        // Nothing chosen that still exists: an empty line.
        assertTrue(BalanceSeries.build(BalanceLineOptions(accounts = setOf("gone")), accounts, emptyMap(), emptyList(), "NPR", range, zone).balances.isEmpty())
    }

    @Test fun longPeriodsAreThinnedKeepingFirstAndLastDay() {
        val range = DateRange(start.minusDays(364), start)
        val s = BalanceSeries.build(BalanceLineOptions(), accounts, emptyMap(), listOf(txn(TxnType.INCOME, "cash", 10, start)), "NPR", range, zone)
        assertTrue(s.dates.size <= BalanceSeries.MAX_POINTS)
        assertEquals(range.start, s.dates.first())
        assertEquals(start, s.dates.last())
        assertEquals(10L, s.balances.last())
        for (n in listOf(1, 2, 119, 120, 121, 239, 240, 241, 3660)) {
            val p = BalanceSeries.sample(n, 120)
            assertTrue("$n", p.size <= 120)
            assertEquals(0, p.first()); assertEquals(n - 1, p.last())
            assertEquals(p, p.sorted().distinct())
        }
    }
}
