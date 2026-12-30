import Foundation
import Testing

@testable import LibraryFeature

/// A picked folder is added as a folder, whatever state the picker was in when it answered.
///
/// `pickingLocalLibrary` used to route on the pick it read inside `onCompletion`. The sheet's
/// dismissal clears that pick, and when SwiftUI reports the answer after the dismissal the
/// pick is `nil`, so a folder fell through to the single-file importer and the reader saw
/// "Cannot open this file". The route now follows what was picked, and the pick only hints.
@Suite("A picked directory is always a folder")
struct LocalPickRoutingTests {

    @Test("A directory routes to folder whether or not the pick is still set")
    func directoryIsAFolder() {
        #expect(LocalPick.route(asked: .folder, isDirectory: true) == .folder)
        #expect(LocalPick.route(asked: nil, isDirectory: true) == .folder)
    }

    @Test("A directory never routes to the file importer, even when a file was asked for")
    func directoryNeverReachesImport() {
        #expect(LocalPick.route(asked: .file, isDirectory: true) == .folder)
    }

    @Test("A file routes to import")
    func fileIsImported() {
        #expect(LocalPick.route(asked: .file, isDirectory: false) == .file)
        #expect(LocalPick.route(asked: nil, isDirectory: false) == .file)
    }

    @Test("A file picked when a folder was asked for is still only copied")
    func fileUnderFolderAskIsCopied() {
        #expect(LocalPick.route(asked: .folder, isDirectory: false) == .file)
    }
}
