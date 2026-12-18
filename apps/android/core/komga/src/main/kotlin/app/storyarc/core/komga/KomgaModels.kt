package app.storyarc.core.komga

import kotlinx.serialization.Serializable

/**
 * What Komga answers with, of what this app reads. Every field the app can live without has a
 * default, and unknown keys are ignored: Komga adds fields, and a decoder that insisted on all
 * of them would turn each release into "unexpected response".
 */
@Serializable
data class KomgaPage<T>(
    val content: List<T> = emptyList(),
    /** Zero-based. */
    val number: Int = 0,
    val last: Boolean = true,
    val totalElements: Long = 0,
) {
    val hasMore: Boolean get() = !last
}

@Serializable
internal data class KomgaUser(val id: String = "", val email: String)

@Serializable
data class KomgaLibrary(val id: String, val name: String, val unavailable: Boolean = false)

@Serializable
data class KomgaSeries(
    val id: String,
    val libraryId: String = "",
    val name: String = "",
    val booksCount: Int = 0,
    val booksReadCount: Int = 0,
    val booksInProgressCount: Int = 0,
    val deleted: Boolean = false,
    val metadata: KomgaSeriesMetadata = KomgaSeriesMetadata(),
) {
    /** The title the server curated, or the folder name when it holds none. */
    val title: String get() = metadata.title.ifEmpty { name }
}

@Serializable
data class KomgaSeriesMetadata(
    val title: String = "",
    val summary: String = "",
    val status: String = "",
    val publisher: String = "",
    val ageRating: Int? = null,
    val language: String = "",
    val readingDirection: String = "",
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

@Serializable
data class KomgaBook(
    val id: String,
    val seriesId: String = "",
    val seriesTitle: String = "",
    val libraryId: String = "",
    val name: String = "",
    val number: Int = 0,
    val sizeBytes: Long = 0,
    val deleted: Boolean = false,
    val media: KomgaMedia = KomgaMedia(),
    val metadata: KomgaBookMetadata = KomgaBookMetadata(),
    val readProgress: KomgaReadProgress? = null,
) {
    val title: String get() = metadata.title.ifEmpty { name }

    /** Komga could not read this file, so there is nothing to download. */
    val isServable: Boolean get() = media.status == "READY" || media.status == "OUTDATED"
}

@Serializable
data class KomgaMedia(val status: String = "", val mediaType: String = "", val pagesCount: Int = 0)

@Serializable
data class KomgaBookMetadata(
    val title: String = "",
    val summary: String = "",
    val number: String = "",
    val numberSort: Double = 0.0,
    val releaseDate: String? = null,
    val authors: List<KomgaAuthor> = emptyList(),
    val tags: List<String> = emptyList(),
)

@Serializable
data class KomgaAuthor(val name: String, val role: String = "")

/** The reader's place in a book. [page] counts from 1. */
@Serializable
data class KomgaReadProgress(
    val page: Int = 0,
    val completed: Boolean = false,
    val readDate: String = "",
    val lastModified: String = "",
)

@Serializable
data class KomgaReadList(
    val id: String,
    val name: String,
    val summary: String = "",
    val bookIds: List<String> = emptyList(),
    val lastModified: String = "",
)

@Serializable
data class KomgaCollection(
    val id: String,
    val name: String,
    val ordered: Boolean = false,
    val seriesIds: List<String> = emptyList(),
)

@Serializable
internal data class KomgaProgressBody(val page: Int? = null, val completed: Boolean)
