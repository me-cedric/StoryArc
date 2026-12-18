package app.storyarc.core.kosync

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The document name KOReader makes, `util.partialMD5`.
 *
 * Mirrors iOS's `KosyncDocumentIDTests`, case for case. The digests come from Python's
 * `hashlib` over the same samples, not from this code.
 */
class KosyncDocumentIdTest {

    private fun bytes(count: Int) = ByteArray(count) { (it % 251).toByte() }

    @Test
    fun `an empty file is the MD5 of nothing`() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", KosyncDocumentId.make(ByteArray(0)))
    }

    @Test
    fun `a file shorter than the first offset is also the MD5 of nothing`() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", KosyncDocumentId.make(bytes(255)))
    }

    @Test
    fun `a short tail after the first offset is one partial sample`() {
        assertEquals("4b1fca0faf513a2370f20a65e66153f4", KosyncDocumentId.make(bytes(300)))
    }

    @Test
    fun `samples at 256 and 1024 are joined, and a read past the end stops the walk`() {
        assertEquals("ad7733ee2d360fc7b624903818126de7", KosyncDocumentId.make(bytes(2000)))
    }

    @Test
    fun `a reader is asked only for the offsets KOReader reads, in order`() {
        val asked = mutableListOf<Long>()
        KosyncDocumentId.make { offset, length ->
            asked += offset
            assertEquals(1024, length)
            ByteArray(1024)
        }
        assertEquals(
            listOf(256L, 1024, 4096, 16384, 65536, 262_144, 1_048_576, 4_194_304, 16_777_216, 67_108_864, 268_435_456, 1_073_741_824),
            asked,
        )
    }
}
