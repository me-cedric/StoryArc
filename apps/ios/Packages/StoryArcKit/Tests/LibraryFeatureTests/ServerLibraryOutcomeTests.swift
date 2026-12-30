import Foundation
import StoryArcCore
import Testing

@testable import LibraryFeature

/// A read has three outcomes: rows, an empty answer, a failure (design D4). Case for case with
/// Android's `ServerLibraryOutcomeTest`.
@Suite("A server read says whether the server answered with nothing")
struct ServerLibraryOutcomeTests {
    private let server = Source(displayName: "Home Kavita", kind: .kavitaServer)
    private let folder = Source(displayName: "Comics", kind: .localFolder)

    @Test("An answer with no rows is empty, not failed")
    func emptyAnswer() {
        #expect(ServerLibrary.answeredEmpty(.none, of: server, failed: nil))
    }

    @Test("A failure is not an empty answer")
    func failureIsNotEmpty() {
        #expect(!ServerLibrary.answeredEmpty(.none, of: server, failed: SourceReadFailure(URLError(.timedOut))))
    }

    @Test("A folder has no server to answer")
    func folderIsNotAServer() {
        #expect(!ServerLibrary.answeredEmpty(.none, of: folder, failed: nil))
    }

    @Test("The read records the empty answer")
    func wired() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")
        #expect(code.contains("reading.empty.insert(source.id)"))
    }
}
