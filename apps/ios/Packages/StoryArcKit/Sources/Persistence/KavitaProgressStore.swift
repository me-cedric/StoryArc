public import Foundation

public import Kavita
public import StoryArcCore

/// Which server chapter a publication came from.
///
/// The reader knows nothing about Kavita and should not: it opens a file. This is the note
/// the browser leaves behind so that, when the reader closes, the app can tell the server
/// where they got to.
public struct KavitaOrigin: Sendable, Equatable, Codable {
    public let sourceId: String
    public let libraryId: Int
    public let seriesId: Int
    public let volumeId: Int
    public let chapterId: Int
    /// How many pages the server counts this chapter as having, or 0 when not known.
    ///
    /// What a reflowable position needs to become the page number Kavita's `progress`
    /// route wants — ``KavitaExchange/pageNumber(of:in:)`` converts a fraction with it.
    /// Zero for an origin remembered before this field existed: `decode` below tolerates
    /// its absence rather than losing the whole record, and zero reads the same as "this
    /// chapter's length is not known", which is what a reflowable report already checks for.
    public let pages: Int

    public init(
        sourceId: String,
        libraryId: Int,
        seriesId: Int,
        volumeId: Int,
        chapterId: Int,
        pages: Int = 0
    ) {
        self.sourceId = sourceId
        self.libraryId = libraryId
        self.seriesId = seriesId
        self.volumeId = volumeId
        self.chapterId = chapterId
        self.pages = pages
    }

    public init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        sourceId = try container.decode(String.self, forKey: .sourceId)
        libraryId = try container.decode(Int.self, forKey: .libraryId)
        seriesId = try container.decode(Int.self, forKey: .seriesId)
        volumeId = try container.decode(Int.self, forKey: .volumeId)
        chapterId = try container.decode(Int.self, forKey: .chapterId)
        pages = try container.decodeIfPresent(Int.self, forKey: .pages) ?? 0
    }

    private enum CodingKeys: String, CodingKey {
        case sourceId, libraryId, seriesId, volumeId, chapterId, pages
    }
}

extension KavitaOrigin {
    /// ADR-0006's first identity rule, built from what the browser already knows.
    ///
    /// Of the five things an origin holds, only two name the publication: the server it
    /// came from and the chapter itself. A library and a series say where it sits on that
    /// server, which moves when the server is reorganised.
    ///
    /// Nil when ``sourceId`` is not an identifier. The store scopes a server identity to
    /// the source's own id, and inventing one would file two servers' chapter 42 as one
    /// publication — data loss in the one store this app promises never to lose, and
    /// strictly worse than leaving them as two records.
    ///
    /// `"chapter:\(chapterId)"`, not the bare number — the same form
    /// ``KavitaContributor`` and ``KavitaFind`` build a chapter's identity with. A second
    /// spelling of one chapter's remote id used to be two rows: the library row and the
    /// kept card filed under `"chapter:42"`, a pull's progress under `"42"`, and
    /// `PublicationIdentity.matches` never saw the two as one publication.
    public var serverIdentifier: PublicationIdentity.ServerIdentifier? {
        UUID(uuidString: sourceId).map {
            PublicationIdentity.ServerIdentifier(sourceID: $0, remoteID: "chapter:\(chapterId)")
        }
    }

    /// The page number a recorded position reports to Kavita, or nil when there is
    /// nothing to convert it with.
    ///
    /// A reflowable position -- an EPUB's -- carries no page number of its own, only a
    /// fraction. ``KavitaExchange/pageNumber(of:in:)`` is the one place that turns a
    /// fraction into a page, and it needs the chapter's own length to do it, which is why
    /// ``pages`` exists. `pages == 0` means an origin remembered before that field
    /// existed, or a chapter the server never reported a length for -- nothing to convert
    /// against, so nothing is sent.
    public func pageToReport(_ position: ReadingPosition) -> Int? {
        switch position {
        case let .page(index, _):
            return index
        case .reflowable, .listening:
            guard pages > 0 else { return nil }
            return KavitaExchange.pageNumber(of: position, in: pages)
        }
    }
}

/// One thing waiting to reach a server that was not there when it happened.
///
/// A position, a deliberate mark, an append to one of the server's reading lists, or the
/// order a reader gave one of those lists. They are held together because they are the same
/// promise — "this reaches the server when the server comes back" — and a second queue
/// would be a second thing to forget to flush.
public struct KavitaUnsent: Sendable, Equatable, Codable {
    public let origin: KavitaOrigin
    public let page: Int
    /// Nil for a position. True or false for a mark the reader made deliberately.
    public let mark: Bool?
    /// Set when this is an append to one of the server's reading lists, or an order for one.
    public let listID: Int?
    /// The chapters of ``listID``, in the order this device wants them.
    ///
    /// Set only for a reorder. `collections-and-reading-lists` makes a reading list's order
    /// its meaning, so the order a reader made is written down before anything is sent: a
    /// send that fails must cost them nothing.
    public let order: [Int]?

