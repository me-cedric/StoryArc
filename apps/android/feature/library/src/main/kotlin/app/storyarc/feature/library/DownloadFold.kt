package app.storyarc.feature.library

import app.storyarc.core.model.Download
import app.storyarc.core.model.KavitaCard
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationIdentity

/**
 * How a downloaded file joins the row the source it came from already put on the shelf.
 *
 * `library-browsing`: a publication a source offers and the same publication downloaded are
 * one row. They were two. A server row is identified by its `ServerIdentifier` and nothing
 * else -- there is no file yet -- and a downloaded file is identified by its path and its
 * digest, so `PublicationIdentity.matches` had nothing in common to match on. The library
 * drew the download beside the row it was downloaded from, and the reader saw a duplicate
 * the moment a Kavita chapter finished.
 *
 * **The card is the bridge.** It is written when the chapter is kept and holds the source
 * and the chapter, which is exactly the pair `KavitaContributor` builds a server identifier
 * from. Recording it on the downloaded file's identity is all the fold is:
 * `PublicationIdentity.matches` then finds the remote row, and `stableId` keeps preferring
 * the path — which is why the *existing* row's identity is the one kept, so nothing filed
 * against the remote row's key moves when the bytes arrive.
 *
 * Pure and generic over the row, so the decision can be asserted without a library, a
 * download store or an archive on disk. `DownloadFoldTest` is that assertion; iOS's
 * `DownloadFold` is the twin.
 */
internal object DownloadFold {

    /**
     * The downloaded publication as the shelf should hold it: described by the card, and
     * carrying the identifier of the row it is a copy of.
     *
     * `kavita-server` requires the server's description to win over the file's own, which
     * is what [KavitaCard.appliedTo] does; the identifier is what makes the two one row.
     * A card the store does not hold changes neither: a file downloaded by hand has no
     * server row to join and no cached description.
     *
     * @param record the download this file was landed by, when there is one. dl-core 1.4: an
     *   OPDS download has no card -- Kavita's own bridge -- so [opdsIdentity] is asked
     *   instead, and only when the card did not already answer. Defaulted to null so every
     *   existing caller, and every test that made this claim before an OPDS record was in
     *   scope, is unchanged.
     */
    fun described(publication: Publication, card: KavitaCard?, record: Download? = null): Publication {
        val described = card?.appliedTo(publication) ?: publication
        val server = card?.remoteIdentity ?: record?.let(::opdsIdentity) ?: record?.let(::komgaIdentity) ?: return described
        return described.copy(identity = described.identity.recordingServer(server))
    }

    /**
     * The server identity an OPDS download's own record implies, or null for a download this
     * queue did not key that way.
     *
     * The inverse of [DownloadQueue.downloadId]: `OpdsContributor` builds the catalogue row's
     * identifier as `opds:<entry id>`, and the queue keys the record as
     * `opds:<source>:<entry id>` -- the same two parts in a different order, with the source
     * written out again.
     */
    fun opdsIdentity(download: Download): PublicationIdentity.ServerIdentifier? {
        val source = download.sourceId ?: return null
        val prefix = "opds:$source:"
        if (!download.id.startsWith(prefix)) return null
        return PublicationIdentity.ServerIdentifier(
            sourceId = source,
            remoteId = "opds:${download.id.removePrefix(prefix)}",
        )
    }

    /**
     * The server identity a Komga download's own record implies, or null for any other.
     *
     * `KomgaContributor` builds the row's identifier as `book:<id>`, and
     * [KomgaOpening.downloadId] keys the record `komga:<source>:<id>`.
     */
    fun komgaIdentity(download: Download): PublicationIdentity.ServerIdentifier? {
        val source = download.sourceId ?: return null
        val prefix = "komga:$source:"
        if (!download.id.startsWith(prefix)) return null
        return PublicationIdentity.ServerIdentifier(
            sourceId = source,
            remoteId = "book:${download.id.removePrefix(prefix)}",
        )
    }

    /**
     * Which row on the shelf this file belongs to, or null when it is a new one.
     *
     * The first match, because two rows that both match would already be one row.
     *
     * A share row -- SMB or WebDAV -- is identified by its remote address and has no server
     * identifier, so a kept copy of it matched nothing: the library drew the share row and
     * the downloaded file as two rows. The keep record says where the bytes came from, and
     * that address is the row's own location; matching on it folds the two back into one.
     */
    fun rowFor(rows: List<Publication>, downloaded: Publication, record: Download? = null): Int? {
        rows.indexOfFirst { it.identity.matches(downloaded.identity) }.takeIf { it >= 0 }?.let { return it }
        val remote = record?.remote ?: return null
        return rows.indexOfFirst {
            it.identity.serverIdentifier == null && it.identity.normalizedPath == remote
        }.takeIf { it >= 0 }
    }
}
