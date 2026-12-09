package app.khutru.data

import app.khutru.core.goal.GoalProgress
import app.khutru.core.goal.Goals
import app.khutru.data.db.GoalEntity
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A goal with what it has saved so far: its account's balance, or the amount kept by hand. */
data class GoalView(
    val goal: GoalEntity,
    val progress: GoalProgress,
    /** The linked account's name; null when saved by hand (or the account is gone). */
    val accountName: String?,
    val currency: String,
) {
    val targetDay: LocalDate? get() = goal.targetDate?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
}

/** Savings goals: what the family is putting money aside for. */
class GoalRepository(private val db: KhutruDatabase, private val session: Session) {
    private val zone = ZoneId.systemDefault()

    val count: Flow<Int> = db.goals().observeCount()

    /** Every goal, running ones first (soonest date first), then finished ones. */
    // Balances are read only while some goal is kept in an account: no goals (or none linked) costs no balance query
    // each time an entry changes.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val views: Flow<List<GoalView>> = db.goals().observeAll().flatMapLatest { goals ->
        if (goals.none { it.accountId != null }) flowOf(build(goals, emptyList(), emptyList()))
        else combine(db.accounts().observeAll(), db.accounts().observeBalances()) { accounts, balances -> build(goals, accounts, balances) }
    }

    private fun build(goals: List<GoalEntity>, accounts: List<app.khutru.data.db.AccountEntity>,
                      balances: List<app.khutru.data.db.AccountBalance>): List<GoalView> = run {
        val today = LocalDate.now(zone)
        val accById = accounts.filter { !it.deleted }.associateBy { it.id }
        val balById = balances.associate { it.accountId to it.balance }
        goals.map { g ->
            val acc = g.accountId?.let { accById[it] }
            val saved = if (acc != null) balById[acc.id] ?: acc.openingBalance else g.saved
            val day = g.targetDate?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val ccy = acc?.currency ?: "NPR"
            // Whole units of the currency (paisa/cents dropped) for "Rs X a month".
            val unit = app.khutru.core.money.Currencies.find(ccy)?.let { c -> java.math.BigDecimal.TEN.pow(c.decimals).toLong() } ?: 100L
            GoalView(g, Goals.progress(saved, g.target, today, day, roundTo = unit), acc?.name, ccy)
        }
    }

    suspend fun get(id: String): GoalEntity? = db.goals().get(id)

    /** Creates or updates a goal. Turning on an account keeps the hand-kept amount, for if it is unlinked again. */
    suspend fun save(id: String?, name: String, target: Long, targetDate: LocalDate?, accountId: String?, startSaved: Long = 0): String {
        val user = session.userId(); val t = now()
        val date = targetDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        val existing = id?.let { db.goals().get(it) }
        val row = existing?.copy(name = name.trim(), target = target, targetDate = date, accountId = accountId,
            updatedAt = t, updatedBy = user, dirty = true)
            ?: GoalEntity(newId(), user, name.trim(), target, date, accountId, saved = startSaved.coerceAtLeast(0),
                createdAt = t, updatedAt = t, createdBy = user, updatedBy = user)
        db.goals().upsert(row)
        return row.id
    }

    /** Adds [delta] (negative: takes out) to a goal saved by hand. Never below zero. */
    suspend fun addSaved(id: String, delta: Long) {
        val g = db.goals().get(id) ?: return
        db.goals().upsert(g.copy(saved = (g.saved + delta).coerceAtLeast(0), updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun setArchived(id: String, archived: Boolean) {
        val g = db.goals().get(id) ?: return
        db.goals().upsert(g.copy(archived = archived, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun delete(id: String) {
        val g = db.goals().get(id) ?: return
        db.goals().upsert(g.copy(deleted = true, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }
}
