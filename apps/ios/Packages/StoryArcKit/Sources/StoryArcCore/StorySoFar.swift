public import Foundation

/// One piece of a publication's text, with where it sits.
///
/// `chapter` is the index of the resource in the reading order. `progression` is how far into
/// that resource the piece starts, 0...1, or `nil` when the reader could not say.
public struct RecapElement: Sendable, Equatable {
    public let chapter: Int
    public let progression: Double?
    public let text: String

    public init(chapter: Int, progression: Double?, text: String) {
        self.chapter = chapter
        self.progression = progression
        self.text = text
    }
}

/// What the model is asked to do with a text.
public enum RecapStep: Sendable, Equatable {
    /// Summarise a passage of the book.
    case part
    /// Join summaries of earlier passages into one.
    case combine
}

public enum RecapError: Error, Sendable, Equatable {
    /// There was no text before the position.
    case nothingToRecap
}

/// The model behind a recap. The app's implementation is the on-device system model; a test
/// gives a stub. Each call is independent: a model with a small context window gets one
/// passage and no history.
public protocol RecapModel: Sendable {
    func summarise(_ text: String, step: RecapStep) async throws -> String
}

/// The rules of `ebook-reader`, *Story so far*, that need no model. Pure, so the host tests
/// them. Android has no recap, so there is no mirror.
public enum StorySoFar {
    /// The gap after which a book is offered a recap on opening.
    public static let awayInterval: TimeInterval = 7 * 86_400

    /// The most characters in one model call. The system model's window is 4,096 tokens and
    /// holds the instructions and the answer too. 3,000 characters is about 3,000 tokens in
    /// the worst case, CJK text.
    public static let chunkLimit = 3_000

    /// The most chunks kept: the last 60,000 characters. See `design.md`.
    public static let maxChunks = 20

    /// The most rounds of summarising summaries. Each round shrinks the text, so this is a
    /// guard against a model that does not.
    static let maxRounds = 4

    /// Whether the reader was away from the book for seven days or more. `nil`, a book never
    /// read, is not away.
    public static func isAway(since lastRead: Date?, now: Date) -> Bool {
        guard let lastRead else { return false }
        return now.timeIntervalSince(lastRead) >= awayInterval
    }

    /// The text before a position: every element of an earlier chapter, and of the current
    /// chapter those that start before it. An element with no progression in the current
    /// chapter is dropped, since it might be after the position. Elements are in reading order.
    ///
    /// An element ends where the next one starts, or at the end of its chapter when the next is
    /// in a later one. One that crosses the position is cut there, at a word. One whose end is
    /// unknown (the next element has no progression, or there is none) is dropped: it might run
    /// past the position, and no text after the position reaches the model.
    public static func text(
        upTo position: (chapter: Int, progression: Double), in elements: [RecapElement]
    ) -> [String] {
        var kept: [String] = []
        for (index, element) in elements.enumerated() {
            let trimmed = element.text.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            if element.chapter < position.chapter { kept.append(trimmed); continue }
            guard element.chapter == position.chapter, let start = element.progression,
                  start < position.progression else { continue }
            var end: Double?
            if let next = elements.dropFirst(index + 1).first {
                end = next.chapter == element.chapter ? next.progression : 1
            } else if position.progression >= 1 {
                end = 1
            }
            guard let end else { continue }
            if end <= position.progression { kept.append(trimmed); continue }
            let share = (position.progression - start) / (end - start)
            let limit = trimmed.index(trimmed.startIndex, offsetBy: Int(Double(trimmed.count) * share))
            let head = trimmed[..<limit]
            let atWord = limit == trimmed.endIndex || trimmed[limit].isWhitespace
            let cut = atWord ? head : head[..<(head.lastIndex(where: \.isWhitespace) ?? head.startIndex)]
            let text = cut.trimmingCharacters(in: .whitespacesAndNewlines)
            if !text.isEmpty { kept.append(text) }
        }
        return kept
    }

    /// Packs pieces into chunks of at most `limit` characters, joined by a blank line. A piece
    /// that does not fit is cut at whitespace, and a word longer than the limit is cut hard.
    public static func chunks(_ pieces: [String], limit: Int = chunkLimit) -> [String] {
        var result: [String] = []
        var current = ""
        func flush() {
            if !current.isEmpty { result.append(current) }
            current = ""
        }
        for piece in pieces {
            for part in split(piece, limit: limit) {
                if current.isEmpty {
                    current = part
                } else if current.count + 2 + part.count <= limit {
                    current += "\n\n" + part
                } else {
                    flush()
                    current = part
                }
            }
        }
        flush()
        return result
    }

    private static func split(_ text: String, limit: Int) -> [String] {
        var parts: [String] = []
        var rest = Substring(text)
        while rest.count > limit {
            let window = rest.prefix(limit)
            let cut = window.lastIndex(where: \.isWhitespace) ?? window.endIndex
            let head = rest[..<cut]
            // A word as long as the limit has no whitespace to cut at, so cut it hard.
            let end = head.isEmpty ? window.endIndex : cut
            parts.append(String(rest[..<end]))
            rest = rest[end...].drop(while: \.isWhitespace)
        }
        if !rest.isEmpty { parts.append(String(rest)) }
        return parts
    }

    /// The chunks to summarise: the last ``maxChunks``, and whether earlier ones were left out.
    public static func prepare(_ pieces: [String]) -> (chunks: [String], isPartial: Bool) {
        let all = chunks(pieces)
        return (Array(all.suffix(maxChunks)), all.count > maxChunks)
    }

    /// Summarises each chunk, then summarises the summaries until one is left.
    public static func recap(chunks: [String], model: any RecapModel) async throws -> String {
        guard !chunks.isEmpty else { throw RecapError.nothingToRecap }
        var summaries: [String] = []
        for chunk in chunks {
            try Task.checkCancellation()
            summaries.append(try await model.summarise(chunk, step: .part))
        }
        var round = 0
        while summaries.count > 1 {
            try Task.checkCancellation()
            // Past the guard the rest is dropped from the front: the recent part wins.
            let joined = round < maxRounds ? summaries : [summaries.suffix(1).joined()]
            round += 1
            var next: [String] = []
            for chunk in Self.chunks(joined) {
                next.append(try await model.summarise(chunk, step: .combine))
            }
            summaries = next
        }
        return summaries[0]
    }
}
