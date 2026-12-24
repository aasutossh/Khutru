package app.khutru.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * One server statement can stamp thousands of rows with the same updated_at (a bulk change). Paging by time alone
 * jumped past every row after the first page at that time; all of them must arrive, and a later sync adds nothing new.
 */
@RunWith(RobolectricTestRunner::class)
class PullPagingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private val me = "11111111-1111-4111-8111-111111111111"

    /** 2500 accounts: the first 2400 changed in one statement (time 5000), the rest later (6000). */
    private val server = (0 until 2500).map { i ->
        val id = "00000000-0000-4000-8000-" + i.toString().padStart(12, '0')
        Triple(id, if (i < 2400) 5000L else 6000L, i)
    }

    /** Answers like PostgREST: updated_at=gte.X, order by updated_at then id, offset and limit. */
    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val url = chain.request().url
        val since = url.queryParameter("updated_at")!!.removePrefix("gte.").toLong()
        val offset = url.queryParameter("offset")?.toInt() ?: 0
        val limit = url.queryParameter("limit")!!.toInt()
        val page = server.filter { it.second >= since }.sortedWith(compareBy({ it.second }, { it.first })).drop(offset).take(limit)
        val body = page.joinToString(",", "[", "]") { (id, at, i) ->
            """{"id":"$id","owner_id":"$me","name":"A$i","created_at":0,"updated_at":$at,"created_by":"$me","updated_by":"$me","deleted":false}"""
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()

    @Before fun setUp() { db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build() }
    @After fun tearDown() { db.close() }

    @Test fun rowsSharingOneTimeAllArrive() = runBlocking {
        val schema = mapOf("account" to mapOf("id" to "uuid", "owner_id" to "uuid", "name" to "text", "created_at" to "bigint",
            "updated_at" to "bigint", "created_by" to "uuid", "updated_by" to "uuid", "deleted" to "boolean"))
        val api = SupabaseApi("https://x.supabase.co", "sb_publishable_x", client)
        val (got, cursors) = SyncEngine(db).pull(api, "tok", schema, emptyMap(), setOf("account"))
        val local = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM account").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(2500, local)
        assertEquals(2500, got)
        assertEquals(6000L, cursors["account"])
        // Nothing changed since: the rows at the cursor's time are read again but are not counted as received.
        val (again, _) = SyncEngine(db).pull(api, "tok", schema, cursors, setOf("account"))
        assertEquals(0, again)
    }
}
