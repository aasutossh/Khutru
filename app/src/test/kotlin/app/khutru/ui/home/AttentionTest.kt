package app.khutru.ui.home

import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class AttentionTest {
    private val zone = ZoneOffset.UTC
    private fun at(day: Int, hour: Int) = LocalDate.of(2026, 12, day).atTime(hour, 0).toInstant(zone).toEpochMilli()
    private var n = 0
    private fun t(type: TxnType, account: String, amount: Long, title: String, date: Long) =
        TxnEntity(id = "t${n++}", type = type, accountId = account, amount = amount, date = date, title = title,
            createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")

    @Test fun sameEntryTwiceOnADayIsFlagged() {
        val list = listOf(
            t(TxnType.EXPENSE, "cash", 150_00, "Momo", at(4, 9)),
            t(TxnType.EXPENSE, "cash", 150_00, " momo ", at(4, 18)), // same day, title differs only in case/space
            t(TxnType.EXPENSE, "cash", 150_00, "Momo", at(5, 9)),     // another day: not a duplicate
            t(TxnType.EXPENSE, "bank", 150_00, "Momo", at(4, 9)),     // another account
            t(TxnType.TRANSFER, "bank", 5_000_00, "ATM", at(4, 9)),
            t(TxnType.TRANSFER, "bank", 5_000_00, "ATM", at(4, 10)),  // transfers are left out
        )
        val d = findDuplicates(list, zone)
        assertEquals(1, d.size)
        assertEquals(2, d.single().count)
        assertEquals(LocalDate.of(2026, 12, 4), d.single().day)
        assertEquals("cash", d.single().accountId)
    }

    @Test fun attentionGoesFirstForExistingLayouts() {
        // A layout saved before the widget existed: it is added at the top, the rest keep their order.
        val old = "FLOW:1,BUDGETS:1,RECENT:1"
        val l = HomeLayout.parse(old)
        assertEquals(HomeWidget.ATTENTION, l.items.first().first)
        assertTrue(l.items.first().second)
        assertEquals(listOf(HomeWidget.FLOW, HomeWidget.BUDGETS, HomeWidget.RECENT), l.items.drop(1).take(3).map { it.first })
        // Once saved, its place is kept wherever the user moves it.
        val moved = l.moveTo(HomeWidget.ATTENTION, HomeWidget.RECENT)
        assertEquals(moved.items.map { it.first }, HomeLayout.parse(moved.encode()).items.map { it.first })
    }
}
