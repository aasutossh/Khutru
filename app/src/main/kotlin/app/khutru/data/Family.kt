package app.khutru.data

import app.khutru.data.db.AccountShareEntity
import app.khutru.ui.i18n.t
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.ShareRole
import app.khutru.sync.SyncRepository
import androidx.room.withTransaction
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
data class Invite(val url: String, val anonKey: String, val code: String, val familyName: String = "") {
    /** The one line the app reads back, also what the invite QR code holds. */
    val line: String get() = "$PREFIX;url=$url;key=$anonKey;code=$code" +
        (clean(familyName).takeIf { it.isNotEmpty() }?.let { ";name=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")

    /** A message to send on Viber/WhatsApp: instructions plus one line the app can read back. */
    fun message(): String =
        t("Join \"{0}\" on Khutru, our family cashbook.", clean(familyName)) + "\n" +
            t("1. Install Khutru.") + "\n" +
            t("2. Long-press this message, tap Share and pick Khutru. Or copy it and open Khutru → Join my family.") + "\n" +
            t("Family members see none of your accounts until you share one. The project's owner runs the server your data syncs to.") + "\n\n" +
            line

    /** The project's host name, shown before connecting. */
    val host: String get() = url.removePrefix("https://").substringBefore('/')

    companion object {
        private const val PREFIX = "khutru-invite:v1"
        // Only hosted Supabase projects, on a line of their own; the last such line wins.
        private val RE = Regex("""^khutru-invite:v1;url=(https://[a-z0-9-]+\.supabase\.co);key=([A-Za-z0-9._-]+);code=([0-9a-fA-F]{6,32})(?:;name=([A-Za-z0-9%._+*-]{0,400}))?\s*$""",
            RegexOption.MULTILINE)
        private val CODE = Regex("""^\s*([0-9a-fA-F]{6,32})\s*$""")

        /** Free text kept to one plain line, so it can never look like (or break) the invite line. */
        private fun clean(name: String) =
            name.replace(Regex("""[\r\n"]"""), " ").replace(PREFIX, "").replace(Regex("""\s+"""), " ").trim().take(60)

        /** Reads a pasted invite message; null when it holds none. */
        fun parse(text: String): Invite? = RE.findAll(text).lastOrNull()?.let { m ->
            val name = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            Invite(m.groupValues[1], m.groupValues[2], m.groupValues[3].lowercase(), clean(name.orEmpty()))
        }

        /** The invite code from a pasted message or a bare code. */
        fun codeOf(text: String): String? = parse(text)?.code ?: CODE.find(text)?.groupValues?.get(1)?.lowercase()
    }
}

/**
 * A project's URL and publishable key, to sign in on another phone: shown as a QR code and a message on a signed-in
 * phone. It holds no sign-in: the new phone still needs the emailed code. An invite line works as well.
 */
data class ProjectLink(val url: String, val key: String) {
    val line: String get() = "$PREFIX;url=$url;key=$key"

    fun message(): String =
        t("Sign in to Khutru on a new phone:") + "\n" +
            t("1. Install Khutru and tap \"I already use Khutru\".") + "\n" +
            t("2. Copy this message and tap Paste sign-in link, then sign in with your email.") + "\n\n" + line

    companion object {
        private const val PREFIX = "khutru-project:v1"
        private val RE = Regex("""^khutru-project:v1;url=(https://[a-z0-9-]+\.supabase\.co);key=([A-Za-z0-9._-]+)\s*$""", RegexOption.MULTILINE)

        /** Reads a pasted sign-in link or invite; null when it holds neither. Secret keys are refused. */
        fun parse(text: String): ProjectLink? {
            val link = RE.findAll(text).lastOrNull()?.let { ProjectLink(it.groupValues[1], it.groupValues[2]) }
                ?: Invite.parse(text)?.let { ProjectLink(it.url, it.anonKey) }
            return link?.takeIf { app.khutru.sync.projectKeyProblem(it.key) == null }
        }
    }
}

/**
 * A person's invite to a family: the project, a one-time ticket (see accept_invite) and names to show. Tapping it,
 * or scanning its QR code, opens the join page; they sign in with Google or an emailed code and are in. When the
 * invite names an email, only a sign-in that proves that email can use it, and once used it works only for them: on
 * a new phone, the same link signs them back in.
 */
data class JoinLink(val url: String, val key: String, val token: String, val email: String = "",
                    val name: String = "", val familyName: String = "") {
    /** What travels inside the link, base64url so it survives any chat app. */
    val payload: String get() = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
        listOf(PREFIX, "url=$url", "key=$key", "t=$token", "email=${enc(email)}", "name=${enc(name)}", "family=${enc(familyName)}")
            .joinToString(";").toByteArray())

