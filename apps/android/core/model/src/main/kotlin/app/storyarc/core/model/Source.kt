package app.storyarc.core.model

import java.util.UUID

/** Where publications come from. See `docs/openspec/specs/sources`. */
enum class SourceKind {
    LOCAL_FOLDER,
    NETWORK_SHARE,
    OPDS_CATALOG,
    KAVITA_SERVER,
    KOMGA_SERVER,
    AUDIOBOOKSHELF_SERVER,
    ;

    /**
     * Whether this kind has a browser of its own.
     *
     * **It used to mean "not in the library", and it stopped meaning that.** Every
     * source's publications are in the library now, a server's included, so a shelf is no
     * longer what separates these four. What separates them is that a folder is walked and
     * the other three are *browsed*: each has a catalogue with its own shape — an OPDS
     * feed, a Kavita library, a share's directory tree — and a screen that knows how to
     * walk it. A folder has no such screen, and a way in to one would lead back to the
     * grid the reader is already looking at.
     *
     * One property rather than the same three-way comparison in the catalogue strip, the
     * navigation rail and iOS's screen: three copies is how one of them ends up wrong. A
     * `when` rather than `!= LOCAL_FOLDER` so a fifth kind cannot be quietly assumed to
     * have one — it has to be answered here.
     *
     * iOS's `SourceKind.hasItsOwnBrowser` answers the same four the same way.
     */
    val hasItsOwnBrowser: Boolean
        get() = when (this) {
            LOCAL_FOLDER -> false
            NETWORK_SHARE, OPDS_CATALOG, KAVITA_SERVER, KOMGA_SERVER, AUDIOBOOKSHELF_SERVER -> true
        }

    /**
     * Whether a reading position recorded here can also be held by the source itself.
     *
     * `reading-progress`' *Source cannot store progress* asks the source detail screen to
     * state that progress "does not sync" when the source has no mechanism for it, and three
     * of these four have none: a folder and an SMB share are files on a disk, and OPDS is a
     * catalogue format with no notion of a read position. Kavita is the one with both halves
     * of a mechanism — `KavitaClient` in `:core:kavita` posts a position to `Reader/progress`
     * and reads one back from `Reader/continue-point`, with `KavitaSync` driving the two.
     * ADR-0006 chose a local-authoritative store over a remote one for exactly this
     * asymmetry: "most sources cannot store progress at all".
     *
     * A property here rather than a comparison in each app's detail screen, for the reason
     * [hasItsOwnBrowser] gives above: two copies of the same four-way answer is how one of them
     * ends up wrong. iOS's `SourceKind.syncsReadingProgress` answers the same four the same
     * way.
     */
    val syncsReadingProgress: Boolean
        get() = when (this) {
            LOCAL_FOLDER, NETWORK_SHARE, OPDS_CATALOG -> false
            KAVITA_SERVER, KOMGA_SERVER, AUDIOBOOKSHELF_SERVER -> true
        }
}

/**
 * `sources` requires exactly these four states, and requires that none of them
 * prevents browsing what is already cached.
 */
sealed interface SourceConnectionState {
    data object Connected : SourceConnectionState
    data object Connecting : SourceConnectionState
    data class Unreachable(val sinceEpochMillis: Long) : SourceConnectionState
    data class Unauthorized(val reason: String) : SourceConnectionState

    /** Whether the source can serve content that is not already downloaded. */
    val canFetch: Boolean get() = this is Connected

    /**
     * Offline is a normal state, not a failure — only [Unauthorized] is
     * something the user has to act on.
     */
    val needsUserAction: Boolean get() = this is Unauthorized
}

data class Source(
    val id: UUID = UUID.randomUUID(),
    val displayName: String,
    val kind: SourceKind,
    val state: SourceConnectionState = SourceConnectionState.Connecting,
    val lastSuccessfulSyncEpochMillis: Long? = null,
    /**
     * Opaque handle into the platform secure store. Never the secret itself —
     * `sources` forbids a secret reaching preferences, logs or backups.
     */
    val credentialReference: String? = null,
    /**
     * Where this source points, as the platform names it.
     *
     * A folder's tree URI; a server's URL when one exists. The *stable* key:
     * [displayName] is the reader's and moves when they rename it, so matching a folder to
     * its source by name means a renamed source is not recognised on the next launch and
     * gets added a second time. That is the bug this field exists to prevent.
     *
     * A tree URI is stable across installs here, so it is the locator directly. iOS cannot
     * use a path for this: its app container carries a UUID that changes on reinstall, so
     * the bookmark's key is used there instead.
     */
    val locator: String? = null,
    /**
     * Whether a library sync brought this source from another device (`library-sync` task 5.8).
     * Kept on this device only, and never written to the sync document. See [OtherDevice].
     */
    val fromAnotherDevice: Boolean = false,
)

/** Exponential backoff for an unreachable source: start at 5 s, cap at 5 min. */
object ReconnectBackoff {
    const val INITIAL_DELAY_MILLIS = 5_000L
    const val MAXIMUM_DELAY_MILLIS = 300_000L

    fun delayMillis(attempt: Int): Long {
        if (attempt <= 0) return INITIAL_DELAY_MILLIS
        val doubled = INITIAL_DELAY_MILLIS.toDouble() * Math.pow(2.0, (attempt - 1).toDouble())
        return minOf(doubled, MAXIMUM_DELAY_MILLIS.toDouble()).toLong()
    }
}
