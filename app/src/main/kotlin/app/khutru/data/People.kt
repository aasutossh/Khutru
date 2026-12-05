package app.khutru.data

import kotlinx.coroutines.flow.first
import androidx.room.withTransaction
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.PersonEntity

/**
 * The people an expense can be "spent by". A person can exist before they use Khutru; once they join the family they
 * are linked by [PersonEntity.userId], so their own entries default to them and both phones share one person.
 */
class PeopleRepository(private val db: KhutruDatabase, private val session: Session, private val txns: TxnRepository) {
    val people = db.people().observeAll()

    suspend fun add(name: String, userId: String? = null): String {
        val n = name.trim()
        require(n.isNotEmpty()) { app.khutru.ui.i18n.t("Enter a name") }
        val user = session.userId(); val t = now()
        val id = newId()
        db.people().upsert(PersonEntity(id, user, n, sortOrder = 0, userId = userId, createdAt = t, updatedAt = t, createdBy = user, updatedBy = user))
        return id
    }

    suspend fun rename(id: String, name: String) = touch(id) { it.copy(name = name.trim().ifEmpty { it.name }) }

    /**
     * Whoever uses the app is a person: makes sure "Me" exists and is linked to this phone's user (an unlinked person
     * already named "Me" is reused). New expenses then default to Me unless a category says otherwise.
     */
    suspend fun ensureMe(): String {
        val user = session.userId()
        val all = db.people().observeAll().first()
        // Older sample data added a second "Me" for this phone: fold any such copy into one, keeping the non-sample one.
        val mine = all.filter { !it.deleted && it.userId == user && it.name.equals("Me", ignoreCase = true) }.sortedBy { it.id.startsWith("sample-") }
        if (mine.size > 1) mine.drop(1).forEach { merge(it.id, mine.first().id) }
        me()?.let { return it.id }
        val existing = all.firstOrNull { !it.deleted && it.userId == null && it.name.equals("Me", ignoreCase = true) }
        if (existing != null) { touch(existing.id) { it.copy(userId = user) }; return existing.id }
        return add("Me", user)
    }

    /** The person linked to the signed-in user (or to this phone before sync), if any. */
    suspend fun me(): PersonEntity? = db.people().forUser(session.userId())

    /** Links [id] to a family member (or this phone's user); any other person linked to them is unlinked. Null unlinks. */
    suspend fun link(id: String, userId: String?) = db.withTransaction {
        if (userId != null) db.people().forUser(userId)?.takeIf { it.id != id }?.let { other -> touch(other.id) { it.copy(userId = null) } }
        touch(id) { it.copy(userId = userId) }
    }

    /**
     * Marks the expenses in [categoryIds] as spent by [personId] (null clears). With [onlyUnset], entries that already
     * name someone keep them. With [asDefault], new expenses in those categories start with this person.
     * Every changed entry gets a history record. Returns how many entries changed.
     */
    suspend fun assignCategories(categoryIds: List<String>, personId: String?, onlyUnset: Boolean, asDefault: Boolean): Int = db.withTransaction {
        if (asDefault) db.people().setCategoryDefault(categoryIds, personId, now(), session.userId())
        txns.setSpentBy(db.people().expensesIn(categoryIds, onlyUnset), personId)
    }

    /** Moves everything of [fromId] (entries, category defaults, family link) to [intoId], then removes [fromId]. */
    suspend fun merge(fromId: String, intoId: String) = db.withTransaction {
        if (fromId == intoId) return@withTransaction
        val from = db.people().get(fromId) ?: return@withTransaction
        txns.setSpentBy(db.people().txnsOf(fromId), intoId)
        db.people().clearCategoryDefaultsInto(fromId, intoId, now(), session.userId())
        val into = db.people().get(intoId)
        if (into != null && into.userId == null && from.userId != null) touch(intoId) { it.copy(userId = from.userId) }
        touch(fromId) { it.copy(deleted = true, userId = null) }
    }

    /** Removes the person; their entries keep their amounts but no longer say who spent them. */
    suspend fun remove(id: String) = db.withTransaction {
        txns.setSpentBy(db.people().txnsOf(id), null)
        db.people().clearCategoryDefaults(id, now(), session.userId())
        touch(id) { it.copy(deleted = true, userId = null) }
    }

    private suspend fun touch(id: String, f: (PersonEntity) -> PersonEntity) {
        val p = db.people().get(id) ?: return
        db.people().upsert(f(p).copy(updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }
}
