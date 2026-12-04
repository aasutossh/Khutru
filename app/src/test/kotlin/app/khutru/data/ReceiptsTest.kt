package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.KhutruDatabase
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReceiptsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var receipts: ReceiptRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        receipts = ReceiptRepository(app, db, Session(SettingsRepository(app)))
    }
    @After fun tearDown() { db.close() }

    @Test fun attachStoresFileAndQueuesUpload() = runBlocking {
        val bytes = ByteArray(12_000) { (it % 251).toByte() }
        val a = receipts.attach("txn-1", ReceiptImage(bytes, 600, 800))
        assertTrue(receipts.fileFor(a).exists())
        assertEquals(12_000L, receipts.observeFor("txn-1").first().single().bytes)
        assertEquals(listOf(a.id), db.attachments().pendingUpload().map { it.id })

        receipts.remove(a)
        assertFalse(receipts.fileFor(a).exists())
        assertTrue(receipts.observeFor("txn-1").first().isEmpty())
        assertTrue(db.attachments().pendingUpload().isEmpty())
    }

    @Test fun compressorShrinksToTarget() {
        val big = android.graphics.Bitmap.createBitmap(2400, 3200, android.graphics.Bitmap.Config.ARGB_8888)
        val img = ReceiptCompressor.compress(big)
        assertEquals(ReceiptCompressor.LONGEST_SIDE, maxOf(img.width, img.height))
        assertEquals(600, img.width)
        assertTrue(img.bytes.size <= ReceiptCompressor.TARGET_BYTES)
    }

    @Test fun longReceiptKeepsReadableWidth() {
        val long = android.graphics.Bitmap.createBitmap(1000, 4000, android.graphics.Bitmap.Config.ARGB_8888)
        val img = ReceiptCompressor.compress(long)
        assertEquals(400, img.width) // capped by the 1600 px long side
        assertEquals(1600, img.height)
    }
}
