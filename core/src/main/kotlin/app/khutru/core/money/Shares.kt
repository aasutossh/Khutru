package app.khutru.core.money

/** Dividing a bill paid for several people. Amounts are in minor units (paisa). */
object Shares {
    /**
     * [total] split equally into [n] shares, each a whole multiple of [unit] (100 = whole rupees) where possible;
     * whatever does not divide goes to the first share (the payer's own when they are in the bill), so the shares
     * always add up to [total]. 1,000 among three: 334, 333, 333.
     */
    fun equal(total: Long, n: Int, unit: Long = 1): List<Long> {
        require(n > 0 && total >= 0 && unit > 0)
        val each = total / n / unit * unit
        val rest = total - each * n
        return List(n) { if (it == 0) each + rest else each }
    }

    /** The payer's own share once [others] are taken from [total]; negative when the others add up to more. */
    fun mine(total: Long, others: List<Long>): Long = total - others.sum()
}
