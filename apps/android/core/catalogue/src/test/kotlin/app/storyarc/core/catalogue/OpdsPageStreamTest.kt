package app.storyarc.core.catalogue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OPDS-PSE: the stream link of an entry, in both dialects.
 *
 * `opds-catalog`, *Page streaming*. A link that is not usable is ignored rather than failing
 * the feed. iOS's `OpdsPageStreamTests` asserts the same cases.
 */
class OpdsPageStreamTest {

    private val base = "https://library.example/opds/"
    private val relation = "http://vaemendis.net/opds-pse/stream"

    private fun atom(link: String): OpdsEntry? {
        val body = """
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:pse="http://vaemendis.net/opds-pse/ns">
            <title>t</title><entry><title>e</title>$link</entry></feed>
        """.trimIndent()
        return OpdsDocument.parse(body.toByteArray(), baseUrl = base).publications.firstOrNull()
    }

    private fun atomStream(href: String, count: String? = "12"): OpdsPageStream? {
        val attribute = count?.let { " pse:count=\"$it\"" }.orEmpty()
        return atom("<link rel=\"$relation\" href=\"$href\" type=\"image/jpeg\"$attribute/>")?.pageStream
    }

    private fun json(link: String): OpdsEntry? {
        val body = """{"metadata":{"title":"t"},"publications":[{"metadata":{"title":"e"},"links":[$link]}]}"""
        return OpdsDocument.parse(body.toByteArray(), baseUrl = base).publications.firstOrNull()
    }

    private fun jsonStream(href: String, properties: String = "\"pse:count\": 12"): OpdsPageStream? =
        json(
            "{\"rel\":\"$relation\",\"href\":\"$href\",\"templated\":true," +
                "\"type\":\"image/jpeg\",\"properties\":{$properties}}",
        )?.pageStream

    @Test
    fun anAtomStreamLinkGivesItsTemplateAndCount() {
        val stream = atomStream("/pse/7/{pageNumber}?w={maxWidth}")
        assertEquals(12, stream?.count)
        assertTrue(stream?.template?.endsWith("/pse/7/{pageNumber}?w={maxWidth}") == true)
    }

    @Test
    fun aStreamLinkIsNotAnAcquisition() {
        val entry = atom("<link rel=\"$relation\" href=\"/p/{pageNumber}\" pse:count=\"3\"/>")
        assertTrue(entry?.acquisitions?.isEmpty() == true)
        assertEquals(3, entry?.pageStream?.count)
    }

    @Test
    fun aTemplateWithoutPageNumberIsIgnored() {
        assertNull(atomStream("/pse/7/first.jpg"))
    }

    @Test
    fun aMissingZeroOrNegativeCountIsIgnored() {
        assertNull(atomStream("/p/{pageNumber}", count = null))
        assertNull(atomStream("/p/{pageNumber}", count = "0"))
        assertNull(atomStream("/p/{pageNumber}", count = "-4"))
        assertNull(atomStream("/p/{pageNumber}", count = "many"))
    }

    @Test
    fun aCountOverTheCapIsIgnored() {
        assertNull(atomStream("/p/{pageNumber}", count = "10001"))
        assertEquals(10_000, atomStream("/p/{pageNumber}", count = "10000")?.count)
    }

    @Test
    fun anAddressThatIsNotWebIsIgnored() {
        assertNull(atomStream("ftp://h/p/{pageNumber}"))
        assertNull(atomStream("file:///p/{pageNumber}"))
    }

    @Test
    fun aJsonStreamLinkGivesItsTemplateAndCount() {
        val stream = jsonStream("/pse/7/{pageNumber}?w={maxWidth}")
        assertEquals(12, stream?.count)
        assertTrue(stream?.template?.endsWith("/pse/7/{pageNumber}?w={maxWidth}") == true)
    }

    @Test
    fun aJsonStreamLinkIsNotAnAcquisition() {
        val entry = json(
            "{\"rel\":\"$relation\",\"href\":\"/p/{pageNumber}\",\"properties\":{\"pse:count\":3}}",
        )
        assertTrue(entry?.acquisitions?.isEmpty() == true)
        assertEquals(3, entry?.pageStream?.count)
    }

    @Test
    fun aJsonCountThatIsNotANumberIsIgnored() {
        assertNull(jsonStream("/p/{pageNumber}", "\"pse:count\": \"12\""))
        assertNull(jsonStream("/p/{pageNumber}", "\"pse:count\": 0"))
        assertNull(jsonStream("/p/{pageNumber}", "\"other\": 1"))
    }

    @Test
    fun aJsonTemplateWithoutPageNumberIsIgnored() {
        assertNull(jsonStream("/pse/7/first.jpg"))
    }

    @Test
    fun aPageAddressTakesOnlyIntegersFromTheTemplate() {
        val stream = OpdsPageStream.of("https://h.test/p/{pageNumber}?w={maxWidth}", 5)!!
        assertEquals("https://h.test/p/2?w=1600", stream.pageUrl(index = 2, maxWidth = 1600))
    }

    @Test
    fun aTemplateWithoutMaxWidthIsUsable() {
        val stream = OpdsPageStream.of("https://h.test/p/{pageNumber}", 5)!!
        assertEquals("https://h.test/p/0", stream.pageUrl(index = 0, maxWidth = 1600))
    }

    @Test
    fun aPageOutsideTheCountHasNoAddress() {
        val stream = OpdsPageStream.of("https://h.test/p/{pageNumber}", 5)!!
        assertNull(stream.pageUrl(index = 5, maxWidth = 1600))
        assertNull(stream.pageUrl(index = -1, maxWidth = 1600))
    }
}
