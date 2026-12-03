package app.khutru.core.importer

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Cashew (github.com/jameskokoska/Cashew, drift schema v46) rows, as read from its `.sql` backup (a SQLite file).
 * Dates are raw column values: drift stores epoch seconds by default, but text and millisecond values are accepted.
 */
data class CashewWallet(val pk: String, val name: String, val currency: String?, val decimals: Int = 2, val order: Int = 0)

data class CashewCategory(val pk: String, val name: String, val income: Boolean, val parentPk: String?, val colour: String? = null, val order: Int = 0)

data class CashewTxn(
    val pk: String,
    val pairedPk: String?,
    val name: String,
    /** Major units. Signed: Cashew wallet balances are the plain sum of this column, so negative is money out. */
    val amount: Double,
    val note: String,
    val categoryPk: String,
    val subCategoryPk: String?,
    val walletPk: String,
    val date: Any?,
    val income: Boolean,
    /** TransactionSpecialType index: 0 upcoming, 1 subscription, 2 repetitive, 3 credit (lent), 4 debt (borrowed). */
    val type: Int?,
    /** Credit/debt: true while open; Cashew sets it false once the money was received/paid back. */
    val paid: Boolean,
    val skipPaid: Boolean,
    /** Raw date_time_modified: for a settled credit/debt, roughly when it was settled. */
    val modified: Any? = null,
)

enum class PlannedKind { EXPENSE, INCOME, TRANSFER, ADJUSTMENT }

/** One Khutru entry to create. Amounts are minor units of the wallet's currency; [amount] is signed only for ADJUSTMENT. */
data class PlannedEntry(
    val sourceRef: String,
    val kind: PlannedKind,
    val walletPk: String,
    val toWalletPk: String?,
    val amount: Long,
    val toAmount: Long?,
    val epochMillis: Long,
    val title: String,
    val note: String?,
    /** Cashew category pk to file the entry under (subcategory when set), null for transfers/adjustments. */
    val categoryPk: String?,
)

data class SkippedRow(val pk: String, val reason: String)

data class CashewPlan(
    val entries: List<PlannedEntry>,
    val skipped: List<SkippedRow>,
    /** Cashew's own balance per wallet (sum of counted amounts), minor units, for the after-import check. */
    val expectedBalance: Map<String, Long>,
) {
    val transfers: Int get() = entries.count { it.kind == PlannedKind.TRANSFER }
}

object CashewImport {
    /** Cashew's built-in "Balance Correction" category, used for transfers and corrections. */
    const val BALANCE_CORRECTION_PK = "0"

