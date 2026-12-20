import Foundation
import SwiftUI
import Testing

@testable import SettingsFeature

import Kosync

/// `reading-progress`, "Sync through a KOReader sync server": the Settings section. Android's
/// `Catalogue12KosyncRowsTest` makes the same claims about the sentences.
@MainActor
@Suite("The KOReader sync section")
struct KosyncSettingsSectionTests {

    private static func key(_ value: LocalizedStringKey?) -> String? {
        guard let value else { return nil }
        return Mirror(reflecting: value).children.first { $0.label == "key" }?.value as? String
    }

    @Test("Each state says its own sentence, and idle says nothing")
    func statusSentences() {
        #expect(Self.key(KosyncSettingsSection.statusLine(.idle)) == nil)
        #expect(Self.key(KosyncSettingsSection.statusLine(.reachable)) == "kosync.status.reachable")
        #expect(Self.key(KosyncSettingsSection.statusLine(.unreachable)) == "kosync.status.unreachable")
        #expect(Self.key(KosyncSettingsSection.statusLine(.refused)) == "kosync.status.refused")
    }

    @Test("An address must name a web host")
    func addressNamesAHost() {
        #expect(KosyncSettingsSection.address(" https://sync.example.test:8081 ")?.host() == "sync.example.test")
        #expect(KosyncSettingsSection.address("http://192.168.1.4:5002") != nil)
        #expect(KosyncSettingsSection.address("sync.example.test") == nil)
        #expect(KosyncSettingsSection.address("ftp://sync.example.test") == nil)
        #expect(KosyncSettingsSection.address("http://sync.example.test") == nil)
        #expect(KosyncSettingsSection.address("") == nil)
    }

    /// `koreader-progress-sync` 3.4b: Turn off deletes the stored key, so it asks first. A host
    /// test cannot draw a confirmation dialog, so this reads the source, like
    /// `SourceSwipeActionsTests`.
    @Test("Turn off asks before it deletes the stored key")
    func turnOffAsksFirst() throws {
        var directory = URL(fileURLWithPath: #filePath)
        for _ in 0..<2 { directory.deleteLastPathComponent() }
        let source = directory
            .appendingPathComponent("../Sources/SettingsFeature/KosyncSettingsSection.swift")
            .standardized
        let text = try String(contentsOf: source, encoding: .utf8)
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
        #expect(text.contains("Button(role: .destructive) { isConfirmingOff = true }"))
        #expect(text.contains(".confirmationDialog("), "Turn off does not ask before it acts.")
        #expect(
            text.contains("Text(\"kosync.remove.confirm\", bundle: .module)"),
            "The dialog title must read from the feature's string table, not show its key."
        )
        #expect(text.contains("Button(role: .destructive) { turnOff() }"))
    }
}
