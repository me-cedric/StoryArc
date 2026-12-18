public import Foundation

/// One file or folder of a WebDAV listing. `path` is the server path, decoded, with no trailing slash.
public struct WebDavEntry: Sendable, Equatable {
    public let name: String
    public let path: String
    public let isDirectory: Bool
    public let length: Int64

    public init(name: String, path: String, isDirectory: Bool, length: Int64) {
        self.name = name
        self.path = path
        self.isDirectory = isDirectory
        self.length = length
    }
}

/// The `207 Multi-Status` answer to a `PROPFIND`, as entries.
///
/// The answer is untrusted input. It is refused when it declares a DOCTYPE or an entity, which
/// is how entities, external or internal, get in; when it nests deeper than ``maxDepth``; and
/// when it holds more than ``maxEntries`` entries. An `href` that names another host, or a path
/// that is not a direct child of the folder asked for, is dropped rather than followed.
/// Android's `WebDavListing` is the same parse with the same limits.
enum WebDavListing {
    static let maxEntries = 5_000
    static let maxDepth = 32
    private static let maxText = 4_096

    static func parse(_ body: Data, folder: String, origin: OpdsOrigin) throws -> [WebDavEntry] {
        // Refused before the parser sees it. A declaration is the only way an entity gets in,
        // and nothing a server legitimately sends here has one.
        let head = body.prefix(64 * 1024)
        let lowered = (String(bytes: head, encoding: .isoLatin1) ?? "").lowercased()
        if lowered.contains("<!doctype") || lowered.contains("<!entity") { throw WebDavError.hostile }

        let reader = Reader(folder: folder.hasSuffix("/") ? String(folder.dropLast()) : folder, origin: origin)
        let parser = XMLParser(data: body)
        parser.shouldProcessNamespaces = true
        parser.shouldResolveExternalEntities = false
        parser.delegate = reader
        guard parser.parse(), !reader.refused else { throw WebDavError.hostile }
        return reader.found
    }

    private final class Reader: NSObject, XMLParserDelegate {
        let folder: String
        let origin: OpdsOrigin
        var found: [WebDavEntry] = []
        var refused = false

        private var depth = 0
        private var text = ""
        private var href: String?
        private var collection = false
        private var length: Int64 = 0
        private var status = ""
        private var propCollection = false
        private var propLength: Int64 = 0

        init(folder: String, origin: OpdsOrigin) {
            self.folder = folder
            self.origin = origin
        }

        func refuse(_ parser: XMLParser) {
            refused = true
            parser.abortParsing()
        }

        func parser(_ parser: XMLParser, foundInternalEntityDeclarationWithName name: String, value: String?) {
            refuse(parser)
        }

        func parser(
        _ parser: XMLParser,
        foundExternalEntityDeclarationWithName name: String,
        publicID: String?,
        systemID: String?
    ) {
            refuse(parser)
        }

        func parser(
            _ parser: XMLParser, didStartElement name: String, namespaceURI: String?,
            qualifiedName: String?, attributes: [String: String] = [:]
        ) {
            depth += 1
            if depth > WebDavListing.maxDepth { return refuse(parser) }
            text = ""
            switch name {
            case "response": href = nil; collection = false; length = 0
            case "propstat": status = ""; propCollection = false; propLength = 0
            case "collection": propCollection = true
            default: break
            }
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) {
            if text.count < WebDavListing.maxText { text += string }
        }

        func parser(
            _ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?
        ) {
            depth -= 1
            let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
            switch name {
            case "href": if href == nil { href = value }
            case "getcontentlength": propLength = max(0, Int64(value) ?? 0)
            case "status": status = value
            case "propstat":
                if status.contains(" 200") {
                    collection = collection || propCollection
                    length = max(length, propLength)
                }
            case "response":
                if let entry = entry() { found.append(entry) }
                if found.count > WebDavListing.maxEntries { refuse(parser) }
            default: break
            }
            text = ""
        }

        /// The entry for one response, or nil for the folder itself and anything not inside it.
        private func entry() -> WebDavEntry? {
            guard let href, let url = URL(string: href) else { return nil }
            if url.host != nil, OpdsOrigin(url: url) != origin { return nil }
            var path = url.path(percentEncoded: false)
            if path.hasSuffix("/") { path.removeLast() }
            if path.split(separator: "/").contains(where: { $0 == ".." || $0 == "." }) { return nil }
            let prefix = folder + "/"
            guard path.hasPrefix(prefix) else { return nil }
            let name = String(path.dropFirst(prefix.count))
            guard !name.isEmpty, !name.contains("/") else { return nil }
            return WebDavEntry(name: name, path: path, isDirectory: collection, length: collection ? 0 : length)
        }
    }
}
