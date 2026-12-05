package app.khutru.data

import app.khutru.data.db.AccountShareEntity
import app.khutru.ui.i18n.t
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.ShareRole
import app.khutru.sync.SyncRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class Family(val id: String, val name: String, val inviteCode: String, val ownerId: String)
data class Member(val userId: String, val name: String, val role: String)

/** Project URL, anon key and invite code, as carried in an invite message. */
data class Invite(val url: String, val anonKey: String, val code: String) {
    /** A message to send on Viber/WhatsApp: instructions plus one line the app can read back. */
    fun message(familyName: String): String {
        // The name is free text: keep it to one plain line so it can never look like (or break) the invite line.
        val name = familyName.replace(Regex("""[\r\n"]"""), " ").replace(PREFIX, "").replace(Regex("""\s+"""), " ").trim().take(60)
        return t("Join \"{0}\" on Khutru, our family cashbook.", name) + "\n" +
            t("1. Install Khutru, open More → Sync and tap \"Paste an invite\".") + "\n" +
            t("2. Sign in with your email, then More → Family → Join.") + "\n" +
            t("Family members see none of your accounts until you share one. The project's owner runs the server your data syncs to.") + "\n\n" +
            "$PREFIX;url=$url;key=$anonKey;code=$code"
    }

    /** The project's host name, shown before connecting. */
    val host: String get() = url.removePrefix("https://").substringBefore('/')

    companion object {
        private const val PREFIX = "khutru-invite:v1"
        // Only hosted Supabase projects, on a line of their own; the last such line wins.
        private val RE = Regex("""^khutru-invite:v1;url=(https://[a-z0-9-]+\.supabase\.co);key=([A-Za-z0-9._-]+);code=([0-9a-fA-F]{6,32})\s*$""",
            RegexOption.MULTILINE)
        private val CODE = Regex("""^\s*([0-9a-fA-F]{6,32})\s*$""")

        /** Reads a pasted invite message; null when it holds none. */
        fun parse(text: String): Invite? = RE.findAll(text).lastOrNull()?.let { Invite(it.groupValues[1], it.groupValues[2], it.groupValues[3].lowercase()) }

        /** The invite code from a pasted message or a bare code. */
        fun codeOf(text: String): String? = parse(text)?.code ?: CODE.find(text)?.groupValues?.get(1)?.lowercase()
    }
}

class FamilyException(message: String) : Exception(message)

/**
 * Families live on the user's Supabase project. A family is only a directory: joining one gives no access to
 * anyone's accounts. Each owner shares an account with chosen members (view or edit) through account_share.
 */
class FamilyRepository(private val db: KhutruDatabase, private val sync: SyncRepository, private val session: Session) {

    private suspend fun <T> remote(block: suspend (api: app.khutru.sync.SupabaseApi, tok: String, me: String) -> T): T = withContext(Dispatchers.IO) {
        val st = sync.state.first()
        if (!st.signedIn) throw FamilyException(t("Sign in first: More → Sync"))
        val (api, tok) = sync.token()
        try { block(api, tok, st.userId!!) } catch (e: app.khutru.sync.SyncException) {
            throw FamilyException(if (e.message?.contains("invalid invite code") == true) t("That invite code is not valid. Ask for a new one.") else e.message ?: t("Could not reach the server"))
        }
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    suspend fun families(): List<Family> = remote { api, tok, _ ->
        api.select(tok, "family", "select=id,name,invite_code,owner_id&order=name").map {
            Family(it.str("id")!!, it.str("name").orEmpty(), it.str("invite_code").orEmpty(), it.str("owner_id").orEmpty())
        }
    }

    suspend fun members(familyId: String): List<Member> = remote { api, tok, me ->
        val rows = api.select(tok, "family_member", "select=user_id,role&family_id=eq.$familyId")
        val ids = rows.mapNotNull { it.str("user_id") }
        val names = if (ids.isEmpty()) emptyMap() else api.select(tok, "profile", "select=id,display_name,email&id=in.(${ids.joinToString(",")})")
            .associate { (it.str("id") ?: "") to (it.str("display_name")?.ifBlank { null } ?: it.str("email") ?: t("Family member")) }
        rows.map { r ->
            val id = r.str("user_id")!!
            // "You" stays English: FamilyScreen compares the name to it.
            Member(id, if (id == me) "You" else names[id] ?: t("Family member"), r.str("role") ?: "member")
        }.sortedWith(compareBy({ it.userId != me }, { it.role != "owner" }, { it.name }))
    }

    /** Your name as family members see it. */
    suspend fun myName(): String = remote { api, tok, me ->
        api.select(tok, "profile", "select=display_name&id=eq.$me").firstOrNull()?.str("display_name").orEmpty()
    }

    suspend fun setMyName(name: String) = remote { api, tok, me ->
        val email = sync.state.first().email
        api.upsert(tok, "profile", listOf(buildJsonObject {
            put("id", me); put("display_name", name.trim()); email?.let { put("email", it) }
            put("updated_at", System.currentTimeMillis())
        }), listOf("id"))
    }

    suspend fun create(name: String): Family = remote { api, tok, _ ->
        val row = api.insert(tok, "family", buildJsonObject { put("name", name.trim()) }).single()
        Family(row.str("id")!!, row.str("name").orEmpty(), row.str("invite_code").orEmpty(), row.str("owner_id").orEmpty())
    }

    suspend fun join(code: String): String = remote { api, tok, _ ->
        api.rpc(tok, "join_family", buildJsonObject { put("code", code.trim().lowercase()) }).trim('"')
    }

    /** Leaves a family; the owner removes a member the same way. Shares with that person are not touched here. */
    suspend fun removeMember(familyId: String, userId: String) = remote { api, tok, me ->
        api.delete(tok, "family_member", "family_id=eq.$familyId&user_id=eq.$userId")
        // Stop sharing your accounts with someone you removed (the server also ends access once you share no family).
        if (userId != me) {
            val mine = db.accounts().observeAll().first().filter { it.ownerId == me }.map { it.id }.toSet()
            db.shares().observeAll().first().filter { it.userId == userId && it.accountId in mine }.forEach { share(it.accountId, userId, null) }
        }
    }

    /** A fresh invite code; the old one stops working (owner only). */
    suspend fun newCode(familyId: String) = remote { api, tok, _ ->
        val code = ByteArray(6).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        api.patch(tok, "family", "id=eq.$familyId", buildJsonObject { put("invite_code", code) })
    }

    suspend fun rename(familyId: String, name: String) = remote { api, tok, _ ->
        api.patch(tok, "family", "id=eq.$familyId", buildJsonObject { put("name", name.trim()) })
    }

    suspend fun invite(family: Family): Invite {
        val st = sync.state.first()
        return Invite(st.url, st.anonKey, family.inviteCode)
    }

    // ---- account sharing (local rows, pushed by sync) ----

    fun sharesFor(accountId: String): Flow<List<AccountShareEntity>> = db.shares().observeForAccount(accountId)

    /** Shares [accountId] with [userId] as [role], or stops sharing when [role] is null. */
    suspend fun share(accountId: String, userId: String, role: ShareRole?) {
        val user = session.userId(); val t = now()
        val existing = db.shares().observeForAccount(accountId).first().firstOrNull { it.userId == userId }
        when {
            role == null && existing != null -> db.shares().upsert(existing.copy(deleted = true, updatedAt = t, updatedBy = user, dirty = true))
            role != null -> db.shares().upsert(AccountShareEntity(accountId, userId, role, existing?.createdAt ?: t, t, existing?.createdBy ?: user, user))
        }
    }
}
