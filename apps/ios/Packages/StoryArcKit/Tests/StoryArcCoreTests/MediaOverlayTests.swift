import Foundation
import Testing

@testable import StoryArcCore

/// Mirrors Android's `MediaOverlayTest`, case for case and in the same order.
@Suite("Media overlay")
struct MediaOverlayTests {

    private func smil(_ pars: String, root: String = "seq") -> Data {
        Data("""
        <?xml version="1.0" encoding="UTF-8"?>
        <smil xmlns="http://www.w3.org/ns/SMIL" version="3.0"><body><\(root)>\(pars)</\(root)></body></smil>
        """.utf8)
    }

    private func par(_ text: String, _ audio: String, _ begin: String? = nil, _ end: String? = nil) -> String {
        let clip = (begin.map { " clipBegin=\"\($0)\"" } ?? "") + (end.map { " clipEnd=\"\($0)\"" } ?? "")
        return "<par><text src=\"\(text)\"/><audio src=\"\(audio)\"\(clip)/></par>"
    }

    // MARK: - Clock values

    @Test("Every clock form gives seconds")
    func clockForms() {
        #expect(MediaOverlayParser.clock("0:00:01.500") == 1.5)
        #expect(MediaOverlayParser.clock("1:02:03") == 3723)
        #expect(MediaOverlayParser.clock("02:03.5") == 123.5)
        #expect(MediaOverlayParser.clock("3.5s") == 3.5)
        #expect(MediaOverlayParser.clock("1500ms") == 1.5)
        #expect(MediaOverlayParser.clock("2min") == 120)
        #expect(MediaOverlayParser.clock("1h") == 3600)
        #expect(MediaOverlayParser.clock(" \t3.5s\t ") == 3.5)
        #expect(MediaOverlayParser.clock("\u{00A0}3.5s") == nil)
        #expect(MediaOverlayParser.clock("4") == 4)
        #expect(MediaOverlayParser.clock(" .5 ") == 0.5)
    }

    @Test("A value that is not a clock is refused")
    func clockRefusals() {
        for bad in ["", "abc", "-1s", "1:75:00", "0:00:61", "1.s", "1:2:3:4", "NaN", "1e3", "99999999999s", ":30"] {
            #expect(MediaOverlayParser.clock(bad) == nil, "\(bad)")
        }
    }

    // MARK: - References

    @Test("A reference resolves against the file that holds it")
    func resolves() throws {
        let relative = try #require(MediaOverlayParser.resolve("../ch%201.xhtml#p2", from: "OEBPS/smil/a.smil"))
        #expect(relative.path == "OEBPS/ch 1.xhtml")
        #expect(relative.fragment == "p2")
        let rooted = try #require(MediaOverlayParser.resolve("/OEBPS/a.mp3", from: "OEBPS/smil/a.smil"))
        #expect(rooted.path == "OEBPS/a.mp3")
        #expect(rooted.fragment == nil)
        #expect(MediaOverlayParser.resolve("./x/../y.wav", from: "a.smil")?.path == "y.wav")
    }

    @Test("A reference that leaves the container or names a scheme is refused")
    func resolveRefusals() {
        let refused = [
            "http://x/a.mp3", "file:///a", "data:audio/wav;base64,AA", "../../../a.wav",
            "", "#frag", "\\a", "//host/a", "a%3Ab",
        ]
        for bad in refused {
            #expect(MediaOverlayParser.resolve(bad, from: "OEBPS/smil/a.smil") == nil, "\(bad)")
        }
    }

    // MARK: - The file

