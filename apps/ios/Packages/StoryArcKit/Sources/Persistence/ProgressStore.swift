public import Foundation

public import StoryArcCore

internal import SwiftData

/// One reading position, as SwiftData stores it.
///
/// The identity fields are flattened rather than stored as one blob, because
/// ADR-0006 requires looking a record up by *any* of them: a file read from a
/// folder and the same file served by Kavita have to resolve to one record, and
/// that only works if each component is queryable on its own.
@Model
final class StoredProgress {
    /// The server's identifier, when the publication came from a source with one.
    var serverKey: String?
    /// A digest of the file's size plus its first and last bytes.
    var contentDigest: String?
    /// Last resort, when neither of the above is obtainable.
    var normalizedPath: String?

    /// The position, encoded. `ReadingPosition` is an enum with associated
    /// values; storing it as JSON keeps the domain type free of persistence
    /// annotations, which is what lets `StoryArcCore` stay free of SwiftData.
    var positionData: Data
    var isFinished: Bool
    /// When the finished flag was set. Optional, which is also what makes it a lightweight
    /// SwiftData migration: a record written before this existed reads back as `nil`, which
    /// is the truthful answer for one nobody has finished.
    var finishedAt: Date?
    var updatedAt: Date
    var syncedPositionData: Data?

    init(
        serverKey: String?,
        contentDigest: String?,
        normalizedPath: String?,
        positionData: Data,
        isFinished: Bool,
        finishedAt: Date?,
        updatedAt: Date,
        syncedPositionData: Data?
    ) {
        self.serverKey = serverKey
        self.contentDigest = contentDigest
        self.normalizedPath = normalizedPath
        self.positionData = positionData
        self.isFinished = isFinished
        self.finishedAt = finishedAt
        self.updatedAt = updatedAt
        self.syncedPositionData = syncedPositionData
    }
}

