package app.khutru.capture

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WalletNotificationTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var capture: CaptureRepository
    private val t0 = 1_764_700_000_000L

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        capture = CaptureRepository(db)
    }
    @After fun tearDown() { db.close() }

    @Test fun onlyWalletAppsAreRead() = runBlocking {
        assertNull(capture.ingestNotification("com.example.fake", "Khalti", "Rs. 500 has been loaded to your Khalti wallet.", t0))
        assertNotNull(capture.ingestNotification("com.khalti", "Khalti", "Rs. 500 has been loaded to your Khalti wallet.", t0))
    }

    @Test fun imePaySmsGoesToTheMergedKhaltiWallet() = runBlocking {
        val p = capture.ingest("IMEPAY", "Rs. 2,000 has been loaded to your IME Pay wallet.", t0)!!.second
        assertEquals("Khalti", p.institution)
        assertEquals(2_000_00L, p.amountMinor)
        // Unverified package names are not read.
        assertNull(capture.ingestNotification("com.f1soft.imepay", "IME Pay", "Rs. 2,000 has been loaded to your IME Pay wallet.", t0))
    }

    @Test fun samePaymentAsSmsAndNotificationIsListedOnce() = runBlocking {
        assertNotNull(capture.ingest("KHALTI", "Rs. 500 has been loaded to your Khalti wallet.", t0))
        // The app's notification for the same load, two minutes later: kept as a duplicate, not listed for review.
        assertNull(capture.ingestNotification("com.khalti", "Khalti", "Rs. 500 has been loaded to your Khalti wallet. Thank you", t0 + 120_000))
        assertEquals(1, db.inbox().since(0).count { it.status == "DUPLICATE" })
        // A second, separate load an hour later is kept.
        assertNotNull(capture.ingestNotification("com.khalti", "Khalti", "Rs. 500 has been loaded to your Khalti wallet. Thanks", t0 + 3_600_000))
        assertEquals(2, capture.waitingCount())
    }

    @Test fun repeatedNotificationIsIgnored() = runBlocking {
        assertNotNull(capture.ingestNotification("com.f1soft.esewa", "eSewa", "You paid NPR 250 to Momo House.", t0))
        assertNull(capture.ingestNotification("com.f1soft.esewa", "eSewa", "You paid NPR 250 to Momo House.", t0 + 5_000))
    }
}
