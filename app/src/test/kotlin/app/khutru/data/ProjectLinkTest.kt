package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectLinkTest {
    private val url = "https://abcdefghijklmnop.supabase.co"

    @Test fun readsItsOwnLineInsideAMessage() {
        val line = ProjectLink(url, "sb_publishable_abc123").line
        assertEquals(ProjectLink(url, "sb_publishable_abc123"), ProjectLink.parse("Sign in on a new phone:\n1. …\n\n$line\n"))
    }

    @Test fun aFamilyInviteGivesTheSameProject() {
        val invite = Invite(url, "sb_publishable_abc123", "feedc0ffee12", "Jha family").line
        assertEquals(ProjectLink(url, "sb_publishable_abc123"), ProjectLink.parse(invite))
    }

    @Test fun refusesSecretKeysOtherHostsAndPlainText() {
        assertNull(ProjectLink.parse("khutru-project:v1;url=$url;key=sb_secret_abc123"))
        assertNull(ProjectLink.parse("khutru-project:v1;url=https://evil.example.com;key=sb_publishable_abc123"))
        assertNull(ProjectLink.parse("hello"))
    }
}
