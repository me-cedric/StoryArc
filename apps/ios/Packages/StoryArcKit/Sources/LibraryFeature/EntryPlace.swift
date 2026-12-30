import Kavita

/// Where a reading-list entry's chapter sits on the server: its library and its volume.
///
/// Kavita's reading-list items carry both, but a server can answer `0` for either. A progress
/// report names both, so an origin stored with a `0` is a position that cannot leave the device.
/// A zero is asked for once, and a server that does not answer leaves the zero where it was:
/// the position is still held on the device, and the next open asks again.
struct EntryPlace: Equatable {
    let libraryId: Int
    let volumeId: Int

    /// `given` as the list item gave it, with each `0` replaced by what
    /// `volumes` (the series' volumes) and `libraryOf` (the series' library) answer.
    /// Nothing is asked for an id that is already there.
    static func resolve(
        _ given: Self,
        chapterId: Int,
        seriesId: Int,
        volumes: (Int) async throws -> [KavitaVolume],
        libraryOf: (Int) async throws -> Int
    ) async -> Self {
        var volume = given.volumeId
        if volume == 0, let all = try? await volumes(seriesId) {
            volume = all.first { $0.chapters.contains { $0.id == chapterId } }?.id ?? 0
        }
        var library = given.libraryId
        if library == 0 { library = (try? await libraryOf(seriesId)) ?? 0 }
        return Self(libraryId: library, volumeId: volume)
    }
}
