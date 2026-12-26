package app.khutru.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.PersonEntity

/**
 * The people an expense can be "spent by". A person can exist before they use Khutru; once they join the family they
 * are linked by [PersonEntity.userId], so their own entries default to them and both phones share one person.
 */
class PeopleRepository(private val db: KhutruDatabase, private val session: Session, private val txns: TxnRepository) {
    /**
     * Everyone, with the person linked to this phone's user shown as "Me": in a family that person carries the user's
     * name for the others, so each phone calls only its own user "Me".
     */
    /** The same people with their real names (mine too, not "Me"): for the People page, where names are edited. */
    val named = db.people().observeAll().map { l ->
        val me = session.userId()
        l.filterNot { it.userId == null && it.ownerId != me && it.name.equals("Me", ignoreCase = true) }.let { SpentBy.meFirst(it, me) }
    }

    val people = db.people().observeAll().map { l ->
        val me = session.userId()
        // Another member's own "Me" not linked to them yet (made on their phone before joining) is them, not a second
        // me: their phone folds it into their person; until then it stays out of every list here.
        l.filterNot { it.userId == null && it.ownerId != me && it.name.equals("Me", ignoreCase = true) }
            .map { if (it.userId == me && !it.name.equals("Me", ignoreCase = true)) it.copy(name = app.khutru.ui.i18n.t("Me")) else it }
            .let { SpentBy.meFirst(it, me) }
    }

    /** What "Spent by" offers: Shared plus [people]; empty while there is only one person (the question means nothing). */
    val spenders = people.map { SpentBy.choices(it) }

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
        val all = db.people().observeAll().first().filter { !it.deleted }
        // Only ever one person for this phone's user. Copies come from older sample data, from a "Me" made here before
        // joining a family that already had a person for this user, or from linking leaving this phone's "Me" behind.
        // Keep the family's person (it has their name) over this phone's "Me", and real over sample; fold the rest in.
        val linked = all.filter { it.userId == user }
        val keep = linked.sortedWith(compareBy({ it.name.equals("Me", ignoreCase = true) }, { it.id.startsWith("sample-") })).firstOrNull()
        if (keep != null) {
            val extra = linked.filter { it.id != keep.id } +
                all.filter { it.userId == null && it.ownerId == user && it.name.equals("Me", ignoreCase = true) && it.id != keep.id }
            extra.distinctBy { it.id }.forEach { merge(it.id, keep.id) }
            return keep.id
        }
        val existing = all.firstOrNull { !it.deleted && it.userId == null && it.name.equals("Me", ignoreCase = true) }
        if (existing != null) { touch(existing.id) { it.copy(userId = user) }; return existing.id }
        return add("Me", user)
    }

    /** The person linked to the signed-in user (or to this phone before sync), if any. */
    suspend fun me(): PersonEntity? = db.people().forUser(session.userId())

    /**
     * Links [id] to a family member (or this phone's user). Another person already linked to them is the same human
     * (often the "Me" their own phone made): it is merged into [id], entries and all. Null unlinks.
     */
    suspend fun link(id: String, userId: String?) = db.withTransaction {
        if (userId != null) db.people().forUser(userId)?.takeIf { it.id != id }?.let { other -> merge(other.id, id) }
        touch(id) { it.copy(userId = userId) }
    }

    /**
     * Each other family member's own person ("Me" on their phone) carries their family name here instead of "Me".
     * Only renamed: a name is chosen by them, so it never merges them into someone of this phone's people (that takes
     * an invite or Link in People). [members]: user id to family name.
     */
    suspend fun nameMembers(members: Map<String, String>) {
        val me = session.userId()
        for ((uid, name) in members) {
            if (uid == me || name.isBlank()) continue
            val theirs = db.people().forUser(uid) ?: continue
            if (theirs.name.equals("Me", ignoreCase = true)) rename(theirs.id, name)
        }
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
        // My accounts held for them are held for whom they merge into (others' accounts fall back to their owner).
        db.accounts().moveHolder(fromId, intoId, session.userId(), now())
        val into = db.people().get(intoId)
        if (into != null && into.userId == null && from.userId != null) touch(intoId) { it.copy(userId = from.userId) }
        touch(fromId) { it.copy(deleted = true, userId = null) }
    }

    /** Removes the person; their entries keep their amounts but no longer say who spent them. */
    suspend fun remove(id: String) = db.withTransaction {
        txns.setSpentBy(db.people().txnsOf(id), null)
        db.people().clearCategoryDefaults(id, now(), session.userId())
        db.accounts().moveHolder(id, null, session.userId(), now())
        touch(id) { it.copy(deleted = true, userId = null) }
    }

    private suspend fun touch(id: String, f: (PersonEntity) -> PersonEntity) {
        val p = db.people().get(id) ?: return
        db.people().upsert(f(p).copy(updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }
}
