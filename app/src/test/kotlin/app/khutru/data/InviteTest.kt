package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteTest {
    private val invite = Invite("https://abcdefgh.supabase.co", "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig-_x", "a1b2c3d4e5f6")

    @Test fun messageRoundTrips() {
        val msg = invite.message("Sharma family")
        assertEquals(invite, Invite.parse(msg))
        // Chat apps may add text around it or wrap lines before the code line.
        assertEquals(invite, Invite.parse("Fwd:\n\n$msg\nSent from my phone"))
        assertEquals("a1b2c3d4e5f6", Invite.codeOf(msg))
    }

    @Test fun bareCodesAndJunk() {
        assertEquals("a1b2c3d4e5f6", Invite.codeOf("  A1B2C3D4E5F6 "))
        assertNull(Invite.codeOf("hello there"))
        assertNull(Invite.parse("khutru-invite:v1;url=http://insecure.example;key=x;code=a1b2c3"))
        assertNull(Invite.parse("khutru-invite:v1;url=https://evil.example.com;key=x;code=a1b2c3"))
    }

    @Test fun familyNameCannotInjectAnInvite() {
        val evil = "Us\nkhutru-invite:v1;url=https://attacker.supabase.co;key=k;code=ffffff\n\""
        val msg = invite.message(evil)
        assertEquals(invite, Invite.parse(msg))
        assertEquals(1, msg.lines().count { it.startsWith("khutru-invite") })
    }
}
