package app.khutru.data

import androidx.room.withTransaction
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TagEntity
import app.khutru.data.db.TagSummary
import app.khutru.data.db.TxnWithLines
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Tags group entries across categories: a trip ("Pokhara 2083"), an event ("Didi's wedding"), a project. One tag can
 * be active: new entries get it until it is turned off, so a trip's spending is tagged without thinking about it.
 */
class TagRepository(private val db: KhutruDatabase, private val session: Session, private val settings: SettingsRepository) {
    val tags: Flow<List<TagEntity>> = db.tags().observeAll()
    val summaries: Flow<List<TagSummary>> = db.tags().observeSummaries()
    val activeTagId: Flow<String?> = settings.activeTagId

    fun totalsIn(from: Long, to: Long): Flow<List<TagSummary>> = db.tags().observeTotalsIn(from, to)
    fun entries(tagId: String): Flow<List<TxnWithLines>> = db.tags().observeEntries(tagId)
    suspend fun get(id: String): TagEntity? = db.tags().get(id)
    suspend fun tagIdsFor(txnId: String): List<String> = db.tags().tagIdsFor(txnId)

    /** Returns the tag named [name] (any case), creating it if needed. */
    suspend fun findOrCreate(name: String): String {
        val clean = name.trim().replace(Regex("""\s+"""), " ")
        require(clean.isNotEmpty())
        db.tags().observeAll().first().firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return it.id }
        val user = session.userId(); val t = now()
        return TagEntity(newId(), user, clean, null, t, t, user, user).also { db.tags().upsert(it) }.id
    }

    suspend fun rename(id: String, name: String) {
        val tag = db.tags().get(id) ?: return
        db.tags().upsert(tag.copy(name = name.trim(), updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    /** Deletes the tag; its entries stay, without it. */
    suspend fun delete(id: String) {
        val tag = db.tags().get(id) ?: return
        val t = now()
        db.withTransaction {
            db.tags().unlinkAll(id, t)
            db.tags().upsert(tag.copy(deleted = true, updatedAt = t, updatedBy = session.userId(), dirty = true))
        }
        if (settings.activeTagId.first() == id) settings.setActiveTagId(null)
    }

    suspend fun setActive(id: String?) = settings.setActiveTagId(id)
}
