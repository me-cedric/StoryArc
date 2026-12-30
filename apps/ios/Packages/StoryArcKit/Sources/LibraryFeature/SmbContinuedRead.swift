import Foundation
internal import Persistence
internal import Smb
import StoryArcCore

/// Continues a network share's walk past its first slice — the twin of
/// `continueReadingKavita` for a source with no page number of its own, only a frontier of
/// folders not yet listed.
///
/// `sources`' *More from a source than the library holds*: the first slice is what
/// `readServers()` already reads (``SmbContributor/firstSlice``); this is the rest of the
/// share's walk, continued from ``LibraryModel/smbQueues`` — the folders ``SmbContributor``
/// had not reached yet — rather than restarted at the share's root on every page, which a
/// share wider than ``SmbContributor/maxFolders`` could never walk past.
extension LibraryModel {
    func continueReadingShares() {
        for source in registry.sources where source.kind == .networkShare {
            guard partialSources[source.id] != nil else { continue }
            let credentials = CredentialStore()
            if let dav = WebDavPage(source: source, credentials: credentials) {
                Task {
                    await continueReadingShare(source: source, root: dav.address.rootPath) { queue in
                        try await dav.walk(source: source.id, pins: .app, queue: queue)
                    }
                }
                continue
            }
            guard let page = SmbPage(source: source, credentials: credentials) else { continue }
            let client = SmbClient(address: page.address)
            Task {
                await continueReadingShare(source: source, root: page.address.path) { queue in
                    try await SmbContributor.page(
                        source: source.id, client: client, address: page.address, queue: queue
                    )
                }
            }
        }
    }

    /// Reads one share's continuation until it finishes or a page refuses.
    ///
    /// **Stops and resumes cleanly when the source becomes unreachable.** A page that throws
    /// returns without touching ``partialSources`` or ``smbQueues``, so the very next
    /// ``continueReadingShares()`` asks for the same frontier again rather than losing the
    /// share's place — the same contract `continueReadingKavita` keeps for a server.
    private func continueReadingShare(
        source: Source,
        root: String,
        page: @escaping ([String]) async throws -> SmbContributor.Page
    ) async {
        await readSourceOnward(
            progress: { partialSources[source.id] },
            cursor: { smbQueues[source.id] ?? [root] },
            fetch: { queue in
                guard let fetched = try? await page(queue) else { return nil }
                return (fetched.slice, fetched.queue)
            },
            advance: { smbQueues[source.id] = $0 },
            land: { slice, step in
                landContinuedSlice(source: source.id, slice: slice, step: step)
                if case .continuing = step {} else { smbQueues.removeValue(forKey: source.id) }
            }
        )
    }
}

/// Merges one continued page into the library and into the shelf snapshot, and stores where
/// the read now stands. Shared by the share and the catalogue continuations — both land a
/// plain ``SourceSlice`` rather than a source-specific page type, unlike Kavita's own
/// `land`, which still needs the chapter list underneath its page.
///
/// The cursor goes to disk with the count, which is what makes the resume branch in
/// `adoptPartialSources` reach a share and a catalogue at all. Neither continues by a page
/// number, so a record holding only the count told a relaunch where the read stood and not
/// what to ask for next. ``readSourceOnward(progress:cursor:fetch:advance:land:)`` advances
/// the cursor before it lands the page, so the map already holds the one this page stopped at.
extension LibraryModel {
    func landContinuedSlice(source sourceID: UUID, slice: SourceSlice, step: SourceReadStep) {
        for publication in slice.publications { _ = adopt(publication, from: sourceID) }
        let store = SourceReadProgressStore()
        if case .continuing(let next) = step {
            partialSources[sourceID] = next
            store.record(
                next.stored(opdsNext: opdsNext[sourceID], smbQueue: smbQueues[sourceID]),
                for: sourceID
            )
        } else {
            partialSources.removeValue(forKey: sourceID)
            store.clear(for: sourceID)
        }
        cacheLibrary(claimsFreshness: false)
    }
}
