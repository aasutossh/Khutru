package app.khutru.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Builds a small Cashew v46-shaped SQLite file and imports it end to end. */
@RunWith(RobolectricTestRunner::class)
class CashewImporterTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var importer: CashewImporter
    private lateinit var accounts: AccountRepository
    private lateinit var recurring: RecurringRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app)
        val session = Session(settings)
        accounts = AccountRepository(db, session)
        val txns = TxnRepository(db, session)
        recurring = RecurringRepository(db, session, txns)
        importer = CashewImporter(app, db, accounts, CategoryRepository(db, session, settings), txns, settings, session, recurring)
    }

    @After fun tearDown() { db.close() }

    private fun cashewFile(): File {
        val f = File(app.cacheDir, "cashew-test.sql").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { s ->
            s.execSQL("""CREATE TABLE wallets (wallet_pk TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, colour TEXT, icon_name TEXT,
                date_created INTEGER NOT NULL, date_time_modified INTEGER, "order" INTEGER NOT NULL, currency TEXT, currency_format TEXT,
                decimals INTEGER NOT NULL DEFAULT 2, home_page_widget_display TEXT)""")
            s.execSQL("""CREATE TABLE categories (category_pk TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, colour TEXT, icon_name TEXT,
                emoji_icon_name TEXT, date_created INTEGER NOT NULL, date_time_modified INTEGER, "order" INTEGER NOT NULL,
                income INTEGER NOT NULL DEFAULT 0, method_added INTEGER, main_category_pk TEXT)""")
            s.execSQL("""CREATE TABLE transactions (transaction_pk TEXT NOT NULL PRIMARY KEY, paired_transaction_fk TEXT, name TEXT NOT NULL,
                amount REAL NOT NULL, note TEXT NOT NULL, category_fk TEXT NOT NULL, sub_category_fk TEXT, wallet_fk TEXT NOT NULL DEFAULT '0',
                date_created INTEGER NOT NULL, date_time_modified INTEGER, original_date_due INTEGER, income INTEGER NOT NULL DEFAULT 0,
                period_length INTEGER, reoccurrence INTEGER, end_date INTEGER, upcoming_transaction_notification INTEGER, type INTEGER,
                paid INTEGER NOT NULL DEFAULT 0, created_another_future_transaction INTEGER, skip_paid INTEGER NOT NULL DEFAULT 0,
                method_added INTEGER, transaction_owner_email TEXT, transaction_original_owner_email TEXT, shared_key TEXT,
                shared_old_key TEXT, shared_status INTEGER, shared_date_updated INTEGER, shared_reference_budget_pk TEXT,
                objective_fk TEXT, objective_loan_fk TEXT, budget_fks_exclude TEXT)""")
            s.execSQL("INSERT INTO wallets VALUES ('0','Cash','0xff4caf50',NULL,1780000000,NULL,0,'npr',NULL,2,NULL)")
            s.execSQL("INSERT INTO wallets VALUES ('w2','NIC Asia',NULL,NULL,1780000000,NULL,1,'npr',NULL,2,NULL)")
            s.execSQL("INSERT INTO categories VALUES ('0','Balance Correction',NULL,NULL,NULL,1780000000,NULL,0,0,NULL,NULL)")
            s.execSQL("INSERT INTO categories VALUES ('c1','Dining',NULL,NULL,NULL,1780000000,NULL,1,0,NULL,NULL)")
            s.execSQL("INSERT INTO categories VALUES ('c1a','Momo',NULL,NULL,NULL,1780000000,NULL,0,0,NULL,'c1')")
            s.execSQL("INSERT INTO categories VALUES ('c2','Salary',NULL,NULL,NULL,1780000000,NULL,2,1,NULL,NULL)")
            fun tx(pk: String, paired: String?, name: String, amt: Double, cat: String, sub: String?, w: String, date: Long, type: Int?, paid: Int) =
                s.execSQL("INSERT INTO transactions (transaction_pk,paired_transaction_fk,name,amount,note,category_fk,sub_category_fk,wallet_fk,date_created,income,type,paid,skip_paid) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,0)",
                    arrayOf<Any?>(pk, paired, name, amt, "", cat, sub, w, date, if (amt > 0) 1 else 0, type, paid))
            tx("t1", null, "Salary", 80000.0, "c2", null, "w2", 1780000000, null, 0)
            tx("t2", null, "Momo", -250.5, "c1", "c1a", "0", 1780100000, null, 0)
            tx("t3", "t4", "ATM", -5000.0, "0", null, "w2", 1780200000, null, 0)
            tx("t4", "t3", "ATM", 5000.0, "0", null, "0", 1780200000, null, 0)
            tx("t5", null, "Netflix", -1200.0, "c1", null, "w2", 1790000000, 1, 0) // upcoming subscription, unpaid
        }
        return f
    }

    @Test fun importsAccountsCategoriesTransfersAndBalancesOnce() = runBlocking {
        accounts.save(AccountEntity(id = "mine", ownerId = "", name = "cash", currency = "NPR", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
        val uri = Uri.fromFile(cashewFile())
        val preview = importer.read(uri)
        assertEquals(3, preview.plan.entries.size) // salary, momo, one transfer
        assertEquals(1, preview.plan.transfers)
        assertEquals(1, preview.plan.skipped.size)
        assertEquals("mine", preview.existingMatch["0"]?.id) // merged by name, case-insensitive

        val r = importer.import(preview)
        assertEquals(3, r.created); assertTrue(r.failed.isEmpty()); assertEquals(1, r.newAccounts)
        r.checks.forEach { assertEquals(it.account, it.cashew, it.khutru) }
        val nic = accounts.accounts.first().single { it.name == "NIC Asia" }
        assertEquals(80000_00L - 5000_00L, db.accounts().balanceAt(nic.id, Long.MAX_VALUE))
        assertEquals(5000_00L - 250_50L, db.accounts().balanceAt("mine", Long.MAX_VALUE))

        val momo = db.txns().findBySourceRef("cashew:t2")!!
        val line = db.txns().get(momo.id)!!.lines.single()
        val cats = db.categories().observeAll().first()
        val sub = cats.single { it.id == line.categoryId }
        assertEquals("Momo", sub.name); assertEquals("Dining", cats.single { it.id == sub.parentId }.name)
        val atm = db.txns().findBySourceRef("cashew:t3")!!
        assertEquals(TxnType.TRANSFER, atm.type); assertEquals(nic.id, atm.accountId); assertEquals("mine", atm.toAccountId)

        // Second run: nothing new.
        val again = importer.read(Uri.fromFile(cashewFile()))
        assertEquals(3, again.alreadyImported)
        val r2 = importer.import(again)
        assertEquals(0, r2.created); assertEquals(0, r2.newAccounts); assertEquals(0, r2.newCategories)
    }

    /** Family: an income category in Cashew that also holds expenses; Savings plan: a monthly repeating payment still running. */
    private fun withFamilyAndSavings(): File = cashewFile().also { f ->
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { s ->
            s.execSQL("INSERT INTO categories VALUES ('c3','Family',NULL,NULL,NULL,1780000000,NULL,3,1,NULL,NULL)")
            s.execSQL("INSERT INTO categories VALUES ('c4','Bills',NULL,NULL,NULL,1780000000,NULL,4,0,NULL,NULL)")
            fun tx(pk: String, name: String, amt: Double, cat: String, date: Long, type: Int?, paid: Int, period: Int? = null, re: Int? = null, end: Long? = null) =
                s.execSQL("INSERT INTO transactions (transaction_pk,name,amount,note,category_fk,wallet_fk,date_created,income,type,paid,skip_paid,period_length,reoccurrence,end_date) VALUES (?,?,?,?,?,?,?,?,?,?,0,?,?,?)",
                    arrayOf<Any?>(pk, name, amt, "", cat, "w2", date, if (amt > 0) 1 else 0, type, paid, period, re, end))
            (1..3).forEach { i ->
                tx("m$i", "Received", 10000.0, "c3", 1780000000L + i, null, 0)
                tx("m${i + 3}", "Sent", -3000.0, "c3", 1780050000L + i, null, 0)
            }
            tx("refund", "Momo refund", 100.0, "c1", 1780060000, null, 0) // one refund does not make Dining both-ways
            // 2026-05-15, 2026-06-15 paid; 2026-07-15 next. 1778860800 = 2026-05-15T16:00Z (21:45 in Kathmandu).
            tx("r1", "Savings plan", -1000.0, "c4", 1778860800, 2, 1, 1, 3, 1854555300)
            tx("r2", "Savings plan", -1000.0, "c4", 1781539200, 2, 1, 1, 3, 1854555300)
            tx("r3", "Savings plan", -1000.0, "c4", 1784131200, 2, 0, 1, 3, 1854555300)
        }
    }

    @Test fun bothWaysCategoriesAndRunningRepeatsComeAcross() = runBlocking {
        val preview = importer.read(Uri.fromFile(withFamilyAndSavings()))
        assertEquals(1, preview.newRules)
        assertEquals(setOf("c3"), preview.bothWays)
        val r = importer.import(preview)
        assertEquals(1, r.rules)

        val family =db.categories().all().single { it.name == "Family" }
        assertEquals(CategoryType.BOTH, family.type)
        assertEquals(CategoryType.EXPENSE, db.categories().all().single { it.name == "Dining" }.type)
        val out = db.txns().findBySourceRef("cashew:m4")!!
        assertEquals(TxnType.EXPENSE, out.type)
        assertEquals(family.id, db.txns().get(out.id)!!.lines.single().categoryId)

        val rule = db.recurring().active().single()
        assertEquals("Savings plan", rule.name); assertEquals("MONTHLY", rule.freq)
        assertEquals(java.time.LocalDate.of(2026, 5, 15), java.time.Instant.ofEpochMilli(rule.anchorDate).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
        val t = recurring.template(rule)!!
        assertEquals(100000L, t.amount); assertEquals(TxnType.EXPENSE, t.type)
        // Both paid months are linked to the rule; the unpaid one is not an entry.
        val linked = db.recurring().observeEntries(rule.id).first()
        assertEquals(listOf("cashew:r1", "cashew:r2"), linked.map { it.sourceRef })
        assertEquals(null, db.txns().findBySourceRef("cashew:r3"))

        // Imported before: nothing more to add; undo takes the rule away with the entries.
        assertEquals(0, importer.read(Uri.fromFile(withFamilyAndSavings())).newRules)
        importer.undo()
        assertTrue(db.recurring().active().isEmpty())
    }

    /** Someone who imported before this version: the same file widens the category and adds the rule. */
    @Test fun reimportAddsWhatEarlierVersionsLeftOut() = runBlocking {
        val first = importer.import(importer.read(Uri.fromFile(withFamilyAndSavings())))
        assertEquals(1, first.rules)
        // Pretend an older import: one-way category, no rule.
        val family =db.categories().all().single { it.name == "Family" }
        db.categories().upsert(family.copy(type = CategoryType.INCOME))
        db.recurring().active().forEach { recurring.delete(it.id) }
        val again = importer.read(Uri.fromFile(withFamilyAndSavings()))
        assertEquals(1, again.toWiden)
        assertEquals(0, again.newRules) // a rule deleted since is not brought back
        importer.import(again)
        assertEquals(CategoryType.BOTH, db.categories().all().single { it.name == "Family" }.type)
        assertEquals(1, db.categories().all().count { it.name == "Family" && !it.deleted })
    }

    @Test fun rejectsNonSqliteFile() = runBlocking {
        val f = File(app.cacheDir, "x.csv").apply { writeText("Date,Amount\n2026-01-01,5\n") }
        try { importer.read(Uri.fromFile(f)); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("Cashew")) }
    }

    /** The fixture with row [pk] edited in Cashew at [modifiedSec]: new amount, and its transfer twin too. */
    private fun editedFile(pk: String, amount: Double, modifiedSec: Long, twin: String? = null, twinAmount: Double? = null): File = cashewFile().also { f ->
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { s ->
            s.execSQL("UPDATE transactions SET amount = ?, date_time_modified = ? WHERE transaction_pk = ?", arrayOf<Any?>(amount, modifiedSec, pk))
            if (twin != null) s.execSQL("UPDATE transactions SET amount = ? WHERE transaction_pk = ?", arrayOf<Any?>(twinAmount, twin))
        }
    }

    private val later = 4102444800L // 2100: edited in Cashew after anything here

    /** An entry changed in Cashew after the import is updated by importing again; its category and line stay. */
    @Test fun changedInCashewIsUpdated() = runBlocking {
        importer.import(importer.read(Uri.fromFile(cashewFile())))
        val before = db.txns().findBySourceRef("cashew:t2")!!
        val cat = db.txns().get(before.id)!!.lines.single().categoryId
        val again = importer.read(Uri.fromFile(editedFile("t2", -266.5, later)))
        assertEquals(1, again.toUpdate); assertEquals(0, again.keptHere); assertTrue(again.hasWork)
        val r = importer.import(again)
        assertEquals(0, r.created); assertEquals(1, r.updated)
        val after = db.txns().get(before.id)!!
        assertEquals(266_50L, after.txn.amount)
        assertEquals(266_50L, after.lines.single { !it.deleted }.amount)
        assertEquals(cat, after.lines.single { !it.deleted }.categoryId)
        r.checks.forEach { assertEquals(it.account, it.cashew, it.khutru) }
        // A transfer edited on both sides.
        val t = importer.read(Uri.fromFile(editedFile("t3", -5016.0, later, "t4", 5000.0)))
        assertEquals(1, t.toUpdate)
        importer.import(t)
        val atm = db.txns().findBySourceRef("cashew:t3")!!
        assertEquals(5016_00L, atm.amount); assertEquals(5000_00L, atm.toAmount)
        // Nothing left to bring across.
        assertEquals(0, importer.read(Uri.fromFile(editedFile("t3", -5016.0, later, "t4", 5000.0))).toUpdate)
    }

    /** Changed here after it was changed in Cashew: this app's version wins. */
    @Test fun changedHereLaterIsKept() = runBlocking {
        importer.import(importer.read(Uri.fromFile(cashewFile())))
        val again = importer.read(Uri.fromFile(editedFile("t2", -266.5, 1781000000)))
        assertEquals(0, again.toUpdate); assertEquals(1, again.keptHere); assertTrue(!again.hasWork)
        importer.import(again)
        assertEquals(250_50L, db.txns().findBySourceRef("cashew:t2")!!.amount)
    }

    /** A family member's imported entry (in a shared account) is theirs: this user's re-import or undo never touches it. */
    @Test fun someoneElsesEntryIsLeftAlone() = runBlocking {
        importer.import(importer.read(Uri.fromFile(cashewFile())))
        val id = db.txns().findBySourceRef("cashew:t2")!!.id
        db.openHelper.writableDatabase.execSQL("UPDATE txn SET createdBy = 'family-member' WHERE id = ?", arrayOf<Any?>(id))
        val again = importer.read(Uri.fromFile(editedFile("t2", -266.5, later)))
        assertEquals(0, again.toUpdate); assertEquals(1, again.keptHere)
        importer.import(again)
        assertEquals(250_50L, db.txns().findBySourceRef("cashew:t2")!!.amount)
        importer.undo()
        assertEquals(id, db.txns().findBySourceRef("cashew:t2")!!.id) // undo removes only this user's entries
    }

    /** Deleted here: importing again does not bring it back; after an undo, importing again does. */
    @Test fun deletedHereStaysDeletedUntilUndo() = runBlocking {
        val txns = TxnRepository(db, Session(SettingsRepository(app)))
        importer.import(importer.read(Uri.fromFile(cashewFile())))
        txns.delete(db.txns().findBySourceRef("cashew:t2")!!.id)
        val again = importer.read(Uri.fromFile(editedFile("t2", -266.5, later)))
        assertEquals(3, again.alreadyImported); assertEquals(0, again.toUpdate)
        assertEquals(0, importer.import(again).created)
        assertEquals(null, db.txns().findBySourceRef("cashew:t2"))

        importer.undo()
        val fresh = importer.read(Uri.fromFile(cashewFile()))
        assertEquals(0, fresh.alreadyImported)
        assertEquals(3, importer.import(fresh).created)
    }
}
