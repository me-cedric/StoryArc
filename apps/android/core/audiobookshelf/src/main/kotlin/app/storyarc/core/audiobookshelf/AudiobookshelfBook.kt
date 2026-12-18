package app.storyarc.core.audiobookshelf

import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.model.AudiobookshelfAccount
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.reachesOnlyAnotherDevice
import app.storyarc.core.persistence.CredentialStore
import java.io.File
import kotlinx.serialization.Serializable

/** The account a saved Audiobookshelf source answers for. iOS's `AudiobookshelfSources` is the same. */
object AbsSource {
    /** The token as the secure store holds it: the catalogue's own bearer format. */
    fun stored(account: AudiobookshelfAccount): String = OpdsCredential.Bearer(account.token).stored

    /** Null for another kind, a source that reaches only another device, or one whose token has gone. */
    fun account(source: Source, credentials: CredentialStore?): AudiobookshelfAccount? {
        if (source.kind != SourceKind.AUDIOBOOKSHELF_SERVER || source.reachesOnlyAnotherDevice) return null
        val address = source.locator ?: return null
        val reference = source.credentialReference ?: return null
        val token = (credentials?.secret(reference)?.let { OpdsCredential.of(it) } as? OpdsCredential.Bearer)?.token
        return token?.let { AudiobookshelfAccount(address, source.displayName.substringBefore(" \u00b7 "), it) }
    }
}

/**
 * What the app keeps beside a downloaded book: which server item it is, how long each part the
 * player plays is, and the server's chapters. One file in the book's folder, so it goes when the
 * book does. iOS's `AudiobookshelfOrigin` is the same record.
 */
@Serializable
data class AbsOrigin(
    val sourceId: String,
    val itemId: String,
    /** Seconds of each part the player plays: the chapters of a one-file book, else the files. */
    val partSeconds: List<Double>,
    /** The server's chapters, which the player uses for a one-file book. */
    val chapters: List<AbsChapter> = emptyList(),
    /** One title for each file of a book of several files. */
    val partTitles: List<String> = emptyList(),
) {
    fun write(folder: File) {
        File(folder, FILE).writeText(absJson.encodeToString(this))
    }

    companion object {
        const val FILE = "storyarc-audiobookshelf.json"

        fun read(folder: File): AbsOrigin? =
            runCatching { absJson.decodeFromString<AbsOrigin>(File(folder, FILE).readText()) }.getOrNull()

        /**
         * The origin of an expanded [item]. One file with chapters plays as its chapters, so the
         * parts are the chapters. Several files play as files, each named by the chapter that
         * starts in it, else by its file name.
         */
        fun of(sourceId: String, item: AbsItem): AbsOrigin {
            val files = item.media.audioFiles.sortedBy { it.index }
            val chapters = item.media.chapters.sortedBy { it.start }
            if (files.size == 1 && chapters.isNotEmpty()) {
                return AbsOrigin(sourceId, item.id, chapters.map { it.end - it.start }, chapters)
            }
            var start = 0.0
            val titles = files.map { file ->
                val within = chapters.firstOrNull { it.start >= start && it.start < start + file.duration }
                start += file.duration
                within?.title?.takeIf { it.isNotBlank() } ?: file.metadata.filename.substringBeforeLast('.')
            }
            return AbsOrigin(sourceId, item.id, files.map { it.duration }, emptyList(), titles)
        }
    }
}
