package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberLinkTest {
    private val url = "https://abcdefghijklmnop.supabase.co"
    private val link = MemberLink(url, "sb_publishable_abc123", "aama@example.com", "Zm9vYmFyYmF6cXV4cXV1eHh4eHh4", "Aama Jha", "Jha family; \"home\"")

    @Test fun theHttpsLinkTheAppLinkAndAPastedMessageAllReadBack() {
        assertTrue(link.link.startsWith("$url/functions/v1/join?d="))
        assertEquals(link, MemberLink.parse(link.link))
        assertEquals(link, MemberLink.parse("khutru://join?d=" + link.payload))
        assertEquals(link, MemberLink.parse("Hi!\n" + link.message().replace(link.link, "see " + link.link) + "\nthanks"))
    }

    @Test fun aLinkWithoutAnEmailUsesTheMadeUpAddress() {
        val noEmail = link.copy(email = "member-0123456789abcdef@khutru.invalid")
        assertEquals(noEmail, MemberLink.parse(noEmail.link))
        assertTrue(MemberLink.isLinkAccount(noEmail.email))
        assertTrue(!MemberLink.isLinkAccount(link.email))
    }

    @Test fun refusesSecretKeysOtherHostsShortPasswordsAndJunk() {
        assertNull(MemberLink.parse(link.copy(key = "sb_secret_abc123").link))
        assertNull(MemberLink.parse(link.copy(url = "https://evil.example.com").link.replace("https://evil.example.com", url)
            .let { it.substringBefore("d=") + "d=" + link.copy(url = "https://evil.example.com").payload }))
        assertNull(MemberLink.parse(link.copy(password = "short").link))
        assertNull(MemberLink.parse("$url/functions/v1/join?d=bm90IGEgbGluayBhdCBhbGwsIGp1c3QgdGV4dA"))
        assertNull(MemberLink.parse("hello"))
    }
}
