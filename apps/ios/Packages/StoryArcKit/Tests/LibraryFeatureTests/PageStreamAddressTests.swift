import Foundation
import Testing

import Catalogue
import Formats
@testable import LibraryFeature

/// An OPDS-PSE stream as an address: the string the reader opens and re-opens a comic by.
@Suite("The address of a page stream")
struct PageStreamAddressTests {
    private let stream = OpdsPageStream(
        template: "https://h.example/pse/7/{pageNumber}?w={maxWidth}&k=a b&x=1", count: 9
    )!

    @Test func anAddressRoundTrips() throws {
        let address = try #require(PageStreamAddress.make(stream))
        #expect(PageStreamAddress.stream(from: address) == stream)
    }

    @Test func anotherSchemeIsNotAStream() throws {
        #expect(PageStreamAddress.stream(from: try #require(URL(string: "https://h.example/a.cbz"))) == nil)
    }

    @Test func anAddressWithABadCountOrTemplateIsNotAStream() throws {
        let noTemplate = try #require(URL(string: "storyarc-pse://stream?count=3"))
        let zero = try #require(URL(string: "storyarc-pse://stream?count=0&template=https://h/p/%7BpageNumber%7D"))
        let foreign = try #require(
            URL(string: "storyarc-pse://stream?count=3&template=file:///p/%7BpageNumber%7D")
        )
        #expect(PageStreamAddress.stream(from: noTemplate) == nil)
        #expect(PageStreamAddress.stream(from: zero) == nil)
        #expect(PageStreamAddress.stream(from: foreign) == nil)
    }

    @Test func theOpenedArchiveHasThePagesOfTheCount() async throws {
        let transport = SourceRangeTransport(pins: CertificatePins(), credentials: nil, sources: { [] })
        PageStreamAddress.register(transport: transport)
        let archive = try await ComicArchiveOpener.open(fileAt: try #require(PageStreamAddress.make(stream)))
        #expect(archive.pages.count == 9)
    }
}
