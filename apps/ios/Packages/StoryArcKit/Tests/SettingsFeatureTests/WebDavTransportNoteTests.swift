import Foundation
import SwiftUI
import Testing

@testable import SettingsFeature

import StoryArcCore

/// A WebDAV folder is a network share reached over HTTP, and its detail sentence follows its
/// address: `https` is encrypted, `http` is not. It never claims SMB. Android's
/// `WebDavTransportNoteTest` holds the same table.
@Suite("The source detail states a WebDAV folder's transport")
struct WebDavTransportNoteTests {
    private static let session = ShareTransport(dialect: "SMB 3.1.1", isEncrypted: true)

    private static func key(_ note: LocalizedStringKey?) -> String? {
        guard let note else { return nil }
        return Mirror(reflecting: note).children.first { $0.label == "key" }?.value as? String
    }

    @Test func anHttpsFolderSaysItIsEncryptedAndNamesNoSmbDialect() {
        let note = transportNote(for: .networkShare, transport: nil, locator: "https://ann@nas.example.com/dav")
        #expect(Self.key(note) == "sources.detail.transport.webdav.encrypted")
    }

    @Test func anHttpFolderSaysItIsNotEncrypted() {
        let note = transportNote(for: .networkShare, transport: nil, locator: "http://nas.local/dav")
        #expect(Self.key(note) == "sources.detail.transport.webdav.plain")
    }

    @Test func anSmbShareIsUnchangedByTheAddressRule() {
        let note = transportNote(for: .networkShare, transport: Self.session, locator: "smb://nas/comics")
        #expect(Self.key(note) == "sources.detail.transport.encrypted %@")
        let unreached = transportNote(for: .networkShare, transport: nil, locator: "smb://nas/comics")
        #expect(Self.key(unreached) == "sources.detail.transport.unknown")
    }

    @Test func anotherKindOfSourceStatesNoTransportWhateverItsAddress() {
        #expect(transportNote(for: .opdsCatalog, transport: nil, locator: "https://opds.example.com") == nil)
    }
}
