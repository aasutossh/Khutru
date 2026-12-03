package app.khutru.core.money

import java.math.BigInteger

/** Splits minor-unit totals so that the parts always sum exactly to the total (largest-remainder method). */
object Allocation {
    /** Even split; the leftover minor units go one each to the first parts. Negative totals mirror positive ones. */
    fun splitEvenly(total: Long, parts: Int): List<Long> {
        require(parts > 0) { "parts must be positive" }
        return allocate(total, List(parts) { 1L })
    }

    /**
     * Proportional split by non-negative [weights] (at least one > 0). Leftover minor units go to the parts
     * with the largest fractional remainders, earlier parts first on ties. Zero-weight parts get 0.
     */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        require(weights.isNotEmpty()) { "weights must not be empty" }
        require(weights.all { it >= 0 }) { "weights must not be negative" }
        val sum = weights.fold(BigInteger.ZERO) { a, w -> a + BigInteger.valueOf(w) }
        require(sum.signum() > 0) { "at least one weight must be positive" }

        val absTotal = BigInteger.valueOf(total).abs()
        val shares = LongArray(weights.size)
        val remainders = arrayOfNulls<BigInteger>(weights.size)
        var allocated = BigInteger.ZERO
        weights.forEachIndexed { idx, w ->
            val (q, r) = (absTotal * BigInteger.valueOf(w)).divideAndRemainder(sum)
            shares[idx] = q.toLong()
            remainders[idx] = r
            allocated += q
        }
        var leftover = (absTotal - allocated).toInt()
        val order = weights.indices.sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
        for (idx in order) {
            if (leftover == 0) break
            shares[idx]++
            leftover--
        }
        return shares.map { if (total < 0) -it else it }
    }
}
