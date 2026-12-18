package app.storyarc.core.kosync

import java.security.MessageDigest

/**
 * The name KOReader gives a book on a sync server: `util.partialMD5`.
 *
 * MD5 over up to twelve samples of 1024 bytes, at offsets 256, 1024, 4096 and so on by
 * factors of four. The walk stops at the first sample the file cannot give. A file under 256
 * bytes therefore names as the MD5 of nothing, which is what KOReader does too.
 * iOS's `KosyncDocumentID` is the same walk.
 */
object KosyncDocumentId {

    /** `1024 << (2 * i)` for `i` in -1..10. */
    private val offsets = listOf(256L) + (0..10).map { 1024L shl (2 * it) }

    /**
     * [read] answers the bytes at an offset, or null or empty past the end of the file. It
     * takes a ranged read so an SMB or HTTP file is named without a full transfer.
     */
    fun make(read: (offset: Long, length: Int) -> ByteArray?): String {
        val digest = MessageDigest.getInstance("MD5")
        for (offset in offsets) {
            val sample = read(offset, 1024)
            if (sample == null || sample.isEmpty()) break
            digest.update(sample)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun make(data: ByteArray): String = make { offset, length ->
        if (offset >= data.size) null else data.copyOfRange(offset.toInt(), minOf(data.size.toLong(), offset + length).toInt())
    }
}
