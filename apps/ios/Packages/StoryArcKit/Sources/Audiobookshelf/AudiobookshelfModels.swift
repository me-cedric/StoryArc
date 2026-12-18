public import Foundation

/// The wire types of the Audiobookshelf API that this app reads. Unknown fields are ignored.
/// Android's `AudiobookshelfModels.kt` mirrors them.
struct AbsLogin: Decodable { let user: AbsUser }
struct AbsUser: Decodable { let username: String?; let token: String? }
struct AbsLibraries: Decodable { let libraries: [AbsLibrary]? }

public struct AbsLibrary: Decodable, Sendable, Equatable {
    public let id: String
    public let name: String
    public let mediaType: String

    public init(id: String, name: String = "", mediaType: String = "") {
        self.id = id
        self.name = name
        self.mediaType = mediaType
    }

    /// A podcast library is not listed.
    public var isBooks: Bool { mediaType == "book" }

    private enum CodingKeys: String, CodingKey { case id, name, mediaType }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        id = try values.decode(String.self, forKey: .id)
        name = try values.decodeIfPresent(String.self, forKey: .name) ?? ""
        mediaType = try values.decodeIfPresent(String.self, forKey: .mediaType) ?? ""
    }
}

public struct AbsPage: Decodable, Sendable, Equatable {
    public let results: [AbsItem]
    public let total: Int

    private enum CodingKeys: String, CodingKey { case results, total }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        results = try values.decodeIfPresent([AbsItem].self, forKey: .results) ?? []
        total = try values.decodeIfPresent(Int.self, forKey: .total) ?? 0
    }
}

public struct AbsItem: Decodable, Sendable, Equatable {
    public let id: String
    public let media: AbsMedia

    public var title: String { media.metadata.title }
    public var author: String? { media.metadata.authorName }
    public var narrator: String? { media.metadata.narratorName }
}

public struct AbsMedia: Decodable, Sendable, Equatable {
    public let metadata: AbsMetadata
    public let duration: Double?
    public let audioFiles: [AbsAudioFile]
    public let chapters: [AbsChapter]

    private enum CodingKeys: String, CodingKey { case metadata, duration, audioFiles, chapters }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        metadata = try values.decodeIfPresent(AbsMetadata.self, forKey: .metadata) ?? AbsMetadata()
        duration = try values.decodeIfPresent(Double.self, forKey: .duration)
        audioFiles = try values.decodeIfPresent([AbsAudioFile].self, forKey: .audioFiles) ?? []
        chapters = try values.decodeIfPresent([AbsChapter].self, forKey: .chapters) ?? []
    }
}

public struct AbsMetadata: Decodable, Sendable, Equatable {
    public let title: String
    public let authorName: String?
    public let narratorName: String?

    init() {
        title = ""
        authorName = nil
        narratorName = nil
    }

    private enum CodingKeys: String, CodingKey { case title, authorName, narratorName }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        title = try values.decodeIfPresent(String.self, forKey: .title) ?? ""
        authorName = try values.decodeIfPresent(String.self, forKey: .authorName)
        narratorName = try values.decodeIfPresent(String.self, forKey: .narratorName)
    }
}

public struct AbsAudioFile: Decodable, Sendable, Equatable {
    public let index: Int
    public let ino: String
    public let duration: Double
    public let filename: String

    private enum CodingKeys: String, CodingKey { case index, ino, duration, metadata }
    private struct FileMetadata: Decodable { let filename: String? }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        index = try values.decodeIfPresent(Int.self, forKey: .index) ?? 0
        ino = try values.decode(String.self, forKey: .ino)
        duration = try values.decodeIfPresent(Double.self, forKey: .duration) ?? 0
        filename = try values.decodeIfPresent(FileMetadata.self, forKey: .metadata)?.filename ?? ""
    }
}

/// A chapter, in seconds from the start of the whole book.
public struct AbsChapter: Decodable, Sendable, Equatable {
    public let id: Int
    public let start: Double
    public let end: Double
    public let title: String

    private enum CodingKeys: String, CodingKey { case id, start, end, title }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        id = try values.decodeIfPresent(Int.self, forKey: .id) ?? 0
        start = try values.decode(Double.self, forKey: .start)
        end = try values.decode(Double.self, forKey: .end)
        title = try values.decodeIfPresent(String.self, forKey: .title) ?? ""
    }
}

/// What the server holds for one book. `lastUpdate` is milliseconds since 1970.
public struct AbsProgress: Decodable, Sendable, Equatable {
    public let currentTime: Double
    public let duration: Double
    public let isFinished: Bool
    public let lastUpdate: Int64

    public init(currentTime: Double, duration: Double = 0, isFinished: Bool = false, lastUpdate: Int64 = 0) {
        self.currentTime = currentTime
        self.duration = duration
        self.isFinished = isFinished
        self.lastUpdate = lastUpdate
    }

    private enum CodingKeys: String, CodingKey { case currentTime, duration, isFinished, lastUpdate }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        currentTime = try values.decodeIfPresent(Double.self, forKey: .currentTime) ?? 0
        duration = try values.decodeIfPresent(Double.self, forKey: .duration) ?? 0
        isFinished = try values.decodeIfPresent(Bool.self, forKey: .isFinished) ?? false
        lastUpdate = try values.decodeIfPresent(Int64.self, forKey: .lastUpdate) ?? 0
    }
}
