package app.storyarc.core.audiobookshelf

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The wire types of the Audiobookshelf API that this app reads. Unknown fields are ignored. */
internal val absJson = Json { ignoreUnknownKeys = true }

@Serializable
data class AbsLogin(val user: AbsUser)

@Serializable
data class AbsUser(val username: String = "", val token: String = "")

@Serializable
data class AbsLibraries(val libraries: List<AbsLibrary> = emptyList())

@Serializable
data class AbsLibrary(val id: String, val name: String = "", val mediaType: String = "") {
    /** A podcast library is not listed. */
    val isBooks: Boolean get() = mediaType == "book"
}

@Serializable
data class AbsPage(val results: List<AbsItem> = emptyList(), val total: Int = 0)

@Serializable
data class AbsItem(val id: String, val media: AbsMedia = AbsMedia()) {
    val title: String get() = media.metadata.title
    val author: String? get() = media.metadata.authorName
    val narrator: String? get() = media.metadata.narratorName
}

@Serializable
data class AbsMedia(
    val metadata: AbsMetadata = AbsMetadata(),
    val duration: Double? = null,
    val audioFiles: List<AbsAudioFile> = emptyList(),
    val chapters: List<AbsChapter> = emptyList(),
)

@Serializable
data class AbsMetadata(
    val title: String = "",
    val authorName: String? = null,
    val narratorName: String? = null,
)

@Serializable
data class AbsAudioFile(
    val index: Int = 0,
    val ino: String,
    val duration: Double = 0.0,
    val metadata: AbsFileMetadata = AbsFileMetadata(),
)

@Serializable
data class AbsFileMetadata(val filename: String = "")

/** A chapter, in seconds from the start of the whole book. */
@Serializable
data class AbsChapter(val id: Int = 0, val start: Double, val end: Double, val title: String = "")

@Serializable
data class AbsProgress(
    val currentTime: Double = 0.0,
    val duration: Double = 0.0,
    val isFinished: Boolean = false,
    val lastUpdate: Long = 0,
)