    /// The server order this device had seen when ``order`` was made.
    ///
    /// `collections-and-reading-lists` task 7.4: before a held order is sent, the server's
    /// current order is compared against this one. A mismatch means the server moved since
    /// the reader dragged a row, and the held order is dropped rather than sent over it —
    /// sending it would silently discard whatever changed it there. Nil for an order held
    /// before this existed, which sends exactly as it always did.
    public let orderBaseline: [Int]?

    /// Set when this is a removal of one entry from ``listID``, a server reading list.
    ///
    /// The entry's own `readingListItemId` and its current position — ``KavitaClient/removeFromList(_:item:at:)``
    /// wants both, because Kavita's one documented route for this is shaped for moving an
    /// entry (`UpdateReadingListPosition`) and not for dropping one. `nil` for everything
    /// that is not this.
    public let removeItemID: Int?
    public let removeItemPosition: Int?

    /// Set when ``listID`` should be deleted outright rather than edited — `true` for a
    /// collection, `false` for a reading list. `nil` for every other kind of held write.
    public let deleteShelf: Bool?

    /// What makes two held items the same thing.
    ///
    /// The chapter alone is not enough: a position, a mark and a list append can all be
    /// waiting for the same chapter, and they are three different promises. An order is a
    /// fourth, and it belongs to the list rather than to a chapter — one list has one
    /// wanted order, and the latest one the reader made is the one that is true.
    ///
    /// An order names its server as well as its list. Every Kavita numbers its first reading
    /// list 1, so two servers holding a list of the same number is the ordinary case, and a
    /// key without the server would file both orders as one and lose the first.
    ///
    /// A position or a mark names its server too, for the same reason: two servers can each
    /// hold a chapter numbered 12, and a key without the server would let one overwrite the
    /// other's held entry.
    public var key: String {
        if let deleteShelf {
            return "delete:\(origin.sourceId):\(listID.map(String.init) ?? "-"):\(deleteShelf)"
        }
        if let removeItemID {
            return "remove:\(origin.sourceId):\(listID.map(String.init) ?? "-"):\(removeItemID)"
        }
        guard order == nil else {
            return "order:\(origin.sourceId):\(listID.map(String.init) ?? "-")"
        }
        return "\(origin.sourceId):\(origin.chapterId):" +
            "\(listID.map(String.init) ?? "-"):\(mark.map(String.init) ?? "-")"
    }

    public init(
        origin: KavitaOrigin,
        page: Int,
        mark: Bool? = nil,
        listID: Int? = nil,
        order: [Int]? = nil,
        orderBaseline: [Int]? = nil,
        removeItemID: Int? = nil,
        removeItemPosition: Int? = nil,
        deleteShelf: Bool? = nil
    ) {
        self.origin = origin
        self.page = page
        self.mark = mark
        self.listID = listID
        self.order = order
        self.orderBaseline = orderBaseline
        self.removeItemID = removeItemID
        self.removeItemPosition = removeItemPosition
        self.deleteShelf = deleteShelf
    }

    /// A queue written before marks existed has no `mark` field, and it means "a position".
    public init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        origin = try container.decode(KavitaOrigin.self, forKey: .origin)
        page = try container.decode(Int.self, forKey: .page)
        mark = try container.decodeIfPresent(Bool.self, forKey: .mark)
        listID = try container.decodeIfPresent(Int.self, forKey: .listID)
        order = try container.decodeIfPresent([Int].self, forKey: .order)
        orderBaseline = try container.decodeIfPresent([Int].self, forKey: .orderBaseline)
        removeItemID = try container.decodeIfPresent(Int.self, forKey: .removeItemID)
        removeItemPosition = try container.decodeIfPresent(Int.self, forKey: .removeItemPosition)
        deleteShelf = try container.decodeIfPresent(Bool.self, forKey: .deleteShelf)
    }

    private enum CodingKeys: String, CodingKey {
        case origin, page, mark, listID, order, orderBaseline
        case removeItemID, removeItemPosition, deleteShelf
    }
}

/// The link between a local publication and its Kavita chapter, and what has not been sent.
///
/// `kavita-server` requires a position to be "retried on the next successful connection if
/// it fails", which needs somewhere durable to keep it: a reader who finishes a chapter on
/// a train has closed the app long before the server is reachable again.
///
/// `@unchecked Sendable` because `UserDefaults` is documented as thread-safe but is not
/// marked so. Held rather than passed per call: the flush runs off the main actor, and a
/// store that could not cross that boundary would push the decision into every caller.
public struct KavitaProgressStore: @unchecked Sendable {
    private let defaults: UserDefaults
    private let origins = "app.storyarc.kavita.origins"
    private let waiting = "app.storyarc.kavita.unsent"
    private let catalogOrigins = "app.storyarc.kavita.catalogOrigins"

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    /// Notes where a publication came from, replacing any earlier note for the same one.
    public func remember(_ origin: KavitaOrigin, for publicationId: String) {
        var all = links()
        all[publicationId] = origin
        guard let data = try? JSONEncoder().encode(all) else { return }
        defaults.set(data, forKey: origins)
    }

