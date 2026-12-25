package app.carrom.p2p.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    private val sum = "9aec6014f9ef405bf3cc81895510b6fc39d72935958159d958a13e5f476c925b"
    private val url = "https://github.com/ankit705yadav/carrom/releases/download/v0.5.0/carrom-p2p-0.5.0.apk"

    private fun answer(tag: String = "v0.5.0", name: String = "carrom-p2p-0.5.0.apk", url: String = this.url, size: String = "13419530", digest: String = "\"sha256:$sum\"") =
        """{"tag_name":"$tag","draft":false,"body":"x","assets":[{"name":"notes.txt"},{"name":"$name","size":$size,"digest":$digest,"browser_download_url":"$url"}]}"""

    @Test
    fun aNewerReleaseIsFound() {
        assertEquals(Release("0.5.0", url, 13419530, sum), Releases.newer(answer(), "0.4.9"))
        assertNull("the same", Releases.newer(answer(), "0.5.0"))
        assertNull("older", Releases.newer(answer(), "0.6.0"))
    }

    @Test
    fun onlyOurOwnFileWithAChecksumWillDo() {
        val bad = listOf(
            "", "{}", "[]", "<html>", answer(tag = "latest"), answer(name = "carrom.zip"), answer(size = "0"), answer(size = "999999999999"),
            answer(digest = "null"), answer(digest = "\"sha256:12\""), answer(digest = "\"md5:$sum\""),
            answer(url = "https://example.com/carrom.apk"), answer(url = url.replace("https", "http")), answer(url = url.replace("carrom", "carrom2")),
        )
        for (b in bad) assertNull(b, Releases.newer(b, "0.1.0"))
    }

    @Test
    fun versionsAreComparedByNumber() {
        for ((a, b) in listOf("0.10.0" to "0.9.1", "1.0" to "0.99.99", "0.6.1" to "0.6", "0.6.0" to "0.5.9")) {
            assertTrue("$a after $b", Releases.isNewer(a, b))
            assertFalse("$b after $a", Releases.isNewer(b, a))
        }
        assertFalse(Releases.isNewer("0.6", "0.6.0"))
        for (odd in listOf("", "1", "0.6.0-beta", "0.6.0.0.0", "99999999.0", " 0.7.0")) assertFalse(odd, Releases.isNewer(odd, "0.1.0"))
    }
}
