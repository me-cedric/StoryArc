package app.storyarc.feature.library

import app.storyarc.core.catalogue.OpdsPageStream
import app.storyarc.core.format.ComicArchiveException
import app.storyarc.core.format.PageStreamArchive
import app.storyarc.core.format.PublicationAccess
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The address a streamed comic is opened and re-opened by.
 *
 * The reader keeps a publication's path and opens it again from that string, so the stream has
 * to be an address. `storyarc-pse://stream?count=N&template=...` holds everything a page needs
 * and nothing else, and it is also the identity local progress is kept under. iOS's
 * `PageStreamAddress` is the same.
 */
object PageStreamAddress {
    const val SCHEME = "storyarc-pse"

    /** The width asked of the server for each page, until the reader supplies one. */
    internal const val MAX_WIDTH = 1600

    private const val PREFIX = "$SCHEME://stream?"

    fun make(stream: OpdsPageStream): String =
        "${PREFIX}count=${stream.count}&template=${URLEncoder.encode(stream.template, "UTF-8")}"

    fun stream(address: String): OpdsPageStream? {
        if (!address.startsWith(PREFIX)) return null
        val items = address.removePrefix(PREFIX).split("&").mapNotNull {
            val (name, value) = it.split("=", limit = 2).takeIf { pair -> pair.size == 2 } ?: return@mapNotNull null
            name to runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
        }.toMap()
        return OpdsPageStream.of(items["template"] ?: return null, items["count"]?.toIntOrNull())
    }

    /** Teaches [PublicationAccess] this scheme. Called once by the app, with the catalogue's transport. */
    fun register(transport: SourceRangeTransport) {
        PublicationAccess.registerArchive(SCHEME) { address ->
            val stream = stream(address) ?: throw ComicArchiveException.UnrecognisedContainer()
            PageStreamArchive(stream.count) { index ->
                val url = stream.pageUrl(index, MAX_WIDTH) ?: throw ComicArchiveException.Unreadable()
                transport.page(url)
            }
        }
    }
}
