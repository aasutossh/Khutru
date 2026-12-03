package app.khutru.data

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.recurrence.Frequency
import app.khutru.core.recurrence.Recurrence
import app.khutru.core.recurrence.RecurrenceRule
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.RecurringRuleEntity
import app.khutru.data.db.TxnSource
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The entry a recurring rule (or a saved template) produces. */
@Serializable
data class TxnTemplate(
    val type: TxnType,
    val accountId: String,
    val toAccountId: String? = null,
    val amount: Long,
    val toAmount: Long? = null,
    val title: String = "",
    val note: String? = null,
    val lines: List<TemplateLine> = emptyList(),
)

@Serializable
data class TemplateLine(val categoryId: String?, val amount: Long, val note: String? = null)

/** UI-facing view of a rule. */
data class RecurringView(val rule: RecurringRuleEntity, val template: TxnTemplate, val next: LocalDate?)

class RecurringRepository(private val db: KhutruDatabase, private val session: Session, private val txns: TxnRepository) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val rules = db.recurring().observeAll()

    fun template(rule: RecurringRuleEntity): TxnTemplate? =
        runCatching { json.decodeFromString(TxnTemplate.serializer(), rule.templateJson) }.getOrNull()

    fun encode(t: TxnTemplate): String = json.encodeToString(TxnTemplate.serializer(), t)

    fun ruleOf(r: RecurringRuleEntity): RecurrenceRule = RecurrenceRule(
        freq = runCatching { Frequency.valueOf(r.freq) }.getOrDefault(Frequency.MONTHLY),
        anchor = r.anchorDate.toLocalDate(),
        interval = r.interval.coerceAtLeast(1),
        calendar = if (r.calendar == "BS") CalendarMode.BS else CalendarMode.AD,
        endDate = r.endDate?.toLocalDate(),
    )

    fun view(r: RecurringRuleEntity, today: LocalDate = LocalDate.now(zone)): RecurringView? {
        val t = template(r) ?: return null
        val from = maxOf(today, r.generatedThrough?.toLocalDate()?.plusDays(1) ?: today)
        val next = if (r.active) Recurrence.series(ruleOf(r), from).firstOrNull() else null
        return RecurringView(r, t, next)
    }

    suspend fun get(id: String) = db.recurring().get(id)

    suspend fun save(rule: RecurringRuleEntity) {
        val user = session.userId(); val t = now()
        val existing = db.recurring().get(rule.id)
        db.recurring().upsert(
            if (existing == null) rule.copy(ownerId = user, createdAt = t, createdBy = user, updatedAt = t, updatedBy = user, dirty = true)
            else rule.copy(createdAt = existing.createdAt, createdBy = existing.createdBy, updatedAt = t, updatedBy = user, dirty = true),
        )
    }

    suspend fun delete(id: String) {
        val r = db.recurring().get(id) ?: return
        db.recurring().upsert(r.copy(deleted = true, active = false, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    /**
     * Creates DUE entries for every occurrence up to today + remindDaysBefore. Ids are deterministic
     * (rule + date), so running this twice never duplicates. A rule started long ago only back-fills its
     * last [MAX_BACKLOG] missed occurrences. Returns how many new DUE entries were created.
     */
    suspend fun generateDue(today: LocalDate = LocalDate.now(zone)): Int {
        var created = 0
        for (r in db.recurring().active()) {
            val t = template(r) ?: continue
            val horizon = today.plusDays(r.remindDaysBefore.coerceIn(0, 60).toLong())
            val dates = dueDates(ruleOf(r), r.generatedThrough?.toLocalDate(), today, r.remindDaysBefore)
            for (date in dates) {
                // Deterministic UUID: the same rule and date give the same id on every device, so synced copies merge.
                val id = java.util.UUID.nameUUIDFromBytes("rec-${r.id}-$date".toByteArray()).toString()
                if (txns.get(id) != null) continue
                try {
                    txns.save(TxnDraft(
                        id = id, type = t.type, accountId = t.accountId, toAccountId = t.toAccountId, amount = t.amount,
                        toAmount = t.toAmount, date = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                        title = t.title.ifBlank { r.name }, note = t.note, status = TxnStatus.DUE,
                        lines = t.lines.mapIndexed { i, l ->
                            LineDraft(l.categoryId, l.amount, l.note, java.util.UUID.nameUUIDFromBytes("$id-line-$i".toByteArray()).toString())
                        },
                        source = TxnSource.RECURRING, recurringId = r.id,
                    ))
                    created++
                } catch (e: TxnValidationException) {
                    // A broken template (e.g. deleted account) must not stop other rules.
                }
            }
            db.recurring().upsert(r.copy(generatedThrough = horizon.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()))
        }
        return created
    }

    private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

    companion object {
        const val MAX_BACKLOG = 3

        /**
         * Dates that need a DUE entry: occurrences after [generatedThrough] (or from the anchor) up to
         * today + [remindDaysBefore], keeping only the last [MAX_BACKLOG] that are already in the past.
         */
        fun dueDates(rule: RecurrenceRule, generatedThrough: LocalDate?, today: LocalDate, remindDaysBefore: Int): List<LocalDate> {
            val horizon = today.plusDays(remindDaysBefore.coerceIn(0, 60).toLong())
            val from = generatedThrough?.plusDays(1) ?: rule.anchor
            if (from.isAfter(horizon)) return emptyList()
            val dates = Recurrence.occurrences(rule, from, horizon)
            return dates.filter { it.isBefore(today) }.takeLast(MAX_BACKLOG) + dates.filter { !it.isBefore(today) }
        }
    }
}
