package app.khutru.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Phones already hold a version-1 database: upgrading must keep every entry. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = context.getDatabasePath("migration-test.db")

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), file, AndroidSQLiteDriver(), KhutruDatabase::class,
        { Room.databaseBuilder(context, KhutruDatabase::class.java, file.path).setDriver(AndroidSQLiteDriver()).build() },
        emptyList(),
    )

    @Test fun upgradesKeepEntries() {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO account (id, ownerId, name, kind, subtype, currency, openingBalance, locked, archived, excludeFromReports, sort, createdAt, updatedAt, createdBy, updatedBy, deleted, dirty) " +
                "VALUES ('a', 'u', 'Bank', 'NORMAL', 'BANK', 'NPR', 0, 0, 0, 0, 0, 1, 1, 'u', 'u', 0, 1)")
            execSQL("INSERT INTO txn (id, type, accountId, amount, date, title, status, cleared, source, createdAt, updatedAt, createdBy, updatedBy, deleted, dirty) " +
                "VALUES ('t', 'EXPENSE', 'a', 500, 1, 'Tea', 'POSTED', 0, 'MANUAL', 1, 1, 'u', 'u', 0, 1)")
            close()
        }
        val conn = helper.runMigrationsAndValidate(2, emptyList())
        conn.prepare("SELECT title, spentBy FROM txn WHERE id = 't'").use { st ->
            assertTrue(st.step()); assertEquals("Tea", st.getText(0)); assertTrue(st.isNull(1))
        }
        conn.prepare("SELECT count(*) FROM person").use { st -> assertTrue(st.step()); assertEquals(0L, st.getLong(0)) }
        conn.close()
        // And on to v3 (person.userId, category.defaultSpentBy).
        val v3 = helper.runMigrationsAndValidate(3, emptyList())
        v3.prepare("SELECT title FROM txn WHERE id = 't'").use { st -> assertTrue(st.step()); assertEquals("Tea", st.getText(0)) }
        v3.close()
        // v4: txn.occurrence (which recurring payment an entry pays).
        val v4 = helper.runMigrationsAndValidate(4, emptyList())
        v4.prepare("SELECT occurrence FROM txn WHERE id = 't'").use { st -> assertTrue(st.step()); assertTrue(st.isNull(0)) }
        v4.close()
        // v5: account.reconciledAt / reconciledBalance.
        val v5 = helper.runMigrationsAndValidate(5, emptyList())
        v5.prepare("SELECT reconciledAt FROM account").use { st -> if (st.step()) assertTrue(st.isNull(0)) }
        v5.close()
    }
}
