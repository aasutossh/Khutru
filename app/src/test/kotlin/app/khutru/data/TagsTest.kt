package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TagsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository
    private lateinit var tags: TagRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app)
        val session = Session(settings)
        txns = TxnRepository(db, session); tags = TagRepository(db, session, settings)
        runBlocking {
            AccountRepository(db, session).save(AccountEntity(id = "cash", ownerId = "", name = "Cash", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
            settings.setActiveTagId(null)
        }
    }
    @After fun tearDown() { db.close() }

    private suspend fun spend(amount: Long, tagIds: List<String>?, id: String = newId()) =
        txns.save(TxnDraft(id = id, type = TxnType.EXPENSE, accountId = "cash", amount = amount, date = 1_000, lines = listOf(LineDraft(null, amount)), tagIds = tagIds))

    @Test fun tagsAreFoundByNameAndTotalled() = runBlocking {
        val trip = tags.findOrCreate("Pokhara trip")
        assertEquals(trip, tags.findOrCreate("  pokhara   TRIP "))
        spend(2_000_00, listOf(trip)); spend(500_00, listOf(trip)); spend(99_00, null)
        val s = tags.summaries.first().single()
        assertEquals(2, s.count)
        assertEquals(2_500_00L, s.spent)
        assertEquals(2, tags.entries(trip).first().size)
    }

    @Test fun editingReplacesTheTagSetAndNullKeepsIt() = runBlocking {
        val a = tags.findOrCreate("A"); val b = tags.findOrCreate("B")
        val id = spend(100_00, listOf(a, b))
        assertEquals(setOf(a, b), tags.tagIdsFor(id).toSet())
        spend(100_00, null, id)            // e.g. a change from elsewhere that does not touch tags
        assertEquals(setOf(a, b), tags.tagIdsFor(id).toSet())
        spend(100_00, listOf(b), id)       // the editor removed A
        assertEquals(listOf(b), tags.tagIdsFor(id))
        spend(100_00, listOf(a, b), id)    // and put it back
        assertEquals(setOf(a, b), tags.tagIdsFor(id).toSet())
    }

    @Test fun deletingATagKeepsEntriesAndClearsActive() = runBlocking {
        val t = tags.findOrCreate("Wedding")
        tags.setActive(t)
        val id = spend(10_000_00, listOf(t))
        tags.delete(t)
        assertTrue(tags.tagIdsFor(id).isEmpty())
        assertTrue(tags.summaries.first().isEmpty())
        assertNull(tags.activeTagId.first())
        assertEquals(10_000_00L, db.txns().get(id)!!.txn.amount)
    }

    @Test fun searchFindsEntriesByTagName() = runBlocking {
        val t = tags.findOrCreate("Dashain 2083")
        spend(3_000_00, listOf(t)); spend(50_00, null)
        assertEquals(1, db.txns().observeSearch("%dashain%", 50).first().size)
    }
}
