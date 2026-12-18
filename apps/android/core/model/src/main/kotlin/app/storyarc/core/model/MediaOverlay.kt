package app.storyarc.core.model

import java.io.ByteArrayInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * One narrated passage of an EPUB 3 media overlay: the text it says and the clip that says it.
 *
 * `ebook-reader`, *Narration from media overlays*. A passage is one SMIL `<par>`. Both paths are
 * container paths that have already been resolved and checked to lie inside the publication, so
 * nothing downstream can be pointed at the network or at another file.
 *
 * iOS's `OverlayPassage` is the same type.
 */
data class OverlayPassage(
    /** The text resource, as a container path. */
    val resource: String,
    /** The element id inside it, or null for the whole resource. */
    val fragment: String?,
    /** The audio resource, as a container path. */
    val audio: String,
    /** Seconds into the audio where the clip starts. */
    val begin: Double,
    /** Seconds into the audio where it ends, or null to play to the end of the file. */
    val end: Double?,
)

/** A reference resolved against the file that holds it. */
data class OverlayReference(val path: String, val fragment: String?)

/**
 * Reads a SMIL media overlay, which is untrusted input.
 *
 * The toolkits differ — Readium Swift parses SMIL, Readium Kotlin does not expose it — so both
 * apps read it the same way from the same rules, and the tests match case for case. See the
 * design of `epub-media-overlays`. iOS's `MediaOverlayParser` mirrors this.
 *
 * A file that is too large, that declares a document type or an entity, that is not UTF-8, or
 * that does not parse is refused whole: the answer is no passages and the book carries on
 * without narration. A passage whose clock or reference is bad is dropped alone.
 */
object MediaOverlayParser {
    /** One SMIL file. A real overlay is a few kilobytes for each chapter. */
    const val MAX_BYTES = 1 shl 20

    /** Passages for one file, and for the whole book in [MediaOverlayTrack]. */
    const val MAX_PASSAGES = 20_000

    /** Element nesting. A crafted file cannot grow the parser's stack past this. */
    const val MAX_DEPTH = 64

    /** The passages of one SMIL file, in document order. [path] is where the file sits. */
    fun parse(data: ByteArray, path: String): List<OverlayPassage> {
        if (data.size > MAX_BYTES || data.any { it == 0.toByte() } || declaresDocumentType(data)) {
            return emptyList()
        }
        val reader = Reader(path)
        try {
            val factory = SAXParserFactory.newInstance()
            factory.isNamespaceAware = false
            // Belt and braces behind the refusal above; not every parser knows the feature.
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            factory.newSAXParser().parse(InputSource(ByteArrayInputStream(data)), reader)
        } catch (_: Exception) {
            // A cap stops the walk by throwing, and what was read is kept.
            return if (reader.capped && !reader.refused) reader.passages else emptyList()
        }
        return if (reader.refused) emptyList() else reader.passages
    }

    /**
     * A SMIL clock value in seconds, or null when it is not one.
     *
     * Full (`1:02:03.5`), partial (`02:03.5`) and timecount (`3.5s`, `1500ms`, `2min`, `1h`, or
     * a bare number of seconds). Negative, non-finite and absurdly long values are refused.
     */
    fun clock(value: String): Double? {
        val text = value.trim(' ', '\t')
        if (text.isEmpty()) return null
        val seconds: Double? = when {
            ':' in text -> {
                val parts = text.split(':')
                if (parts.size != 2 && parts.size != 3) return null
                val head = parts.dropLast(1)
                if (head.any { it.isEmpty() || !it.all(::isAsciiDigit) }) return null
                val sec = number(parts.last())?.takeIf { it < 60 } ?: return null
                val units = head.map { it.toDouble() }
                val minutes = units.last()
                val hours = if (parts.size == 3) units[0] else 0.0
                if (minutes >= 60) return null
                hours * 3600 + minutes * 60 + sec
            }
            text.endsWith("ms") -> number(text.dropLast(2))?.div(1000)
            text.endsWith("min") -> number(text.dropLast(3))?.times(60)
            text.endsWith("h") -> number(text.dropLast(1))?.times(3600)
            text.endsWith("s") -> number(text.dropLast(1))
            else -> number(text)
        }
        return seconds?.takeIf { it.isFinite() && it >= 0 && it <= 10_000_000 }
    }

