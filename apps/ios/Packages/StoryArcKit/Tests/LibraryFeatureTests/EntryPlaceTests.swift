import Foundation
import Testing

@testable import LibraryFeature

import Kavita

/// `kavita-server` 3.5: a reading-list entry with a `0` library or volume gets the real one
/// before its origin is stored, and a server that does not answer leaves the zero, which keeps
/// the position on the device. The Android twin is `EntryPlaceTest`.
@Suite("Where a reading-list entry's chapter sits")
struct EntryPlaceTests {
    private struct Down: Error {}

    private static let volumes: [KavitaVolume] = {
        let json = """
        [{"id":11,"number":1,"chapters":[{"id":100,"number":"1","pages":1,"pagesRead":0}]},
         {"id":12,"number":2,"chapters":[{"id":200,"number":"2","pages":1,"pagesRead":0}]}]
        """
        // swiftlint:disable:next force_try
        return try! JSONDecoder().decode([KavitaVolume].self, from: Data(json.utf8))
    }()

    private final class Asked: @unchecked Sendable {
        var calls: [String] = []
    }

    private func place(
        libraryId: Int = 0,
        volumeId: Int = 0,
        asked: Asked = Asked(),
        answer: @escaping (Int) async throws -> [KavitaVolume] = { _ in volumes },
        library: @escaping (Int) async throws -> Int = { _ in 4 }
    ) async -> EntryPlace {
        await EntryPlace.resolve(
            EntryPlace(libraryId: libraryId, volumeId: volumeId), chapterId: 200, seriesId: 7,
            volumes: { asked.calls.append("volumes"); return try await answer($0) },
            libraryOf: { asked.calls.append("library"); return try await library($0) }
        )
    }

    @Test("A list item that names both asks nothing")
    func complete() async {
        let asked = Asked()
        #expect(await place(libraryId: 2, volumeId: 516, asked: asked) == EntryPlace(libraryId: 2, volumeId: 516))
        #expect(asked.calls.isEmpty)
    }

    @Test("A zero volume is the volume that holds the chapter")
    func volume() async {
        #expect(await place(libraryId: 2) == EntryPlace(libraryId: 2, volumeId: 12))
    }

    @Test("A zero library is the series' library")
    func library() async {
        #expect(await place(volumeId: 516) == EntryPlace(libraryId: 4, volumeId: 516))
    }

    @Test("A server that does not answer leaves the zero")
    func silent() async {
        let down = await place(answer: { _ in throw Down() }, library: { _ in throw Down() })
        #expect(down == EntryPlace(libraryId: 0, volumeId: 0))
    }

    @Test("A chapter no volume holds leaves the volume at zero")
    func unknownChapter() async {
        #expect(await place(answer: { _ in [] }) == EntryPlace(libraryId: 4, volumeId: 0))
    }
}
