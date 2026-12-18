package app.storyarc.core.format

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.storage.StorageManager
import app.storyarc.core.model.CoverIdentifier
import app.storyarc.core.model.Publication
import app.storyarc.core.model.PublicationFormat
import java.io.File

/**
 * Reaches a publication, wherever the library recorded it.
 *
 * A publication's identity carries a normalised path, and on Android that string
 * is either a filesystem path or a content `Uri` from a folder the user picked
 * (`local-library`). Every caller above this line would otherwise repeat the same
 * branch, so the branch lives here once and the rest of the app asks for an
 * archive or a cover without caring which kind it got.
 */
object PublicationAccess {

    /**
     * How to reach a path this module knows nothing about.
     *
     * A share's path is `smb://...`, and teaching this module to open one would point the
     * dependency the wrong way -- `core:format` would have to know about `core:smb`. Instead
     * the app registers an opener for the scheme, and the branch below stays one line.
     */
    private val remote = mutableMapOf<String, suspend (String) -> RandomAccessSource>()

    /** Archives that are not bytes at all, such as a page stream. Keyed like [remote]. */
    private val archives = mutableMapOf<String, suspend (String) -> ComicArchiveReading>()

    /** Registers how to open a path of the given scheme straight to an archive. */
    fun registerArchive(scheme: String, opener: suspend (String) -> ComicArchiveReading) {
        archives["$scheme://"] = opener
    }

    /**
     * Where a remote PDF gets the file descriptor `PdfRenderer` needs. The app sets it once,
     * because this object holds no `Context`. See [SourceDescriptor].
     */
    @Volatile
    private var storage: StorageManager? = null

    /** Lets a remote PDF stream through proxy descriptors from [storage]. */
    fun streamPdfsThrough(storage: StorageManager) {
        this.storage = storage
    }

    private fun proxies(): StorageManager =
        storage ?: throw PdfException.Unreadable("no proxy descriptors for a remote pdf")

    /** Registers how to open a path with the given scheme, such as `smb`. */
    fun register(scheme: String, opener: suspend (String) -> RandomAccessSource) {
        remote["$scheme://"] = opener
    }

    /** Whether a recorded path is a document from the Storage Access Framework. */
    fun isDocument(path: String): Boolean = path.startsWith("content://")

    /** Whether a recorded path belongs to a registered remote scheme. */
    fun isRemote(path: String): Boolean = remote.keys.any { path.startsWith(it) }

    /** The source behind a remote path, when one is registered. */
    suspend fun remoteSource(path: String): RandomAccessSource? =
        remote.entries.firstOrNull { path.startsWith(it.key) }?.value?.invoke(path)

    /** The archive behind a path whose scheme has one registered, or null. */
    suspend fun registeredArchive(path: String): ComicArchiveReading? =
        archives.entries.firstOrNull { path.startsWith(it.key) }?.value?.invoke(path)

    /** The publication's pages, opened. */
    suspend fun openArchive(
        resolver: ContentResolver,
        path: String,
    ): ComicArchiveReading {
        registeredArchive(path)?.let { return it }
        remote.entries.firstOrNull { path.startsWith(it.key) }?.let { (_, opener) ->
            // The whole point of `network-share`'s streaming requirement: the archive is
            // read where the reader is looking, not fetched first.
            return ComicArchiveOpener.open(opener(path))
        }
        return if (isDocument(path)) {
            ComicArchiveOpener.open(resolver, path.toUri())
        } else {
            ComicArchiveOpener.open(File(path))
        }
    }

    /**
     * A PDF, opened wherever it lives. A remote one streams: `PdfRenderer` reads it through a
     * proxy descriptor over the source, a range at a time (`publication-formats`).
     */
    suspend fun openPdf(resolver: ContentResolver, path: String): PdfDocumentReader {
        remoteSource(path)?.let { source ->
            return PdfDocumentReader(SourceDescriptor.open(proxies(), source))
        }
        return if (isDocument(path)) {
            PdfDocumentReader(resolver, path.toUri())
        } else {
            PdfDocumentReader(File(path))
        }
    }

    /**
     * A PDF's text layer, opened wherever the file lives, or null when there is none to open.
     *
     * Null covers two different absences on purpose, because the reader answers them the same
     * way: a device with no PDF text API (ADR-0012), and a file this app could open for
     * drawing but not for reading. Either way there is no text, and `ebook-reader` requires
     * the controls that depend on it to be absent rather than broken.
     */
    suspend fun openPdfText(resolver: ContentResolver, path: String): PdfTextReading? {
        if (isRemote(path)) {
            if (!PdfTextReading.isSupported) return null
            val storage = storage ?: return null
            val source = runCatching { remoteSource(path) }.getOrNull() ?: return null
            return PdfTextReading.openDescriptor { SourceDescriptor.open(storage, source) }
        }
        return if (isDocument(path)) {
            PdfTextReading.open(resolver, path.toUri())
        } else {
            PdfTextReading.open(File(path))
        }
    }

    /**
     * The publication's cover, however it has to be produced.
     *
     * [openArchive] already reads a remote path through its registered scheme, and this
     * had no matching branch: a share's row fell to the `File(path)` case below, which
     * constructs a path to nothing on the device and never draws a cover.
     */
    suspend fun anyCover(
        resolver: ContentResolver,
        publication: Publication,
        path: String,
        maxPixelSize: Int,
    ): Bitmap {
        remote.entries.firstOrNull { path.startsWith(it.key) }?.let { (_, opener) ->
            return CoverLoader.anyCover(publication, opener(path), maxPixelSize)
        }
        return if (isDocument(path)) {
            CoverLoader.anyCover(publication, resolver, path.toUri(), maxPixelSize)
        } else {
            CoverLoader.anyCover(publication, File(path), maxPixelSize)
        }
    }

    /**
     * The identifier the cover lookup asks about, read from the file where it lives.
     *
     * A folder of tracks is read through its first track, because every track of an album
     * carries the same release group. A folder from the Storage Access Framework has no
     * path to list and reads none.
     */
    suspend fun identifier(
        resolver: ContentResolver,
        publication: Publication,
        path: String,
    ): CoverIdentifier? = when {
        isRemote(path) -> identifier(publication) { remoteSource(path) }
        isDocument(path) -> identifier(publication) {
            UriSource(resolver, path.toUri()).takeUnless {
                publication.format == PublicationFormat.AUDIO_FOLDER
            }
        }
        else -> identifier(publication, File(path))
    }

    /** The same for a path on the device: a file, or a folder of tracks. */
    internal suspend fun identifier(publication: Publication, file: File): CoverIdentifier? =
        identifier(publication) {
            val target = if (file.isDirectory) firstTrack(file) else file
            target?.let(::FileSource)
        }

    private suspend fun identifier(
        publication: Publication,
        open: suspend () -> RandomAccessSource?,
    ): CoverIdentifier? = runCatching {
        open()?.use { CoverIdentifierReader.identifier(publication, it) }
    }.getOrNull()

    private fun firstTrack(folder: File): File? =
        folder.listFiles { file -> file.extension.lowercase() in FolderKind.AUDIO_EXTENSIONS }
            ?.minByOrNull { it.name }

    // androidx.core's `String.toUri` would do, and this module has no reason to
    // depend on androidx.core for one call.
    private fun String.toUri(): Uri = Uri.parse(this)
}
