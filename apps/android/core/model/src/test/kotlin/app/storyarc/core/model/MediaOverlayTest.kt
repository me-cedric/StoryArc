package app.storyarc.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors iOS's `MediaOverlayTests`, case for case and in the same order. */
class MediaOverlayTest {

    private fun smil(pars: String, root: String = "seq"): ByteArray =
        """<?xml version="1.0" encoding="UTF-8"?>
<smil xmlns="http://www.w3.org/ns/SMIL" version="3.0"><body><$root>$pars</$root></body></smil>""".toByteArray()

    private fun par(text: String, audio: String, begin: String? = null, end: String? = null): String {
        val clip = (begin?.let { " clipBegin=\"$it\"" } ?: "") + (end?.let { " clipEnd=\"$it\"" } ?: "")
        return "<par><text src=\"$text\"/><audio src=\"$audio\"$clip/></par>"
    }

    // Clock values

    @Test
    fun `every clock form gives seconds`() {
        assertEquals(1.5, MediaOverlayParser.clock("0:00:01.500")!!, 0.0)
        assertEquals(3723.0, MediaOverlayParser.clock("1:02:03")!!, 0.0)
        assertEquals(123.5, MediaOverlayParser.clock("02:03.5")!!, 0.0)
        assertEquals(3.5, MediaOverlayParser.clock("3.5s")!!, 0.0)
        assertEquals(1.5, MediaOverlayParser.clock("1500ms")!!, 0.0)
        assertEquals(120.0, MediaOverlayParser.clock("2min")!!, 0.0)
        assertEquals(3600.0, MediaOverlayParser.clock("1h")!!, 0.0)
        assertEquals(3.5, MediaOverlayParser.clock(" \t3.5s\t ")!!, 0.0)
        assertNull(MediaOverlayParser.clock("\u00A03.5s"))
        assertEquals(4.0, MediaOverlayParser.clock("4")!!, 0.0)
        assertEquals(0.5, MediaOverlayParser.clock(" .5 ")!!, 0.0)
    }

    @Test
    fun `a value that is not a clock is refused`() {
        val bad = listOf("", "abc", "-1s", "1:75:00", "0:00:61", "1.s", "1:2:3:4", "NaN", "1e3", "99999999999s", ":30")
        for (value in bad) assertNull(value, MediaOverlayParser.clock(value))
    }

    // References

    @Test
    fun `a reference resolves against the file that holds it`() {
        val relative = MediaOverlayParser.resolve("../ch%201.xhtml#p2", "OEBPS/smil/a.smil")!!
        assertEquals("OEBPS/ch 1.xhtml", relative.path)
        assertEquals("p2", relative.fragment)
        val rooted = MediaOverlayParser.resolve("/OEBPS/a.mp3", "OEBPS/smil/a.smil")!!
        assertEquals("OEBPS/a.mp3", rooted.path)
        assertNull(rooted.fragment)
        assertEquals("y.wav", MediaOverlayParser.resolve("./x/../y.wav", "a.smil")?.path)
    }

    @Test
    fun `a reference that leaves the container or names a scheme is refused`() {
        val bad = listOf(
            "http://x/a.mp3", "file:///a", "data:audio/wav;base64,AA", "../../../a.wav", "", "#frag",
            "\\a", "//host/a", "a%3Ab",
        )
        for (value in bad) assertNull(value, MediaOverlayParser.resolve(value, "OEBPS/smil/a.smil"))
    }

    // The file

    @Test
    fun `a file gives its passages in document order`() {
        val data = smil(
            par("../ch1.xhtml#s1", "../a.wav", "0:00:00", "0:00:00.4") +
                "<seq>" + par("../ch1.xhtml#s2", "../a.wav", "0.4s", "1s") + "</seq>" +
                par("../ch2.xhtml", "../b.wav"),
        )
        assertEquals(
            listOf(
                OverlayPassage("OEBPS/ch1.xhtml", "s1", "OEBPS/a.wav", 0.0, 0.4),
                OverlayPassage("OEBPS/ch1.xhtml", "s2", "OEBPS/a.wav", 0.4, 1.0),
                OverlayPassage("OEBPS/ch2.xhtml", null, "OEBPS/b.wav", 0.0, null),
            ),
            MediaOverlayParser.parse(data, "OEBPS/smil/a.smil"),
        )
    }

    @Test
    fun `a prefixed SMIL namespace reads the same`() {
        val data = """<s:smil xmlns:s="http://www.w3.org/ns/SMIL"><s:body><s:par><s:text src="c.xhtml#a"/><s:audio src="a.wav"/></s:par></s:body></s:smil>""".toByteArray()
        assertEquals(1, MediaOverlayParser.parse(data, "x.smil").size)
    }

    @Test
    fun `a document type or an entity refuses the whole file`() {
        val body = "<smil><body>" + par("c.xhtml#a", "a.wav") + "</body></smil>"
        assertTrue(MediaOverlayParser.parse(("<!DOCTYPE smil [<!ENTITY x \"y\">]>$body").toByteArray(), "x.smil").isEmpty())
        assertTrue(MediaOverlayParser.parse("<!doctype smil>$body".toByteArray(), "x.smil").isEmpty())
        assertTrue(MediaOverlayParser.parse("<!ENTITY x 'y'>$body".toByteArray(), "x.smil").isEmpty())
    }

