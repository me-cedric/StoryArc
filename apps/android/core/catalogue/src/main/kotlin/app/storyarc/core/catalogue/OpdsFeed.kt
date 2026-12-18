package app.storyarc.core.catalogue

import java.util.Date

/**
 * One page of an OPDS catalogue, in the shape the app browses.
 *
 * `opds-catalog` requires the app to "support OPDS 1.2 (Atom) and OPDS 2.0 (JSON),
 * detecting the version from the response". Two wire formats, one model: the browsing code
 * should not know which one it came from, or a facet would have to be implemented twice
 * and would drift.
 *
 * iOS's `OpdsFeed` is the same five fields.
 */
data class OpdsFeed(
    /** Shown as confirmation when a catalogue is added, per the spec's first scenario. */
    val title: String,
    /** Sections a reader can enter. Empty for a pure acquisition feed. */
    val navigation: List<OpdsSection> = emptyList(),
    /** Publications on this page. Empty for a pure navigation feed. */
    val publications: List<OpdsEntry> = emptyList(),
    /**
     * The named runs an OPDS 2.0 feed divides itself into. Empty for OPDS 1.2, which has no
     * such thing, and for a 2.0 feed that declares none.
     */
    val groups: List<OpdsGroup> = emptyList(),
    /** Filters the server offers, surfaced through `library-browsing`'s controls. */
    val facets: List<OpdsFacet> = emptyList(),
    /**
     * The next page, followed as the reader scrolls. `opds-catalog` forbids a visible
     * "load more", so this is read by the scroll rather than by a button.
     */
    val next: String? = null,
    /**
     * Where a search goes when the catalogue advertises one.
     *
     * A template, not a URL: OpenSearch gives `...?q={searchTerms}` and OPDS 2.0 gives an
     * href with the same braces. Substitution happens at the moment of searching, so the
     * unresolved form is what is stored.
     */
    val searchTemplate: String? = null,
    /**
     * Where a template lives, when the feed pointed at an OpenSearch description document
     * instead of carrying the template itself. One more request, and only when a reader
     * actually searches.
     */
    val searchDescription: String? = null,
) {
    /**
     * Whether this page holds publications rather than sections.
     *
     * A feed can hold both, and several real servers do -- Calibre-Web puts "Recently
     * added" beside its sections. So this asks what to *show first*, not what the feed is.
     */
    val isAcquisition: Boolean
        get() = publications.isNotEmpty() || groups.any { it.publications.isNotEmpty() }

    /**
     * Whether there is nothing on this page at all.
     *
     * Asked by the browser before it says a section is empty, and it has to count the
     * groups: a 2.0 feed that puts everything in groups has no top-level anything, and
     * calling that empty told readers their catalogue was.
     */
    val isEmpty: Boolean
        get() = navigation.isEmpty() && publications.isEmpty() && groups.isEmpty()
}

/**
 * A named run of a catalogue, as an OPDS 2.0 feed declares it.
 *
 * `opds-catalog` browses what the feed says, and a 2.0 feed says "New this week" and
 * "Continue reading" are two things rather than one. They used to be poured into a single
 * list, which lost both names -- the reader saw one undivided run of covers, and a server
 * that had carefully arranged its front page might as well not have bothered.
 *
 * A group holds the same three things a feed does, because in the standard it is a feed: the
 * shape recurses, and the browser renders the group with the same composables it renders the
 * page with. iOS's `OpdsGroup` is the same four fields.
 */
data class OpdsGroup(
    /**
     * What the group is called. A group without one is not a group anybody can label, so the
     * parser folds its contents into the feed instead of showing an unnamed section.
     */
    val title: String,
    /** Sections inside the group. */
    val navigation: List<OpdsSection> = emptyList(),
    /** Publications inside the group. */
    val publications: List<OpdsEntry> = emptyList(),
    /**
     * The whole of this group, as its own page.
     *
     * A group is a *sample* -- a server sends the first handful of "Recently added" and a
     * `self` link to the rest. Null where the feed offers no such link, and then the group is
     * all there is and there is nothing to open.
     */
    val more: String? = null,
)

/** A section of a catalogue, which is a link to another feed. */
data class OpdsSection(
    val title: String,
    val href: String,
    /**
     * How many publications the section holds, when the feed says.
     *
     * `opds-catalog`: each section is shown "with its title and, where the feed provides
     * one, its item count". Null because most servers do not provide one, and a fabricated
     * zero would read as an empty section.
     */
    val count: Int? = null,
)

