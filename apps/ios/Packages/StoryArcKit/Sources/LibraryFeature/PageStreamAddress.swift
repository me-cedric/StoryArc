public import Foundation

public import Catalogue
public import Formats
public import StoryArcCore

/// The address a streamed comic is opened and re-opened by.
///
/// The reader keeps a publication's address and opens it again from that string, so the
/// stream has to be an address. `storyarc-pse://stream?count=N&template=…` holds everything a
/// page needs and nothing else, and it is also the identity local progress is kept under.
public enum PageStreamAddress {
    public static let scheme = "storyarc-pse"

    /// The width asked of the server for each page, until the reader supplies one.
    static let maxWidth = 1600

    public static func make(_ stream: OpdsPageStream) -> URL? {
        var parts = URLComponents()
        parts.scheme = scheme
        parts.host = "stream"
        parts.queryItems = [
            URLQueryItem(name: "count", value: String(stream.count)),
            URLQueryItem(name: "template", value: stream.template),
        ]
        return parts.url
    }

    public static func stream(from address: URL) -> OpdsPageStream? {
        guard address.scheme == scheme,
              let items = URLComponents(url: address, resolvingAgainstBaseURL: false)?.queryItems,
              let count = items.first(where: { $0.name == "count" })?.value.flatMap(Int.init),
              let template = items.first(where: { $0.name == "template" })?.value
        else { return nil }
        return OpdsPageStream(template: template, count: count)
    }

    /// Teaches `ComicArchiveOpener` this scheme. Called once by the app, with the transport
    /// that carries the catalogue's credential and pins.
    public static func register(transport: SourceRangeTransport) {
        ComicArchiveOpener.registerArchive(scheme: scheme) { address in
            guard let stream = stream(from: address) else { throw ComicArchiveError.unrecognisedContainer }
            return PageStreamArchive(pageCount: stream.count) { index in
                guard let url = stream.pageURL(index: index, maxWidth: maxWidth) else {
                    throw ComicArchiveError.unreadable
                }
                return try await transport.page(url)
            }
        }
    }
}
