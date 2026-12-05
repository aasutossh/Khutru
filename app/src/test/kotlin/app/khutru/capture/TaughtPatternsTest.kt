package app.khutru.capture

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.core.sms.Direction
import app.khutru.core.sms.PatternBuilder
import app.khutru.core.sms.TeachMarks
import app.khutru.core.sms.TeachResult
import app.khutru.data.BackupManager
import app.khutru.data.db.KhutruDatabase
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Taught bank SMS formats: stored in settings, used by capture at once, re-read, switched off, and kept in backups. */
@RunWith(RobolectricTestRunner::class)
class TaughtPatternsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var store: SmsPatternStore
    private lateinit var capture: CaptureRepository
    private val t0 = 1_764_700_000_000L

    private val sample = "Dear Customer, Your A/C 0123XXXXXXX4567 has been debited by NPR 1,500.00 on 05/12/2026. Bal: NPR 25,300.50 Remarks: QR SHOP"

    private fun taught() = (PatternBuilder.build("user_t", "MUKTI_INFO", sample, TeachMarks(
        amount = sample.indexOf("1,500.00").let { it until it + 8 }, direction = Direction.DEBIT,
        directionWord = sample.indexOf("debited").let { it until it + 7 },
    ), institution = "Mukti Bank", receivedAt = t0) as TeachResult.Ok).pattern

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(app)
        settings.updateSmsPatternsJson { null }
        store = SmsPatternStore(settings)
        capture = CaptureRepository(db, settings.smsPatternsJson)
    }
    @After fun tearDown() { db.close() }

    @Test fun captureUsesATaughtFormatAndReadsOldItemsAgain() = runBlocking {
        // Before teaching only the general reader understands it.
        val before = capture.ingest("MUKTI_INFO", sample, t0)!!.second
        assertNull(before.patternId)
        store.add(taught())
        assertEquals("user_t", capture.parser().parse("MUKTI_INFO", sample, t0)?.patternId)
        assertEquals(1, capture.readAgain(app, store.current().single().senderRegex!!))
        val item = db.inbox().latestSms(10).single()
        assertEquals("user_t", capture.decode(item)?.patternId)
        assertEquals("Mukti Bank", capture.decode(item)?.institution)
        assertEquals(false, capture.decode(item)?.autoPost)
    }

    @Test fun switchingOffAndBuiltInSwitches() = runBlocking {
        store.add(taught())
        store.setEnabled("user_t", false)
        assertNull(capture.parser().parse("MUKTI_INFO", sample, t0)?.patternId)
        // A built-in format switched off is no longer used; on again, it is.
        val nic = "Your 001###12345 has been Credited by NPR 100.00 on 03/12/2026 18:42:12, Remarks: X.\nNIC ASIA BANK"
        assertEquals("nic_asia_account", capture.parser().parse("NICASIA", nic, t0)?.patternId)
        store.setBundledEnabled("nic_asia_account", false)
        assertTrue("nic_asia_account" in store.disabledBundled.first())
        assertTrue(capture.parser().parse("NICASIA", nic, t0)?.patternId != "nic_asia_account")
        store.setBundledEnabled("nic_asia_account", true)
        assertEquals("nic_asia_account", capture.parser().parse("NICASIA", nic, t0)?.patternId)
    }

    @Test fun deleteAndUndo() = runBlocking {
        store.add(taught())
        val (p, at) = store.remove("user_t")!!
        assertTrue(store.current().isEmpty())
        store.restore(p, at)
        assertEquals(listOf("user_t"), store.current().map { it.id })
    }

    @Test fun backupKeepsTaughtFormatsWithoutTheSample() = runBlocking {
        store.add(taught())
        val bytes = ByteArrayOutputStream().also { BackupManager(db, store).write(it) }.toByteArray()
        assertTrue("sample SMS must not be in the backup", !String(bytes).contains("0123XXXXXXX4567 has been"))
        settings.updateSmsPatternsJson { null }
        assertTrue(store.current().isEmpty())
        BackupManager(db, store).restore(ByteArrayInputStream(bytes))
        val back = store.current().single()
        assertEquals("user_t", back.id)
        assertNull(back.source)
        // An older backup without the key leaves the phone's taught formats alone.
        val old = ByteArrayOutputStream().also { BackupManager(db).write(it) }.toByteArray()
        BackupManager(db, store).restore(ByteArrayInputStream(old))
        assertEquals(listOf("user_t"), store.current().map { it.id })
    }
}