/** A filter the server offers. */
data class OpdsFacet(
    /**
     * The group this facet belongs to -- "Language", "Sort by". Facets in one group are
     * alternatives to each other, which is what makes them a filter rather than a list.
     */
    val group: String,
    val title: String,
    val href: String,
    val count: Int? = null,
    /** Whether the server says this facet is the one currently applied. */
    val isActive: Boolean = false,
)

/**
 * One publication in a catalogue, before it is downloaded.
 *
 * Deliberately not a `Publication`: that type describes a file this device can open, and
 * this describes something on a server that may not be readable at all. Conflating them is
 * how a library ends up listing a title it cannot open.
 */
data class OpdsEntry(
    val id: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val summary: String? = null,
    val series: String? = null,
    val seriesIndex: Double? = null,
    val updated: Date? = null,
    val cover: String? = null,
    val thumbnail: String? = null,
    /** Every way this entry can be obtained, in the order the feed listed them. */
    val acquisitions: List<OpdsAcquisition> = emptyList(),
    /** The page stream the entry offers, when it offers one. OPDS-PSE. */
    val pageStream: OpdsPageStream? = null,
)

/**
 * A comic offered one page at a time: OPDS-PSE.
 *
 * `opds-catalog`, *Page streaming*. The template stays a string, and the only things that ever
 * enter the address are two integers. iOS's `OpdsPageStream` is the same type.
 */
class OpdsPageStream private constructor(val template: String, val count: Int) {

    /** The address of one page, counted from zero. Null outside the count. */
    fun pageUrl(index: Int, maxWidth: Int): String? =
        if (index in 0 until count) {
            template.replace("{pageNumber}", index.toString()).replace("{maxWidth}", maxWidth.toString())
        } else {
            null
        }

    override fun equals(other: Any?): Boolean =
        other is OpdsPageStream && other.template == template && other.count == count

    override fun hashCode(): Int = 31 * template.hashCode() + count

    companion object {
        /** The link relation both dialects use. */
        const val RELATION = "http://vaemendis.net/opds-pse/stream"

        /**
         * More pages than any comic has. A count is a hint from a stranger; this keeps one that
         * is absurd from becoming a page list.
         */
        const val MAX_COUNT = 10_000

        /**
         * Null when the link cannot be used: no `{pageNumber}`, a count outside 1..[MAX_COUNT],
         * or an address that is not `http` or `https`.
         */
        fun of(template: String, count: Int?): OpdsPageStream? {
            if (count == null || count !in 1..MAX_COUNT || !template.contains("{pageNumber}")) return null
            if (!OpdsOrigin.isFetchable(template.replace("{", "%7B").replace("}", "%7D"))) return null
            return OpdsPageStream(template, count)
        }
    }
}

/** One way to obtain a publication. iOS's `OpdsAcquisition` is the same four fields. */
data class OpdsAcquisition(
    val href: String,
    /**
     * The media type the feed declared, verbatim. Kept as written rather than mapped to a
     * `PublicationFormat` here: the spec requires an unreadable entry to name "the formats
     * offered", and a type that mapped to nothing would have no name to give.
     */
    val mediaType: String,
    val kind: Kind,
    /**
     * How many bytes the feed says this is, when it says.
     *
     * `offline-downloads` requires a queued download to show "its size", and a collection to
     * state "the item count and total size" *before* anything is fetched -- which is only
     * possible from a number the catalogue sent. OPDS 1.2 spells it as the Atom link's
     * `length` attribute and OPDS 2.0 as the Readium Link Object's `size`; both mean the same
     * octets, so they arrive here as one field.
     *
     * **Advisory, and never used to allocate.** RFC 4287 calls `length` a hint, and a
     * catalogue is untrusted input like any other file: the authority on how many bytes a
     * publication has is the transfer itself. ADR-0008's rule -- no length field out of a
     * file decides a buffer -- applies to a feed exactly as it applies to a ZIP header. This
     * number is for telling a reader what they are about to spend, and for nothing else.
     *
     * Built through [of] rather than by hand, so a zero never reaches a reader as a 0 KB
     * download.
     */
    val length: Long? = null,
) {
    companion object {
        /**
         * An acquisition, with a stated size a server may have made up.
         *
         * A zero or a negative is a server filling in a field it does not know the answer to.
         * Kept as "no size stated" rather than shown as an empty download. iOS does the same
         * in `OpdsAcquisition.init`.
         */
        fun of(href: String, mediaType: String, kind: Kind, length: Long?): OpdsAcquisition =
            OpdsAcquisition(href, mediaType, kind, length?.takeIf { it > 0 })
    }

    /**
     * What obtaining it involves.
     *
     * `opds-catalog` requires an unsupported acquisition to be *stated* rather than to fail
     * silently, so every relation the standard defines is named here -- including the ones
     * the app will refuse.
     */
    enum class Kind {
        /** A direct download, free to take. */
        OPEN,

        /** A direct download the reader has already paid for or is entitled to. */
        DIRECT,

        /** A loan. Requires a flow StoryArc does not implement. */
        BORROW,

        /** A purchase. Requires a payment flow StoryArc does not implement. */
        BUY,

        /** A subscription. */
        SUBSCRIBE,

        /** An excerpt. */
        SAMPLE,

        /** Something reached through another acquisition step, such as OPDS-LCP. */
        INDIRECT,
        ;

        /** Whether the app can act on it. Only a direct link is something to fetch. */
        val isFetchable: Boolean get() = this == OPEN || this == DIRECT || this == SAMPLE

        companion object {
            /** The Atom relation this corresponds to, for parsing and for tests. */
            fun named(relation: String): Kind? = when (relation) {
                "http://opds-spec.org/acquisition" -> DIRECT
                "http://opds-spec.org/acquisition/open-access" -> OPEN
                "http://opds-spec.org/acquisition/borrow" -> BORROW
                "http://opds-spec.org/acquisition/buy" -> BUY
                "http://opds-spec.org/acquisition/subscribe" -> SUBSCRIBE
                "http://opds-spec.org/acquisition/sample" -> SAMPLE
                else -> null
            }
        }
    }
}

