public import Foundation

// What Komga answers with, of what this app reads. Every field the app can live without has a
// default, and unknown keys are ignored: Komga adds fields, and a decoder that insisted on all
// of them would turn each release into "unexpected response". Android's `KomgaModels.kt` is the
// same set.

extension KeyedDecodingContainer {
    fileprivate func value<T: Decodable>(_ key: Key, _ fallback: T) throws -> T {
        try decodeIfPresent(T.self, forKey: key) ?? fallback
    }
}

public struct KomgaPage<Element: Decodable & Sendable>: Decodable, Sendable {
    public let content: [Element]
    /// Zero-based.
    public let number: Int
    public let last: Bool
    public let totalElements: Int

    public var hasMore: Bool { !last }

    private enum CodingKeys: String, CodingKey { case content, number, last, totalElements }

    public init(content: [Element], number: Int, last: Bool, totalElements: Int) {
        self.content = content
        self.number = number
        self.last = last
        self.totalElements = totalElements
    }

    /// The same page with its rows turned into something else, for a screen that shows only a
    /// name and a cover.
    public func map<Other: Decodable & Sendable>(_ transform: (Element) -> Other) -> KomgaPage<Other> {
        KomgaPage<Other>(content: content.map(transform), number: number, last: last, totalElements: totalElements)
    }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        content = try fields.value(.content, [])
        number = try fields.value(.number, 0)
        last = try fields.value(.last, true)
        totalElements = try fields.value(.totalElements, 0)
    }
}

struct KomgaUser: Decodable {
    let email: String
}

public struct KomgaLibrary: Decodable, Sendable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let unavailable: Bool

    private enum CodingKeys: String, CodingKey { case id, name, unavailable }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(String.self, forKey: .id)
        name = try fields.decode(String.self, forKey: .name)
        unavailable = try fields.value(.unavailable, false)
    }
}

public struct KomgaSeries: Decodable, Sendable, Equatable, Identifiable {
    public let id: String
    public let libraryId: String
    public let name: String
    public let booksCount: Int
    public let booksReadCount: Int
    public let booksInProgressCount: Int
    public let deleted: Bool
    public let metadata: KomgaSeriesMetadata

    /// The title the server curated, or the folder name when it holds none.
    public var title: String { metadata.title.isEmpty ? name : metadata.title }

    private enum CodingKeys: String, CodingKey {
        case id, libraryId, name, booksCount, booksReadCount, booksInProgressCount, deleted, metadata
    }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(String.self, forKey: .id)
        libraryId = try fields.value(.libraryId, "")
        name = try fields.value(.name, "")
        booksCount = try fields.value(.booksCount, 0)
        booksReadCount = try fields.value(.booksReadCount, 0)
        booksInProgressCount = try fields.value(.booksInProgressCount, 0)
        deleted = try fields.value(.deleted, false)
        metadata = try fields.value(.metadata, KomgaSeriesMetadata())
    }
}

public struct KomgaSeriesMetadata: Decodable, Sendable, Equatable {
    public let title: String
    public let summary: String
    public let status: String
    public let publisher: String
    public let ageRating: Int?
    public let language: String
    public let readingDirection: String
    public let genres: [String]
    public let tags: [String]

    init() {
        title = ""; summary = ""; status = ""; publisher = ""; ageRating = nil
        language = ""; readingDirection = ""; genres = []; tags = []
    }

    private enum CodingKeys: String, CodingKey {
        case title, summary, status, publisher, ageRating, language, readingDirection, genres, tags
    }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        title = try fields.value(.title, "")
        summary = try fields.value(.summary, "")
        status = try fields.value(.status, "")
        publisher = try fields.value(.publisher, "")
        ageRating = try fields.decodeIfPresent(Int.self, forKey: .ageRating)
        language = try fields.value(.language, "")
        readingDirection = try fields.value(.readingDirection, "")
        genres = try fields.value(.genres, [])
        tags = try fields.value(.tags, [])
    }
}

public struct KomgaBook: Decodable, Sendable, Equatable, Identifiable {
    public let id: String
    public let seriesId: String
    public let seriesTitle: String
    public let libraryId: String
    public let name: String
    public let number: Int
    public let sizeBytes: Int
    public let deleted: Bool
    public let media: KomgaMedia
    public let metadata: KomgaBookMetadata
    public let readProgress: KomgaReadProgress?

