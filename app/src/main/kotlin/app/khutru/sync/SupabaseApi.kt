package app.khutru.sync

import app.khutru.ui.i18n.t
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Connection, session and pull cursors. Stored as JSON in DataStore. */
@Serializable
data class SyncState(
    val url: String = "",
    val anonKey: String = "",
    val email: String? = null,
    val userId: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    /** Epoch ms when [accessToken] expires. */
    val expiresAt: Long = 0,
    /** Per table: highest server updated_at already pulled. */
    val lastPull: Map<String, Long> = emptyMap(),
    val lastSyncAt: Long = 0,
    val lastError: String? = null,
    /** Signed in without an email: this phone is the only way back into the account until an email is added. */
    val anonymous: Boolean = false,
    /** An email being added to an anonymous account, waiting for its code. */
    val pendingEmail: String? = null,
) {
    val configured: Boolean get() = url.isNotBlank() && anonKey.isNotBlank()
    val signedIn: Boolean get() = refreshToken != null && userId != null
    /** A legacy anon key (a JWT). Supabase retires these in 2027; the publishable key replaces it. */
    val legacyKey: Boolean get() = anonKey.startsWith("eyJ")
}

/**
 * Why [key] must not go into the app, or null when it may: a secret or service_role key bypasses every security rule,
 * and anyone holding this phone or an invite would get it.
 */
fun projectKeyProblem(key: String): String? {
    val k = key.trim()
    if (k.startsWith("sb_secret_")) return t("That is a secret key. Use the publishable key (sb_publishable_…).")
    if (k.startsWith("eyJ")) {
        val role = runCatching {
            val part = k.split('.')[1]
            val text = String(java.util.Base64.getUrlDecoder().decode(part.trimEnd('=')))
            Json.parseToJsonElement(text).jsonObject["role"]?.jsonPrimitive?.content
        }.getOrNull()
        if (role == "service_role") return t("That is the service_role key. Use the publishable key (sb_publishable_…).")
    }
    return null
}

class SyncException(message: String, val status: Int = 0) : Exception(message)

data class AuthSession(val accessToken: String, val refreshToken: String, val expiresAt: Long, val userId: String, val email: String?,
    val anonymous: Boolean = false)

/** Column name → OpenAPI format ("uuid", "bigint", "boolean", "jsonb", "text", ...) for one table. */
typealias TableColumns = Map<String, String>

/**
 * Minimal Supabase client: GoTrue email OTP and PostgREST, over IPv4 only (IPv6 is unreliable on many Nepali networks).
 * The publishable (or legacy anon) key is public by design; row-level security on the server decides what each user can read and write.
 */