/**
 * Why a URL did not yield a catalogue.
 *
 * `opds-catalog`: when a URL "returns something that is not an OPDS feed", the app "says
 * what it received -- an HTML page, a redirect, a 404 -- instead of reporting a generic
 * failure". Each of those is a case here so the message can be written once and be true.
 */
sealed class OpdsError(message: String) : Exception(message) {
    /** The response had no body. */
    data object Empty : OpdsError("empty response")

    /** The body parsed, but is not a catalogue. */
    data class NotAFeed(val received: Received) : OpdsError("not a feed: $received")

    /** The body is the right dialect and is malformed. */
    data class Malformed(val reason: String) : OpdsError("malformed: $reason")

    /** The server answered, unhappily. */
    data class Http(val status: Int) : OpdsError("http $status")

    /** The server asked who is calling. */
    data class Unauthorized(val scheme: AuthenticationScheme?) : OpdsError("unauthorized")

    /**
     * The address is one this app will not follow.
     *
     * Not an HTTP outcome -- nothing was sent. A feed named something that is not a web
     * address, or named cleartext from a source the reader reaches over `https`.
     */
    data object RefusedAddress : OpdsError("refused address")

    /**
     * A redirect this app could not use: a loop, or a 3xx with no `Location` to follow.
     *
     * 11.8: both used to surface as [RefusedAddress], which told the reader the app had
     * *declined* a redirect it understood -- the sentence for a downgrade or a non-web
     * target, said over a server fault neither of those is.
     */
    data object Redirect : OpdsError("redirect")

    /** What arrived instead of a feed. */
    sealed class Received {
        data object Html : Received()
        data class Unrecognised(val contentType: String?) : Received()
    }

    /**
     * Whether trying the same request again could plausibly succeed.
     *
     * A 503 or a 500 is a server having a moment; a 404 is a URL that will still be a 404
     * in eight seconds, and a body that is not a feed will not become one. Retrying those
     * spends a reader's data to arrive at the same answer.
     */
    val isTransient: Boolean
        get() = when (this) {
            is Http -> status >= 500 || status == 408 || status == 429
            is Empty -> true
            // An address this app refuses is not one it will change its mind about.
            is NotAFeed, is Malformed, is Unauthorized, is RefusedAddress, is Redirect -> false
        }

    /**
     * How a 401 asked to be answered.
     *
     * `opds-catalog` requires support for "HTTP Basic and Bearer tokens", and the challenge
     * is the only thing that says which one this server wants.
     */
    enum class AuthenticationScheme {
        BASIC,
        BEARER,
        ;

        companion object {
            /** Reads the scheme out of a `WWW-Authenticate` header. */
            fun of(challenge: String): AuthenticationScheme? =
                when (challenge.trim().substringBefore(' ').lowercase()) {
                    "basic" -> BASIC
                    "bearer" -> BEARER
                    else -> null
                }
        }
    }
}
