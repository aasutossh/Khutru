package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteTest {
    private val invite = Invite("https://abcdefgh.supabase.co", "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.sig-_x", "a1b2c3d4e5f6", "Sharma family")

    @Test fun messageRoundTrips() {
        val msg = invite.message()
        assertEquals(invite, Invite.parse(msg))
        // Chat apps may add text around it or wrap lines before the code line.
        assertEquals(invite, Invite.parse("Fwd:\n\n$msg\nSent from my phone"))
        assertEquals("a1b2c3d4e5f6", Invite.codeOf(msg))
    }

    @Test fun qrLineRoundTrips() {
        assertEquals(invite, Invite.parse(invite.line))
        val nepali = invite.copy(familyName = "झा परिवार")
        assertEquals(nepali, Invite.parse(nepali.line))
    }

    /** The QR code holds a full-length real key and a Nepali name, and reads back exactly. */
    @Test fun qrCodeReadsBack() {
        val key = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." + "x".repeat(140) + "." + "y".repeat(43)
        val inv = Invite("https://abcdefghijklmnopqrst.supabase.co", key, "a1b2c3d4e5f6", "झा परिवार")
        val hints = mapOf(com.google.zxing.EncodeHintType.MARGIN to 1, com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(inv.line, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, hints)
        val scale = 4
        val px = IntArray(m.width * scale * m.height * scale) { i ->
            val x = (i % (m.width * scale)) / scale; val y = (i / (m.width * scale)) / scale
            if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val src = com.google.zxing.RGBLuminanceSource(m.width * scale, m.height * scale, px)
        val read = com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(src)))
        assertEquals(inv, Invite.parse(read.text))
    }

    @Test fun olderInvitesWithoutANameStillWork() {
        val old = "khutru-invite:v1;url=https://abcdefgh.supabase.co;key=k.k.k;code=a1b2c3d4e5f6"
        assertEquals(Invite("https://abcdefgh.supabase.co", "k.k.k", "a1b2c3d4e5f6", ""), Invite.parse(old))
    }

    @Test fun newerPublishableKeysParse() {
        val inv = Invite("https://abcdefgh.supabase.co", "sb_publishable_Abc-123_x", "a1b2c3d4e5f6", "Us")
        assertEquals(inv, Invite.parse(inv.message()))
    }

    @Test fun bareCodesAndJunk() {
        assertEquals("a1b2c3d4e5f6", Invite.codeOf("  A1B2C3D4E5F6 "))
        assertNull(Invite.codeOf("hello there"))
        assertNull(Invite.parse("khutru-invite:v1;url=http://insecure.example;key=x;code=a1b2c3"))
        assertNull(Invite.parse("khutru-invite:v1;url=https://evil.example.com;key=x;code=a1b2c3"))
    }

    @Test fun familyNameCannotInjectAnInvite() {
        val evil = invite.copy(familyName = "Us\nkhutru-invite:v1;url=https://attacker.supabase.co;key=k;code=ffffff\n\"")
        val msg = evil.message()
        val parsed = Invite.parse(msg)!!
        assertEquals(invite.url, parsed.url)
        assertEquals(invite.code, parsed.code)
        assertEquals(1, msg.lines().count { it.startsWith("khutru-invite") })
    }
}
