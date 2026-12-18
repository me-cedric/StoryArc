import Foundation
import Testing

@testable import Catalogue

/// OPDS-PSE: the stream link of an entry, in both dialects.
///
/// `opds-catalog`, *Page streaming*. A link that is not usable is ignored rather than
/// failing the feed: a catalogue is untrusted input, and a bad hint on one entry is not a
/// reason to lose the others.
struct OpdsPageStreamTests {
    private let base = OpdsFixtures.base
    private let relation = "http://vaemendis.net/opds-pse/stream"

    private func atom(_ link: String) throws -> OpdsEntry? {
        let body = """
        <feed xmlns="http://www.w3.org/2005/Atom" xmlns:pse="http://vaemendis.net/opds-pse/ns">
        <title>t</title><entry><title>e</title>\(link)</entry></feed>
        """
        return try OpdsDocument.parse(Data(body.utf8), baseURL: base).publications.first
    }

    private func atomStream(href: String, count: String? = "12") throws -> OpdsPageStream? {
        let attribute = count.map { " pse:count=\"\($0)\"" } ?? ""
        let link = "<link rel=\"\(relation)\" href=\"\(href)\" type=\"image/jpeg\"\(attribute)/>"
        return try atom(link)?.pageStream
    }

    private func json(_ link: String) throws -> OpdsEntry? {
        let body = """
        {"metadata":{"title":"t"},"publications":[{"metadata":{"title":"e"},"links":[\(link)]}]}
        """
        return try OpdsDocument.parse(Data(body.utf8), baseURL: base).publications.first
    }

    private func jsonStream(_ href: String, properties: String = "\"pse:count\": 12") throws -> OpdsPageStream? {
        let link = "{\"rel\":\"\(relation)\",\"href\":\"\(href)\",\"templated\":true,"
            + "\"type\":\"image/jpeg\",\"properties\":{\(properties)}}"
        return try json(link)?.pageStream
    }

    @Test func anAtomStreamLinkGivesItsTemplateAndCount() throws {
        let stream = try atomStream(href: "/pse/7/{pageNumber}?w={maxWidth}")
        #expect(stream?.count == 12)
        #expect(stream?.template.hasSuffix("/pse/7/{pageNumber}?w={maxWidth}") == true)
    }

    @Test func aStreamLinkIsNotAnAcquisition() throws {
        let entry = try atom("<link rel=\"\(relation)\" href=\"/p/{pageNumber}\" pse:count=\"3\"/>")
        #expect(entry?.acquisitions.isEmpty == true)
        #expect(entry?.pageStream?.count == 3)
    }

    @Test func aTemplateWithoutPageNumberIsIgnored() throws {
        #expect(try atomStream(href: "/pse/7/first.jpg") == nil)
    }

    @Test func aMissingZeroOrNegativeCountIsIgnored() throws {
        #expect(try atomStream(href: "/p/{pageNumber}", count: nil) == nil)
        #expect(try atomStream(href: "/p/{pageNumber}", count: "0") == nil)
        #expect(try atomStream(href: "/p/{pageNumber}", count: "-4") == nil)
        #expect(try atomStream(href: "/p/{pageNumber}", count: "many") == nil)
    }

    @Test func aCountOverTheCapIsIgnored() throws {
        #expect(try atomStream(href: "/p/{pageNumber}", count: "10001") == nil)
        #expect(try atomStream(href: "/p/{pageNumber}", count: "10000")?.count == 10_000)
    }

    @Test func anAddressThatIsNotWebIsIgnored() throws {
        #expect(try atomStream(href: "ftp://h/p/{pageNumber}") == nil)
        #expect(try atomStream(href: "file:///p/{pageNumber}") == nil)
    }

    @Test func aJsonStreamLinkGivesItsTemplateAndCount() throws {
        let stream = try jsonStream("/pse/7/{pageNumber}?w={maxWidth}")
        #expect(stream?.count == 12)
        #expect(stream?.template.hasSuffix("/pse/7/{pageNumber}?w={maxWidth}") == true)
    }

    @Test func aJsonStreamLinkIsNotAnAcquisition() throws {
        let link = "{\"rel\":\"\(relation)\",\"href\":\"/p/{pageNumber}\",\"properties\":{\"pse:count\":3}}"
        let entry = try json(link)
        #expect(entry?.acquisitions.isEmpty == true)
        #expect(entry?.pageStream?.count == 3)
    }

    @Test func aJsonCountThatIsNotANumberIsIgnored() throws {
        #expect(try jsonStream("/p/{pageNumber}", properties: "\"pse:count\": \"12\"") == nil)
        #expect(try jsonStream("/p/{pageNumber}", properties: "\"pse:count\": 0") == nil)
        #expect(try jsonStream("/p/{pageNumber}", properties: "\"other\": 1") == nil)
    }

    @Test func aJsonTemplateWithoutPageNumberIsIgnored() throws {
        #expect(try jsonStream("/pse/7/first.jpg") == nil)
    }

    @Test func aPageAddressTakesOnlyIntegersFromTheTemplate() throws {
        let stream = try #require(OpdsPageStream(template: "https://h.test/p/{pageNumber}?w={maxWidth}", count: 5))
        #expect(stream.pageURL(index: 2, maxWidth: 1600)?.absoluteString == "https://h.test/p/2?w=1600")
    }

    @Test func aTemplateWithoutMaxWidthIsUsable() throws {
        let stream = try #require(OpdsPageStream(template: "https://h.test/p/{pageNumber}", count: 5))
        #expect(stream.pageURL(index: 0, maxWidth: 1600)?.absoluteString == "https://h.test/p/0")
    }

    @Test func aPageOutsideTheCountHasNoAddress() throws {
        let stream = try #require(OpdsPageStream(template: "https://h.test/p/{pageNumber}", count: 5))
        #expect(stream.pageURL(index: 5, maxWidth: 1600) == nil)
        #expect(stream.pageURL(index: -1, maxWidth: 1600) == nil)
    }
}
