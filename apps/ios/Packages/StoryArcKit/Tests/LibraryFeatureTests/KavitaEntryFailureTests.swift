import Foundation
import Testing

@testable import LibraryFeature

import Kavita

/// `kavita-server`: a reading-list entry that does not open names its reason from a closed
/// set. "The server did not send it" used to stand for every cause. The Android twin is
/// `EntryFailureTest`; iOS has no `outOfMemory` case because a transfer to a file cannot
/// raise one here.
@Suite("Why a Kavita chapter did not open")
struct KavitaEntryFailureTests {
    @Test("A server that does not answer is unreachable")
    func unreachable() {
        #expect(EntryFailure(URLError(.cannotFindHost)) == .unreachable)
        #expect(EntryFailure(URLError(.timedOut)) == .unreachable)
        #expect(EntryFailure(URLError(.notConnectedToInternet)) == .unreachable)
        #expect(EntryFailure(KavitaError.http(status: 503)) == .unreachable)
    }

    @Test("A rejected key or a forbidden download is refused")
    func refused() {
        #expect(EntryFailure(KavitaError.keyRejected) == .refused)
        #expect(EntryFailure(KavitaError.http(status: 401)) == .refused)
        #expect(EntryFailure(KavitaError.http(status: 403)) == .refused)
    }

    @Test("A chapter the server does not have is not found")
    func notFound() {
        #expect(EntryFailure(KavitaError.http(status: 404)) == .notFound)
    }

    @Test("A full device is the device's fault, not the server's")
    func outOfSpace() {
        #expect(EntryFailure(CocoaError(.fileWriteOutOfSpace)) == .outOfSpace)
        #expect(EntryFailure(POSIXError(.ENOSPC)) == .outOfSpace)
    }

    @Test("A connection that drops part way is interrupted")
    func interrupted() {
        #expect(EntryFailure(URLError(.networkConnectionLost)) == .interrupted)
        #expect(EntryFailure(URLError(.cancelled)) == .interrupted)
    }

    @Test("A list that did not load says which list, not which entry")
    func listTitle() {
        #expect(EntryFailure.listTitle("Crossover").contains("Crossover"))
        #expect(EntryFailure.listTitle("Crossover") != EntryFailure.openTitle("Crossover"))
    }

    @Test("The list screen reports a failed load instead of showing an empty list")
    func listLoadIsNotSwallowed() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/KavitaShelfViews.swift")
        #expect(code.contains("EntryFailure.listTitle("))
        #expect(!code.contains("(try? await client.readingListItems(listID)) ?? []"))
    }

    @Test("The failure sentence for an entry offers Try again and opens the entry once more")
    func openFailureOffersTryAgain() {
        let code = LibraryFeatureSource.code(of: "Sources/LibraryFeature/KavitaShelfViews.swift")
        #expect(code.contains("if let entry = retryEntry"))
        #expect(code.contains("Task { await open(entry) }"))
        #expect(code.contains("\"catalogue.retry\""))
    }
}
