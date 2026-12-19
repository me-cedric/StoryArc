public import Foundation

public import Audiobookshelf
public import Catalogue
internal import Formats
public import Persistence
public import StoryArcCore

/// Opening and keeping an Audiobookshelf book. Every audio file goes through the app's one
/// download queue, so it has a row in the downloads view, pause, resume and retry. The files are
/// then gathered into a folder of the book's own, which the player reads as one audiobook.
/// Android's `AudiobookshelfOpening` does the same steps.
struct AudiobookshelfOpening {
    let account: AudiobookshelfAccount
    let sourceID: UUID

    /// The record's own id: what the *source* calls the file.
    static func downloadID(_ itemId: String, ino: String, on sourceID: UUID) -> String {
        "audiobookshelf:\(sourceID.uuidString):\(itemId):\(ino)"
    }

    /// A name a filesystem takes, from anything a server may send. Never empty.
    static func safe(_ name: String) -> String {
        let kept = name.unicodeScalars.map { scalar -> Character in
            CharacterSet.alphanumerics.contains(scalar) || " -_.()".unicodeScalars.contains(scalar)
                ? Character(scalar) : "_"
        }
        let text = String(kept).trimmingCharacters(in: CharacterSet(charactersIn: ". ").union(.whitespaces))
        return text.isEmpty ? "book" : String(text.prefix(80))
    }

    /// The name of one part in the folder: its place first, so the player's order is the server's.
    static func partName(index: Int, filename: String, ext: String) -> String {
        let stem = safe((filename as NSString).deletingPathExtension)
        return String(format: "%03d-%@.%@", index, stem, ext.isEmpty ? "m4b" : ext)
    }

    /// Where the book's folder is, for one item: a folder of its own under the download tree, which
    /// the library scan skips because no download record names it.
    static func folder(for item: AbsItem, under root: URL) -> URL {
        root.appending(path: "audiobookshelf-\(safe(item.id))", directoryHint: .isDirectory)
            .appending(path: safe(item.title), directoryHint: .isDirectory)
    }

    @MainActor
    func fetch(_ item: AbsItem, queue: DownloadQueue = .shared()) async -> KomgaOpening.Result {
        guard let root = queue.store?.directory else { return .notSent }
        let folder = Self.folder(for: item, under: root)
        let files = item.media.audioFiles.sorted { $0.index < $1.index }
        guard !files.isEmpty else { return .notSent }

        let kept = AudiobookshelfOrigin.read(from: folder) != nil
        if !kept {
            try? FileManager.default.removeItem(at: folder)
            guard await gather(files, of: item, into: folder, queue: queue) else { return .notSent }
        }
        guard var publication = try? await PublicationIndexer.index(fileAt: folder) else { return .unreadable }
        publication.sourceID = sourceID
        publication.identity = publication.identity.recordingServer(
            PublicationIdentity.ServerIdentifier(sourceID: sourceID, remoteID: "abs:\(item.id)"))
        return .opened(publication, folder)
    }

    /// Fetches each file, links it into `folder`, and writes the origin last: a folder with an origin is whole.
    @MainActor
    private func gather(
        _ files: [AbsAudioFile], of item: AbsItem, into folder: URL, queue: DownloadQueue
    ) async -> Bool {
        let manager = FileManager.default
        do { try manager.createDirectory(at: folder, withIntermediateDirectories: true) } catch { return false }
        for file in files {
            let id = Self.downloadID(item.id, ino: file.ino, on: sourceID)
            guard let request = try? AbsRequest.file(account, id: item.id, ino: file.ino), let remote = request.url,
                  let landed = await queue.fetchChapter(
                      id: id, title: item.title, from: remote, sourceID: sourceID,
                      credential: .bearer(token: account.token), seriesHint: nil)
            else {
                try? manager.removeItem(at: folder)
                return false
            }
            let target = folder.appending(
                path: Self.partName(index: file.index, filename: file.filename, ext: landed.pathExtension))
            do {
                // A hard link costs nothing; a copy is the fallback across volumes.
                do { try manager.linkItem(at: landed, to: target) } catch {
                    try manager.copyItem(at: landed, to: target)
                }
            } catch {
                try? manager.removeItem(at: folder)
                return false
            }
            // The folder is the book now; the part's own record would list it as a book of its own.
            queue.remove(id)
        }
        do { try AudiobookshelfOrigin(sourceId: sourceID.uuidString, item: item).write(to: folder) } catch {
            try? manager.removeItem(at: folder)
            return false
        }
        return true
    }
}

/// Pull on open and push on save for a downloaded Audiobookshelf book, whichever way it was opened:
/// the book's folder carries its own origin. Android's `AudiobookshelfSession` is the same rule set.
@MainActor
public final class AudiobookshelfSession {
    private var gate = AudiobookshelfPushGate()
    private let client: AudiobookshelfClient
    private var progress: ProgressStore?

    /// The account of a saved source, by the source's id. Set by the app, which owns the registry.
    public var accountFor: (String) -> AudiobookshelfAccount? = { _ in nil }

    public init(pins: CertificatePins = .app) {
        client = AudiobookshelfClient(pins: pins)
    }

    /// Deletes the books of one source under the download tree. A book folder has no download record,
    /// so removing the source's downloads never reached it. The item folder goes when it is empty.
    nonisolated public static func removeBooks(of sourceID: UUID, under root: URL) {
        let manager = FileManager.default
        let list = { (url: URL) in (try? manager.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)) ?? [] }
        for itemFolder in list(root) where itemFolder.lastPathComponent.hasPrefix("audiobookshelf-") {
            for book in list(itemFolder) where AudiobookshelfOrigin.read(from: book)?.sourceId == sourceID.uuidString {
                try? manager.removeItem(at: book)
            }
            if list(itemFolder).isEmpty { try? manager.removeItem(at: itemFolder) }
        }
    }

    /// Closes the book's gate at the start of an open: playback begins before the pull ends, and the
    /// gate of an earlier open of the same book must not let a start position through meanwhile.
    public func closeGate(for publicationId: String) { gate.close(publicationId) }

    /// Asks the server where the reader got to, for at most four seconds, and saves what the
    /// merge rules decide. A book with no local record and no answer may not push this session.
    public func opened(
        _ publication: Publication, at url: URL, progress: ProgressStore?
    ) async {
        guard let origin = AudiobookshelfOrigin.read(from: url), let account = accountFor(origin.sourceId),
              let progress
        else { return }
        self.progress = progress
        let local = try? await progress.progress(for: publication.identity)
        let pulled = await AudiobookshelfSync.pull(
            client: client, account: account, origin: origin, identity: publication.identity, local: local)
        if let save = pulled.save { _ = try? await progress.save(save) }
        gate.opened(publication.id, hadLocalRecord: local != nil, pullAnswered: pulled.answered)
    }

    /// Sends a saved listening position, when the book's open allowed it.
    public func saved(_ record: ReadingProgress, at url: URL) async {
        guard gate.mayPush(record.identity.stableID), let origin = AudiobookshelfOrigin.read(from: url),
              let account = accountFor(origin.sourceId)
        else { return }
        let stored = try? await progress?.progress(for: record.identity)
        guard AudiobookshelfSync.mayPush(record, over: stored) else { return }
        _ = await AudiobookshelfSync.push(client: client, account: account, origin: origin, record: record)
    }
}
