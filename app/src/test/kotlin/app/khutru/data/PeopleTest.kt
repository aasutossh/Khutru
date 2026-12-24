package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.PersonEntity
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
class PeopleTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var cats: CategoryRepository
    private lateinit var txns: TxnRepository
    private lateinit var people: PeopleRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app); val session = Session(settings)
        cats = CategoryRepository(db, session, settings); txns = TxnRepository(db, session); people = PeopleRepository(db, session, txns)
    }
    @After fun tearDown() { db.close() }

    private suspend fun spend(cat: String?, by: String? = null, type: TxnType = TxnType.EXPENSE) =
        txns.save(TxnDraft(type = type, accountId = "a", amount = 100, date = 1, lines = listOf(LineDraft(cat, 100)), spentBy = by))
    private suspend fun by(id: String) = db.txns().get(id)!!.txn.spentBy

    @Test fun meIsCreatedOnceAndReusesAnUnlinkedMe() = runBlocking {
        val id = people.ensureMe()
        assertEquals(id, people.ensureMe())
        assertEquals(id, people.me()?.id)
        assertEquals("Me", people.me()?.name)
    }

    @Test fun anExistingUnlinkedMeIsLinkedInsteadOfDuplicated() = runBlocking {
        val mine = people.add("me")
        assertEquals(mine, people.ensureMe())
        assertEquals(1, db.people().observeAll().first().size)
    }

    @Test fun aSecondMeFromOldSampleDataIsFoldedIn() = runBlocking {
        val id = people.ensureMe()
        val user = people.me()!!.userId
        db.people().upsert(PersonEntity("sample-me", user!!, "Me", 0, user, 0, 0, user, user))
        val food = cats.create("Food", CategoryType.EXPENSE, null, null, null)
        val t = spend(food, by = "sample-me")
        assertEquals(id, people.ensureMe())
        assertEquals(listOf(id), db.people().observeAll().first().filter { !it.deleted }.map { it.id })
        assertEquals(id, by(t))
    }

    @Test fun joiningAFamilyThatHasAPersonForMeKeepsOneMe() = runBlocking {
        // This phone made "Me" before joining; the family already had "Sita" for this user, which then synced in.
        val mine = people.ensureMe()
        val user = people.me()!!.userId!!
        db.people().upsert(PersonEntity("family-sita", "owner", "Sita", 0, user, 0, 0, "owner", "owner"))
        val t = spend(null, by = mine)
        assertEquals("family-sita", people.ensureMe())
        assertEquals(listOf("family-sita"), db.people().observeAll().first().map { it.id })
        assertEquals("family-sita", by(t))
        // On this phone the family's person for this user is still called Me.
        assertEquals(listOf("Me"), people.people.first().map { it.name })
    }

    @Test fun aMemberOwnMeTakesTheirFamilyNameOrMergesIntoTheSameName() = runBlocking {
        people.ensureMe()
        val ram = people.add("Ram")
        db.people().upsert(PersonEntity("ram-me", "u-ram", "Me", 0, "u-ram", 0, 0, "u-ram", "u-ram"))
        db.people().upsert(PersonEntity("hari-me", "u-hari", "Me", 0, "u-hari", 0, 0, "u-hari", "u-hari"))
        people.nameMembers(mapOf("u-ram" to "Ram", "u-hari" to "Hari"))
        assertEquals(ram, db.people().forUser("u-ram")!!.id)
        assertTrue(db.people().get("ram-me")!!.deleted)
        assertEquals("Hari", db.people().get("hari-me")!!.name)
        assertEquals(listOf("Hari", "Me", "Ram"), people.people.first().map { it.name }.sorted())
    }

    @Test fun assignByCategoryIncludesSubcategoriesAndRespectsOnlyUnset() = runBlocking {
        val school = cats.create("School", CategoryType.EXPENSE, null, null, null)
        val fees = cats.create("Fees", CategoryType.EXPENSE, school, null, null)
        val food = cats.create("Food", CategoryType.EXPENSE, null, null, null)
        val dad = people.add("Dad"); val kid = people.add("Kid")
        val t1 = spend(school); val t2 = spend(fees); val t3 = spend(fees, by = dad); val t4 = spend(food)

        val n = people.assignCategories(listOf(school, fees), kid, onlyUnset = true, asDefault = true)

        assertEquals(2, n)
        assertEquals(kid, by(t1)); assertEquals(kid, by(t2)); assertEquals(dad, by(t3)); assertNull(by(t4))
        assertEquals(kid, db.categories().observeAll().first().single { it.id == school }.defaultSpentBy)
        // Each changed entry has a history record naming the new person.
        assertTrue(txns.history(t1).first().any { EntryHistory.decode(it.after)?.spentBy == kid })

        people.assignCategories(listOf(fees), kid, onlyUnset = false, asDefault = false)
        assertEquals(kid, by(t3))
    }

    @Test fun mergeMovesEntriesDefaultsAndLink() = runBlocking {
        val food = cats.create("Food", CategoryType.EXPENSE, null, null, null)
        val mom = people.add("Mom"); val ama = people.add("Ama", userId = "user-mom")
        val t = spend(food, by = ama)
        people.assignCategories(listOf(food), ama, onlyUnset = true, asDefault = true)

        people.merge(ama, mom)

        assertEquals(mom, by(t))
        assertEquals(mom, db.categories().observeAll().first().single { it.id == food }.defaultSpentBy)
        val left = db.people().observeAll().first()
        assertEquals(listOf("Mom"), left.map { it.name })
        assertEquals("user-mom", left.single().userId)
    }

    @Test fun linkingIsUniquePerUserAndRemoveClearsEntries() = runBlocking {
        val a = people.add("A"); val b = people.add("B")
        val ta = spend(null, by = a)
        people.link(a, "u1"); people.link(b, "u1")
        // The person already linked to u1 is the same human: merged into b, entries and all.
        assertTrue(db.people().get(a)!!.deleted)
        assertEquals(b, by(ta))
        assertEquals(b, db.people().forUser("u1")!!.id)

        val t = spend(null, by = b)
        people.remove(b)
        assertNull(by(t))
        assertNull(db.people().forUser("u1"))
    }

    @Test fun onlyExpensesGetAPerson() = runBlocking {
        val p = people.add("P")
        val inc = spend(null, type = TxnType.INCOME)
        assertEquals(0, txns.setSpentBy(listOf(inc), p))
    }
}
