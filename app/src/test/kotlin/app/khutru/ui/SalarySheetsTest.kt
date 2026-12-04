package app.khutru.ui

import app.khutru.core.money.Currencies
import app.khutru.data.SalaryEdits
import app.khutru.ui.settings.bonusReady
import app.khutru.ui.settings.bonusTaxOf
import app.khutru.ui.settings.parseAmount
import app.khutru.ui.settings.salaryEditsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalarySheetsTest {
    private val npr = Currencies.NPR

    @Test fun blankIsZeroAndJunkIsNull() {
        assertEquals(0L, parseAmount("", npr))
        assertEquals(0L, parseAmount("  ", npr))
        assertEquals(1_234_50L, parseAmount("1,234.5", npr))
        assertNull(parseAmount("abc", npr))
    }

    @Test fun untouchedPayslipHasNoEdits() {
        assertEquals(SalaryEdits(), salaryEditsOf(null, emptyMap(), null, npr))
    }

    @Test fun typedFiguresBecomeThisMonthsEdits() {
        val e = salaryEditsOf("90000", mapOf("CIT" to "5000", "SSF" to "x"), "", npr)
        assertEquals(90_000_00L, e.gross)
        // A line that does not parse is left as worked out; a cleared tax means none.
        assertEquals(mapOf("CIT" to 5_000_00L), e.lines)
        assertEquals(0L, e.tds)
    }

    @Test fun bonusTaxIsTypedOrWorkedOut() {
        assertEquals(1_500_00L, bonusTaxOf(null, 1_500_00L, npr))
        assertEquals(1_000_00L, bonusTaxOf("1000", 1_500_00L, npr))
        // Nothing valid typed yet: the worked-out tax stands.
        assertEquals(1_500_00L, bonusTaxOf("", 1_500_00L, npr))
        assertEquals(1_500_00L, bonusTaxOf("abc", 1_500_00L, npr))
    }

    @Test fun bonusNeedsAmountAccountAndSaneTax() {
        assertTrue(bonusReady(10_000_00L, 1_000_00L, "acc"))
        assertTrue(bonusReady(10_000_00L, 0L, "acc"))
        assertTrue(bonusReady(10_000_00L, 10_000_00L, "acc"))
        assertFalse(bonusReady(0L, 0L, "acc"))
        assertFalse(bonusReady(10_000_00L, 1_000_00L, null))
        assertFalse(bonusReady(10_000_00L, 10_000_01L, "acc"))
        assertFalse(bonusReady(10_000_00L, -1L, "acc"))
    }
}
