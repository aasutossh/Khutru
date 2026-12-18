package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val sha = "ab".repeat(32)

    private fun release(tag: String, assets: String, body: String = "Fixes\\nsha256: $sha", extra: String = "") =
        """{"tag_name":"$tag","body":"$body","draft":false,"prerelease":false$extra,"assets":[$assets]}"""

    private val apk = """{"name":"khutru-0.3.22.apk","size":4774541,"browser_download_url":"https://github.com/aasutossh/Khutru/releases/download/v0.3.22/khutru-0.3.22.apk"}"""

    @Test fun newerVersions() {
        assertTrue(AppUpdater.isNewer("0.3.22", "0.3.21"))
        assertTrue(AppUpdater.isNewer("0.4", "0.3.99"))
        assertTrue(AppUpdater.isNewer("1.0.0", "0.9"))
        assertFalse(AppUpdater.isNewer("0.3.21", "0.3.21"))
        assertFalse(AppUpdater.isNewer("0.3.9", "0.3.21"))
        assertFalse(AppUpdater.isNewer("0.3", "0.3.0"))
        assertFalse(AppUpdater.isNewer("abc", "0.3.21"))
    }

    @Test fun readsLatestRelease() {
        val r = AppUpdater.parseRelease(release("v0.3.22", apk))!!
        assertEquals("0.3.22", r.version)
        assertEquals(4774541L, r.size)
        assertEquals(sha, r.sha256)
        assertEquals("Fixes", r.notes)
        assertTrue(r.apkUrl.endsWith("khutru-0.3.22.apk"))
    }

    @Test fun skipsWhatCannotBeInstalled() {
        assertNull(AppUpdater.parseRelease(release("v0.3.22", "")))
        assertNull(AppUpdater.parseRelease(release("nightly", apk)))
        assertNull(AppUpdater.parseRelease(release("v0.3.22", apk).replace("\"prerelease\":false", "\"prerelease\":true")))
        val elsewhere = apk.replace("https://github.com/", "https://evil.example/")
        assertNull(AppUpdater.parseRelease(release("v0.3.22", elsewhere)))
        assertNull(AppUpdater.parseRelease(release("v0.3.22", apk, body = "no checksum"))!!.sha256)
    }
}
