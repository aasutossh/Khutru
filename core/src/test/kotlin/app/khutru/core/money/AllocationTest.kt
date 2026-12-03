package app.khutru.core.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AllocationTest {
    @Test fun splitEvenlyExact() {
        assertEquals(listOf(100L, 100L, 100L), Allocation.splitEvenly(300, 3))
        assertEquals(listOf(7L), Allocation.splitEvenly(7, 1))
        assertEquals(listOf(0L, 0L), Allocation.splitEvenly(0, 2))
    }

    @Test fun splitEvenlyDistributesRemainderToFirstParts() {
        assertEquals(listOf(34L, 33L, 33L), Allocation.splitEvenly(100, 3))
        assertEquals(listOf(2L, 2L, 1L, 1L, 1L), Allocation.splitEvenly(7, 5))
        assertEquals(listOf(1L, 1L, 0L, 0L, 0L), Allocation.splitEvenly(2, 5))
    }

    @Test fun splitEvenlyNegative() {
        assertEquals(listOf(-34L, -33L, -33L), Allocation.splitEvenly(-100, 3))
        assertEquals(-1L, Allocation.splitEvenly(-1, 3).sum())
    }

    @Test fun splitEvenlyAlwaysSumsToTotal() {
        for (total in listOf(0L, 1L, 99L, 100L, 1_000_003L, -77L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            for (parts in 1..13) {
                val r = Allocation.splitEvenly(total, parts)
                assertEquals(parts, r.size)
                assertEquals(total, r.fold(0L) { a, b -> a + b }, "total=$total parts=$parts")
                assertTrue(r.max() - r.min() <= 1, "total=$total parts=$parts")
            }
        }
    }

    @Test fun splitEvenlyRejectsBadParts() {
        assertFailsWith<IllegalArgumentException> { Allocation.splitEvenly(10, 0) }
        assertFailsWith<IllegalArgumentException> { Allocation.splitEvenly(10, -1) }
    }

    @Test fun allocateProportional() {
        assertEquals(listOf(50L, 30L, 20L), Allocation.allocate(100, listOf(5, 3, 2)))
        assertEquals(listOf(500L, 300L, 200L), Allocation.allocate(1000, listOf(50, 30, 20)))
        // 100 split 1:1:1 behaves like an even split
        assertEquals(listOf(34L, 33L, 33L), Allocation.allocate(100, listOf(1, 1, 1)))
    }

    @Test fun allocateLargestRemainder() {
        // 10 * [1,2] / 3 = 3.33, 6.67 -> floor 3,6 leftover 1 goes to the larger remainder (second)
        assertEquals(listOf(3L, 7L), Allocation.allocate(10, listOf(1, 2)))
        // 100 * [1,1,2] / 4 exact
        assertEquals(listOf(25L, 25L, 50L), Allocation.allocate(100, listOf(1, 1, 2)))
        // 5 * [2,2,1]/5 = 2,2,1 exact; 7 * [2,2,1]/5 = 2.8,2.8,1.4 -> floor 2,2,1 leftover 2 -> first two
        assertEquals(listOf(3L, 3L, 1L), Allocation.allocate(7, listOf(2, 2, 1)))
    }

    @Test fun allocateZeroWeightsGetNothing() {
        assertEquals(listOf(0L, 100L, 0L), Allocation.allocate(100, listOf(0, 4, 0)))
        assertEquals(listOf(0L, 1L, 1L, 0L), Allocation.allocate(2, listOf(0, 1, 1, 0)))
        val r = Allocation.allocate(101, listOf(0, 1, 1, 0))
        assertEquals(listOf(0L, 51L, 50L, 0L), r)
    }

    @Test fun allocateNegativeMirrorsPositive() {
        assertEquals(Allocation.allocate(10, listOf(1, 2)).map { -it }, Allocation.allocate(-10, listOf(1, 2)))
    }

    @Test fun allocateAlwaysSumsToTotal() {
        val weightSets = listOf(listOf(1L, 2L, 3L), listOf(33L, 33L, 34L), listOf(1L, 1L, 1L, 1L, 1L, 1L, 1L),
            listOf(Long.MAX_VALUE, Long.MAX_VALUE, 1L), listOf(7L, 0L, 13L))
        for (total in listOf(0L, 1L, 100L, 999_999L, -12_345L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            for (w in weightSets) {
                val r = Allocation.allocate(total, w)
                assertEquals(w.size, r.size)
                assertEquals(total, r.fold(0L) { a, b -> a + b }, "total=$total w=$w")
            }
        }
    }

    @Test fun allocateRejectsBadWeights() {
        assertFailsWith<IllegalArgumentException> { Allocation.allocate(10, emptyList()) }
        assertFailsWith<IllegalArgumentException> { Allocation.allocate(10, listOf(0, 0)) }
        assertFailsWith<IllegalArgumentException> { Allocation.allocate(10, listOf(1, -1)) }
    }
}
