package app.storyarc.feature.epubreader

import android.content.Context
import android.net.Uri
import app.storyarc.core.format.EpubReader
import app.storyarc.core.format.FileSource
import app.storyarc.core.format.PublicationAccess
import app.storyarc.core.format.RandomAccessSource
import app.storyarc.core.format.UriSource
import app.storyarc.core.format.hasMediaOverlay
import app.storyarc.core.format.mediaOverlay
import app.storyarc.core.format.overlayAudio
import app.storyarc.core.model.MediaOverlayTrack
import java.io.File
import java.util.UUID

/**
 * A publication's narration: the clips in order, and a way to get one out of the container.
 *
 * `ebook-reader`, *Narration from media overlays*. Found by reading the container itself
 * rather than asking Readium, whose Kotlin toolkit does not expose SMIL (see the design of
 * `epub-media-overlays`). Everything it reads is inside the publication.
 */
internal class Narration(
    val track: MediaOverlayTrack,
    val audioFor: suspend (String) -> File,
    /** Deletes the copies made so far. Called when the session ends. */
    val discard: () -> Unit,
)

/**
 * The narration of the book at [location], or null when it has none that can be used.
 *
 * A book that cannot be opened a second time, or whose overlays are all refused, is a book
 * without narration: the reader carries on with the synthetic voice and says nothing.
 */
internal suspend fun openNarration(context: Context, location: String): Narration? {
    val source = runCatching { narrationSource(context, location) }.getOrNull() ?: return null
    val book = runCatching { EpubReader.open(source) }.getOrNull() ?: return null
    if (!book.hasMediaOverlay) return null
    val track = book.mediaOverlay()
    if (track.isEmpty) return null
    val directory = File(context.cacheDir, "overlay-${UUID.randomUUID()}")
    return Narration(track, { path -> book.overlayAudio(path, directory) }, { directory.deleteRecursively() })
}

private suspend fun narrationSource(context: Context, location: String): RandomAccessSource? = when {
    PublicationAccess.isRemote(location) -> PublicationAccess.remoteSource(location)
    PublicationAccess.isDocument(location) -> UriSource(context.contentResolver, Uri.parse(location))
    else -> FileSource(File(location))
}
