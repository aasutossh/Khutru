package app.khutru.core.report

import app.khutru.core.calendar.DateRange
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The binary-search and running-total paths must give the same answers as scanning every entry. */
class LedgerSpeedPathTest {
    private val start = LocalDate.of(2022, 1, 1)
    private val rnd = Random(7)
    private val accounts = listOf(LedgerAccount("a", "A", "NPR", opening = 5_000), LedgerAccount("b", "B", "NPR", opening = -300),
        LedgerAccount("c", "C", "NPR"))
    private val entries = List(3_000) { i ->
        val type = EntryType.entries[rnd.nextInt(4)]
        val from = listOf("a", "b", "c")[rnd.nextInt(3)]
        Entry("e$i", start.plusDays(rnd.nextLong(1_200)), type, from,
            toAccountId = if (type == EntryType.TRANSFER) listOf("a", "b", "c").filter { it != from }[rnd.nextInt(2)] else null,
            amount = if (type == EntryType.ADJUSTMENT) rnd.nextLong(-500, 500) else rnd.nextLong(1, 10_000))
    }
    private val ledger = Ledger(accounts, emptyList(), entries, "NPR")

    @Test fun balancesMatchAFullScan() {
        for (offset in listOf(-5L, 0, 1, 100, 640, 1_199, 1_300)) {
            val day = start.plusDays(offset)
            for (a in accounts) {
                val naive = a.opening + ledger.entries.filter { !it.date.isAfter(day) }.sumOf { ledger.delta(it, a.id) }
                assertEquals(naive, ledger.balance(a.id, day), "${a.id} on $day")
            }
        }
    }

    @Test fun rangesMatchAFilter() {
        for ((s, e) in listOf(0L to 0L, 10L to 40L, 300L to 900L, -20L to 5L, 1_190L to 1_400L)) {
            val r = DateRange(start.plusDays(s), start.plusDays(e))
            assertEquals(ledger.entries.filter { it.date in r }, ledger.entriesIn(r))
        }
    }
}