    public var title: String { metadata.title.isEmpty ? name : metadata.title }

    /// Komga could not read this file, so there is nothing to download.
    public var isServable: Bool { media.status == "READY" || media.status == "OUTDATED" }

    private enum CodingKeys: String, CodingKey {
        case id, seriesId, seriesTitle, libraryId, name, number, sizeBytes, deleted, media, metadata, readProgress
    }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(String.self, forKey: .id)
        seriesId = try fields.value(.seriesId, "")
        seriesTitle = try fields.value(.seriesTitle, "")
        libraryId = try fields.value(.libraryId, "")
        name = try fields.value(.name, "")
        number = try fields.value(.number, 0)
        sizeBytes = try fields.value(.sizeBytes, 0)
        deleted = try fields.value(.deleted, false)
        media = try fields.value(.media, KomgaMedia())
        metadata = try fields.value(.metadata, KomgaBookMetadata())
        readProgress = try fields.decodeIfPresent(KomgaReadProgress.self, forKey: .readProgress)
    }
}

public struct KomgaMedia: Decodable, Sendable, Equatable {
    public let status: String
    public let mediaType: String
    public let pagesCount: Int

    init() { status = ""; mediaType = ""; pagesCount = 0 }

    private enum CodingKeys: String, CodingKey { case status, mediaType, pagesCount }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        status = try fields.value(.status, "")
        mediaType = try fields.value(.mediaType, "")
        pagesCount = try fields.value(.pagesCount, 0)
    }
}

public struct KomgaBookMetadata: Decodable, Sendable, Equatable {
    public let title: String
    public let summary: String
    public let number: String
    public let numberSort: Double
    public let releaseDate: String?
    public let authors: [KomgaAuthor]
    public let tags: [String]

    init() {
        title = ""; summary = ""; number = ""; numberSort = 0; releaseDate = nil; authors = []; tags = []
    }

    private enum CodingKeys: String, CodingKey { case title, summary, number, numberSort, releaseDate, authors, tags }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        title = try fields.value(.title, "")
        summary = try fields.value(.summary, "")
        number = try fields.value(.number, "")
        numberSort = try fields.value(.numberSort, 0)
        releaseDate = try fields.decodeIfPresent(String.self, forKey: .releaseDate)
        authors = try fields.value(.authors, [])
        tags = try fields.value(.tags, [])
    }
}

public struct KomgaAuthor: Decodable, Sendable, Equatable {
    public let name: String
    public let role: String

    private enum CodingKeys: String, CodingKey { case name, role }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        name = try fields.decode(String.self, forKey: .name)
        role = try fields.value(.role, "")
    }
}

/// The reader's place in a book. `page` counts from 1.
public struct KomgaReadProgress: Decodable, Sendable, Equatable {
    public let page: Int
    public let completed: Bool
    public let readDate: String
    public let lastModified: String

    private enum CodingKeys: String, CodingKey { case page, completed, readDate, lastModified }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        page = try fields.value(.page, 0)
        completed = try fields.value(.completed, false)
        readDate = try fields.value(.readDate, "")
        lastModified = try fields.value(.lastModified, "")
    }
}

public struct KomgaReadList: Decodable, Sendable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let summary: String
    public let bookIds: [String]
    public let lastModified: String

    private enum CodingKeys: String, CodingKey { case id, name, summary, bookIds, lastModified }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(String.self, forKey: .id)
        name = try fields.decode(String.self, forKey: .name)
        summary = try fields.value(.summary, "")
        bookIds = try fields.value(.bookIds, [])
        lastModified = try fields.value(.lastModified, "")
    }
}

public struct KomgaCollection: Decodable, Sendable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let ordered: Bool
    public let seriesIds: [String]

    private enum CodingKeys: String, CodingKey { case id, name, ordered, seriesIds }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(String.self, forKey: .id)
        name = try fields.decode(String.self, forKey: .name)
        ordered = try fields.value(.ordered, false)
        seriesIds = try fields.value(.seriesIds, [])
    }
}
