package app.khutru.data

import app.khutru.core.budget.BudgetCalculator
import app.khutru.core.budget.BudgetPeriod
import app.khutru.core.budget.BudgetProgress
import app.khutru.core.budget.BudgetSpec
import app.khutru.core.budget.Spend
import app.khutru.core.calendar.CalendarMode
import app.khutru.data.db.BudgetEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class BudgetCard(val budget: BudgetEntity, val spec: BudgetSpec, val progress: BudgetProgress)

class BudgetRepository(private val db: KhutruDatabase, private val session: Session, private val settings: SettingsRepository) {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val ids = ListSerializer(String.serializer())

    val budgets = db.budgets().observeAll()

    fun categoryIds(b: BudgetEntity): List<String> = runCatching { Json.decodeFromString(ids, b.categoryIds) }.getOrDefault(emptyList())
    fun encodeIds(list: List<String>): String = Json.encodeToString(ids, list)

    /** Selected categories plus all their subcategories. */
    fun expand(selected: Collection<String>, categories: List<CategoryEntity>): Set<String> =
        selected.toSet() + categories.filter { it.parentId in selected }.map { it.id }

    fun spec(b: BudgetEntity, categories: List<CategoryEntity>): BudgetSpec = BudgetSpec(
        period = runCatching { BudgetPeriod.valueOf(b.period) }.getOrDefault(BudgetPeriod.MONTH),
        calendar = if (b.calendar == "AD") CalendarMode.AD else CalendarMode.BS,
        amount = b.amount,
        categoryIds = expand(categoryIds(b), categories),
        eventStart = b.start?.toLocalDate(), eventEnd = b.end?.toLocalDate(),
    )

    /** Live progress of every budget, in the home currency. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun cards(categories: Flow<List<CategoryEntity>>, today: () -> LocalDate = { LocalDate.now(zone) }): Flow<List<BudgetCard>> =
        combine(budgets, categories, settings.display) { b, c, d -> Triple(b, c, d.homeCurrency) }
            .flatMapLatest { (budgets, cats, ccy) ->
                val t = today()
                val specs = budgets.mapNotNull { b -> runCatching { b to spec(b, cats) }.getOrNull() }
                val ranges = specs.map { (_, s) -> BudgetCalculator.rangeFor(s, t) }
                if (specs.isEmpty()) return@flatMapLatest flowOf(emptyList())
                val from = ranges.minOf { it.start }.atStartOfDay(zone).toInstant().toEpochMilli()
                val to = ranges.maxOf { it.endInclusive }.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
                db.budgets().observeSpends(ccy, from, to).map { lines ->
                    val spends = lines.map { Spend(it.date.toLocalDate(), it.categoryId, it.amount) }
                    specs.zip(ranges).map { (bs, r) -> BudgetCard(bs.first, bs.second, BudgetCalculator.progress(bs.second, spends, t, r)) }
                }
            }

    suspend fun get(id: String) = db.budgets().get(id)

    suspend fun save(b: BudgetEntity) {
        val user = session.userId(); val t = now()
        val existing = db.budgets().get(b.id)
        db.budgets().upsert(
            if (existing == null) b.copy(ownerId = user, createdAt = t, createdBy = user, updatedAt = t, updatedBy = user, dirty = true)
            else b.copy(createdAt = existing.createdAt, createdBy = existing.createdBy, updatedAt = t, updatedBy = user, dirty = true),
        )
    }

    suspend fun delete(id: String) {
        val b = db.budgets().get(id) ?: return
        db.budgets().upsert(b.copy(deleted = true, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()
}