/// Reading positions, stored locally and authoritative.
///
/// ADR-0006: "Progress is written locally first, always, for every publication —
/// including ones from sources that cannot store progress. Remote sync is a
/// projection of that store outward, never a prerequisite for it." So this has no
/// idea a server exists, and the app works fully with none configured.
///
/// An actor because the reader writes to it on every page turn while the library
/// reads from it to draw progress rings, and SwiftData's context is not
/// thread-safe.
public actor ProgressStore {
    private let container: ModelContainer
    private let context: ModelContext
    /// Where the time between live saves is credited. Nil for an in-memory store, so a test
    /// never writes to the app's defaults.
    private let readingTime: ReadingTimeStore?
    /// The recaps of `story-so-far`, cleared with the history. Nil for an in-memory store.
    private let recaps: RecapStore?

    /// Held while a container is built, and for no other reason.
    ///
    /// **Two containers built at the same moment crash the process.** Measured on 2026-09-12,
    /// twice — once on a `macos-26` runner and once on a loaded Mac: `SIGSEGV` inside
    /// CoreData's own `NSSQLEntity_DerivedAttributesExtension _generateTriggerSQL`, reached
    /// from `ModelContainer.init`, writing into a dictionary at address 8. The store files
    /// were different on every test, so it is not two writers on one database; it is CoreData
    /// building its derived-attribute triggers from state it does not guard.
    ///
    /// Swift Testing runs suites in parallel, which is what makes a test bundle the place it
    /// shows up. The app builds one container at launch and pays nothing for this.
    ///
    /// A lock rather than an actor: `init` cannot await, and what has to be serialised is the
    /// construction itself rather than any access afterwards. Every use below the constructor
    /// is already serialised by this actor.
    private static let building = NSLock()

    /// Builds a container with no other container being built at the same time.
    static func opening(_ configuration: ModelConfiguration) throws -> ModelContainer {
        building.lock()
        defer { building.unlock() }
        return try ModelContainer(for: StoredProgress.self, configurations: configuration)
    }

    /// Opens the store on disk.
    ///
    /// The database is small and worth restoring, so it is *not* excluded from
    /// backup — ADR-0006 splits it from downloads for exactly that reason.
    public init(url: URL? = nil) throws {
        let configuration = if let url {
            ModelConfiguration(url: url)
        } else {
            ModelConfiguration()
        }
        self.container = try Self.opening(configuration)
        self.context = ModelContext(container)
        self.readingTime = ReadingTimeStore()
        self.recaps = RecapStore()
        Self.rekeyLegacyServerKeys(in: context)
    }

    /// An in-memory store, for tests and previews.
    public static func inMemory() throws -> ProgressStore {
        try inMemory(readingTime: nil)
    }

    /// As ``inMemory()``, crediting reading time to the given store.
    public static func inMemory(
        readingTime: ReadingTimeStore?, recaps: RecapStore? = nil
    ) throws -> ProgressStore {
        try ProgressStore(
            configuration: ModelConfiguration(isStoredInMemoryOnly: true),
            readingTime: readingTime, recaps: recaps
        )
    }

    private init(
        configuration: ModelConfiguration, readingTime: ReadingTimeStore? = nil, recaps: RecapStore? = nil
    ) throws {
        self.container = try Self.opening(configuration)
        self.context = ModelContext(container)
        self.readingTime = readingTime
        self.recaps = recaps
        Self.rekeyLegacyServerKeys(in: context)
    }

    /// The progress recorded for a publication, if any.
    ///
    /// Matches on *any* identity component, in ADR-0006's order of preference. A
    /// file that gains a server id later still finds the record written against
    /// its digest.
    public func progress(for identity: PublicationIdentity) throws -> ReadingProgress? {
        try existing(for: identity).map(Self.domain)
    }

    /// The record for a publication named only by its stable id.
    ///
    /// What a source-side pull has to work from: a server reports progress against its own
    /// chapter id, and the only thing linking that to this device is the publication id the
    /// chapter was opened as. Matching on the whole identity is impossible from a string,
    /// so this matches on the one component a string *is*.
    public func progress(forStableID id: String) throws -> ReadingProgress? {
        try context.fetch(FetchDescriptor<StoredProgress>())
            .map(Self.domain)
            .first { $0.identity.stableID == id }
    }

    /// Records a position, replacing whatever was there.
    ///
    /// Last write wins *locally* — this is one device, and the interesting
    /// conflict rules apply between devices, not within one. `ProgressMerge` is
    /// where those live.
    public func save(_ progress: ReadingProgress) throws {
        let encoder = JSONEncoder()
        let position = try encoder.encode(progress.position)
        let synced = try progress.syncedPosition.map(encoder.encode)

        if let record = try existing(for: progress.identity) {
            // The gap since the last save is the reading between the two.
            readingTime?.add(
                ReadingStatistics.credit(from: record.updatedAt, to: progress.updatedAt, now: Date()),
                on: progress.updatedAt
            )
            record.positionData = position
            // Finished is sticky. ADR-0006: unmarking a finished publication is a
            // deliberate act, and losing it to a routine save is not something a
            // user would ever want.
            let wasFinished = record.isFinished
            record.isFinished = record.isFinished || progress.isFinished
            // Stamped the moment the flag first turns on, and never restamped: reading a
            // finished publication again writes a new position, not a new completion.
            if record.isFinished, !wasFinished {
                record.finishedAt = progress.finishedAt ?? progress.updatedAt
            }
            record.updatedAt = progress.updatedAt
            // Kept rather than overwritten when the incoming record carries none. Every
            // reader save sends nil here -- only a successful exchange with the server
            // knows a synced position -- so overwriting unconditionally erased it on the
            // very next page turn, and the next pull's merge then saw a moved-on-both-
            // sides conflict where there was none.
            record.syncedPositionData = synced ?? record.syncedPositionData
            // Identity components fill in as they become known, so a record
            // written against a path can later be found by its digest.
            record.serverKey = record.serverKey ?? Self.serverKey(progress.identity)
            record.contentDigest = record.contentDigest ?? progress.identity.contentDigest
            record.normalizedPath = record.normalizedPath ?? progress.identity.normalizedPath
        } else {
            context.insert(
                StoredProgress(
                    serverKey: Self.serverKey(progress.identity),
                    contentDigest: progress.identity.contentDigest,
                    normalizedPath: progress.identity.normalizedPath,
                    positionData: position,
                    isFinished: progress.isFinished,
                    finishedAt: progress.isFinished ? (progress.finishedAt ?? progress.updatedAt) : nil,
                    updatedAt: progress.updatedAt,
                    syncedPositionData: synced
                )
            )
        }
        try context.save()
    }

    /// Records what else is known about a publication already in the store, changing
    /// nothing about the reading.
    ///
    /// **The migration for every position written before a content digest existed.**
    /// Those records carry a path and nothing else, so the first rename loses them —
    /// which is the whole defect. ``save(_:)`` fills the missing components in too, but
    /// only when the reader opens the publication again; a reader who tidies their
    /// folder first would never get that far. Handing a scan's identities through here
    /// closes the window: the digest is attached the moment the library learns it,
    /// before anything has had a chance to move.
    ///
    /// Deliberately touches neither `updatedAt` nor the position. Learning a file's
    /// digest is not reading it, and a backfill that restamped the date would reorder
    /// "Continue reading" for the whole library on one launch.
    ///
    /// Returns whether a record was found and something was actually new about it, so a
    /// caller can pass a whole library through it without writing on every launch.
    @discardableResult
    public func link(_ identity: PublicationIdentity) throws -> Bool {
        guard let found = try existing(for: identity) else { return false }
        // Task 26.4: the copies a reinstall left under an older container path go into one.
        let (record, collapsed) = try Self.collapse(found, onto: identity, in: context)
        var changed = collapsed
        if record.serverKey == nil, let key = Self.serverKey(identity) {
            record.serverKey = key
            changed = true
        }
        if record.contentDigest == nil, let digest = identity.contentDigest {
            record.contentDigest = digest
            changed = true
        }
        if record.normalizedPath == nil, let path = identity.normalizedPath {
            record.normalizedPath = path
            changed = true
        }
        guard changed else { return false }
        try context.save()
        return true
    }

    /// Everything recorded, most recently read first.
    ///
    /// What `library-browsing`'s "Continue reading" row is built from.
    public func recent(limit: Int = 50) throws -> [ReadingProgress] {
        var descriptor = FetchDescriptor<StoredProgress>(
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse)]
        )
        descriptor.fetchLimit = limit
        return try context.fetch(descriptor).map(Self.domain)
    }

    /// Sets the finished flag, in either direction.
    ///
    /// Separate from ``save(_:)`` because finished is sticky there: a routine save must
    /// never unmark a publication. `reading-progress` calls unmarking "a deliberate act",
    /// and this is the deliberate act — a reader choosing the state, not a page turn
    /// implying it.
    public func mark(_ identity: PublicationIdentity, finished: Bool, at: Date = Date()) throws {
        if let record = try existing(for: identity) {
            // Kept while it stays on, dropped when it goes off: an unfinished publication
            // has no completion to date.
            record.finishedAt = finished ? (record.finishedAt ?? at) : nil
            record.isFinished = finished
            record.updatedAt = at
        } else {
            // Nothing recorded yet, and marking read is still a position: the whole of it.
            let position = try JSONEncoder().encode(
                ReadingPosition.page(index: 0, of: finished ? 1 : 0)
            )
            context.insert(
                StoredProgress(
                    serverKey: Self.serverKey(identity),
                    contentDigest: identity.contentDigest,
                    normalizedPath: identity.normalizedPath,
                    positionData: position,
                    isFinished: finished,
                    finishedAt: finished ? at : nil,
                    updatedAt: at,
                    syncedPositionData: nil
                )
            )
        }
        try context.save()
    }

    /// Forgets one publication's position. A deliberate act, per ADR-0006.
    public func forget(_ identity: PublicationIdentity) throws {
        guard let record = try existing(for: identity) else { return }
        context.delete(record)
        try context.save()
    }

    /// Forgets every recorded position.
    ///
    /// `settings-and-about` requires reading history to be individually clearable. A reader
    /// who clears this is choosing to lose their places, which is why the confirmation names
    /// it rather than calling it "data".
    ///
    /// Deleted through the context rather than by removing the file: dropping the store from
    /// under an open container is how a later read finds a corrupt file instead of an empty
    /// one.
    public func clear() throws {
        try context.delete(model: StoredProgress.self)
        try context.save()
        readingTime?.clear()
        recaps?.clear()
    }

    /// Bytes the store is holding, journals included.
    ///
    /// `settings-and-about` asks each clearable thing to state "how much space it frees",
    /// and a number is the point: "clear history" with nothing behind it asks a reader to
    /// guess whether it is worth doing.
    public func sizeOnDisk() -> Int64 {
        guard let url = container.configurations.first?.url else { return 0 }
        let directory = url.deletingLastPathComponent()
        let stem = url.lastPathComponent
        let files = (try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.fileSizeKey]
        )) ?? []
        return files
            .filter { $0.lastPathComponent.hasPrefix(stem) }
            .reduce(into: Int64(0)) { total, file in
                total += Int64((try? file.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0)
            }
    }

    // MARK: - Private

    private func existing(for identity: PublicationIdentity) throws -> StoredProgress? {
        // Queried component by component in preference order rather than with one
        // compound predicate: SwiftData cannot express "any of these three match"
        // over optionals cleanly, and three cheap indexed lookups on a small table
        // are not worth outsmarting.
        if let key = Self.serverKey(identity) {
            let found = try context.fetch(
                FetchDescriptor<StoredProgress>(predicate: #Predicate { $0.serverKey == key })
            )
            if let first = found.first { return first }
        }
        if let digest = identity.contentDigest {
            let found = try context.fetch(
                FetchDescriptor<StoredProgress>(predicate: #Predicate { $0.contentDigest == digest })
            )
            if let first = found.first { return first }
        }
        if let path = identity.normalizedPath {
            let found = try context.fetch(
                FetchDescriptor<StoredProgress>(predicate: #Predicate { $0.normalizedPath == path })
            )
            if let first = found.first { return first }
        }
        return try Self.containerTwins(of: identity, in: context).first
    }

    private static func domain(_ record: StoredProgress) -> ReadingProgress {
        let decoder = JSONDecoder()
        let position = (try? decoder.decode(ReadingPosition.self, from: record.positionData))
            ?? .page(index: 0, of: 1)
        let synced = record.syncedPositionData
            .flatMap { try? decoder.decode(ReadingPosition.self, from: $0) }

        return ReadingProgress(
            identity: PublicationIdentity(
                // Parsed back, not dropped. This read `nil`, so a record written against a
                // server identifier came back without one — and `PublicationIdentity`
                // exists to make one publication resolve to one record whichever way it
                // was reached. Android's `toDomain` has always parsed it.
                serverIdentifier: Self.serverIdentifier(from: record.serverKey),
                contentDigest: record.contentDigest,
                normalizedPath: record.normalizedPath
            ),
            position: position,
            isFinished: record.isFinished,
            finishedAt: record.finishedAt,
            updatedAt: record.updatedAt,
            syncedPosition: synced
        )
    }
}
