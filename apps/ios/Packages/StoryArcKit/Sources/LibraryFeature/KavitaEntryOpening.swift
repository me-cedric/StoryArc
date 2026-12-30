internal import Foundation

internal import Formats
internal import Kavita
internal import Persistence
internal import StoryArcCore

/// How one try to open a reading-list entry ended.
///
/// A failed open used to clear the row's spinner and say nothing, so the reader could not tell
/// a refusal from a wait. `kavita-server` asks that a failure state its reason instead.
enum KavitaEntryOpening: Sendable {
    case opened(Publication, URL)
    /// The chapter did not open, and the case says why.
    case failed(EntryFailure)

    /// Fetches one entry's chapter and indexes it, the way the chapter list does.
    ///
    /// A reading-list entry used to open with neither an origin nor a recorded server
    /// identity: the reader could read here and the position never left the device, because
    /// nothing named which server or which chapter it belonged to.
    static func attempt(
        _ entry: KavitaReadingListItem,
        sourceId: String,
        store: KavitaProgressStore,
        from client: KavitaClient,
        activity: ActivityJobs? = nil,
        downloads: DownloadStore = DownloadStore()
    ) async -> Self {
        // A chapter kept offline opens from where the queue put it, and is never deleted here.
        let kept = keptChapterFile(chapterId: entry.chapterId, progress: store, downloads: downloads)
        let file: URL
        if let kept { file = kept } else {
            switch await fetch(entry, from: client, activity: activity) {
            case let .fetched(fetched): file = fetched
            case let .failed(failure): return .failed(failure)
            }
        }
        guard var publication = try? await PublicationIndexer.index(
            fileAt: file,
            catalogueSeries: entry.seriesName
        ) else {
            // Dropped, so the next try fetches again: a cached file is reused as it is, and a
            // body that was not a comic must not become the chapter for ever.
            if kept == nil { try? FileManager.default.removeItem(at: file) }
            return .failed(.unreadable)
        }

        // A list item can answer 0 for its library or volume, and a progress report names both.
        let place = await EntryPlace.resolve(
            EntryPlace(libraryId: entry.libraryId, volumeId: entry.volumeId),
            chapterId: entry.chapterId,
            seriesId: entry.seriesId,
            volumes: { try await client.volumes(ofSeries: $0) },
            libraryOf: { try await client.seriesDetail($0).libraryId }
        )
        let origin = KavitaOrigin(
            sourceId: sourceId,
            libraryId: place.libraryId,
            seriesId: entry.seriesId,
            volumeId: place.volumeId,
            chapterId: entry.chapterId,
            pages: entry.pagesTotal
        )
        publication.identity = publication.identity.recordingServer(origin.serverIdentifier)
        store.remember(origin, for: publication.id)
        return .opened(publication, file)
    }

    private enum Fetched {
        case fetched(URL)
        case failed(EntryFailure)
    }

    /// The chapter's file, streamed to the cache, with the open-fetch row up while it arrives.
    private static func fetch(
        _ entry: KavitaReadingListItem,
        from client: KavitaClient,
        activity: ActivityJobs?
    ) async -> Fetched {
        await OpenFetchJob.start(activity, chapterID: entry.chapterId, title: entry.displayName)
        do {
            let file = try await fetchKavitaChapter(
                entry.chapterId, from: client, named: entry.seriesName
            ) { received, total in
                Task { @MainActor in OpenFetchJob.progress(activity, chapterID: entry.chapterId, received, total) }
            }
            // The row leaves when the reader opens the chapter or the fetch fails.
            await OpenFetchJob.end(activity, chapterID: entry.chapterId)
            return .fetched(file)
        } catch {
            await OpenFetchJob.end(activity, chapterID: entry.chapterId)
            return .failed(EntryFailure(error))
        }
    }

    /// Why the open failed, in the reader's words, or nil when it opened.
    func reason(server: String) -> String? {
        switch self {
        case .opened: nil
        case let .failed(failure): failure.message(server: server)
        }
    }
}
