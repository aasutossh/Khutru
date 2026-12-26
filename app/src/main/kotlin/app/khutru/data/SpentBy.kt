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
     * "Shared": spent for everyone (kitchen groceries, rent), not for one person. Stored in spent_by like a person id
     * (the server column is a plain uuid), but no person row has it; [shared] stands in for it in lists.
     */
    const val SHARED = "00000000-0000-0000-0000-000000000000"

    fun shared() = app.khutru.data.db.PersonEntity(SHARED, "", app.khutru.ui.i18n.t("Shared"), sortOrder = -1,
        createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "", dirty = false)

    /** Who an expense can be spent by: Shared first, then the people. Empty with one person: nobody to tell apart. */
    fun choices(people: List<app.khutru.data.db.PersonEntity>) = if (people.size < 2) emptyList() else listOf(shared()) + people

    /** This phone's own person ([me] is its user id) leads every list, right after Shared, so nobody hunts for themselves. */
    fun meFirst(people: List<app.khutru.data.db.PersonEntity>, me: String) = people.sortedBy { it.userId != me }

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
