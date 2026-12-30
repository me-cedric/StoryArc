import Foundation
import Testing

/// `device-walk-fixes-and-activity`: the KOReader sync row sits in the Sync section.
///
/// A KOReader server holds no books, only reading positions, so it is a place to sync to and
/// not a library. It had been a lone row under the libraries' footnote, which read like a
/// leftover. Android's `SourcesGroup` already draws `KosyncRows` straight after `SyncRows`.
@Suite("The KOReader sync row")
struct KosyncRowPlacementTests {

    private func source(_ name: String) throws -> String {
        var directory = URL(fileURLWithPath: #filePath)
        for _ in 0..<2 { directory.deleteLastPathComponent() }
        let url = directory.appendingPathComponent("../Sources/SettingsFeature/\(name)").standardized
        return try String(contentsOf: url, encoding: .utf8)
            .split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    @Test("It is a row of the Sync section")
    func insideSync() throws {
        let sync = try source("SyncSettingsSection.swift")
        let header = try #require(sync.range(of: "} header: { Text(\"sync.title\""))
        let row = try #require(sync.range(of: "List { KosyncSettingsSection() }"))
        #expect(row.lowerBound < header.lowerBound, "The KOReader row is not inside the Sync section's rows.")
    }

    @Test("The libraries screen no longer draws it as a section of its own")
    func notBelowTheLibraries() throws {
        #expect(!(try source("SourcesSettings.swift")).contains("KosyncSettingsSection"))
    }
}
