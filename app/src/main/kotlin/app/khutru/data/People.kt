package app.khutru.data

import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.PersonEntity
import androidx.room.withTransaction

/** The people an expense can be marked "spent by". */
class PeopleRepository(private val db: KhutruDatabase, private val session: Session) {
    val people = db.people().observeAll()

    suspend fun add(name: String): String {
        val n = name.trim()
        require(n.isNotEmpty()) { "Enter a name" }
        val user = session.userId(); val t = now()
        val id = newId()
        db.people().upsert(PersonEntity(id, user, n, sortOrder = 0, createdAt = t, updatedAt = t, createdBy = user, updatedBy = user))
        return id
    }

    suspend fun rename(id: String, name: String) {
        val p = db.people().get(id) ?: return
        val n = name.trim().ifEmpty { return }
        db.people().upsert(p.copy(name = n, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    /** Removes the person; their entries keep their amounts but no longer say who spent them. */
    suspend fun remove(id: String) = db.withTransaction {
        val p = db.people().get(id) ?: return@withTransaction
        val user = session.userId(); val t = now()
        db.people().clearFromTxns(id, t, user)
        db.people().upsert(p.copy(deleted = true, updatedAt = t, updatedBy = user, dirty = true))
    }
}