    /**
     * A reference resolved against the file that holds it.
     *
     * The path is percent-decoded and normalised, and must stay inside the container. A scheme, a
     * backslash, a colon, an empty path or a `..` that climbs out of the root gives null.
     */
    fun resolve(reference: String, from: String): OverlayReference? {
        val hash = reference.indexOf('#')
        val rawPath = if (hash >= 0) reference.substring(0, hash) else reference
        val rawFragment = if (hash >= 0) reference.substring(hash + 1) else null
        if (rawPath.isEmpty()) return null
        val decoded = percentDecode(rawPath) ?: return null
        if (':' in decoded || '\\' in decoded || decoded.startsWith("//")) return null
        val stack = ArrayDeque<String>()
        if (!decoded.startsWith("/")) {
            stack.addAll(from.split('/').filter { it.isNotEmpty() }.dropLast(1))
        }
        for (part in decoded.split('/').filter { it.isNotEmpty() }) {
            when (part) {
                "." -> Unit
                ".." -> if (stack.isEmpty()) return null else stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        if (stack.isEmpty()) return null
        val fragment = rawFragment?.let { percentDecode(it) }?.takeIf { it.isNotEmpty() }
        return OverlayReference(stack.joinToString("/"), fragment)
    }

    /** A non-negative decimal with an optional fraction, and nothing else. */
    private fun number(text: String): Double? {
        val trimmed = text.trim(' ', '\t')
        val sides = trimmed.split('.')
        if (sides.size !in 1..2 || sides.any { side -> !side.all(::isAsciiDigit) }) return null
        if (sides[0].isEmpty() && sides.size != 2) return null
        if (sides.size == 2 && sides[1].isEmpty()) return null
        return (if (trimmed.startsWith(".")) "0$trimmed" else trimmed).toDoubleOrNull()
    }

    private fun isAsciiDigit(c: Char) = c in '0'..'9'

    /** Percent-decoding as UTF-8. `+` stays a plus. Null for a malformed escape. */
    private fun percentDecode(text: String): String? {
        if ('%' !in text) return text
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%') {
                val hex = text.substring(i + 1, minOf(i + 3, text.length))
                if (hex.length != 2 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                bytes.write(hex.toInt(16))
                i += 3
            } else {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8))
                i += 1
            }
        }
        val decoder = Charsets.UTF_8.newDecoder()
        return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString() }.getOrNull()
    }

    /**
     * Whether the text holds a `<!DOCTYPE` or `<!ENTITY` in any case. Refused before the XML
     * parser sees it, which is what closes entity expansion and external subsets.
     */
    private fun declaresDocumentType(data: ByteArray): Boolean {
        val lower = String(data, Charsets.ISO_8859_1).lowercase()
        return "<!doctype" in lower || "<!entity" in lower
    }

    private class Reader(private val base: String) : DefaultHandler() {
        val passages = mutableListOf<OverlayPassage>()
        var refused = false
        var capped = false
        private var depth = 0
        private var inPar = false
        private var text: OverlayReference? = null
        private var audio: Clip? = null

        private class Clip(val path: String, val begin: Double, val end: Double?)

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
            depth += 1
            if (depth > MAX_DEPTH) {
                refused = true
                throw IllegalStateException("too deep")
            }
            when (local(qName)) {
                "par" -> {
                    inPar = true
                    text = null
                    audio = null
                }
                "text" -> if (inPar && text == null) {
                    text = attribute(attributes, "src")?.let { resolve(it, base) }
                }
                "audio" -> if (inPar && audio == null) audio = clip(attributes)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            depth -= 1
            if (local(qName) != "par" || !inPar) return
            inPar = false
            val t = text
            val a = audio
            if (t != null && a != null) {
                passages += OverlayPassage(t.path, t.fragment, a.path, a.begin, a.end)
                if (passages.size >= MAX_PASSAGES) {
                    capped = true
                    throw IllegalStateException("enough")
                }
            }
        }

        private fun clip(attributes: Attributes): Clip? {
            val file = attribute(attributes, "src")?.let { resolve(it, base) } ?: return null
            var begin = 0.0
            attribute(attributes, "clipBegin")?.let { begin = clock(it) ?: return null }
            var end: Double? = null
            attribute(attributes, "clipEnd")?.let {
                val parsed = clock(it) ?: return null
                if (parsed <= begin) return null
                end = parsed
            }
            return Clip(file.path, begin, end)
        }

        private fun attribute(attributes: Attributes, name: String): String? {
            for (i in 0 until attributes.length) {
                if (local(attributes.getQName(i)) == name) return attributes.getValue(i)
            }
            return null
        }

        private fun local(name: String) = name.substringAfterLast(':')
    }
}

/**
 * The passages of a whole book, in reading order, and how to move through them.
 *
 * iOS's `MediaOverlayTrack` is the same type.
 *
 * [passages] are every file's passages, in any order. A passage for a resource outside
 * [readingOrder] has no page to show, so it is dropped. The sort is stable: a file's own order
 * holds.
 */
class MediaOverlayTrack(passages: List<OverlayPassage>, readingOrder: List<String>) {
    val passages: List<OverlayPassage>

    init {
        val index = HashMap<String, Int>()
        readingOrder.forEachIndexed { i, path -> index.putIfAbsent(path, i) }
        this.passages = passages
            .mapNotNull { p -> index[p.resource]?.let { it to p } }
            .sortedBy { it.first }
            .take(MediaOverlayParser.MAX_PASSAGES)
            .map { it.second }
    }

    val isEmpty: Boolean get() = passages.isEmpty()

    /**
     * The passage to start from for a reader at [resource] and, when known, [fragment].
     *
     * The exact passage if it exists, else the first one of that resource, else the first of the
     * book — a reader on a page with no narration still hears the book from its start.
     */
    fun start(resource: String?, fragment: String?): Int {
        if (resource == null) return 0
        if (fragment != null) {
            val exact = passages.indexOfFirst { it.resource == resource && it.fragment == fragment }
            if (exact >= 0) return exact
        }
        return passages.indexOfFirst { it.resource == resource }.coerceAtLeast(0)
    }

    /** The passage after [index], or null at the end of the book. */
    fun next(after: Int): Int? = if (after + 1 < passages.size) after + 1 else null

    /** The passage before [index], or null at the start. */
    fun previous(before: Int): Int? = if (before > 0) before - 1 else null

    /** The first passage of a reading-order resource, which is where a chapter row jumps to. */
    fun first(resource: String): Int? = passages.indexOfFirst { it.resource == resource }.takeIf { it >= 0 }

    companion object {
        /** Whether a container entry is a SMIL file. */
        fun isSmil(entry: String): Boolean = entry.lowercase().endsWith(".smil")
    }
}
