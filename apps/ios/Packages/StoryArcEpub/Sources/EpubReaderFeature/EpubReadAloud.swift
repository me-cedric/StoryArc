public import Foundation

internal import UIKit

internal import ReadiumNavigator
internal import ReadiumShared

internal import DesignSystem
internal import Playback
public import StoryArcCore

// The book, read out loud — as the reader screen sees it.
//
// `ebook-reader`: speech "begins at the current position, the spoken sentence is
// highlighted, and the page follows", it keeps going when the app is backgrounded, and the
// session "SHALL outlive the screen it was started from".
//
// That last clause is why almost nothing is left in this file. The session used to live on
// ``EpubReaderModel``, so dismissing the reader ended it; it now lives in
// ``ReadAloudCentre``, and what remains here is the half that genuinely needs a screen:
// starting from where the reader is, drawing the sentence, moving the page to it, and
// handing the session over rather than killing it on the way out.
//
// Readium's `PublicationSpeechSynthesizer` still does the part that is genuinely hard:
// walking the publication's content across resource boundaries, splitting it into sentences
// with the publication's own language, and handing back a `Locator` for each one. It also
// owns the `AVAudioSession`, which is why nothing here activates one.
//
// Android's `ReadAloudController` does the same job against the platform engine, and
// `ReadAloudHost` there holds it above the activity for the same reason this holds nothing.

public extension EpubReaderModel {

    /// The group Readium draws the spoken sentence under.
    ///
    /// Its own group, beside `annotations`: the highlight follows the voice and is withdrawn
    /// when the voice stops, and neither of those should disturb a mark the reader made.
    private static var spokenGroup: String { "spoken" }

    /// Starts speaking from where the reader is, and hands the session up.
    ///
    /// The current locator, not the top of the resource. A reader who presses play in the
    /// middle of a chapter means "from here", and starting at the chapter's first paragraph
    /// would make them listen back to what they have read.
    ///
    /// Everything the session will need once this screen is gone goes across in this one
    /// call — including where to write the position, because after it the reader is free to
    /// disappear and the voice is not.
    func startReadAloud(synthetic: Bool = false) {
        // `ebook-reader`, *Narration from media overlays*: narration is the default where it
        // exists, and the synthetic voice stays one row away.
        if let narration, !synthetic, let opened {
            ReadAloudCentre.shared.begin(
                SpokenBook(publication: publication, url: url, chapter: chapterTitle),
                speaking: OverlaySource(narration: narration, in: opened, from: locator),
                recording: SpokenPosition(
                    identity: publication.identity,
                    readingOrder: readingOrder,
                    store: progress
                ),
                drawnBy: self
            )
            return
        }
        guard let speech, let voice, let opened else { return }
        ReadAloudCentre.shared.begin(
            SpokenBook(publication: publication, url: url, chapter: chapterTitle),
            speaking: SpokenSource(speaking: speech, with: voice, in: opened, from: locator),
            recording: SpokenPosition(
                identity: publication.identity,
                readingOrder: readingOrder,
                store: progress
            ),
            drawnBy: self
        )
    }

    /// Pause and play, from the reader's own control.
    ///
    /// The player's, not read-aloud's. `audio-playback` puts every source of spoken audio
    /// behind one session, so the four verbs in this file are the same four the compact bar
    /// and the lock screen reach — there is no second transport left to keep in step.
    func toggleReadAloud() { PlayerCentre.shared.toggle() }

    /// Stops, clears the highlight, and hands the lock screen back.
    func stopReadAloud() { PlayerCentre.shared.end() }

    /// The next sentence, and the one before.
    ///
    /// Sentences rather than chapters: the spec calls it "sentence skip", and a reader
    /// reaching for skip during speech means the sentence they are on, not the chapter. The
    /// player states the same thing as ``SkipUnit/sentence`` — it is the source that decides
    /// what a skip moves, and nothing here has to say so twice.
    func skipSentence(forward: Bool) {
        PlayerCentre.shared.skip(forward ? .forward : .back)
    }
}

extension EpubReaderModel {

