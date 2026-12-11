package app.khutru.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Only public keys may go into the app; a legacy anon key is flagged so the phone can move to the publishable key. */
class ProjectKeyTest {
    private fun jwt(role: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val head = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val body = enc.encodeToString("""{"iss":"supabase","ref":"abcdefgh","role":"$role","iat":1700000000}""".toByteArray())
        return "$head.$body.c2lnbmF0dXJl"
    }

    @Test fun publishableKeyIsAccepted() = assertNull(projectKeyProblem("sb_publishable_AbC123-xyz"))
    @Test fun legacyAnonKeyIsAccepted() = assertNull(projectKeyProblem(jwt("anon")))
    @Test fun secretKeyIsRefused() = assertNotNull(projectKeyProblem("  sb_secret_AbC123 "))
    @Test fun serviceRoleKeyIsRefused() = assertNotNull(projectKeyProblem(jwt("service_role")))
    @Test fun brokenJwtIsNotMistakenForSecret() = assertNull(projectKeyProblem("eyJnot-a-real-token"))

    @Test fun legacyFlag() {
        assertTrue(SyncState(url = "https://x.supabase.co", anonKey = jwt("anon")).legacyKey)
        assertFalse(SyncState(url = "https://x.supabase.co", anonKey = "sb_publishable_x").legacyKey)
    }
}
