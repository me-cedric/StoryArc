public import Foundation

internal import FoundationModels
internal import ReadiumShared

internal import Persistence
internal import StoryArcCore

/// What the recap sheet shows.
enum RecapState: Equatable {
    case idle
    case working
    case done(Recap)
    case failed
}

/// The on-device system language model, as a ``RecapModel``.
///
/// `ebook-reader`, *Story so far*. Each call is a new session, because the model's window is
/// small and a session keeps its history. Any error, a refused prompt included, is one case
/// to the caller: no recap. There is no network call; this is the system model, not Private
/// Cloud Compute.
struct SystemRecapModel: RecapModel {
    /// Whether the device can make a recap now. Anything but `.available` hides the feature.
    static var isAvailable: Bool {
        if case .available = SystemLanguageModel.default.availability { return true }
        return false
    }

    func summarise(_ text: String, step: RecapStep) async throws -> String {
        let instructions = switch step {
        case .part:
            "Summarise this passage of a book in 3 to 5 plain sentences. Say who does what. "
                + "Use only the passage. Answer in the language of the passage, as plain text."
        case .combine:
            "These are summaries of consecutive parts of a book, in order. Write one short "
                + "recap of the story so far in at most 8 sentences. Use only these summaries. "
                + "Answer in the same language, as plain text."
        }
        let session = LanguageModelSession(instructions: instructions)
        return try await session.respond(to: text).content
    }
}

extension EpubReaderModel {

    /// Whether the menu offers the recap: the model is there and the reader is past the start.
    var canRecap: Bool { SystemRecapModel.isAvailable && progression > 0 && opened != nil }

    /// Drops the offer when there is no model or nothing to recap. Called once, at open.
    func prepareRecap() {
        recapOffer = recapOffer && canRecap
    }

    /// Makes the recap of the story up to the current position, or finds the cached one.
    ///
    /// Run from the sheet's `.task`, so closing the sheet cancels it.
    func makeRecap() async {
        guard canRecap, let locator else { recap = .failed; return }
        let fraction = progression
        let store = RecapStore()
        if let cached = store.recap(for: publication.id, at: fraction) {
            recap = .done(cached)
            return
        }
        recap = .working
        // The property itself, not a local copy: see `EpubReaderModel.opened`.
        let (elements, walked) = await Self.elements(in: opened, readingOrder: readingOrder, upTo: locator)
        let before = StorySoFar.text(
            upTo: (TotalProgression.index(of: locator.href.string, in: readingOrder),
                   locator.locations.progression ?? 0),
            in: elements
        )
        let prepared = StorySoFar.prepare(before)
        do {
            let text = try await StorySoFar.recap(chunks: prepared.chunks, model: SystemRecapModel())
            let made = Recap(text: text, isPartial: prepared.isPartial || !walked)
            store.save(made, for: publication.id, at: fraction)
            recap = .done(made)
        } catch is CancellationError {
            recap = .idle
        } catch {
            recap = .failed
        }
    }

    /// The text of the publication from the start, as far as the current resource.
    ///
    /// The walk stops after the first element past the position. That one is kept only to mark
    /// where the element before it ends, and `StorySoFar.text(upTo:in:)` never returns it, nor
    /// any text after the position. `walked` is false when the iterator failed: the text is then
    /// only what was read before the error, and the recap says it is partial.
    nonisolated private static func elements(
        in publication: ReadiumShared.Publication?,
        readingOrder: [String],
        upTo locator: Locator
    ) async -> (elements: [RecapElement], walked: Bool) {
        guard let iterator = publication?.content()?.iterator() else { return ([], true) }
        let chapter = TotalProgression.index(of: locator.href.string, in: readingOrder)
        let position = locator.locations.progression ?? 0
        var elements: [RecapElement] = []
        var walked = true
        do {
            while let element = try await iterator.next() {
                let index = TotalProgression.index(of: element.locator.href.string, in: readingOrder)
                let progression = element.locator.locations.progression
                let past = index > chapter || (index == chapter && (progression ?? 1) >= position)
                if index >= 0, let text = (element as? any TextualContentElement)?.text {
                    elements.append(RecapElement(chapter: index, progression: progression, text: text))
                }
                if past { break }
            }
        } catch {
            walked = false
        }
        return (elements, walked)
    }
}
