public import Foundation

/// One narrated passage of an EPUB 3 media overlay: the text it says and the clip that says it.
///
/// `ebook-reader`, *Narration from media overlays*. A passage is one SMIL `<par>`. Both paths
/// are container paths that have already been resolved and checked to lie inside the
/// publication, so nothing downstream can be pointed at the network or at another file.
///
/// Android's `OverlayPassage` is the same type.
public struct OverlayPassage: Sendable, Equatable {
    /// The text resource, as a container path.
    public let resource: String
    /// The element id inside it, or `nil` for the whole resource.
    public let fragment: String?
    /// The audio resource, as a container path.
    public let audio: String
    /// Seconds into the audio where the clip starts.
    public let begin: Double
    /// Seconds into the audio where it ends, or `nil` to play to the end of the file.
    public let end: Double?

    public init(resource: String, fragment: String?, audio: String, begin: Double, end: Double?) {
        self.resource = resource
        self.fragment = fragment
        self.audio = audio
        self.begin = begin
        self.end = end
    }
}

/// Reads a SMIL media overlay, which is untrusted input.
///
/// The toolkits differ — Readium Swift parses SMIL, Readium Kotlin does not expose it — so both
/// apps read it the same way from the same rules, and the tests match case for case. See the
/// design of `epub-media-overlays`. Android's `MediaOverlayParser` mirrors this.
///
/// A file that is too large, that declares a document type or an entity, that is not UTF-8, or
/// that does not parse is refused whole: the answer is no passages and the book carries on
/// without narration. A passage whose clock or reference is bad is dropped alone.
public enum MediaOverlayParser {

    /// One SMIL file. A real overlay is a few kilobytes for each chapter.
    public static let maxBytes = 1 << 20
    /// Passages for one file, and for the whole book in ``MediaOverlayTrack``.
    public static let maxPassages = 20_000
    /// Element nesting. A crafted file cannot grow the parser's stack past this.
    public static let maxDepth = 64

    /// The passages of one SMIL file, in document order.
    ///
    /// - Parameter path: where the file sits in the container, which its references resolve against.
    public static func parse(_ data: Data, at path: String) -> [OverlayPassage] {
        guard data.count <= maxBytes, !data.contains(0), !declaresDocumentType(data) else { return [] }
        let reader = Reader(base: path)
        let xml = XMLParser(data: data)
        xml.shouldProcessNamespaces = false
        xml.shouldResolveExternalEntities = false
        xml.delegate = reader
        let parsed = xml.parse()
        guard !reader.refused, parsed || reader.capped else { return [] }
        return reader.passages
    }

    /// A SMIL clock value in seconds, or `nil` when it is not one.
    ///
    /// Full (`1:02:03.5`), partial (`02:03.5`) and timecount (`3.5s`, `1500ms`, `2min`, `1h`, or a
    /// bare number of seconds). Negative, non-finite and absurdly long values are refused.
    public static func clock(_ value: String) -> Double? {
        let text = value.trimmingCharacters(in: blanks)
        guard !text.isEmpty else { return nil }
        let seconds: Double?
        if text.contains(":") {
            let parts = text.split(separator: ":", omittingEmptySubsequences: false).map(String.init)
            guard parts.count == 2 || parts.count == 3 else { return nil }
            let head = parts.dropLast()
            guard head.allSatisfy({ !$0.isEmpty && $0.allSatisfy(\.isASCIIDigit) }),
                  let sec = number(parts[parts.count - 1]), sec < 60 else { return nil }
            let units = head.compactMap { Double($0) }
            let minutes = units.last ?? 0
            let hours = parts.count == 3 ? units[0] : 0
            guard minutes < 60 else { return nil }
            seconds = hours * 3600 + minutes * 60 + sec
        } else if text.hasSuffix("ms") {
            seconds = number(String(text.dropLast(2))).map { $0 / 1000 }
        } else if text.hasSuffix("min") {
            seconds = number(String(text.dropLast(3))).map { $0 * 60 }
        } else if text.hasSuffix("h") {
            seconds = number(String(text.dropLast(1))).map { $0 * 3600 }
        } else if text.hasSuffix("s") {
            seconds = number(String(text.dropLast(1)))
        } else {
            seconds = number(text)
        }
        guard let seconds, seconds.isFinite, seconds >= 0, seconds <= 10_000_000 else { return nil }
        return seconds
    }

    /// A reference resolved against the file that holds it.
    ///
    /// The path is percent-decoded and normalised, and must stay inside the container. A scheme,
    /// a backslash, a colon, an empty path or a `..` that climbs out of the root gives `nil`.
    public static func resolve(_ reference: String, from base: String) -> (path: String, fragment: String?)? {
        let hash = reference.firstIndex(of: "#")
        let rawPath = hash.map { String(reference[..<$0]) } ?? reference
        let rawFragment = hash.map { String(reference[reference.index(after: $0)...]) }
        guard !rawPath.isEmpty, let decoded = rawPath.removingPercentEncoding,
              !decoded.contains(":"), !decoded.contains("\\"), !decoded.hasPrefix("//") else { return nil }
        var stack: [Substring] = []
        if !decoded.hasPrefix("/") {
            stack = base.split(separator: "/", omittingEmptySubsequences: true).dropLast()
        }
        for part in decoded.split(separator: "/", omittingEmptySubsequences: true) {
            switch part {
            case ".": continue
            case "..": guard stack.popLast() != nil else { return nil }
            default: stack.append(part)
            }
        }
        guard !stack.isEmpty else { return nil }
        let fragment = rawFragment.flatMap { $0.removingPercentEncoding }.flatMap { $0.isEmpty ? nil : $0 }
        return (stack.joined(separator: "/"), fragment)
    }

    // MARK: - Private

