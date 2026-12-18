package app.storyarc.core.format

import app.storyarc.core.model.MediaOverlayParser
import app.storyarc.core.model.MediaOverlayTrack
import app.storyarc.core.model.OverlayPassage
import java.io.File

/** More than this many SMIL files is not a book, it is an attack. The rest are ignored. */
internal const val MAX_OVERLAY_FILES = 500

/** One audio file, copied whole. A chapter of narration is a few tens of megabytes. */
internal const val MAX_OVERLAY_AUDIO_BYTES = 200L shl 20

/**
 * The media overlay of an EPUB 3, read from the container and nowhere else.
 *
 * `ebook-reader`, *Narration from media overlays*. Detection is by entry name, the track is
 * parsed by [MediaOverlayParser] (untrusted input, bounded), and the audio is copied out of the
 * container on demand. No reference reaches past the container, so nothing here can make a
 * network request. iOS's `EpubMediaOverlay.swift` is the same code.
 */
val EpubReader.hasMediaOverlay: Boolean
    get() = pathToEntry.keys.any(MediaOverlayTrack.Companion::isSmil)

/** The narration, in reading order. Empty when there is none or none of it is usable. */
suspend fun EpubReader.mediaOverlay(): MediaOverlayTrack {
    val passages = mutableListOf<OverlayPassage>()
    val files = pathToEntry.keys.filter(MediaOverlayTrack.Companion::isSmil).sorted().take(MAX_OVERLAY_FILES)
    for (path in files) {
        val entry = pathToEntry.getValue(path)
        if (entry.isEncrypted || entry.uncompressedSize > MediaOverlayParser.MAX_BYTES) continue
        val data = runCatching { data(path) }.getOrNull() ?: continue
        passages += MediaOverlayParser.parse(data, path)
    }
    return MediaOverlayTrack(passages, spine.map { it.href })
}

/**
 * Copies one audio entry into [directory] and returns the file. Reuses a copy already there.
 *
 * @throws EpubException.Malformed when the entry is missing, encrypted or larger than the cap.
 */
suspend fun EpubReader.overlayAudio(path: String, directory: File): File {
    val entry = pathToEntry[path]
    if (entry == null || entry.isEncrypted || entry.uncompressedSize > MAX_OVERLAY_AUDIO_BYTES) {
        throw EpubException.Malformed("no usable audio at $path")
    }
    val file = File(directory, path.replace('/', '_'))
    if (file.exists()) return file
    // shortcut: reads the entry whole, bounded by the cap above. Stream it if the cap grows.
    val bytes = data(path)
    directory.mkdirs()
    file.writeBytes(bytes)
    return file
}
