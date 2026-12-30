import StoryArcCore

/// One read, one line (`background-activity`, no double-up). While the Library strip already
/// says that a source is being read or checked, the indicator on that same screen omits the
/// running source-read rows. Other screens draw no strip and keep them. A failure stays, because
/// the strip never says one. Android's `ActivityOverlap` is the twin.
enum ActivityOverlap {
    static func stripSpeaksOfTheRead(_ notice: LibraryNotice) -> Bool {
        switch notice {
        case .stillBeingRead, .cached, .refreshing: true
        case .checked, .none: false
        }
    }

    static func without(_ jobs: [ActivityJob], notice: LibraryNotice?) -> [ActivityJob] {
        guard let notice, stripSpeaksOfTheRead(notice) else { return jobs }
        return jobs.filter { !($0.kind == .sourceRead && $0.state != .failed) }
    }
}

extension LibraryModel {
    /// The line the shelf's strip draws, or `nil` when another line takes its place: a missing
    /// folder, a source that never answered, or a scan with a count. Mirrors `bottomBar`'s order.
    var stripNotice: LibraryNotice? {
        if !unavailableFolders.isEmpty { return nil }
        if !sourcesNeverReached(in: registry.sources).isEmpty { return nil }
        if ScanProgressNotice.found(in: scanState, shelfHasRows: !publications.isEmpty) != nil { return nil }
        return LibraryNotice.of(
            refreshing: refreshing,
            waiting: sourcesStillBeingRead(sources: registry.sources, publications: publications),
            cachedAt: cachedAt,
            checkedAt: registry.sources.compactMap(\.lastSuccessfulSync).max()
        )
    }
}
