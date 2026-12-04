package app.khutru.data

import app.khutru.core.rules.Actions
import app.khutru.core.rules.Candidate
import app.khutru.core.rules.Conditions
import app.khutru.core.rules.Rule
import app.khutru.core.rules.RuleEngine
import app.khutru.core.rules.RuleResult
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.RuleEntity
import app.khutru.data.db.TemplateEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val ruleJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

/** The engine's view of a stored rule; a row that no longer decodes is treated as having no conditions (never matches). */
fun RuleEntity.toRule(): Rule = Rule(
    id = id, priority = priority, enabled = enabled,
    conditions = runCatching { ruleJson.decodeFromString(Conditions.serializer(), conditionsJson) }.getOrDefault(Conditions()),
    actions = runCatching { ruleJson.decodeFromString(Actions.serializer(), actionsJson) }.getOrDefault(Actions()),
)

/** Auto-categorise rules: "text contains Bhatbhateni → Groceries", "contains OTP → ignore". */
class RuleRepository(private val db: KhutruDatabase, private val session: Session) {
    val rules: Flow<List<Pair<RuleEntity, Rule>>> = db.rules().observeAll().map { rows -> rows.map { it to it.toRule() } }

    suspend fun get(id: String): RuleEntity? = db.rules().get(id)

    suspend fun save(id: String?, name: String, conditions: Conditions, actions: Actions, enabled: Boolean = true) {
        val user = session.userId(); val t = now()
        val existing = id?.let { db.rules().get(it) }
        val priority = existing?.priority ?: ((db.rules().maxPriority() ?: 0) + 10)
        db.rules().upsert(RuleEntity(
            id = existing?.id ?: newId(), ownerId = existing?.ownerId ?: user, name = name.trim(), priority = priority, enabled = enabled,
            conditionsJson = ruleJson.encodeToString(Conditions.serializer(), conditions),
            actionsJson = ruleJson.encodeToString(Actions.serializer(), actions),
            createdAt = existing?.createdAt ?: t, updatedAt = t, createdBy = existing?.createdBy ?: user, updatedBy = user,
        ))
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val r = db.rules().get(id) ?: return
        db.rules().upsert(r.copy(enabled = enabled, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun delete(id: String) {
        val r = db.rules().get(id) ?: return
        db.rules().upsert(r.copy(deleted = true, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun apply(candidate: Candidate): RuleResult = RuleEngine.apply(candidate, db.rules().enabled().map { it.toRule() })
}

/** A saved entry for one-tap adding ("Tea Rs 50", "Bus fare"). */
data class QuickEntry(val id: String, val name: String, val template: TxnTemplate)

class TemplateRepository(private val db: KhutruDatabase, private val session: Session) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val all: Flow<List<QuickEntry>> = db.templates().observeAll().map { rows ->
        rows.mapNotNull { r -> runCatching { QuickEntry(r.id, r.name, json.decodeFromString(TxnTemplate.serializer(), r.templateJson)) }.getOrNull() }
    }

    suspend fun save(name: String, template: TxnTemplate, id: String? = null) {
        val user = session.userId(); val t = now()
        val existing = id?.let { db.templates().get(it) }
        db.templates().upsert(TemplateEntity(
            id = existing?.id ?: newId(), ownerId = existing?.ownerId ?: user, name = name.trim(),
            templateJson = json.encodeToString(TxnTemplate.serializer(), template), sort = existing?.sort ?: 0,
            createdAt = existing?.createdAt ?: t, updatedAt = t, createdBy = existing?.createdBy ?: user, updatedBy = user,
        ))
    }

    suspend fun rename(id: String, name: String) {
        val e = db.templates().get(id) ?: return
        db.templates().upsert(e.copy(name = name.trim(), updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun delete(id: String) {
        val e = db.templates().get(id) ?: return
        db.templates().upsert(e.copy(deleted = true, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }
}