    /// Builds the synthesizer once the publication is open, or picks up the one already
    /// speaking this book.
    ///
    /// Called from ``EpubReaderModel/open()``'s tail rather than from `init`: there is no
    /// publication to speak before then, and `PublicationSpeechSynthesizer` refuses to be
    /// constructed for one it cannot extract content from — which is exactly the answer
    /// ``EpubReaderModel/canReadAloud`` needs.
    ///
    /// A fixed-layout EPUB never reaches this reader, and a reflowable one Readium can
    /// extract no content from is left with no control at all: `ebook-reader` says a control
    /// a platform cannot honour is absent rather than empty, and this app does not ship a
    /// play button that refuses.
    func prepareReadAloud(_ opened: ReadiumShared.Publication) async {
        let centre = ReadAloudCentre.shared
        let handover = PlayerCentre.shared.handover(opening: publication.id)

        // One book at a time. `ebook-reader`: opening a different publication "ends the
        // session at a sentence boundary and the position it reached is recorded before the
        // new publication opens" — and the sentence locator the voice is on *is* a sentence
        // boundary, which is what makes ending here honest rather than abrupt. It is asked of
        // the player now, so opening an EPUB while an *audiobook* is playing displaces that
        // too: `audio-playback` allows one session, not one per kind.
        if handover == .displace {
            PlayerCentre.shared.displace()
            // Taken in the same run of the main actor that displaced, so the shell behind this
            // cover never sees a pending word, and a return to this book finds nothing to say.
            // `ebook-reader`: the listener is told *once*. ``VoiceStoppedBanner`` says it.
            voiceStopped = PlayerCentre.shared.takeVoiceStopped()
        }

        // The voice, built beside the synthesizer and handed to it: Readium's engine holds
        // its delegate weakly, so it has to be owned from here until the session takes it.
        // See ``SpokenVoice`` for why the rate is set through a delegate at all.
        let voice = SpokenVoice()
        // Built even when the session being adopted below is already speaking this book:
        // that session has a synthesizer of its own, but the moment a listener ends it this
        // screen is the one holding the play button, and a play button with no engine
        // behind it is the control `ebook-reader` refuses to ship.
        // `voice.makeEngine` rather than `{ AVTTSEngine(delegate: voice) }`: Readium reaches
        // its engine from inside its own task, and a closure written here would carry this
        // method's `@MainActor` into it. See ``SpokenVoice/makeEngine()``.
        speech = PublicationSpeechSynthesizer(
            publication: opened,
            engineFactory: voice.makeEngine
        )
        self.voice = speech == nil ? nil : voice
        // `self.opened`, not the parameter: the same `nonisolated(unsafe)` escape
        // `recordedLocator()` uses to hand Readium's publication to an async call
        // without carrying this method's actor isolation into it.
        canReadAloud = speech != nil ? await Self.isSpeakable(self.opened) : false
        // The recording is the content, so a narrated book needs no extractable text.
        narration = await Narration.open(url)
        hasNarration = narration != nil
        if hasNarration { canReadAloud = true }

        // Adopting is only ever adopting a *voice*: a narrated audiobook never reaches this
        // reader, and if one somehow did there would be no sentence for this screen to draw.
        guard handover == .adopt, centre.speaking == publication.id else { return }
        // The book on screen is the book being spoken. No restart: the reader takes over
        // drawing the sentence the voice is already on, and the voice never notices.
        canReadAloud = true
        centre.adopt(self)
        Task { await centre.redrawSpokenSentence() }
    }

    /// How many resources the walk below crosses looking for something to say, so an
    /// image-only publication with a long reading order does not walk it in full.
    nonisolated private static let resourceBound = 50

    /// Whether this publication has something the synthesizer will say.
    ///
    /// `speech != nil` answered too early: Readium installs a content service on every
    /// reflowable EPUB, so an image-only one answered yes and the control played nothing
    /// when pressed. Android's `SpokenSentences.isSpeakable` is the same walk.
    nonisolated static func isSpeakable(_ publication: ReadiumShared.Publication?) async -> Bool {
        await hasSomethingToSay(publication?.content())
    }

    /// The walk itself, for the first element with text, across at most
    /// ``resourceBound`` resources.
    ///
    /// Any `TextualContentElement`, not only a paragraph: Readium's synthesizer also says
    /// an image's caption or its alternative text, so a book of described images has
    /// something to say and keeps its control.
    nonisolated static func hasSomethingToSay(_ content: (any Content)?) async -> Bool {
        guard let iterator = content?.iterator() else { return false }
        var resources: Set<AnyURL> = []
        while let element = try? await iterator.next() {
            resources.insert(element.locator.href)
            guard resources.count <= resourceBound else { return false }
            if let text = (element as? any TextualContentElement)?.text,
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return true
            }
        }
        return false
    }

    /// Draws the sentence being spoken and brings the page to it.
    ///
    /// Called by ``ReadAloudCentre`` while this reader is the one on screen. When no reader
    /// is, nothing is drawn and nothing needs to be: the voice carries on, and the sentence
    /// is drawn again by whichever reader next adopts the session.
    func drawSpokenSentence(_ sentence: Locator) async {
        guard let navigator else { return }
        (navigator as (any DecorableNavigator)?)?.apply(
            decorations: [
                Decoration(
                    id: "spoken",
                    locator: sentence,
                    // The reader's own accent, at the weight a highlight uses. Underline
                    // rather than a block of colour would compete with the marks the reader
                    // made; a tint at the same weight reads as "this is where the voice is"
                    // without looking like something they can go back to.
                    style: .highlight(
                        tint: UIColor(
                            red: SpokenHighlight.red,
                            green: SpokenHighlight.green,
                            blue: SpokenHighlight.blue,
                            alpha: 1
                        ),
                        isActive: false
                    )
                ),
            ],
            in: Self.spokenGroup
        )
        // The page follows the voice, which is also what keeps this screen's own position
        // record honest: `reading-progress` writes on every navigator move. The session
        // writes for itself as well, because a listener with no reader on screen has no
        // navigator to move — see ``SpokenPosition``.
        _ = await navigator.go(to: sentence, options: NavigatorGoOptions(animated: false))
    }

    /// Takes the spoken highlight off the page when the voice stops.
    func withdrawSpokenHighlight() {
        (navigator as (any DecorableNavigator)?)?.apply(decorations: [], in: Self.spokenGroup)
    }

    /// Called when the screen goes away.
    ///
    /// It lets go of the session; it does not end it. `ebook-reader`: closing the
    /// publication while the voice is speaking leaves speech running and returns the
    /// listener "to whatever they were doing in the app rather than being kept in the book".
    /// This method used to call `stopReadAloud`, and that one line was the whole defect —
    /// leaving the book was leaving the audio.
    ///
    /// A reader that never started a session, or whose session was displaced by another
    /// book, releases nothing: ``ReadAloudCentre/release(_:)`` only lets go of the screen it
    /// is actually being drawn by.
    func detachReadAloud() {
        ReadAloudCentre.shared.release(self)
        speech = nil
        voice = nil
        narration = nil
    }
}
