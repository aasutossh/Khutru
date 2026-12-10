package app.khutru.core.money

import org.junit.Assert.assertEquals
import org.junit.Test

class SharesTest {
    @Test fun thousandAmongThreeInWholeRupees() {
        assertEquals(listOf(334_00L, 333_00L, 333_00L), Shares.equal(1_000_00, 3, unit = 100))
    }

    @Test fun evenSplitHasNoRemainder() {
        assertEquals(listOf(250_00L, 250_00L, 250_00L, 250_00L), Shares.equal(1_000_00, 4, unit = 100))
    }

    @Test fun paisaTotalKeepsTheOddPaisaOnTheFirstShare() {
        val s = Shares.equal(100_50, 2, unit = 100)
        assertEquals(listOf(50_50L, 50_00L), s)
        assertEquals(100_50L, s.sum())
    }

    @Test fun smallerThanOneUnitEachGoesAllToTheFirst() {
        assertEquals(listOf(50L, 0L, 0L), Shares.equal(50, 3, unit = 100))
    }

    @Test fun oneShareIsTheWhole() {
        assertEquals(listOf(999_99L), Shares.equal(999_99, 1, unit = 100))
    }

    @Test fun mineIsWhatOthersLeave() {
        assertEquals(250_00L, Shares.mine(1_000_00, listOf(375_00, 375_00)))
        assertEquals(-100L, Shares.mine(1_000_00, listOf(1_000_00, 100)))
    }
}
