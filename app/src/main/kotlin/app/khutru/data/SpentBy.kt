package app.khutru.data

import app.khutru.data.db.AccountEntity
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import java.time.LocalDate
import java.time.ZoneId

data class PersonTotal(val personId: String?, val amount: Long)

object SpentBy {
    /**
     * Posted expenses in [from]..[to] per person, biggest first, over the same accounts the other reports use (home
     * currency, not excluded). Entries without a person are one row with a null id. Empty when nobody is set at all.
     */
    fun totals(txns: List<TxnEntity>, accounts: List<AccountEntity>, currency: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<PersonTotal> {
        val ids = accounts.filter { it.currency == currency && !it.excludeFromReports }.map { it.id }.toSet()
        val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = txns.filter { !it.deleted && it.status == TxnStatus.POSTED && it.type == TxnType.EXPENSE && it.accountId in ids && it.date in start until end }
        if (rows.none { it.spentBy != null }) return emptyList()
        return rows.groupBy { it.spentBy }.map { (p, l) -> PersonTotal(p, l.sumOf { it.amount }) }.sortedByDescending { it.amount }
    }
}
