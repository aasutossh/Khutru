package app.khutru.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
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

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app)
        val session = Session(settings)
        accounts = AccountRepository(db, session)
        importer = CashewImporter(app, db, accounts, CategoryRepository(db, session, settings), TxnRepository(db, session), settings, session)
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

    @Test fun rejectsNonSqliteFile() = runBlocking {
        val f = File(app.cacheDir, "x.csv").apply { writeText("Date,Amount\n2026-01-01,5\n") }
        try { importer.read(Uri.fromFile(f)); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("Cashew")) }
    }
}
