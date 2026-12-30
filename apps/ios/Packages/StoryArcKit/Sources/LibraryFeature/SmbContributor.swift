import Formats
import Foundation
import Smb
import StoryArcCore

/// What a network share puts in the library.
///
/// Unlike a server, a share cannot be *asked* — it is a filesystem, and a filesystem is
/// walked. That is the whole difficulty, and it is why this was the last of the three.
///
/// **A bounded walk, breadth-first.** A share may hold a hundred thousand files, and a
/// blind walk over a network is minutes of round trips nobody asked for. This lists the
/// root, then the folders it found, level by level, and stops at ``firstSlice``
/// publications or ``maxFolders`` listings, whichever comes first. Breadth-first on
/// purpose: shares put their folders at the root, so depth-first would spend the whole
/// budget inside the first one.
///
/// **The metadata is the filename's, and says so.** Reading a publication's own metadata
/// means fetching the archive, which this bound exists to avoid. ``MetadataOrigin/inferred``
/// is what the row carries, so a later read of the file itself outranks it.
///
/// Android's `SmbContributor` is its twin.
enum SmbContributor {

    /// How many publications one read of a share takes.
    static let firstSlice = 200

    /// How many directory listings it will spend to find them.
    static let maxFolders = 40

    /// One page of a bounded walk, and the frontier it stopped at.
    ///
    /// `sources`' *More from a source than the library holds*: the first read is
    /// ``ServerLibrary``'s own, this walk's first page starting from the share's root, and
    /// `continueReadingShares` asks for every page after it by handing back ``queue`` -- the
    /// folders this page had not reached yet -- so a continuation resumes the walk where it
    /// stopped instead of relisting the share's root folders on every page, which a share
    /// wider than ``maxFolders`` could never walk past.
    /// ``ServerLibrary/Reading/smbQueues`` is how ``queue`` reaches that continuation.
    struct Page {
        let slice: SourceSlice
        let queue: [String]
    }

    /// One page of a bounded walk, starting from `queue` rather than always the root.
    static func page(source: UUID, client: SmbClient, address: SmbAddress, queue: [String]) async throws -> Page {
        try await page(source: source, address: address, queue: queue) { try await client.list($0) }
    }

    /// ``page(source:client:address:queue:)``, with the share's own listing replaced by `list`.
    ///
    /// A share cannot be faked without a real SMB server, and this walk's one real decision --
    /// where it stops, and what it hands back so the next page resumes there instead of at the
    /// root -- has nothing to do with the protocol underneath it. Lifted out so
    /// `SmbContributorTests` can prove the walk and its continuation against an in-memory tree.
    static func page(
        source: UUID,
        address: SmbAddress,
        queue: [String],
        list: (String) async throws -> [SmbEntry]
    ) async throws -> Page {
        try await page(source: source, queue: queue, list: list) { SmbLocator.entry($0.path, of: address) }
    }

    /// The same walk with the address of a file decided by `locate`. A WebDAV folder is walked
    /// by it too, with the file's `https` address, so one walk and one set of bounds serve both
    /// transports of a network share.
    static func page(
        source: UUID,
        queue: [String],
        list: (String) async throws -> [SmbEntry],
        locate: (SmbEntry) -> URL?
    ) async throws -> Page {
        var found: [Publication] = []
        var pending = queue
        var listings = 0
        var failure: Error?

        while !pending.isEmpty, found.count < firstSlice, listings < maxFolders {
            let path = pending.removeFirst()
            // A folder that refuses is skipped, not fatal: one unreadable directory must
            // not cost a reader the rest of the share.
            let entries: [SmbEntry]
            do { entries = try await list(path) } catch {
                failure = failure ?? error
                continue
            }
            listings += 1
            for entry in entries {
                if entry.isDirectory {
                    pending.append(entry.path)
                    continue
                }
                if found.count >= firstSlice { break }
                if let row = publication(source: source, entry: entry, location: locate(entry), folder: path) {
                    found.append(row)
                }
            }
        }
        // A share whose first listing refused is not answering, not an empty share.
        if let failure, listings == 0 { throw failure }
        // Either budget running out is the walk stopping before the share did, and so is a
        // queue with folders still in it. All three mean the same thing to a reader: there
        // is more on the share than the number on the screen.
        return Page(
            slice: SourceSlice(
                publications: found,
                holdsMore: !pending.isEmpty || found.count >= firstSlice || listings >= maxFolders
            ),
            queue: pending
        )
    }

    /// One file as a row, or nil for a file this app cannot open.
    ///
    /// The identity is the share's own `smb://` address for this file, not the bare path
    /// `SmbClient.list` returns: `entry.path` is relative to the share's root, and a location
    /// that is not a real address reads as a file — the shelf counted a row nobody had
    /// downloaded as already on the device, and opening it handed the reader a path that
    /// exists nowhere on the filesystem. ``SmbLocator/entry(_:of:)`` is the same address the
    /// share browser opens a file by, and the one the reader's opener reads back with
    /// ``SmbLocator/inside(_:of:)``.
    ///
    /// Still one identity per file on the share: two rows are the same publication when
    /// they are the same file, and a share's row and the same file downloaded fold together
    /// with no server identifier.
    static func publication(
        source: UUID,
        entry: SmbEntry,
        address: SmbAddress,
        folder: String
    ) -> Publication? {
        publication(source: source, entry: entry, location: SmbLocator.entry(entry.path, of: address), folder: folder)
    }

    /// One file as a row, filed under `location`, the address it is read from.
    static func publication(source: UUID, entry: SmbEntry, location: URL?, folder: String) -> Publication? {
        guard let format = format(entry.name), let location else { return nil }
        let facts = FilenameMetadata(
            filename: entry.name,
            seriesHint: folder.split(separator: "/").last.map(String.init)
        )
        return Publication(
            identity: PublicationIdentity(normalizedPath: location.absoluteString),
            format: format,
            // The filename without its extension. ``FilenameMetadata`` answers series,
            // number, volume and year and deliberately not a title.
            displayTitle: (entry.name as NSString).deletingPathExtension,
            series: facts.series,
            number: facts.number,
            volume: facts.volume,
            year: facts.year,
            origin: .inferred,
            // CB7 parses as a format and does not open (`PublicationFormat.isOpenable`),
            // known from the name alone — no header read decides it. Named before the
            // tap instead of leaving every row streamable until an index proves
            // otherwise.
            streaming: format == .cb7 ? .refused : .streams,
            sourceID: source,
            // The share already states this for free — a directory entry carries its
            // own length — so the download offer on the publication page can state a
            // size instead of leaving the reader guessing.
            fileSize: entry.length
        )
    }

    /// The format a name declares, or nil for a file that is not a publication.
    private static func format(_ name: String) -> PublicationFormat? {
        switch (name as NSString).pathExtension.lowercased() {
        case "cbz": .cbz
        case "cbr": .cbr
        case "cb7": .cb7
        case "cbt": .cbt
        case "epub": .epub
        case "pdf": .pdf
        default: nil
        }
    }
}
