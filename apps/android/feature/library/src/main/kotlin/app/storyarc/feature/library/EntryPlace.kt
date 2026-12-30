package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaVolume

/**
 * Where a reading-list entry's chapter sits on the server: its library and its volume.
 *
 * Kavita's reading-list items carry both, but a server can answer `0` for either. A progress
 * report names both, so an origin stored with a `0` is a position that cannot leave the device.
 * A zero is asked for once, and a server that does not answer leaves the zero where it was:
 * the position is still held on the device, and the next open asks again.
 */
internal data class EntryPlace(val libraryId: Int, val volumeId: Int) {
    companion object {
        /**
         * [libraryId] and [volumeId] as the list item gave them, with each `0` replaced by what
         * [volumes] (the series' volumes) and [libraryOf] (the series' library) answer.
         * Nothing is asked for an id that is already there.
         */
        internal suspend fun resolve(
            libraryId: Int,
            volumeId: Int,
            chapterId: Int,
            seriesId: Int,
            volumes: suspend (Int) -> List<KavitaVolume>,
            libraryOf: suspend (Int) -> Int,
        ): EntryPlace {
            val volume = if (volumeId != 0) volumeId else {
                failing { volumes(seriesId) }.getOrNull()
                    ?.firstOrNull { volume -> volume.chapters.any { it.id == chapterId } }?.id ?: 0
            }
            val library = if (libraryId != 0) libraryId else failing { libraryOf(seriesId) }.getOrDefault(0)
            return EntryPlace(libraryId = library, volumeId = volume)
        }
    }
}