    /// Where a publication came from, or nil when it did not come from a Kavita server.
    public func origin(of publicationId: String) -> KavitaOrigin? { links()[publicationId] }

    /// Every publication kept from a Kavita server, by its stable id. A sync document leaves
    /// their positions to Kavita: `library-sync` task 3.7.
    public func rememberedPublications() -> Set<String> { Set(links().keys) }

    /// Notes where a library row came from, without claiming the reader has opened it.
    ///
    /// A separate dictionary from ``remember(_:for:)``, on purpose. That one is read by
    /// ``publication(forChapter:)`` to answer "has this device opened this chapter", and a
    /// catalog note would answer yes for every chapter a browse merely lists — which is a
    /// library-held row for every series on the server, not only the ones a reader has read.
    ///
    /// Batched per call rather than per chapter: a library refresh catalogues hundreds of
    /// chapters at once, and a dictionary re-encoded that many times is the kind of slowdown
    /// that only shows up against a real server.
    public func rememberCatalog(_ found: [String: KavitaOrigin]) {
        guard !found.isEmpty else { return }
        var all = catalogLinks()
        all.merge(found) { _, new in new }
        guard let data = try? JSONEncoder().encode(all) else { return }
        defaults.set(data, forKey: catalogOrigins)
    }

    /// Where a library row came from, catalogued by a browse that never opened it.
    ///
    /// Nil for a chapter nothing has ever listed. See ``rememberCatalog(_:)`` for why this
    /// is not the same dictionary ``origin(of:)`` reads.
    public func catalogOrigin(of publicationId: String) -> KavitaOrigin? {
        catalogLinks()[publicationId]
    }

    /// The origin a write needs, for a row this device may only have seen in the library.
    ///
    /// Prefers what an open or a keep recorded — it alone carries the chapter's real page
    /// count, which a reflowable position needs to report a page number at all — and falls
    /// back to what a browse catalogued, which is enough to join a reading list or send a
    /// mark even for a chapter nobody has opened yet.
    public func resolvedOrigin(of publicationId: String) -> KavitaOrigin? {
        origin(of: publicationId) ?? catalogOrigin(of: publicationId)
    }

    /// The publication one chapter was read as, if this device has ever opened it.
    ///
    /// The inverse of ``remember(_:for:)``, and what a pull needs: a server reports progress
    /// against a chapter id, and the local store keys on the publication the reader opened.
    /// Without this the two never meet and a merge silently matches nothing, which is worse
    /// than not merging at all — it looks like synchronisation and is not.
    ///
    /// Nil for a chapter this device has not opened. `reading-progress` still wants that
    /// position, but it belongs to a publication the library does not hold yet, and
    /// inventing an identity for it would be inventing a reading.
    public func publication(forChapter chapterId: Int) -> String? {
        links().first { $0.value.chapterId == chapterId }?.key
    }

    /// Keeps a position that could not be sent. One per chapter: the latest page wins.
    public func hold(_ unsent: KavitaUnsent) {
        write(self.unsent().filter { $0.key != unsent.key } + [unsent])
    }

    /// Everything still waiting for a server.
    public func unsent() -> [KavitaUnsent] {
        guard let data = defaults.data(forKey: waiting),
              let stored = try? JSONDecoder().decode([KavitaUnsent].self, from: data)
        else { return [] }
        return stored
    }

    /// How many plain reading positions wait for a server; a mark, a list edit and the rest are not.
    public func heldPositions() -> Int { unsent().filter { $0.mark == nil && $0.listID == nil }.count }

    /// Drops the records that reached the server.
    ///
    /// Matched whole rather than by key. A flush reads what is waiting, sends it, and comes
    /// back later; anything the reader wrote down while it ran carries the same key and is a
    /// different promise, so dropping by key would throw away an edit nothing had sent.
    public func sent(_ delivered: [KavitaUnsent]) {
        write(unsent().filter { !delivered.contains($0) })
    }

    /// Drops the held entry for one key, if there is one.
    ///
    /// Called after a report reaches the server outright, on the same connection the reader
    /// is reading over. Without this, a page held earlier while offline stays queued under
    /// the same key, and the next flush sends that older page and moves the server back.
    public func drop(_ key: String) {
        write(unsent().filter { $0.key != key })
    }

    private func links() -> [String: KavitaOrigin] {
        guard let data = defaults.data(forKey: origins),
              let stored = try? JSONDecoder().decode([String: KavitaOrigin].self, from: data)
        else { return [:] }
        return stored
    }

    private func catalogLinks() -> [String: KavitaOrigin] {
        guard let data = defaults.data(forKey: catalogOrigins),
              let stored = try? JSONDecoder().decode([String: KavitaOrigin].self, from: data)
        else { return [:] }
        return stored
    }

    private func write(_ value: [KavitaUnsent]) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        defaults.set(data, forKey: waiting)
    }
}
