package app.khutru.core.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CashewImportTest {
    private val zone = ZoneId.of("Asia/Kathmandu")
    private val bank = CashewWallet("w1", "Bank", "npr")
    private val cash = CashewWallet("w2", "Cash", "npr")
    private val usd = CashewWallet("w3", "Card USD", "usd")
    private val secs = LocalDateTime.of(2026, 5, 1, 10, 0).atZone(zone).toEpochSecond()

    private fun t(pk: String, amount: Double, wallet: String = "w1", cat: String = "food", type: Int? = null, paid: Boolean = true,
                  skip: Boolean = false, paired: String? = null, date: Any? = secs, name: String = "x") =
        CashewTxn(pk, paired, name, amount, "", cat, null, wallet, date, amount > 0, type, paid, skip)

    private fun plan(vararg ts: CashewTxn) = CashewImport.plan(listOf(bank, cash, usd), ts.toList(), { 2 }, zone)

    @Test fun signDecidesDirectionAndAmountsAreExactPaisa() {
        val p = plan(t("a", -250.5), t("b", 1000.1))
        val (a, b) = p.entries.sortedBy { it.sourceRef }
        assertEquals(PlannedKind.EXPENSE, a.kind); assertEquals(25050L, a.amount)
        assertEquals(PlannedKind.INCOME, b.kind); assertEquals(100010L, b.amount)
        assertEquals(-25050L + 100010L, p.expectedBalance["w1"])
    }

    @Test fun datesInSecondsMillisAndText() {
        val ms = secs * 1000
        assertEquals(ms, CashewImport.toMillis(secs, zone))
        assertEquals(ms, CashewImport.toMillis(ms, zone))
        assertEquals(ms, CashewImport.toMillis(secs.toString(), zone))
        assertEquals(ms, CashewImport.toMillis("2026-05-01T10:00:00", zone))
        assertEquals(ms, CashewImport.toMillis("2026-05-01 10:00:00.000", zone))
        assertNull(CashewImport.toMillis("garbage", zone))
    }

    @Test fun pairedRowsBecomeOneTransfer() {
        val p = plan(t("o", -500.0, "w1", "0", paired = "i"), t("i", 500.0, "w2", "0", paired = "o"))
        assertEquals(1, p.entries.size)
        val e = p.entries.single()
        assertEquals(PlannedKind.TRANSFER, e.kind); assertEquals("w1", e.walletPk); assertEquals("w2", e.toWalletPk)
        assertEquals(50000L, e.amount); assertNull(e.toAmount)
    }

    @Test fun unpairedBalanceCorrectionsMatchedByTimeAndAmount() {
        val p = plan(t("o", -500.0, "w1", "0"), t("i", 500.0, "w2", "0", date = secs + 5), t("c", 120.0, "w1", "0", date = secs + 7200))
        assertEquals(1, p.transfers)
        val adj = p.entries.single { it.kind == PlannedKind.ADJUSTMENT }
        assertEquals(12000L, adj.amount); assertEquals("c", adj.sourceRef.removePrefix("cashew:"))
    }

    @Test fun crossCurrencyTransferKeepsBothAmounts() {
        val p = plan(t("o", -13500.0, "w1", "0", paired = "i"), t("i", 100.0, "w3", "0", paired = "o"))
        val e = p.entries.single()
        assertEquals(1350000L, e.amount); assertEquals(10000L, e.toAmount)
    }

    @Test fun futureAndSkippedScheduledRowsAreLeftOut() {
        val p = plan(t("up", -100.0, type = 0, paid = false), t("sub", -100.0, type = 1, paid = true, skip = true),
            t("paid", -100.0, type = 1, paid = true), t("lent", -2000.0, type = 3, paid = true, name = "Ram"))
        assertEquals(setOf("cashew:paid", "cashew:lent"), p.entries.map { it.sourceRef }.toSet())
        assertEquals(2, p.skipped.size)
        assertEquals("Lent: Ram", p.entries.single { it.sourceRef == "cashew:lent" }.title)
        assertEquals(-10000L - 200000L, p.expectedBalance["w1"])
    }

    @Test fun unknownWalletAndZeroAreSkipped() {
        val p = plan(t("x", -5.0, "nope"), t("z", 0.0))
        assertTrue(p.entries.isEmpty()); assertEquals(2, p.skipped.size)
    }

    @Test fun settledLoansNetToZeroLikeCashew() {
        val borrowed = CashewTxn("b", null, "Hari", 5000.0, "", "food", null, "w1", secs, true, 4, false, false, modified = secs + 86_400)
        val lentOpen = CashewTxn("l", null, "Sita", -2000.0, "", "food", null, "w1", secs, false, 3, true, false)
        val p = CashewImport.plan(listOf(bank), listOf(borrowed, lentOpen), { 2 }, zone)
        assertEquals(setOf("cashew:b", "cashew:b:settled", "cashew:l"), p.entries.map { it.sourceRef }.toSet())
        val settle = p.entries.single { it.sourceRef == "cashew:b:settled" }
        assertEquals(PlannedKind.EXPENSE, settle.kind); assertEquals(500000L, settle.amount)
        assertEquals((secs + 86_400) * 1000, settle.epochMillis)
        assertEquals(-200000L, p.expectedBalance["w1"]) // only the open loan counts, as in Cashew
        val net = p.entries.sumOf { if (it.kind == PlannedKind.INCOME) it.amount else -it.amount }
        assertEquals(-200000L, net)
    }

    /** A monthly savings plan as Cashew keeps it: one paid row per month (times drifting, one past midnight), the next one unpaid. */
    private fun rd(pk: String, month: Int, paid: Boolean, hour: Int = 21, day: Int = 15) = CashewTxn(pk, null, "Savings plan", -1000.0, "", "bills", null, "w1",
        LocalDateTime.of(2026, month, day, hour, 0).atZone(zone).toEpochSecond(), false, 2, paid, false,
        periodLength = 1, reoccurrence = 3, endDate = LocalDateTime.of(2028, 10, 8, 0, 0).atZone(zone).toEpochSecond())

    @Test fun runningRepeatingPaymentBecomesARuleWithItsPaymentsLinked() {
        val p = plan(rd("a", 1, true), rd("b", 2, true), rd("c", 3, true, hour = 1, day = 16), rd("d", 4, false))
        assertEquals(3, p.entries.size) // the unpaid one is not an entry
        val r = p.rules.single()
        assertEquals("Savings plan", r.name)
        assertEquals(PlannedKind.EXPENSE, r.kind)
        assertEquals(100000L, r.amount)
        assertEquals(app.khutru.core.recurrence.Frequency.MONTHLY, r.freq)
        assertEquals(java.time.LocalDate.of(2026, 1, 15), r.anchor)
        assertEquals(java.time.LocalDate.of(2026, 4, 15), r.next)
        assertEquals(java.time.LocalDate.of(2028, 10, 8), r.endDate)
        // The row a day late still pays March 15.
        assertEquals(mapOf("cashew:a" to "2026-01-15", "cashew:b" to "2026-02-15", "cashew:c" to "2026-03-15"),
            r.paid.mapValues { java.time.LocalDate.ofEpochDay(it.value).toString() })
        assertEquals("cashew:rule:a", r.key)
    }

    @Test fun stoppedOrCustomSeriesAreNotRules() {
        assertTrue(plan(rd("a", 1, true), rd("b", 2, true)).rules.isEmpty()) // nothing pending: stopped in Cashew
        val custom = rd("c", 3, false).copy(reoccurrence = 0)
        assertTrue(plan(rd("a", 1, true), custom).rules.isEmpty())
        val ended = rd("d", 4, false).copy(endDate = LocalDateTime.of(2026, 3, 31, 0, 0).atZone(zone).toEpochSecond())
        assertTrue(plan(rd("a", 1, true).copy(endDate = ended.endDate), ended).rules.isEmpty())
    }
}
