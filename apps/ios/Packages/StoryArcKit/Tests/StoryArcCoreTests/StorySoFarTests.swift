import Foundation
import Testing

@testable import StoryArcCore

/// `ebook-reader`, *Story so far*: the rules that do not need a model.
@Suite("Story so far")
struct StorySoFarTests {
    private let now = Date(timeIntervalSince1970: 1_781_524_800)

    @Test("Away means seven days or more, and never for a book not yet read")
    func gap() {
        #expect(StorySoFar.isAway(since: now.addingTimeInterval(-7 * 86_400), now: now))
        #expect(StorySoFar.isAway(since: now.addingTimeInterval(-30 * 86_400), now: now))
        #expect(!StorySoFar.isAway(since: now.addingTimeInterval(-7 * 86_400 + 1), now: now))
        #expect(!StorySoFar.isAway(since: nil, now: now))
        #expect(!StorySoFar.isAway(since: now.addingTimeInterval(3_600), now: now))
    }

    private func element(_ chapter: Int, _ progression: Double?, _ text: String) -> RecapElement {
        RecapElement(chapter: chapter, progression: progression, text: text)
    }

    @Test("Text stops before the position and never includes anything after it")
    func upTo() {
        let elements = [
            element(0, 0.0, "a"), element(0, 0.5, "b"),
            element(1, 0.0, "c"), element(1, 0.4, "d"), element(1, 0.5, "e"), element(1, nil, "n"),
            element(1, 0.9, "f"), element(2, 0.0, "g"),
        ]
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0.5), in: elements) == ["a", "b", "c", "d"])
        #expect(StorySoFar.text(upTo: (chapter: 0, progression: 0), in: elements).isEmpty)
        #expect(StorySoFar.text(upTo: (chapter: 2, progression: 1), in: elements).contains("g"))
    }

    @Test("An element that crosses the position is cut there, and dropped when its end is unknown")
    func crossing() {
        let crossing = element(1, 0.4, "alpha beta gamma delta")
        let next = element(1, 0.8, "next")
        // Half way through the element: the first half, cut at a word.
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0.6), in: [crossing, next]) == ["alpha beta"])
        // The next element starts in a later chapter: the element runs to the end of its own.
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0.9), in: [crossing, element(2, 0, "z")])
            == ["alpha beta gamma"])
        // No end is known: nothing of the element reaches the model.
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0.6), in: [crossing]).isEmpty)
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0.6), in: [crossing, element(1, nil, "n")]).isEmpty)
    }

    @Test("Blank elements are dropped")
    func blank() {
        let elements = [element(0, 0, "  \n"), element(0, 0.1, " x ")]
        #expect(StorySoFar.text(upTo: (chapter: 1, progression: 0), in: elements) == ["x"])
    }

    @Test("Chunks respect the limit and keep every word in order")
    func chunking() {
        let pieces = ["one two three", "four five", String(repeating: "w ", count: 30)]
        let chunks = StorySoFar.chunks(pieces, limit: 20)
        #expect(chunks.allSatisfy { $0.count <= 20 })
        let words = chunks.joined(separator: " ").split(whereSeparator: \.isWhitespace)
        #expect(words == pieces.joined(separator: " ").split(whereSeparator: \.isWhitespace))
        #expect(StorySoFar.chunks(["short"], limit: 20) == ["short"])
        #expect(StorySoFar.chunks([], limit: 20).isEmpty)
    }

    @Test("A word longer than the limit is cut rather than lost")
    func longWord() {
        let chunks = StorySoFar.chunks([String(repeating: "x", count: 25)], limit: 10)
        #expect(chunks.map(\.count) == [10, 10, 5])
    }

    @Test("Only the most recent chunks are kept, and the result says so")
    func bound() {
        let few = StorySoFar.prepare(["a", "b"])
        #expect(few.isPartial == false)
        let many = StorySoFar.prepare((0..<50).map { _ in String(repeating: "x ", count: StorySoFar.chunkLimit / 2) })
        #expect(many.chunks.count == StorySoFar.maxChunks)
        #expect(many.isPartial)
    }

    /// Records what it was asked and answers with a short tag.
    private actor Stub: RecapModel {
        var calls: [(String, RecapStep)] = []
        var failing = false
        func summarise(_ text: String, step: RecapStep) async throws -> String {
            calls.append((text, step))
            if failing { throw StubError.refused }
            return "S\(calls.count)"
        }
        func fail() { failing = true }
    }
    private enum StubError: Error { case refused }

    @Test("One chunk is summarised once")
    func single() async throws {
        let model = Stub()
        let result = try await StorySoFar.recap(chunks: ["only"], model: model)
        #expect(result == "S1")
        #expect(await model.calls.map(\.1) == [.part])
    }

    @Test("Many chunks are summarised, then the summaries are summarised")
    func mapReduce() async throws {
        let model = Stub()
        let result = try await StorySoFar.recap(chunks: ["a", "b", "c"], model: model)
        let calls = await model.calls
        #expect(calls.prefix(3).map(\.1) == [.part, .part, .part])
        #expect(calls.dropFirst(3).allSatisfy { $0.1 == .combine })
        #expect(calls[3].0.contains("S1") && calls[3].0.contains("S3"))
        #expect(result == "S\(calls.count)")
    }

    @Test("A refusal reaches the caller")
    func refusal() async {
        let model = Stub()
        await model.fail()
        await #expect(throws: StubError.self) {
            try await StorySoFar.recap(chunks: ["a", "b"], model: model)
        }
    }

    @Test("Nothing to recap is an error, not an empty answer")
    func empty() async {
        await #expect(throws: RecapError.self) {
            try await StorySoFar.recap(chunks: [], model: Stub())
        }
    }

    /// Never shrinks the text.
    private struct Verbose: RecapModel {
        func summarise(_ text: String, step: RecapStep) async throws -> String {
            String(repeating: "x ", count: StorySoFar.chunkLimit / 2 - 1)
        }
    }

    @Test("A model that does not shorten the text still ends")
    func terminates() async throws {
        let chunks = (0..<StorySoFar.maxChunks).map { "chunk \($0)" }
        let result = try await StorySoFar.recap(chunks: chunks, model: Verbose())
        #expect(!result.isEmpty)
    }
}