    /** The tappable link: the project's join function hands it to the app. Also what the QR code holds. */
    val link: String get() = "$url/functions/v1/join?d=$payload"

    val host: String get() = url.removePrefix("https://").substringBefore('/')

    fun message(): String =
        t("{0}, join \"{1}\" on Khutru, our family cashbook.", name.ifBlank { t("Hi") }, familyName) + "\n" +
            (if (email.isNotBlank()) t("Install Khutru, tap this link and sign in with Google or with {0}.", email)
             else t("Install Khutru, then tap this link.")) + "\n\n" + link

    companion object {
        private const val PREFIX = "khutru-join:v1"
        private val LINK = Regex("""(?:/functions/v1/join|khutru://join)\?d=([A-Za-z0-9_-]{20,2000})""")
        private fun enc(s: String) = java.net.URLEncoder.encode(s.replace(Regex("""[\r\n]"""), " ").trim().take(254), "UTF-8")
        private fun dec(s: String?) = s?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }.orEmpty()

        /** Reads a join link from a tapped URI, a scanned QR code or a pasted message; null when there is none. */
        fun parse(text: String): JoinLink? {
            val d = LINK.findAll(text).lastOrNull()?.groupValues?.get(1) ?: return null
            val line = runCatching { String(java.util.Base64.getUrlDecoder().decode(d)) }.getOrNull() ?: return null
            val parts = line.split(';')
            if (parts.firstOrNull() != PREFIX) return null
            val f = parts.drop(1).mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            val url = f["url"]?.takeIf { Regex("""https://[a-z0-9-]+\.supabase\.co""").matches(it) } ?: return null
            val key = f["key"]?.takeIf { it.isNotBlank() && app.khutru.sync.projectKeyProblem(it) == null } ?: return null
            val token = f["t"]?.takeIf { Regex("""[0-9a-f]{32,128}""").matches(it) } ?: return null
            val email = dec(f["email"]).takeIf { it.isEmpty() || (it.contains('@') && it.length <= 254) } ?: return null
            return JoinLink(url, key, token, email, dec(f["name"]).take(60), dec(f["family"]).take(60))
        }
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
            val m = e.message.orEmpty()
            throw FamilyException(when {
                "invalid invite code" in m -> t("That invite code is not valid. Ask for a new one.")
                "invalid email" in m -> t("That email doesn't look right.")
                "invite is for another email" in m -> t("This invite is for a different email. Sign in with the email it was sent to.")
                "invite already used" in m -> t("This invite was already used. Ask for a new one.")
                "invite expired" in m -> t("This invite has expired. Ask for a new one.")
                "already in this family" in m -> t("You're already in this family.")
                "invalid invite" in m -> t("That invite is not valid. Ask for a new one.")
                "Could not find the function" in m || "create_invite" in m || "accept_invite" in m ->
                    t("This project needs the latest Khutru setup: run supabase/schema.sql again in its SQL editor.")
                else -> e.message ?: t("Could not reach the server")
            })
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
        val names = if (ids.isEmpty()) emptyMap() else api.select(tok, "profile", "select=id,display_name&id=in.(${ids.joinToString(",")})")
            .associate { (it.str("id") ?: "") to (it.str("display_name")?.ifBlank { null } ?: t("Family member")) }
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
        api.upsert(tok, "profile", listOf(buildJsonObject {
            put("id", me); put("display_name", name.trim())
            put("updated_at", System.currentTimeMillis())
        }), listOf("id"))
    }

    /**
     * Everything an invited person needs, in one go: onto the invite's project (signed in without an email when not
     * signed in yet), into the family, named, and a first sync. Returns the family's name.
     */
    suspend fun joinWithInvite(invite: Invite, name: String): String {
        try { sync.signInForInvite(invite.url, invite.anonKey) } catch (e: app.khutru.sync.SyncException) {
            throw FamilyException(e.message ?: t("Could not reach the server"))
        }
        join(invite.code)
        if (name.isNotBlank()) setMyName(name)
        val fams = runCatching { families() }.getOrDefault(emptyList())
        runCatching { sync.syncNow() }
        return fams.firstOrNull { it.inviteCode == invite.code }?.name ?: invite.familyName
    }

    /**
     * Invites a person to [family]: a one-time link, tied to [email] when one is given. [personId] is your person row
     * for them, linked to their account once they join (see [takeInviteLinks]).
     */
    suspend fun createInvite(family: Family, name: String, email: String, personId: String? = null): JoinLink {
        val st = sync.state.first()
        val tok = remote { api, tok, _ ->
            api.rpc(tok, "create_invite", buildJsonObject {
                put("fid", family.id); put("member_name", name.trim()); put("member_email", email.trim())
                put("person", personId?.takeIf { app.khutru.sync.SyncEngine.isUuid(it) })
            }).trim().trim('"')
        }
        return JoinLink(st.url, st.anonKey, tok, email.trim().lowercase(), name.trim(), family.name)
    }

    /** Accepts [link] as the signed-in person, then a first sync. Returns the family's name. */
    suspend fun acceptInvite(link: JoinLink): String {
        val r = remote { api, tok, _ ->
            kotlinx.serialization.json.Json.parseToJsonElement(api.rpc(tok, "accept_invite", buildJsonObject { put("tok", link.token) })) as JsonObject
        }
        runCatching { sync.syncNow() }
        return r.str("family")?.ifBlank { null } ?: link.familyName
    }

    /** Links your people to the family members who accepted their invites; each invite once it is linked here. */
    suspend fun takeInviteLinks(people: PeopleRepository) {
        val rows = remote { api, tok, _ ->
            (kotlinx.serialization.json.Json.parseToJsonElement(api.rpc(tok, "invite_links", buildJsonObject { })) as kotlinx.serialization.json.JsonArray)
                .map { it as JsonObject }
        }
        val done = mutableListOf<String>()
        for (r in rows) {
            val hash = r.str("token_hash") ?: continue
            val person = r.str("person_id")?.let { db.people().get(it) } ?: continue // not on this phone yet: next time
            val uid = r.str("user_id") ?: continue
            if (person.userId == null) people.link(person.id, uid)
            done += hash
        }
        if (done.isNotEmpty()) remote { api, tok, _ ->
            api.rpc(tok, "ack_invite_links", buildJsonObject {
                put("hashes", kotlinx.serialization.json.JsonArray(done.map { JsonPrimitive(it) }))
            })
        }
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
            // The server gives the family a new invite code in the same delete (trg_rotate_invite).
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
        return Invite(st.url, st.anonKey, family.inviteCode, family.name)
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

    /**
     * Shares exactly [accountIds] with [userId] and stops sharing the rest of [mine], in one go. With a [role] every
     * ticked account gets it; with none (mixed roles left as they were) each keeps its own, and a newly ticked one is view-only.
     */
    suspend fun shareWith(userId: String, mine: Collection<String>, accountIds: Set<String>, role: ShareRole?) = db.withTransaction {
        val current = db.shares().observeAll().first().filter { it.userId == userId }.associateBy { it.accountId }
        for (id in mine) {
            val want = if (id in accountIds) role ?: current[id]?.role ?: ShareRole.VIEWER else null
            if (current[id]?.role != want) share(id, userId, want)
        }
    }
}
