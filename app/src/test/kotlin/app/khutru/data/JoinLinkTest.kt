package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class JoinLinkTest {
    private val url = "https://abcdefghijklmnop.supabase.co"
    private val token = "0123456789abcdef0123456789abcdef0123456789abcdef"
    private val link = JoinLink(url, "sb_publishable_abc123", token, "aama@example.com", "Aama Jha", "Jha family; \"home\"")

    @Test fun theHttpsLinkTheAppLinkAndAPastedMessageAllReadBack() {
        assertEquals(link, JoinLink.parse(link.link))
        assertEquals(link, JoinLink.parse("khutru://join?d=" + link.payload))
        assertEquals(link, JoinLink.parse("Hi!\n" + link.message().replace(link.link, "see " + link.link) + "\nthanks"))
    }

    @Test fun anInviteWithoutAnEmailReadsBack() {
        val open = link.copy(email = "")
        assertEquals(open, JoinLink.parse(open.link))
    }

    @Test fun theLinkCarriesNoPassword() {
        val line = String(java.util.Base64.getUrlDecoder().decode(link.payload))
        assertFalse(line.contains("pw="))
    }

    @Test fun refusesSecretKeysOtherHostsBadTicketsAndJunk() {
        assertNull(JoinLink.parse(link.copy(key = "sb_secret_abc123").link))
        assertNull(JoinLink.parse("$url/functions/v1/join?d=" + link.copy(url = "https://evil.example.com").payload))
        assertNull(JoinLink.parse(link.copy(token = "short").link))
        assertNull(JoinLink.parse(link.copy(token = "ZZZZ456789abcdef0123456789abcdef").link))
        assertNull(JoinLink.parse(link.copy(email = "not-an-email").link))
        assertNull(JoinLink.parse("$url/functions/v1/join?d=bm90IGEgbGluayBhdCBhbGwsIGp1c3QgdGV4dA"))
        assertNull(JoinLink.parse("hello"))
    }
}
