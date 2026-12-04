package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.capture.CaptureRepository
import app.khutru.core.rules.Actions
import app.khutru.core.rules.Candidate
import app.khutru.core.rules.Conditions
import app.khutru.core.sms.Direction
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
class RulesAndQuickEntriesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var rules: RuleRepository
    private lateinit var templates: TemplateRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val session = Session(SettingsRepository(app))
        rules = RuleRepository(db, session); templates = TemplateRepository(db, session)
    }
    @After fun tearDown() { db.close() }

    @Test fun ruleSetsCategoryFromText() = runBlocking {
        rules.save(null, "Bhatbhateni", Conditions(textContains = "bhatbhateni", direction = Direction.DEBIT), Actions(setCategory = "groceries"))
        assertEquals("groceries", rules.apply(Candidate(1_000_00, Direction.DEBIT, title = "BHATBHATENI Koteshwor")).categoryId)
        assertNull(rules.apply(Candidate(1_000_00, Direction.CREDIT, title = "Bhatbhateni refund")).categoryId)
    }

    @Test fun earlierRuleWinsAndDisabledRulesAreSkipped() = runBlocking {
        rules.save(null, "A", Conditions(textContains = "daraz"), Actions(setCategory = "shopping"))
        rules.save(null, "B", Conditions(textContains = "daraz"), Actions(setCategory = "electronics"))
        assertEquals("shopping", rules.apply(Candidate(500_00, Direction.DEBIT, title = "Daraz order")).categoryId)
        val first = rules.rules.first().first { it.first.name == "A" }.first
        rules.setEnabled(first.id, false)
        assertEquals("electronics", rules.apply(Candidate(500_00, Direction.DEBIT, title = "Daraz order")).categoryId)
    }

    @Test fun ignoreRuleFilesCapturedSmsAsDismissed() = runBlocking {
        rules.save(null, "Cashback offers", Conditions(textContains = "cashback"), Actions(ignore = true))
        val capture = CaptureRepository(db)
        assertNull(capture.ingest("ESEWA", "You received NPR 50 cashback from eSewa. Bal NPR 1,000", 1_764_700_000_000))
        assertEquals(0, capture.waitingCount())
        assertEquals("DISMISSED", db.inbox().since(0).single().status)
    }

    @Test fun quickEntryRoundTrip() = runBlocking {
        templates.save("Tea", TxnTemplate(TxnType.EXPENSE, "cash", amount = 50_00, title = "Tea", lines = listOf(TemplateLine("tea", 50_00))))
        val q = templates.all.first().single()
        assertEquals("Tea", q.name)
        assertEquals(50_00L, q.template.amount)
        templates.rename(q.id, "Chiya")
        assertEquals("Chiya", templates.all.first().single().name)
        templates.delete(q.id)
        assertTrue(templates.all.first().isEmpty())
    }
}
