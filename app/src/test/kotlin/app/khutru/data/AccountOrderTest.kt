package app.khutru.data

import app.khutru.data.db.AccountEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountOrderTest {
    private fun acc(id: String, owner: String, holder: String? = null, archived: Boolean = false) = AccountEntity(
        id = id, ownerId = owner, name = id, archived = archived, holderPersonId = holder,
        createdAt = 0, updatedAt = 0, createdBy = owner, updatedBy = owner,
    )

    @Test fun anAccountHeldForMyPersonIsMineEvenWhenSomeoneElseOwnsIt() {
        assertTrue(AccountOrder.isMine(acc("a", owner = "head", holder = "p-me"), "me", setOf("p-me")))
        assertFalse(AccountOrder.isMine(acc("b", owner = "me", holder = "p-other"), "me", setOf("p-me")))
        assertTrue(AccountOrder.isMine(acc("c", owner = "me"), "me", setOf("p-me")))
        assertFalse(AccountOrder.isMine(acc("d", owner = "head"), "me", setOf("p-me")))
    }

    @Test fun defaultThenMineThenOthersThenArchived() {
        val list = listOf(acc("old", "me", archived = true), acc("theirs", "head"), acc("held", "head", holder = "p-me"),
            acc("mine", "me"), acc("fav", "head"))
        assertEquals(listOf("fav", "held", "mine", "theirs", "old"), AccountOrder.sort(list, "me", "fav", setOf("p-me")).map { it.id })
    }
}
