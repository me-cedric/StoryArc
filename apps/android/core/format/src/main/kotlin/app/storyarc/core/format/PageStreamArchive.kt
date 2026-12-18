package app.storyarc.core.format

import java.io.IOException

/**
 * A comic read one page at a time, with no archive behind it: OPDS-PSE.
 *
 * The seam is the one every other container uses, so the reader, the page decoder and its pixel
 * limits are the ones an archive gets. What differs is only where a page's bytes come from: one
 * request for each page, made by [fetch].
 *
 * A page response is untrusted input. It is refused above [MAX_PAGE_BYTES] whatever the
 * transport let through, and a refusal costs that page only. iOS's `PageStreamArchive` is the
 * same type.
 *
 * @param fetch the bytes of one page, counted from zero.
 */
class PageStreamArchive(
    pageCount: Int,
    private val fetch: suspend (Int) -> ByteArray,
) : ComicArchiveReading {

    override val pages: List<PageEntry> = (0 until maxOf(pageCount, 0)).map { PageEntry("%04d".format(it)) }

    override val skippedPageCount: Int = 0

    override suspend fun data(page: PageEntry): ByteArray {
        val index = page.path.toIntOrNull()?.takeIf { it in pages.indices }
            ?: throw ComicArchiveException.Unreadable()
        val data = fetch(index)
        if (data.size > MAX_PAGE_BYTES) throw PageStreamException.TooLarge()
        return data
    }

    companion object {
        /** More than a page of a comic is, and well under what a phone can hold twice. */
        const val MAX_PAGE_BYTES = 32 * 1024 * 1024
    }
}

sealed class PageStreamException(message: String) : IOException(message) {
    /** The page answered with more bytes than [PageStreamArchive.MAX_PAGE_BYTES]. */
    class TooLarge : PageStreamException("page is over the size limit")

    /** The server answered with something other than a page. */
    class Refused(val status: Int) : PageStreamException("page request refused: $status")
}
