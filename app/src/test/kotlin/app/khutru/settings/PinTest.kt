package app.khutru.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PinTest {
    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Application>())

    @Test fun pinIsHashedAndChecked() = runBlocking {
        settings.setPin("4821")
        assertEquals(4, settings.security.first().pinLength)
        assertTrue(settings.checkPin("4821").ok)
        assertFalse(settings.checkPin("1111").ok)
        settings.clearPin()
        assertFalse(settings.security.first().usesPin)
    }

    @Test fun fiveWrongTriesPauseEntryEvenForTheRightPin() = runBlocking {
        settings.setPin("123456")
        val t = 1_000_000L
        repeat(4) { assertEquals(0L, settings.checkPin("000000", t).waitMs) }
        assertEquals(30_000L, settings.checkPin("000000", t).waitMs)
        // While paused even the right PIN is refused.
        assertFalse(settings.checkPin("123456", t + 10_000).ok)
        assertTrue(settings.checkPin("123456", t + 31_000).ok)
    }

    @Test fun pausesGrow() = runBlocking {
        settings.setPin("2468")
        val t = 1_000_000L
        repeat(5) { settings.checkPin("0000", t) }
        repeat(4) { settings.checkPin("0000", t + 31_000) }
        assertEquals(60_000L, settings.checkPin("0000", t + 31_000).waitMs)
    }
}