    @Test("A file gives its passages in document order")
    func parses() {
        let data = smil(
            par("../ch1.xhtml#s1", "../a.wav", "0:00:00", "0:00:00.4")
                + "<seq>" + par("../ch1.xhtml#s2", "../a.wav", "0.4s", "1s") + "</seq>"
                + par("../ch2.xhtml", "../b.wav")
        )
        let passages = MediaOverlayParser.parse(data, at: "OEBPS/smil/a.smil")
        #expect(passages == [
            OverlayPassage(resource: "OEBPS/ch1.xhtml", fragment: "s1", audio: "OEBPS/a.wav", begin: 0, end: 0.4),
            OverlayPassage(resource: "OEBPS/ch1.xhtml", fragment: "s2", audio: "OEBPS/a.wav", begin: 0.4, end: 1),
            OverlayPassage(resource: "OEBPS/ch2.xhtml", fragment: nil, audio: "OEBPS/b.wav", begin: 0, end: nil),
        ])
    }

    @Test("A prefixed SMIL namespace reads the same")
    func prefixed() {
        let data = Data("""
        <s:smil xmlns:s="http://www.w3.org/ns/SMIL"><s:body><s:par>
        <s:text src="c.xhtml#a"/><s:audio src="a.wav"/></s:par></s:body></s:smil>
        """.utf8)
        #expect(MediaOverlayParser.parse(data, at: "x.smil").count == 1)
    }

    @Test("A document type or an entity refuses the whole file")
    func refusesDocumentType() {
        let body = "<smil><body>" + par("c.xhtml#a", "a.wav") + "</body></smil>"
        let declared = "<!DOCTYPE smil [<!ENTITY x \"y\">]>" + body
        #expect(MediaOverlayParser.parse(Data(declared.utf8), at: "x.smil").isEmpty)
        #expect(MediaOverlayParser.parse(Data(("<!doctype smil>" + body).utf8), at: "x.smil").isEmpty)
        #expect(MediaOverlayParser.parse(Data(("<!ENTITY x 'y'>" + body).utf8), at: "x.smil").isEmpty)
    }

    @Test("A file with a NUL byte or in UTF-16 is refused")
    func refusesWideText() throws {
        let text = "<smil><body>\(par("c.xhtml#a", "a.wav"))</body></smil>"
        let utf16 = try #require(text.data(using: .utf16))
        #expect(MediaOverlayParser.parse(utf16, at: "x.smil").isEmpty)
    }

    @Test("A file over the size cap is refused")
    func refusesOversize() {
        let padded = smil(par("c.xhtml#a", "a.wav")) + Data(repeating: 0x20, count: MediaOverlayParser.maxBytes)
        #expect(MediaOverlayParser.parse(padded, at: "x.smil").isEmpty)
    }

    @Test("A bad passage is dropped and its neighbours stay")
    func dropsBadPassages() {
        let data = smil(
            par("c.xhtml#a", "http://example.invalid/a.mp3")
                + par("c.xhtml#b", "../../../out.wav")
                + par("c.xhtml#c", "a.wav", "zzz")
                + par("c.xhtml#d", "a.wav", "2s", "1s")
                + par("c.xhtml#e", "a.wav", "1s", "1s")
                + "<par><text src=\"c.xhtml#f\"/></par>"
                + "<par><audio src=\"a.wav\"/></par>"
                + par("c.xhtml#ok", "a.wav", "0s", "1s")
        )
        let passages = MediaOverlayParser.parse(data, at: "x.smil")
        #expect(passages.map(\.fragment) == ["ok"])
    }

    @Test("Nesting past the depth cap refuses the file")
    func refusesDeepNesting() {
        let depth = MediaOverlayParser.maxDepth + 1
        let open = String(repeating: "<seq>", count: depth)
        let close = String(repeating: "</seq>", count: depth)
        let nested = open + par("c.xhtml#a", "a.wav") + close
        #expect(MediaOverlayParser.parse(smil(nested), at: "x.smil").isEmpty)
    }

    @Test("A file stops at the passage cap and keeps what it read")
    func capsPassages() {
        let one = "<par><text src=\"a#i\"/><audio src=\"b\"/></par>"
        let data = smil(String(repeating: one, count: MediaOverlayParser.maxPassages + 5))
        #expect(data.count < MediaOverlayParser.maxBytes)
        #expect(MediaOverlayParser.parse(data, at: "x.smil").count == MediaOverlayParser.maxPassages)
    }

    @Test("A file that is not XML gives nothing")
    func notXML() {
        #expect(MediaOverlayParser.parse(Data("<smil><body><par>".utf8), at: "x.smil").isEmpty)
    }

    // MARK: - The track

    private func passage(_ resource: String, _ fragment: String?) -> OverlayPassage {
        OverlayPassage(resource: resource, fragment: fragment, audio: "a.wav", begin: 0, end: 1)
    }

    @Test("The track follows the reading order and drops what has no page")
    func ordersByReadingOrder() {
        let track = MediaOverlayTrack(
            passages: [passage("ch2", "x"), passage("ch1", "a"), passage("ghost", "g"), passage("ch1", "b")],
            readingOrder: ["ch1", "ch2"]
        )
        #expect(track.passages.map(\.fragment) == ["a", "b", "x"])
        #expect(!track.isEmpty)
        #expect(MediaOverlayTrack(passages: [passage("ghost", nil)], readingOrder: ["ch1"]).isEmpty)
    }

    @Test("The track stops at the passage cap")
    func trackCap() {
        let many = (0..<(MediaOverlayParser.maxPassages + 3)).map { passage("ch1", "p\($0)") }
        let track = MediaOverlayTrack(passages: many, readingOrder: ["ch1"])
        #expect(track.passages.count == MediaOverlayParser.maxPassages)
    }

    @Test("Start finds the exact passage, then the resource, then the book")
    func startsFrom() {
        let track = MediaOverlayTrack(
            passages: [passage("ch1", "a"), passage("ch1", "b"), passage("ch2", "c")],
            readingOrder: ["ch1", "ch2"]
        )
        #expect(track.start(resource: "ch1", fragment: "b") == 1)
        #expect(track.start(resource: "ch2", fragment: "nope") == 2)
        #expect(track.start(resource: "ch2", fragment: nil) == 2)
        #expect(track.start(resource: "elsewhere", fragment: nil) == 0)
        #expect(track.start(resource: nil, fragment: nil) == 0)
    }

    @Test("Next and previous stop at the ends")
    func moves() {
        let track = MediaOverlayTrack(passages: [passage("ch1", "a"), passage("ch1", "b")], readingOrder: ["ch1"])
        #expect(track.next(after: 0) == 1)
        #expect(track.next(after: 1) == nil)
        #expect(track.previous(before: 1) == 0)
        #expect(track.previous(before: 0) == nil)
        #expect(track.first(inResource: "ch1") == 0)
        #expect(track.first(inResource: "ch9") == nil)
    }

    @Test("A SMIL entry is recognised by its name")
    func recognisesSmil() {
        #expect(MediaOverlayTrack.isSmil("OEBPS/smil/ch1.smil"))
        #expect(MediaOverlayTrack.isSmil("A.SMIL"))
        #expect(!MediaOverlayTrack.isSmil("OEBPS/ch1.xhtml"))
    }
}