    /// What SMIL trims around a clock value: a space or a tab, and no Unicode space. Android trims the same two.
    private static let blanks = CharacterSet(charactersIn: " \t")

    /// A non-negative decimal with an optional fraction, and nothing else.
    private static func number(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: blanks)
        let sides = trimmed.split(separator: ".", omittingEmptySubsequences: false)
        guard (1...2).contains(sides.count),
              sides.allSatisfy({ $0.allSatisfy(\.isASCIIDigit) }),
              !sides[0].isEmpty || sides.count == 2, !(sides.count == 2 && sides[1].isEmpty) else { return nil }
        return Double(trimmed.hasPrefix(".") ? "0" + trimmed : trimmed)
    }

    /// Whether the text holds a `<!DOCTYPE` or `<!ENTITY` in any case. Refused before the XML
    /// parser sees it, which is what closes entity expansion and external subsets.
    private static func declaresDocumentType(_ data: Data) -> Bool {
        // Latin-1 maps every byte to one character, so ASCII markup is found whatever follows it.
        let lower = (String(data: data, encoding: .isoLatin1) ?? "").lowercased()
        return lower.contains("<!doctype") || lower.contains("<!entity")
    }

    private final class Reader: NSObject, XMLParserDelegate {
        let base: String
        var passages: [OverlayPassage] = []
        var refused = false
        var capped = false
        private var depth = 0
        private var inPar = false
        private var text: (path: String, fragment: String?)?
        private var audio: OverlayClip?

        init(base: String) { self.base = base }

        func parser(
            _ parser: XMLParser, didStartElement name: String, namespaceURI: String?,
            qualifiedName: String?, attributes: [String: String]
        ) {
            depth += 1
            guard depth <= MediaOverlayParser.maxDepth else { refused = true; return parser.abortParsing() }
            switch local(name) {
            case "par":
                inPar = true
                text = nil
                audio = nil
            case "text" where inPar && text == nil:
                text = attributes.first { local($0.key) == "src" }
                    .flatMap { MediaOverlayParser.resolve($0.value, from: base) }
            case "audio" where inPar && audio == nil:
                audio = clip(attributes)
            default: break
            }
        }

        func parser(
            _ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?
        ) {
            depth -= 1
            guard local(name) == "par", inPar else { return }
            inPar = false
            if let text, let audio {
                passages.append(OverlayPassage(
                    resource: text.path, fragment: text.fragment,
                    audio: audio.path, begin: audio.begin, end: audio.end
                ))
                if passages.count >= MediaOverlayParser.maxPassages { capped = true; parser.abortParsing() }
            }
        }

        private func clip(_ attributes: [String: String]) -> OverlayClip? {
            func value(_ key: String) -> String? { attributes.first { local($0.key) == key }?.value }
            guard let src = value("src"), let file = MediaOverlayParser.resolve(src, from: base) else { return nil }
            var begin = 0.0
            if let raw = value("clipBegin") {
                guard let parsed = MediaOverlayParser.clock(raw) else { return nil }
                begin = parsed
            }
            var end: Double?
            if let raw = value("clipEnd") {
                guard let parsed = MediaOverlayParser.clock(raw), parsed > begin else { return nil }
                end = parsed
            }
            return OverlayClip(path: file.path, begin: begin, end: end)
        }

        private func local(_ name: String) -> String {
            name.split(separator: ":").last.map(String.init) ?? name
        }
    }
}

private struct OverlayClip {
    let path: String
    let begin: Double
    let end: Double?
}

private extension Character {
    var isASCIIDigit: Bool { ("0"..."9").contains(self) }
}

/// The passages of a whole book, in reading order, and how to move through them.
///
/// Android's `MediaOverlayTrack` is the same type.
public struct MediaOverlayTrack: Sendable, Equatable {
    public let passages: [OverlayPassage]

    /// - Parameters:
    ///   - passages: every file's passages, in any order.
    ///   - readingOrder: the container paths of the reading order. A passage for a resource outside
    ///     it has no page to show, so it is dropped. The sort is stable: a file's own order holds.
    public init(passages: [OverlayPassage], readingOrder: [String]) {
        let index = Dictionary(readingOrder.enumerated().map { ($1, $0) }, uniquingKeysWith: { first, _ in first })
        let kept = passages.enumerated().compactMap { offset, passage in
            index[passage.resource].map { (rank: $0, offset: offset, passage: passage) }
        }
        self.passages = kept
            .sorted { ($0.rank, $0.offset) < ($1.rank, $1.offset) }
            .prefix(MediaOverlayParser.maxPassages)
            .map(\.passage)
    }

    public var isEmpty: Bool { passages.isEmpty }

    /// Whether a container entry is a SMIL file.
    public static func isSmil(_ entry: String) -> Bool { entry.lowercased().hasSuffix(".smil") }

    /// The passage to start from for a reader at `resource` and, when known, `fragment`.
    ///
    /// The exact passage if it exists, else the first one of that resource, else the first of the
    /// book — a reader on a page with no narration still hears the book from its start.
    public func start(resource: String?, fragment: String?) -> Int {
        guard let resource else { return 0 }
        if let fragment,
           let exact = passages.firstIndex(where: { $0.resource == resource && $0.fragment == fragment }) {
            return exact
        }
        return passages.firstIndex { $0.resource == resource } ?? 0
    }

    /// The passage after `index`, or `nil` at the end of the book.
    public func next(after index: Int) -> Int? { index + 1 < passages.count ? index + 1 : nil }

    /// The passage before `index`, or `nil` at the start.
    public func previous(before index: Int) -> Int? { index > 0 ? index - 1 : nil }

    /// The first passage of a reading-order resource, which is where a chapter row jumps to.
    public func first(inResource resource: String) -> Int? { passages.firstIndex { $0.resource == resource } }
}
