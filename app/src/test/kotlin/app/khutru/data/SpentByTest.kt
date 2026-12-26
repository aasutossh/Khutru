package app.khutru.data

import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SpentByTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 3)
    private val ms = day.atStartOfDay(zone).toInstant().toEpochMilli() + 1000
    private fun acc(id: String, ccy: String = "NPR", excluded: Boolean = false) = AccountEntity(id = id, ownerId = "u", name = id, kind = AccountKind.NORMAL,
        subtype = AccountSubtype.BANK, currency = ccy, openingBalance = 0, excludeFromReports = excluded, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun t(id: String, amt: Long, by: String?, acct: String = "bank", type: TxnType = TxnType.EXPENSE, status: TxnStatus = TxnStatus.POSTED, at: Long = ms) =
        TxnEntity(id = id, type = type, accountId = acct, amount = amt, date = at, status = status, spentBy = by, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun groupsExpensesByPerson() {
        val accs = listOf(acc("bank"), acc("usd", "USD"), acc("hidden", excluded = true))
        val txns = listOf(
            t("1", 500, "mom"), t("2", 300, "me"), t("3", 200, "mom"), t("4", 100, null),
            t("5", 999, "me", type = TxnType.INCOME), t("6", 999, "me", status = TxnStatus.DUE), t("7", 999, "me", acct = "usd"),
            t("8", 999, "me", acct = "hidden"), t("9", 999, "me", at = ms - 86_400_000L * 40),
        )
        val r = SpentBy.totals(txns, accs, "NPR", day.withDayOfMonth(1), day, zone)
        assertEquals(listOf(PersonTotal("mom", 700), PersonTotal("me", 300), PersonTotal(null, 100)), r)
    }

    @Test fun emptyWhenNobodyIsSet() {
        assertTrue(SpentBy.totals(listOf(t("1", 500, null)), listOf(acc("bank")), "NPR", day, day, zone).isEmpty())
    }

    private fun person(id: String) = app.khutru.data.db.PersonEntity(id, "u", id, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun noChoiceWithOnePerson() {
        assertTrue(SpentBy.choices(emptyList()).isEmpty())
        assertTrue(SpentBy.choices(listOf(person("me"))).isEmpty())
    }

    @Test fun sharedComesFirstWithTwoOrMore() {
        val ids = SpentBy.choices(listOf(person("me"), person("mom"))).map { it.id }
        assertEquals(listOf(SpentBy.SHARED, "me", "mom"), ids)
        // Stored in the server's uuid column, so it must parse as one.
        java.util.UUID.fromString(SpentBy.SHARED)
    }

    @Test fun myOwnPersonComesRightAfterShared() {
        val people = listOf(person("a"), person("b").copy(userId = "u2"), person("c"), person("d").copy(userId = "u1"))
        assertEquals(listOf(SpentBy.SHARED, "d", "a", "b", "c"), SpentBy.choices(SpentBy.meFirst(people, "u1")).map { it.id })
        assertEquals(listOf(SpentBy.SHARED, "b", "a", "c", "d"), SpentBy.choices(SpentBy.meFirst(people, "u2")).map { it.id })
    }

    @Test fun sharedIsItsOwnRowInTotals() {
        val r = SpentBy.totals(listOf(t("1", 500, SpentBy.SHARED), t("2", 200, "me")), listOf(acc("bank")), "NPR", day, day, zone)
        assertEquals(listOf(PersonTotal(SpentBy.SHARED, 500), PersonTotal("me", 200)), r)
    }
}
