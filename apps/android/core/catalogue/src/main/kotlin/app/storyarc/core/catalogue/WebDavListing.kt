package app.storyarc.core.catalogue

import java.io.ByteArrayInputStream
import java.net.URI
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/** One file or folder of a WebDAV listing. [path] is the server path, decoded, with no trailing slash. */
data class WebDavEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val length: Long,
)

/**
 * The `207 Multi-Status` answer to a `PROPFIND`, as entries.
 *
 * The answer is untrusted input. It is refused when it declares a DOCTYPE, which is how
 * entities, external or internal, get in; when it nests deeper than [MAX_DEPTH]; and when it
 * holds more than [MAX_ENTRIES] entries. An `href` that names another host, or a path that is
 * not a direct child of the folder asked for, is dropped rather than followed. iOS's
 * `WebDavListing` is the same parse with the same limits.
 */
internal object WebDavListing {
    const val MAX_ENTRIES = 5_000
    const val MAX_DEPTH = 32

    fun parse(body: ByteArray, folder: String, origin: OpdsOrigin): List<WebDavEntry> {
        val parser = try {
            XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        } catch (error: XmlPullParserException) {
            throw WebDavError.Hostile
        }
        try {
            parser.setInput(ByteArrayInputStream(body), null)
            parser.refusingDocType()
            return read(parser, folder.trimEnd('/'), origin)
        } catch (error: XmlPullParserException) {
            throw WebDavError.Hostile
        }
    }

    private fun read(parser: XmlPullParser, folder: String, origin: OpdsOrigin): List<WebDavEntry> {
        val found = mutableListOf<WebDavEntry>()
        var depth = 0
        var href: String? = null
        var collection = false
        var length = 0L
        var status = ""
        var propCollection = false
        var propLength = 0L
        val text = StringBuilder()
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (++depth > MAX_DEPTH) throw WebDavError.Hostile
                    text.setLength(0)
                    when (parser.name) {
                        "response" -> { href = null; collection = false; length = 0L }
                        "propstat" -> { status = ""; propCollection = false; propLength = 0L }
                        "collection" -> propCollection = true
                    }
                }
                XmlPullParser.TEXT -> {
                    // A name or a length is short. A long run of text is not one.
                    if (text.length < MAX_TEXT) text.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    depth--
                    when (parser.name) {
                        "href" -> if (href == null) href = text.toString().trim()
                        "getcontentlength" -> propLength = text.toString().trim().toLongOrNull()?.coerceAtLeast(0) ?: 0L
                        "status" -> status = text.toString()
                        "propstat" -> if (" 200" in status) {
                            collection = collection || propCollection
                            length = maxOf(length, propLength)
                        }
                        "response" -> {
                            entry(href, collection, length, folder, origin)?.let(found::add)
                            if (found.size > MAX_ENTRIES) throw WebDavError.Hostile
                        }
                    }
                    text.setLength(0)
                }
            }
            event = parser.next()
        }
        return found
    }

    /** The entry for one response, or null for the folder itself and anything not inside it. */
    private fun entry(href: String?, collection: Boolean, length: Long, folder: String, origin: OpdsOrigin): WebDavEntry? {
        val raw = href ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.host != null && OpdsOrigin.of(raw) != origin) return null
        val path = uri.path?.trimEnd('/') ?: return null
        if (path.split('/').any { it == ".." || it == "." }) return null
        val prefix = "$folder/"
        if (!path.startsWith(prefix)) return null
        val name = path.removePrefix(prefix)
        if (name.isEmpty() || '/' in name) return null
        return WebDavEntry(name, path, collection, if (collection) 0L else length)
    }

    private const val MAX_TEXT = 4_096
}