class SupabaseApi(
    baseUrl: String,
    private val anonKey: String,
    client: OkHttpClient? = null,
) {
    private val base = baseUrl.trim().trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }
    private val http = client ?: OkHttpClient.Builder()
        .dns(Ipv4Dns)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .build()

    init {
        val u = runCatching { base.toHttpUrl() }.getOrNull() ?: throw SyncException(t("The project URL is not valid"))
        if (u.scheme != "https" && u.host !in setOf("localhost", "127.0.0.1", "10.0.2.2")) throw SyncException(t("The project URL must start with https://"))
    }

    private val jsonType = "application/json".toMediaType()

    private fun request(path: String, token: String?): Request.Builder = Request.Builder().url(base + path)
        .header("apikey", anonKey)
        // A legacy anon key is a JWT and may stand in for a user token; a newer sb_publishable_ key may not.
        .apply { (token ?: anonKey.takeIf { it.startsWith("eyJ") })?.let { header("Authorization", "Bearer $it") } }

    private fun call(r: Request): String = http.newCall(r).execute().use { resp ->
        val body = resp.body.string()
        if (!resp.isSuccessful) throw SyncException(errorText(resp.code, body), resp.code)
        body
    }

    private fun errorText(code: Int, body: String): String {
        val msg = runCatching {
            val o = json.parseToJsonElement(body).jsonObject
            (o["msg"] ?: o["message"] ?: o["error_description"] ?: o["error"])?.jsonPrimitive?.content
        }.getOrNull()
        if (msg != null && msg.contains("legacy api key", ignoreCase = true))
            return t("This project's old key was turned off. Paste the publishable key in More → Sync, or open a new invite.")
        return when (code) {
            401, 403 -> t("Not allowed ({0})", msg ?: code)
            429 -> t("Too many requests, try again in a minute")
            else -> msg ?: t("Server error {0}", code)
        }
    }

    // ---------- auth ----------

    /** Emails a one-time code. New addresses get an account. */
    fun sendOtp(email: String) {
        val body = buildJsonObject { put("email", email); put("create_user", true) }.toString()
        call(request("/auth/v1/otp", null).post(body.toRequestBody(jsonType)).build())
    }

    fun verifyOtp(email: String, code: String): AuthSession {
        val body = buildJsonObject { put("type", "email"); put("email", email); put("token", code.trim()) }.toString()
        return session(call(request("/auth/v1/verify", null).post(body.toRequestBody(jsonType)).build()))
    }

    /** Signs in with a Google ID token; [nonce] is the raw nonce whose hash went to Google. Same email, same account. */
    fun signInWithIdToken(provider: String, idToken: String, nonce: String): AuthSession {
        val body = buildJsonObject { put("provider", provider); put("id_token", idToken); put("nonce", nonce) }.toString()
        return session(call(request("/auth/v1/token?grant_type=id_token", null).post(body.toRequestBody(jsonType)).build()))
    }


    /** A new account with no email (Supabase anonymous sign-in), for a family member joining with an invite. */
    fun signInAnonymously(): AuthSession =
        session(call(request("/auth/v1/signup", null).post("{}".toRequestBody(jsonType)).build()))

    /** Emails a code that adds [email] to the signed-in account (keeps the same user, so nothing moves). */
    fun requestEmail(accessToken: String, email: String) {
        val body = buildJsonObject { put("email", email) }.toString()
        call(request("/auth/v1/user", accessToken).put(body.toRequestBody(jsonType)).build())
    }

    fun verifyEmail(email: String, code: String): AuthSession {
        val body = buildJsonObject { put("type", "email_change"); put("email", email); put("token", code.trim()) }.toString()
        return session(call(request("/auth/v1/verify", null).post(body.toRequestBody(jsonType)).build()))
    }

    fun refresh(refreshToken: String): AuthSession {
        val body = buildJsonObject { put("refresh_token", refreshToken) }.toString()
        return session(call(request("/auth/v1/token?grant_type=refresh_token", null).post(body.toRequestBody(jsonType)).build()))
    }

    fun signOut(accessToken: String) {
        runCatching { call(request("/auth/v1/logout", accessToken).post("{}".toRequestBody(jsonType)).build()) }
    }

    private fun session(body: String): AuthSession {
        val o = json.parseToJsonElement(body).jsonObject
        val user = o["user"]?.jsonObject ?: throw SyncException(t("Sign-in failed"))
        val expiresIn = o["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600
        return AuthSession(
            accessToken = o["access_token"]!!.jsonPrimitive.content,
            refreshToken = o["refresh_token"]!!.jsonPrimitive.content,
            expiresAt = System.currentTimeMillis() + expiresIn * 1000,
            userId = user["id"]!!.jsonPrimitive.content,
            email = user["email"]?.jsonPrimitive?.content?.ifBlank { null },
            anonymous = user["is_anonymous"]?.jsonPrimitive?.content == "true",
        )
    }

    // ---------- PostgREST ----------

    /**
     * Column names and types per table, from the project's khutru_columns() function (Supabase serves the API's
     * OpenAPI description only to secret keys, which never go in the app).
     */
    fun schema(token: String?): Map<String, TableColumns> {
        val rows = try {
            json.parseToJsonElement(call(request("/rest/v1/rpc/khutru_columns", token).post("{}".toRequestBody(jsonType)).build())) as JsonArray
        } catch (e: SyncException) {
            if (e.status == 404) throw SyncException(t("This project needs the latest Khutru setup: run supabase/schema.sql again in its SQL editor."), 404)
            throw e
        }
        return rows.map { it.jsonObject }.groupBy({ it["table_name"]!!.jsonPrimitive.content }) {
            it["column_name"]!!.jsonPrimitive.content to it["data_type"]!!.jsonPrimitive.content
        }.mapValues { (_, cols) -> cols.toMap() }
    }

    /** Upserts rows (all with the same keys). [conflict] lists the primary-key columns. */
    fun upsert(token: String, table: String, rows: List<JsonObject>, conflict: List<String>) {
        if (rows.isEmpty()) return
        call(request("/rest/v1/$table?on_conflict=${conflict.joinToString(",")}", token)
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(JsonArray(rows).toString().toRequestBody(jsonType)).build())
    }

    /** Rows changed after [since] (server updated_at), oldest first. */
    /**
     * Rows changed at or after [since], oldest first, ties in [keys] order, skipping the first [skip] (rows at [since]
     * already read): many rows can share one updated_at (one statement), so paging by time alone would lose some.
     */
    fun changedSince(token: String, table: String, since: Long, limit: Int, skip: Int = 0, keys: List<String> = listOf("id")): List<JsonObject> {
        val order = (listOf("updated_at") + keys).joinToString(",") { "$it.asc" }
        val body = call(request("/rest/v1/$table?select=*&updated_at=gte.$since&order=$order&limit=$limit&offset=$skip", token).get().build())
        return json.parseToJsonElement(body).let { (it as JsonArray).map { e -> e.jsonObject } }
    }

    /** Calls a SQL function exposed through PostgREST. */
    /** Uploads (or replaces) a file in Storage, e.g. a receipt under receipts/{account}/{txn}/{id}.webp. */
    fun putObject(token: String, bucket: String, path: String, bytes: ByteArray, contentType: String) {
        call(request("/storage/v1/object/$bucket/$path", token).header("x-upsert", "true").post(bytes.toRequestBody(contentType.toMediaType())).build())
    }

    fun deleteObject(token: String, bucket: String, path: String) {
        call(request("/storage/v1/object/$bucket/$path", token).delete().build())
    }

    /** Downloads a private Storage file the signed-in user may read. */
    fun getObject(token: String, bucket: String, path: String): ByteArray =
        http.newCall(request("/storage/v1/object/authenticated/$bucket/$path", token).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) throw SyncException(errorText(resp.code, resp.body.string()), resp.code)
            resp.body.bytes()
        }

    fun rpc(token: String, fn: String, args: JsonObject): String =
        call(request("/rest/v1/rpc/$fn", token).post(args.toString().toRequestBody(jsonType)).build())

    fun select(token: String, table: String, query: String): List<JsonObject> {
        val body = call(request("/rest/v1/$table?$query", token).get().build())
        return json.parseToJsonElement(body).let { (it as JsonArray).map { e -> e.jsonObject } }
    }

    fun insert(token: String, table: String, row: JsonObject): List<JsonObject> {
        val body = call(request("/rest/v1/$table", token).header("Prefer", "return=representation")
            .post(JsonArray(listOf(row)).toString().toRequestBody(jsonType)).build())
        return json.parseToJsonElement(body).let { (it as JsonArray).map { e -> e.jsonObject } }
    }

    fun patch(token: String, table: String, query: String, values: JsonObject) {
        call(request("/rest/v1/$table?$query", token).header("Prefer", "return=minimal")
            .patch(values.toString().toRequestBody(jsonType)).build())
    }

    fun delete(token: String, table: String, query: String) {
        call(request("/rest/v1/$table?$query", token).delete().build())
    }
}

/** Resolves only IPv4 addresses. */
object Ipv4Dns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = Dns.SYSTEM.lookup(hostname)
        return all.filterIsInstance<Inet4Address>().ifEmpty { all }
    }
}
