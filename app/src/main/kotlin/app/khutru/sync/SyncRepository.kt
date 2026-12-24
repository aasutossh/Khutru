package app.khutru.sync

import app.khutru.data.Session
import app.khutru.ui.i18n.t
import app.khutru.data.db.KhutruDatabase
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Connects to the user's own Supabase project, signs in with an email code and runs sync. */
class SyncRepository(
    private val settings: SettingsRepository,
    private val session: Session,
    private val db: KhutruDatabase,
    /** Where a receipt's image file is on this phone. */
    private val receiptFile: (app.khutru.data.db.AttachmentEntity) -> java.io.File = { java.io.File("/dev/null") },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val engine = SyncEngine(db)
    private val mutex = Mutex()
    /** Held while the session's tokens are refreshed or cleared. */
    private val sessionLock = Mutex()

    /** True while a sync writes to the database (so those writes do not schedule another sync). */
    @Volatile var running = false
        private set

    private val _pending = kotlinx.coroutines.flow.MutableStateFlow(SyncPending())
    /** What a sync would do now, as the last [checkPending] saw it. */
    val pending: kotlinx.coroutines.flow.StateFlow<SyncPending> = _pending

    /**
     * A cheap look, without syncing: how many rows this phone has not sent, and whether the server has anything newer
     * than this phone has read (one row asked for from each of the tables people change most). Quiet when offline.
     */
    suspend fun checkPending() = withContext(Dispatchers.IO) {
        val s = current()
        if (!s.signedIn || running || s.lastPull.isEmpty()) return@withContext
        val toSend = engine.unsent()
        val toReceive = runCatching {
            val (api, tok) = token()
            SyncEngine.TABLES.filter { it.name in PEEK }.any { t ->
                api.changedSince(tok, t.name, (s.lastPull[t.name] ?: 0L) + 1, 1, 0, t.key).isNotEmpty()
            }
        }.getOrElse { _pending.value.toReceive }
        _pending.value = SyncPending(toSend, toReceive)
    }

    val state: Flow<SyncState> = settings.syncJson.map { s ->
        s?.let { runCatching { json.decodeFromString(SyncState.serializer(), it) }.getOrNull() } ?: SyncState()
    }

    private suspend fun current() = state.first()
    private suspend fun save(s: SyncState) = settings.setSyncJson(json.encodeToString(SyncState.serializer(), s))

    /** For tests and to swap the HTTP client. */
    internal var apiFactory: (String, String) -> SupabaseApi = { url, key -> SupabaseApi(url, key) }

    /** Checks the URL and key reach a Supabase project, then stores them. */
    suspend fun connect(url: String, anonKey: String) = withContext(Dispatchers.IO) {
        val u = url.trim().trimEnd('/'); val k = anonKey.trim()
        projectKeyProblem(k)?.let { throw SyncException(it) }
        val api = apiFactory(u, k)
        val tables = api.schema(null)
        if ("txn" !in tables || "account" !in tables) throw SyncException(t("Connected, but the Khutru tables are missing. Run supabase/schema.sql in the SQL editor first."))
        save(current().copy(url = u, anonKey = k, lastError = null))
    }

    /** Swaps the project key (legacy anon → publishable) and keeps the sign-in: sessions don't depend on the key. */
    suspend fun updateKey(newKey: String) = withContext(Dispatchers.IO) {
        val s = current()
        if (!s.configured) throw SyncException(t("Connect to your Supabase project first"))
        connect(s.url, newKey)
    }

    suspend fun sendCode(email: String) = withContext(Dispatchers.IO) {
        val s = current()
        if (!s.configured) throw SyncException(t("Connect to your Supabase project first"))
        apiFactory(s.url, s.anonKey).sendOtp(email.trim())
        save(s.copy(email = email.trim(), lastError = null))
    }

    /** Verifies the emailed code, moves local data to the signed-in user, then runs the first sync. */
    suspend fun verifyCode(code: String): SyncReport = withContext(Dispatchers.IO) {
        val s = current()
        val email = s.email ?: throw SyncException(t("Send a code first"))
        val auth = apiFactory(s.url, s.anonKey).verifyOtp(email, code)
        val old = session.userId()
        if (old != auth.userId) {
            engine.adoptUser(old, auth.userId)
            session.adopt(auth.userId)
        }
        save(s.copy(userId = auth.userId, email = auth.email ?: email, accessToken = auth.accessToken, refreshToken = auth.refreshToken,
            expiresAt = auth.expiresAt, lastPull = emptyMap(), lastError = null, anonymous = false, pendingEmail = null))
        syncNow()
    }

    /**
     * Gets this phone onto the invite's project, signed in: connects if needed and, when not signed in yet, signs in
     * without an email. Refuses when already signed in to a different project.
     */
    suspend fun signInForInvite(url: String, anonKey: String) = withContext(Dispatchers.IO) {
        var s = current()
        if (s.signedIn && s.url != url) throw SyncException(t("This phone already syncs with another project. Sign out in More → Sync first."))
        if (s.signedIn) {
            // An invite with a publishable key moves a phone off the legacy anon key; never the other way round.
            if (s.anonKey != anonKey && s.legacyKey && !anonKey.startsWith("eyJ")) connect(url, anonKey)
            return@withContext
        }
        if (!s.configured || s.url != url || s.anonKey != anonKey) { connect(url, anonKey); s = current() }
        val auth = apiFactory(s.url, s.anonKey).signInAnonymously()
        val old = session.userId()
        if (old != auth.userId) {
            engine.adoptUser(old, auth.userId)
            session.adopt(auth.userId)
        }
        save(s.copy(userId = auth.userId, email = null, accessToken = auth.accessToken, refreshToken = auth.refreshToken,
            expiresAt = auth.expiresAt, lastPull = emptyMap(), lastError = null, anonymous = true, pendingEmail = null))
    }

    /**
     * The Google sign-in client for [url], or null: only the project this build was made for (BuildConfig) gets Google
     * tokens. A link can name any server, and that server would receive the token and could replay it.
     */
    fun googleClientId(url: String): String? =
        app.khutru.BuildConfig.GOOGLE_CLIENT_ID.takeIf { it.endsWith(".apps.googleusercontent.com") && url.trimEnd('/') == app.khutru.BuildConfig.GOOGLE_PROJECT_URL }

    /** Points this phone at [url] for a join link, unless it syncs there already. Refuses another project while signed in. */
    suspend fun useProject(url: String, anonKey: String) = withContext(Dispatchers.IO) {
        val s = current()
        if (s.signedIn && s.url != url) throw SyncException(t("This phone already syncs with another project. Sign out in More → Sync first."))
        if (!s.configured || s.url != url) connect(url, anonKey)
        // A link with a publishable key moves a phone off the legacy anon key; never the other way round.
        else if (s.anonKey != anonKey && s.legacyKey && !anonKey.startsWith("eyJ")) connect(url, anonKey)
    }

    /**
     * Signs in with a Google ID token ([nonce] is the raw nonce whose hash went to Google) and moves local data to
     * that account. Google and the email code with the same address are the same account.
     */
    suspend fun signInWithGoogle(idToken: String, nonce: String) = withContext(Dispatchers.IO) {
        val s = current()
        if (!s.configured) throw SyncException(t("Connect to your Supabase project first"))
        if (googleClientId(s.url) == null) throw SyncException(t("Google sign-in isn't set up for this project. Use an email code instead."))
        val auth = apiFactory(s.url, s.anonKey).signInWithIdToken("google", idToken, nonce)
        val old = session.userId()
        if (old != auth.userId) {
            engine.adoptUser(old, auth.userId)
            session.adopt(auth.userId)
        }
        save(s.copy(userId = auth.userId, email = auth.email, accessToken = auth.accessToken, refreshToken = auth.refreshToken,
            expiresAt = auth.expiresAt, lastPull = if (old == auth.userId && s.userId == auth.userId) s.lastPull else emptyMap(),
            lastError = null, anonymous = false, pendingEmail = null))
    }

    /** Emails a code that adds [email] to this no-email account. */
    suspend fun addEmail(email: String) = withContext(Dispatchers.IO) {
        val (api, tok) = token()
        api.requestEmail(tok, email.trim())
        save(current().copy(pendingEmail = email.trim(), lastError = null))
    }

    /** Confirms the emailed code: the same account now signs in with that email, on any phone. */
    suspend fun confirmEmail(code: String) = withContext(Dispatchers.IO) {
        val s = current()
        val email = s.pendingEmail ?: throw SyncException(t("Send a code first"))
        val auth = apiFactory(s.url, s.anonKey).verifyEmail(email, code)
        if (auth.userId != s.userId) throw SyncException(t("Sign-in failed"))
        save(s.copy(email = auth.email ?: email, accessToken = auth.accessToken, refreshToken = auth.refreshToken,
            expiresAt = auth.expiresAt, anonymous = false, pendingEmail = null, lastError = null))
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        sessionLock.withLock {
            val s = current()
            if (s.configured && s.accessToken != null) runCatching { apiFactory(s.url, s.anonKey).signOut(s.accessToken) }
            save(s.copy(accessToken = null, refreshToken = null, expiresAt = 0, lastPull = emptyMap(), anonymous = false, pendingEmail = null))
        }
    }

    /** Forgets the project entirely (local data stays). */
    suspend fun disconnect() { signOut(); settings.setSyncJson(null) }

    /** A valid access token, refreshing it when it is about to expire. */
    suspend fun token(): Pair<SupabaseApi, String> = sessionLock.withLock {
        // One lock with sign-out: a refresh that finishes after signing out must not write the session back.
        var s = current()
        if (!s.signedIn) throw SyncException(t("Not signed in"))
        val api = apiFactory(s.url, s.anonKey)
        if (s.accessToken == null || s.expiresAt - System.currentTimeMillis() < 60_000) {
            val a = try { api.refresh(s.refreshToken!!) } catch (e: SyncException) {
                if (e.status in 400..499) {
                    val now = current()
                    if (now.refreshToken == s.refreshToken) save(now.copy(accessToken = null, refreshToken = null, lastError = t("Signed out: please sign in again")))
                }
                throw e
            }
            // Only the token fields change, and only if the session is still the one refreshed.
            val now = current()
            if (now.refreshToken != s.refreshToken || now.userId != s.userId || now.url != s.url) throw SyncException(t("Not signed in"))
            s = now.copy(accessToken = a.accessToken, refreshToken = a.refreshToken, expiresAt = a.expiresAt)
            save(s)
        }
        api to s.accessToken!!
    }

    private suspend fun uploadReceipts(api: SupabaseApi, tok: String): Int {
        var n = 0
        // Removed receipts: drop the local copy (also for ones removed on another phone) and the Storage object.
        for (a in db.attachments().removed()) {
            receiptFile(a).delete()
            val path = receiptPath(a) ?: continue
            runCatching { api.deleteObject(tok, "receipts", path) }.onSuccess {
                db.attachments().upsert(a.copy(remotePath = null, updatedAt = System.currentTimeMillis(), dirty = true)); n++
            }
        }
        for (a in db.attachments().pendingUpload()) {
            val f = receiptFile(a).takeIf { it.exists() } ?: continue
            val txn = db.txns().get(a.txnId)?.txn ?: continue
            val path = "${txn.accountId}/${a.txnId}/${a.id}.webp".takeIf { RECEIPT_PATH.matches(it) } ?: continue
            runCatching { api.putObject(tok, "receipts", path, f.readBytes(), "image/webp") }.onSuccess {
                db.attachments().upsert(a.copy(remotePath = path, updatedAt = System.currentTimeMillis(), dirty = true)); n++
            }
        }
        return n
    }

    /**
     * The Storage path of [a] as synced, used only if it is exactly {uuid}/{this entry}/{this receipt}.webp, so a
     * tampered row cannot point a download or delete at another object.
     */
    private fun receiptPath(a: app.khutru.data.db.AttachmentEntity): String? =
        a.remotePath?.takeIf { RECEIPT_PATH.matches(it) && it.endsWith("/${a.txnId}/${a.id}.webp") }

    /** Fetches a receipt synced from another phone and keeps it locally; null when offline or not signed in. */
    suspend fun downloadReceipt(a: app.khutru.data.db.AttachmentEntity): java.io.File? = withContext(Dispatchers.IO) {
        val path = receiptPath(a) ?: return@withContext null
        runCatching {
            val (api, tok) = token()
            val bytes = api.getObject(tok, "receipts", path)
            // Keep only what this app could have made: a small image no larger than the compressor's limits.
            require(bytes.size <= app.khutru.data.ReceiptCompressor.MAX_FILE_BYTES && app.khutru.data.ReceiptCompressor.fitsLimits(bytes))
            receiptFile(a).apply { parentFile?.mkdirs(); writeBytes(bytes) }
        }.getOrNull()
    }

    /** Other members of the user's families (for linking people), or empty when not signed in / no family. */
    suspend fun familyMembers(): List<FamilyMember> = withContext(Dispatchers.IO) {
        if (!current().signedIn) return@withContext emptyList()
        val (api, tok) = token()
        val me = current().userId
        val ids = api.select(tok, "family_member", "select=user_id")
            .mapNotNull { (it["user_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content }.filter { it != me }.distinct()
        if (ids.isEmpty()) return@withContext emptyList()
        api.select(tok, "profile", "select=id,display_name&id=in.(${ids.joinToString(",")})").map { p ->
            fun f(k: String) = (p[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
            FamilyMember(f("id") ?: "", f("display_name")?.ifBlank { null } ?: t("Family member"))
        }.filter { it.userId.isNotEmpty() }
    }

    /** Push local changes, then pull everyone's changes. One run at a time. */
    suspend fun syncNow(): SyncReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            running = true
            try {
                val (api, tok) = token()
                val s = current()
                val schema = api.schema(tok)
                val userId = s.userId!!
                var pulled = 0
                var cursors = s.lastPull
                if (cursors.isEmpty()) {
                    // First sync on this phone: take what the server has before uploading, so a second phone does not
                    // add a duplicate set of starter categories.
                    val (n, c) = engine.pull(api, tok, schema, cursors)
                    pulled += n; cursors = c
                    if ((c["category"] ?: 0L) > 0L) engine.dropUnsentUnusedCategories()
                } else {
                    // Owners' newest categories first: entries in a shared account are sent with the owner's matching one.
                    val (n, c) = engine.pull(api, tok, schema, cursors, only = setOf("category"))
                    pulled += n; cursors = c
                }
                var pushed = engine.push(api, tok, schema, userId)
                // Receipt images go up after their entries exist on the server (Storage checks account access), then
                // the rows are pushed again with their remote path.
                if (uploadReceipts(api, tok) > 0) pushed += engine.push(api, tok, schema, userId)
                val before = engine.sharedWithMe(userId)
                var (n, c) = engine.pull(api, tok, schema, cursors)
                pulled += n
                // A newly shared account brings entries older than this phone's cursors: read everything once more.
                // Also when a share came in before this check existed, so its account never reached this phone.
                if (!before.containsAll(engine.sharedWithMe(userId)) || engine.sharedAccountMissing(userId)) {
                    val (n2, c2) = engine.pull(api, tok, schema, emptyMap())
                    pulled += n2; c = c2
                }
                save(current().copy(lastPull = c, lastSyncAt = System.currentTimeMillis(), lastError = null))
                _pending.value = SyncPending(engine.unsent(), false)
                SyncReport(pushed, pulled)
            } catch (e: Exception) {
                save(current().copy(lastError = e.message ?: e.javaClass.simpleName))
                throw e
            } finally {
                running = false
            }
        }
    }
}

data class FamilyMember(val userId: String, val name: String)

/** Rows waiting to be sent, and whether the server has changes this phone has not read. */
data class SyncPending(val toSend: Int = 0, val toReceive: Boolean = false) {
    val any: Boolean get() = toSend > 0 || toReceive
}

/** Tables checked for news from other phones: entries and what they hang on. */
private val PEEK = setOf("account", "account_share", "category", "txn", "txn_line", "loan", "budget", "recurring_rule", "goal", "person")

private val RECEIPT_PATH = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.webp$")