    fun toMillis(raw: Any?, zone: ZoneId): Long? = when (raw) {
        null -> null
        is Number -> raw.toLong().let { if (it > 100_000_000_000L) it else it * 1000 }
        is String -> raw.trim().let { s ->
            s.toLongOrNull()?.let { toMillis(it, zone) }
                ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
                ?: runCatching { LocalDateTime.parse(s.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        }
        else -> null
    }

    fun toMinor(amount: Double, decimals: Int): Long =
        BigDecimal(amount.toString()).movePointRight(decimals).setScale(0, RoundingMode.HALF_UP).toLong()

    /** Whether Cashew counts this row in balances: future/unpaid scheduled rows do not. */
    private fun counted(t: CashewTxn): Boolean = when (t.type) {
        null, 3, 4 -> true
        else -> t.paid && !t.skipPaid
    }

    /** Lent/borrowed money that Cashew marks as received/paid back: no longer in Cashew's balance. */
    private fun settledLoan(t: CashewTxn): Boolean = (t.type == 3 || t.type == 4) && !t.paid

    /**
     * Maps a Cashew backup to Khutru entries.
     * - Sign of `amount` decides direction (negative = out).
     * - Two rows linked by `paired_transaction_fk`, or two Balance Correction rows with opposite amounts on the same
     *   moment in different wallets, become one transfer; a lone Balance Correction row becomes an adjustment.
     * - Unpaid or skipped upcoming/subscription/repetitive rows are not imported (Khutru recurring payments replace them).
     * - Credit/debt rows (lent/borrowed) are imported as plain money in/out, titled so they can be moved to a loan later.
     * [decimalsOf] gives the minor digits Khutru uses for each wallet's currency.
     */
    fun plan(wallets: List<CashewWallet>, txns: List<CashewTxn>, decimalsOf: (CashewWallet) -> Int, zone: ZoneId): CashewPlan {
        val walletBy = wallets.associateBy { it.pk }
        val skipped = mutableListOf<SkippedRow>()
        val entries = mutableListOf<PlannedEntry>()
        val expected = HashMap<String, Long>()
        val usable = mutableListOf<Pair<CashewTxn, Long>>()
        for (t in txns) {
            val w = walletBy[t.walletPk]
            val ms = toMillis(t.date, zone)
            when {
                w == null -> skipped += SkippedRow(t.pk, "unknown account")
                ms == null -> skipped += SkippedRow(t.pk, "unreadable date")
                !counted(t) -> skipped += SkippedRow(t.pk, if (t.skipPaid) "skipped scheduled payment" else "future/unpaid scheduled payment")
                toMinor(t.amount, decimalsOf(w)) == 0L -> skipped += SkippedRow(t.pk, "zero amount")
                else -> {
                    usable += t to ms
                    if (!settledLoan(t)) expected.merge(t.walletPk, toMinor(t.amount, decimalsOf(w)), Long::plus)
                }
            }
        }
        val byPk = usable.associateBy { it.first.pk }
        val used = HashSet<String>()

        fun transfer(out: Pair<CashewTxn, Long>, inn: Pair<CashewTxn, Long>) {
            val (o, ms) = out; val (i, _) = inn
            val wo = walletBy.getValue(o.walletPk); val wi = walletBy.getValue(i.walletPk)
            val amt = -toMinor(o.amount, decimalsOf(wo)); val toAmt = toMinor(i.amount, decimalsOf(wi))
            entries += PlannedEntry("cashew:${o.pk}", PlannedKind.TRANSFER, o.walletPk, i.walletPk, amt, toAmt.takeIf { it != amt }, ms,
                o.name.ifBlank { i.name }.ifBlank { "Transfer" }, o.note.ifBlank { i.note }.ifBlank { null }, null)
            used += o.pk; used += i.pk
        }

        // 1. Explicit pairs.
        for (p in usable) {
            val t = p.first
            if (t.pk in used) continue
            val other = t.pairedPk?.let { byPk[it] } ?: continue
            if (other.first.pk in used || other.first.walletPk == t.walletPk) continue
            if ((t.amount < 0) == (other.first.amount < 0)) continue
            if (t.amount < 0) transfer(p, other) else transfer(other, p)
        }
        // 2. Balance-correction pairs (older backups without paired_transaction_fk).
        val corrections = usable.filter { it.first.pk !in used && it.first.categoryPk == BALANCE_CORRECTION_PK }
        for (o in corrections.filter { it.first.amount < 0 }) {
            if (o.first.pk in used) continue
            val match = corrections.firstOrNull { i ->
                i.first.pk !in used && i.first.amount > 0 && i.first.walletPk != o.first.walletPk &&
                    kotlin.math.abs(i.second - o.second) <= 60_000 && (walletBy[i.first.walletPk]?.currency != walletBy[o.first.walletPk]?.currency ||
                    toMinor(i.first.amount, decimalsOf(walletBy.getValue(i.first.walletPk))) == -toMinor(o.first.amount, decimalsOf(walletBy.getValue(o.first.walletPk))))
            } ?: continue
            transfer(o, match)
        }
        // 3. Everything else.
        for ((t, ms) in usable) {
            if (t.pk in used) continue
            val minor = toMinor(t.amount, decimalsOf(walletBy.getValue(t.walletPk)))
            val title = when (t.type) {
                3 -> "Lent: " + t.name.ifBlank { "loan" }
                4 -> "Borrowed: " + t.name.ifBlank { "loan" }
                else -> t.name
            }
            entries += if (t.categoryPk == BALANCE_CORRECTION_PK) {
                PlannedEntry("cashew:${t.pk}", PlannedKind.ADJUSTMENT, t.walletPk, null, minor, null, ms, title.ifBlank { "Balance correction" }, t.note.ifBlank { null }, null)
            } else {
                PlannedEntry("cashew:${t.pk}", if (minor < 0) PlannedKind.EXPENSE else PlannedKind.INCOME, t.walletPk, null, kotlin.math.abs(minor), null, ms,
                    title, t.note.ifBlank { null }, t.subCategoryPk ?: t.categoryPk)
            }
            // A settled loan: add the money coming back (lent) or going out (borrowed) so the balance matches Cashew.
            if (settledLoan(t) && t.categoryPk != BALANCE_CORRECTION_PK) {
                val at = maxOf(ms, toMillis(t.modified, zone) ?: ms)
                entries += PlannedEntry("cashew:${t.pk}:settled", if (minor < 0) PlannedKind.INCOME else PlannedKind.EXPENSE, t.walletPk, null,
                    kotlin.math.abs(minor), null, at, (if (t.type == 3) "Received back: " else "Paid back: ") + t.name.ifBlank { "loan" },
                    "Settled in Cashew", t.subCategoryPk ?: t.categoryPk)
            }
        }
        return CashewPlan(entries.sortedBy { it.epochMillis }, skipped, expected)
    }
}
