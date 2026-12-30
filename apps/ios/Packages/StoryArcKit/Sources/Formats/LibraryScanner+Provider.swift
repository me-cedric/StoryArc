public import Foundation
public import StoryArcCore

/// What a folder holds when a storage provider keeps some of it off the device.
///
/// `local-library`, *Items that a provider has not downloaded*: iCloud Drive lists an item it has
/// not downloaded as a hidden `.name.icloud` file, and a listing that skips hidden files drops it,
/// so a folder of comics read as a folder with nothing in it. The walk and the reconcile listing
/// both read a folder through ``contents(of:)``, so they cannot disagree about it.
extension LibraryScanner {
    /// A folder's children, split and ordered the way the walk reads them.
    struct Contents {
        var files: [URL] = []
        var directories: [URL] = []
        /// Items the provider holds and the device does not. Never opened by a scan, because
        /// reading one would make the provider download it.
        var notOnDevice: Set<URL> = []
    }

    /// `.Name.cbz.icloud` is the placeholder of `Name.cbz`. Nil for any other name.
    static func placeholderName(_ name: String) -> String? {
        let suffix = ".icloud"
        guard name.hasPrefix("."), name.hasSuffix(suffix), name.count > suffix.count + 1 else { return nil }
        return String(name.dropFirst().dropLast(suffix.count))
    }

    /// What a directory holds, or nil when it could not be listed at all.
    ///
    /// **The nil is the point.** The `?? []` this replaces is where the one fact that
    /// separates a folder with nothing in it from a folder the app cannot read used to be
    /// spent, and the walk is the only place that still has it.
    static func contents(of directory: URL) -> Contents? {
        guard let children = try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.isDirectoryKey, .isHiddenKey], options: []
        ) else { return nil }

        var listing = Contents()
        var real = Set(children.map(\.lastPathComponent))
        var visible: [URL] = []
        for child in children {
            let name = child.lastPathComponent
            if let item = placeholderName(name) {
                // The real file wins when both exist: the provider is mid-download.
                guard !real.contains(item) else { continue }
                real.insert(item)
                let url = directory.appending(path: item, directoryHint: .notDirectory)
                visible.append(url)
                listing.notOnDevice.insert(url)
            } else if !name.hasPrefix("."), (try? child.resourceValues(forKeys: [.isHiddenKey]))?.isHidden != true {
                visible.append(child)
            }
        }

        // Alphabetical, case-insensitively, so the order matches a file browser's.
        let sorted = visible.sorted {
            $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending
        }
        for child in sorted {
            let isDirectory = (try? child.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory ?? false
            if isDirectory {
                listing.directories.append(child)
            } else {
                if isDataless(child) { listing.notOnDevice.insert(child) }
                listing.files.append(child)
            }
        }
        return listing
    }

    /// True for a file the provider lists under its real name and has not put on the device.
    private static func isDataless(_ url: URL) -> Bool {
        let values = try? url.resourceValues(forKeys: [.ubiquitousItemDownloadingStatusKey])
        return values?.ubiquitousItemDownloadingStatus == .notDownloaded
    }

    /// A row for an item that is not on the device: its name says what it is, and nothing was opened.
    static func placeholderRow(
        _ url: URL,
        seriesHint: String?,
        known: (@Sendable (URL) -> Publication?)?,
        emit: @Sendable (ScanEvent) -> Void
    ) -> Tally {
        guard var row = known?(url) ?? inferredRow(url, seriesHint: seriesHint) else {
            return Tally(found: 0, skipped: 0)
        }
        row.providerState = .notDownloaded
        emit(.found(row))
        return Tally(found: 1, skipped: 0)
    }

    private static let formatsByExtension: [String: PublicationFormat] = [
        "cbz": .cbz, "zip": .cbz, "cbr": .cbr, "rar": .cbr, "cb7": .cb7, "cbt": .cbt,
        "epub": .epub, "pdf": .pdf, "m4b": .m4b, "mp3": .mp3, "flac": .flac, "ogg": .ogg,
    ]

    private static func inferredRow(_ url: URL, seriesHint: String?) -> Publication? {
        guard let format = formatsByExtension[url.pathExtension.lowercased()] else { return nil }
        let guess = FilenameMetadata(filename: url.lastPathComponent, seriesHint: seriesHint)
        return Publication(
            identity: PublicationIdentity(normalizedPath: normalized(url)),
            format: format,
            displayTitle: url.deletingPathExtension().lastPathComponent,
            series: guess.series,
            number: guess.number,
            volume: guess.volume,
            year: guess.year,
            origin: .inferred
        )
    }
}
