package app.khutru.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sample data (non-UUID ids) stays on the phone; the rest still goes up, and the sync carries on. */
@RunWith(RobolectricTestRunner::class)
class LocalOnlyPushTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private val sent = mutableListOf<String>()

    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8().let(sent::add) }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(201).message("Created")
            .body("".toResponseBody("application/json".toMediaType())).build()
    }).build()

    @Before fun setUp() { db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build() }
    @After fun tearDown() { db.close() }

    @Test fun nonUuidRowsStayLocal() = runBlocking {
        val me = "11111111-1111-4111-8111-111111111111"
        val real = "22222222-2222-4222-8222-222222222222"
        fun acc(id: String, name: String = id) = AccountEntity(id = id, ownerId = me, name = name, createdAt = 0, updatedAt = 0, createdBy = me, updatedBy = me)
        db.accounts().upsert(acc(real))
        db.accounts().upsert(acc("sample-cash"))
        db.accounts().upsert(acc("owed-NPR-33333333-3333-4333-8333-333333333333", "Owed to me"))
        val schema = mapOf("account" to mapOf("id" to "uuid", "owner_id" to "uuid", "name" to "text", "created_at" to "bigint",
            "updated_at" to "bigint", "created_by" to "uuid", "updated_by" to "uuid"))

        val n = SyncEngine(db).push(SupabaseApi("https://x.supabase.co", "sb_publishable_x", client), "tok", schema, me)

        // The old "owed-NPR-…" account is given a UUID id and goes up too.
        assertEquals(2, n)
        val body = sent.joinToString()
        assertTrue(body.contains(real))
        assertTrue(body.contains("\"00000eed-4e50-0052-"))
        assertFalse(body.contains("sample-cash") || body.contains("owed-NPR") || body.contains("null"))
        // Skipped rows are no longer pending, so the next sync doesn't pick them up again.
        val dirty = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM account WHERE dirty = 1").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(0, dirty)
    }
}
