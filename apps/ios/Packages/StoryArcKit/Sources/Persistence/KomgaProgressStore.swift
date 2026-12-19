public import Foundation

public import Komga
public import StoryArcCore

/// The link between a local publication and its Komga book, and what has not been sent.
///
/// `komga-server` asks a failed push to be queued and retried on the next successful
/// connection, which needs somewhere durable: a reader who finishes a book on a train has closed
/// the app long before the server is reachable again. `@unchecked Sendable` for the reason
/// ``KavitaProgressStore`` gives. Android's `KomgaProgressStore` is the same store.
public struct KomgaProgressStore: @unchecked Sendable {
    private let defaults: UserDefaults
    private let origins = "app.storyarc.komga.origins"
    private let waiting = "app.storyarc.komga.unsent"

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    /// Notes where a publication came from, replacing any earlier note for it.
    public func remember(_ origin: KomgaOrigin, for publicationId: String) {
        var all = links()
        all[publicationId] = origin
        guard let data = try? JSONEncoder().encode(all) else { return }
        defaults.set(data, forKey: origins)
    }

    /// Where a publication came from, or nil when it did not come from a Komga server.
    public func origin(of publicationId: String) -> KomgaOrigin? { links()[publicationId] }

    /// Where a publication came from, by the book it names when its own id has no note: a library
    /// row has the server's id, and the note was filed under the kept file's.
    public func origin(of identity: PublicationIdentity) -> KomgaOrigin? {
        origin(of: identity.stableID)
            ?? identity.serverIdentifier.flatMap { server in links().values.first { $0.serverIdentifier == server } }
    }

    /// The publication one book was opened as on this device, if it ever was.
    public func publication(forBook bookId: String, on sourceId: String) -> String? {
        links().first { $0.value.bookId == bookId && $0.value.sourceId == sourceId }?.key
    }

    /// Every publication kept from a Komga server, by stable id. A sync document leaves their
    /// positions to Komga.
    public func rememberedPublications() -> Set<String> { Set(links().keys) }

    /// Forgets what a source's books were, when the source is removed.
    public func forget(source sourceId: String) {
        let kept = links().filter { $0.value.sourceId != sourceId }
        guard let data = try? JSONEncoder().encode(kept) else { return }
        defaults.set(data, forKey: origins)
        write(unsent().filter { $0.origin.sourceId != sourceId })
    }

    /// Keeps a write that could not be sent. One per book: the latest wins.
    public func hold(_ held: KomgaUnsent) {
        write(unsent().filter { $0.key != held.key } + [held])
    }

    public func unsent() -> [KomgaUnsent] {
        guard let data = defaults.data(forKey: waiting),
              let stored = try? JSONDecoder().decode([KomgaUnsent].self, from: data)
        else { return [] }
        return stored
    }

    /// Drops what reached the server. Matched whole: a write made while a flush ran carries
    /// the same key and is a different promise.
    public func sent(_ delivered: [KomgaUnsent]) {
        write(unsent().filter { !delivered.contains($0) })
    }

    /// Drops the held write for one book, after a report reached the server outright. Without
    /// it an older page held offline would be sent next and move the server back.
    public func drop(_ key: String) {
        write(unsent().filter { $0.key != key })
    }

    private func links() -> [String: KomgaOrigin] {
        guard let data = defaults.data(forKey: origins),
              let stored = try? JSONDecoder().decode([String: KomgaOrigin].self, from: data)
        else { return [:] }
        return stored
    }

    private func write(_ value: [KomgaUnsent]) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        defaults.set(data, forKey: waiting)
    }
}