    @Test
    fun `a file with a NUL byte or in UTF-16 is refused`() {
        val utf16 = "<smil><body>${par("c.xhtml#a", "a.wav")}</body></smil>".toByteArray(Charsets.UTF_16)
        assertTrue(MediaOverlayParser.parse(utf16, "x.smil").isEmpty())
    }

    @Test
    fun `a file over the size cap is refused`() {
        val padded = smil(par("c.xhtml#a", "a.wav")) + ByteArray(MediaOverlayParser.MAX_BYTES) { 0x20 }
        assertTrue(MediaOverlayParser.parse(padded, "x.smil").isEmpty())
    }

    @Test
    fun `a bad passage is dropped and its neighbours stay`() {
        val data = smil(
            par("c.xhtml#a", "http://example.invalid/a.mp3") +
                par("c.xhtml#b", "../../../out.wav") +
                par("c.xhtml#c", "a.wav", "zzz") +
                par("c.xhtml#d", "a.wav", "2s", "1s") +
                par("c.xhtml#e", "a.wav", "1s", "1s") +
                "<par><text src=\"c.xhtml#f\"/></par>" +
                "<par><audio src=\"a.wav\"/></par>" +
                par("c.xhtml#ok", "a.wav", "0s", "1s"),
        )
        assertEquals(listOf<String?>("ok"), MediaOverlayParser.parse(data, "x.smil").map { it.fragment })
    }

    @Test
    fun `nesting past the depth cap refuses the file`() {
        val depth = MediaOverlayParser.MAX_DEPTH + 1
        val nested = "<seq>".repeat(depth) + par("c.xhtml#a", "a.wav") + "</seq>".repeat(depth)
        assertTrue(MediaOverlayParser.parse(smil(nested), "x.smil").isEmpty())
    }

    @Test
    fun `a file stops at the passage cap and keeps what it read`() {
        val one = "<par><text src=\"a#i\"/><audio src=\"b\"/></par>"
        val data = smil(one.repeat(MediaOverlayParser.MAX_PASSAGES + 5))
        assertTrue(data.size < MediaOverlayParser.MAX_BYTES)
        assertEquals(MediaOverlayParser.MAX_PASSAGES, MediaOverlayParser.parse(data, "x.smil").size)
    }

    @Test
    fun `a file that is not XML gives nothing`() {
        assertTrue(MediaOverlayParser.parse("<smil><body><par>".toByteArray(), "x.smil").isEmpty())
    }

    // The track

    private fun passage(resource: String, fragment: String?) =
        OverlayPassage(resource, fragment, "a.wav", 0.0, 1.0)

    @Test
    fun `the track follows the reading order and drops what has no page`() {
        val track = MediaOverlayTrack(
            listOf(passage("ch2", "x"), passage("ch1", "a"), passage("ghost", "g"), passage("ch1", "b")),
            listOf("ch1", "ch2"),
        )
        assertEquals(listOf<String?>("a", "b", "x"), track.passages.map { it.fragment })
        assertFalse(track.isEmpty)
        assertTrue(MediaOverlayTrack(listOf(passage("ghost", null)), listOf("ch1")).isEmpty)
    }

    @Test
    fun `the track stops at the passage cap`() {
        val many = (0 until MediaOverlayParser.MAX_PASSAGES + 3).map { passage("ch1", "p$it") }
        assertEquals(MediaOverlayParser.MAX_PASSAGES, MediaOverlayTrack(many, listOf("ch1")).passages.size)
    }

    @Test
    fun `start finds the exact passage, then the resource, then the book`() {
        val track = MediaOverlayTrack(
            listOf(passage("ch1", "a"), passage("ch1", "b"), passage("ch2", "c")),
            listOf("ch1", "ch2"),
        )
        assertEquals(1, track.start("ch1", "b"))
        assertEquals(2, track.start("ch2", "nope"))
        assertEquals(2, track.start("ch2", null))
        assertEquals(0, track.start("elsewhere", null))
        assertEquals(0, track.start(null, null))
    }

    @Test
    fun `next and previous stop at the ends`() {
        val track = MediaOverlayTrack(listOf(passage("ch1", "a"), passage("ch1", "b")), listOf("ch1"))
        assertEquals(1, track.next(0))
        assertNull(track.next(1))
        assertEquals(0, track.previous(1))
        assertNull(track.previous(0))
        assertEquals(0, track.first("ch1"))
        assertNull(track.first("ch9"))
    }

    @Test
    fun `a SMIL entry is recognised by its name`() {
        assertTrue(MediaOverlayTrack.isSmil("OEBPS/smil/ch1.smil"))
        assertTrue(MediaOverlayTrack.isSmil("A.SMIL"))
        assertFalse(MediaOverlayTrack.isSmil("OEBPS/ch1.xhtml"))
        assertNotNull(MediaOverlayTrack(emptyList(), emptyList()))
    }
}
