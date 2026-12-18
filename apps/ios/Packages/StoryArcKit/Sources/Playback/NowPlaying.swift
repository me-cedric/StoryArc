public import Foundation

#if os(iOS)
internal import MediaPlayer
#endif

/// What the lock screen says, and what its buttons reach.
///
/// **One of these, driven by ``PlayerCentre``, so both sources feed the same lock screen.**
/// `audio-playback` asks for the system's own controls to show "the cover, the publication,
/// the chapter, the elapsed and total time" and to "drive the same session, so using them
/// keeps the app's own surface in step" — and `ebook-reader` asks for exactly the same thing
/// for a synthesised voice. Two publishers would be two chances to disagree.
///
/// **The elapsed and total time are published only where they exist**, which is the same
/// rule the compact bar follows. A narrated file has a duration; a synthesised voice does
/// not, and `design.md` is explicit that a read-aloud session "shows position without a
/// total rather than inventing one". Publishing a zero duration is not neutral here: it
/// draws a scrubber pinned at the end of a bar that a listener can then drag.
///
/// The targets are added once for the life of the object rather than once per session —
/// `addTarget` appends, so wiring per play gave a listener who had started five books five
/// handlers on every button.
@MainActor
public final class NowPlaying {

    private weak var centre: PlayerCentre?
    private var isWired = false

    #if os(iOS)
    /// The artwork for the book being played, and which book it was drawn for.
    ///
    /// Cached because ``publish()`` runs on every change a listener could see — four times a
    /// second while the clock moves — and rendering a 512-square image that often would burn a
    /// battery to redraw a picture that cannot have changed. Keyed by the book so a second book
    /// cannot inherit the first's cover.
    private var artwork: (bookID: String, image: MPMediaItemArtwork)?
    #endif

    public init(publishing centre: PlayerCentre) {
        self.centre = centre
    }

    /// Puts what is playing on the lock screen and in Control Centre.
    public func publish() {
        #if os(iOS)
        guard let centre, let fields = NowPlayingFields.of(centre) else { return }
        wire()

        var info: [String: Any] = [
            MPMediaItemPropertyTitle: fields.title,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
            MPNowPlayingInfoPropertyPlaybackRate: fields.rate,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: fields.defaultRate,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: fields.elapsed,
        ]
        if let detail = fields.detail { info[MPMediaItemPropertyArtist] = detail }
        // Only when it is known. See the type's note: a zero here is a scrubber, not a
        // blank.
        if let total = fields.total { info[MPMediaItemPropertyPlaybackDuration] = total }
        // The same picture the player draws, never a glyph. `audio-playback`: "a lock screen
        // showing a headphones symbol is the one place a listener looks for an hour."
        if let art = art(for: centre) { info[MPMediaItemPropertyArtwork] = art }

        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        MPNowPlayingInfoCenter.default().playbackState = centre.isPlaying ? .playing : .paused
        #endif
    }

    /// Takes the book off the lock screen when the session ends.
    ///
    /// The cached artwork goes with it, so a second book cannot start under the first's cover.
    ///
    /// `audio-playback` requires the end of a book to withdraw the media controls "rather
    /// than offering to play a book that has run out of words".
    public func clear() {
        #if os(iOS)
        artwork = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        MPNowPlayingInfoCenter.default().playbackState = .stopped
        let commands = MPRemoteCommandCenter.shared()
        for command in [
            commands.playCommand, commands.pauseCommand, commands.togglePlayPauseCommand,
            commands.skipBackwardCommand, commands.skipForwardCommand,
            commands.nextTrackCommand, commands.previousTrackCommand,
            commands.changePlaybackPositionCommand,
        ] {
            command.isEnabled = false
        }
        #endif
    }

    #if os(iOS)
    /// The artwork for what is playing, drawn once per book.
    ///
    /// The bytes come from ``PlayerCentre/onArtwork``, which the app wires to the very view the
    /// full player draws — so the lock screen and the screen are the same picture rather than
    /// two treatments that have to be kept in step.
    ///
    /// `MPMediaItemArtwork`'s request handler is asked for a size and hands back the one image
    /// at every one of them: the system scales a 512-square bitmap down far better than it
    /// scales a small one up, and re-rendering per requested size would mean holding a SwiftUI
    /// renderer alive inside a callback the system makes whenever it likes.
    private func art(for centre: PlayerCentre) -> MPMediaItemArtwork? {
        guard let book = centre.book else { return nil }
        if let artwork, artwork.bookID == book.id { return artwork.image }
        guard let data = centre.onArtwork?(book), let image = UIImage(data: data) else { return nil }
        let art = Self.artwork(image)
        artwork = (book.id, art)
        return art
    }

    /// Wraps an image as artwork, deliberately **off** this object's isolation.
    ///
    /// `MPMediaItemArtwork` calls its request handler on `MPNowPlayingInfoCenter`'s own
    /// `accessQueue`, whenever the system wants the picture at a size — and a closure written
    /// inside this `@MainActor` type inherits that isolation. So the first publish tripped
    /// `swift_task_checkIsolated` and the process died on `EXC_BREAKPOINT` inside
    /// `-[MPMediaItemArtwork jpegDataWithSize:]`, on a dispatch queue that has never heard of
    /// an actor.
    ///
    /// **`pnpm check` exits 0 on it, and this is the second instance in this codebase.**
    /// `design.md` records the identical trap for Readium's `EngineFactory`, and its general
    /// lesson holds here word for word: the compile-and-unit-test gate cannot see actor
    /// isolation at a boundary a library crosses on its own schedule. `nonisolated` is the same
    /// remedy — a `static` method reference rather than a closure inheriting the enclosing
    /// actor.
    ///
    /// The image is captured rather than the bytes so the picture is decoded once, on the main
    /// actor, instead of on every size the system asks for.
    nonisolated private static func artwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }

    /// Wires the buttons once, and enables the right ones for this session.
    ///
    /// **Which buttons depends on what the source can do, not on which source it is.** A
    /// narrated book gets skip-by-seconds and a scrubber; a synthesised voice gets
    /// sentence skip and no scrubber, because it has no seconds to scrub through. That is
    /// `audio-playback`'s "every control the player offers works, or is absent — none is
    /// present and refusing", applied to the lock screen.
    private func wire() {
        guard let centre else { return }
        enable(for: centre)

        guard !isWired else { return }
        isWired = true
        addTargets()
    }

    /// Turns on the commands this session's source can honour, and only those.
    ///
    /// ``TransportCommands`` decides which; this carries the answer to the platform. The
    /// decision is a value so a host test can read it — `MPRemoteCommandCenter` exists only
    /// on iOS, and this method is the whole of what no test can reach.
    private func enable(for centre: PlayerCentre) {
        let commands = MPRemoteCommandCenter.shared()
        let offered = TransportCommands.of(
            skipUnit: centre.skipUnit,
            isScrubbable: centre.time.isScrubbable
        )

        commands.playCommand.isEnabled = offered.play
        commands.pauseCommand.isEnabled = offered.pause
        commands.togglePlayPauseCommand.isEnabled = offered.togglePlayPause

        commands.skipBackwardCommand.isEnabled = offered.skipByTime
        commands.skipForwardCommand.isEnabled = offered.skipByTime
        commands.skipBackwardCommand.preferredIntervals = [NSNumber(value: SkipIntervals.back)]
        commands.skipForwardCommand.preferredIntervals = [NSNumber(value: SkipIntervals.forward)]
        commands.nextTrackCommand.isEnabled = offered.nextPreviousTrack
        commands.previousTrackCommand.isEnabled = offered.nextPreviousTrack
        commands.changePlaybackPositionCommand.isEnabled = offered.scrub
    }

    /// Points every button at the session, once for the life of this object.
    private func addTargets() {
        let commands = MPRemoteCommandCenter.shared()

        commands.playCommand.addTarget { [weak self] _ in
            guard let centre = self?.centre, !centre.isPlaying else { return .commandFailed }
            centre.toggle()
            return .success
        }
        commands.pauseCommand.addTarget { [weak self] _ in
            // ``PlayerCentre/pause()`` rather than ``PlayerCentre/toggle()``, and active
            // rather than playing: a listener reaching for pause on a watch or a car control
            // while a call has the audio has decided the book must not come back, and a
            // toggle in that state means play. This guard used to read `isPlaying` and refuse.
            guard let centre = self?.centre, centre.isRunning else { return .commandFailed }
            centre.pause()
            return .success
        }
        commands.togglePlayPauseCommand.addTarget { [weak self] _ in
            guard let centre = self?.centre else { return .commandFailed }
            centre.toggle()
            return .success
        }
        for (command, direction) in [
            (commands.skipBackwardCommand, SkipDirection.back),
            (commands.skipForwardCommand, SkipDirection.forward),
        ] {
            command.addTarget { [weak self] _ in
                guard let centre = self?.centre else { return .commandFailed }
                centre.skip(direction)
                return .success
            }
        }
        // The chapter move for a narrated book; the sentence move for a voice, same as the
        // seconds buttons above. See ``PlayerCentre/moveToAdjacentPart(_:)``.
        for (command, direction) in [
            (commands.previousTrackCommand, SkipDirection.back),
            (commands.nextTrackCommand, SkipDirection.forward),
        ] {
            command.addTarget { [weak self] _ in
                guard let centre = self?.centre else { return .commandFailed }
                if centre.skipUnit == .time {
                    centre.moveToAdjacentPart(direction)
                } else {
                    centre.skip(direction)
                }
                return .success
            }
        }
        commands.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let centre = self?.centre,
                  let event = event as? MPChangePlaybackPositionCommandEvent
            else { return .commandFailed }
            centre.scrub(to: event.positionTime)
            return .success
        }
    }
    #endif
}

/// Which of the system's remote commands the transport turns on.
///
/// **A value, so the rule can be read without a lock screen.** `MPRemoteCommandCenter` is a
/// process-wide singleton and exists only on iOS, so ``NowPlaying`` cannot be asked what it
/// decided from a host test. This says the same thing as data, and ``NowPlaying`` is its only
/// caller — so the lock screen offers what this type says it offers.
///
/// **The rule reads the source's shape, never which source it is.** `audio-playback`: "every
/// control the player offers works, or is absent — none is present and refusing". A narrated
/// file has seconds, so it gets skip-by-seconds and a scrubber. A synthesised voice has none,
/// so it gets sentence skip in the platform's track buttons and no scrubber at all — which is
/// `ebook-reader`'s "platform media controls show the publication title and offer play, pause,
/// and sentence skip".
///
/// Android decides the same thing in `ReadAloudService`: three buttons, no scrubber, and an
/// unknown position reported so the system draws none either.
struct TransportCommands {

    /// Play, pause, and the one button that means both. Every source can start and stop.
    let play: Bool
    let pause: Bool
    let togglePlayPause: Bool

    /// Skip by the fixed interval, which only a source measured in seconds can honour.
    let skipByTime: Bool

    /// Skip by one sentence, in the previous-track and next-track buttons.
    let skipBySentence: Bool

    /// The previous-track and next-track buttons, always — a chapter move for a narrated
    /// file (``PlayerCentre/moveToAdjacentPart(_:)``), a sentence move for a voice
    /// (``skipBySentence``'s own ``PlayerCentre/skip(_:)``). `NowPlaying.addTargets()` is
    /// what picks between the two at the press; this only says the buttons are never the
    /// "present and refusing" control `audio-playback` forbids.
    let nextPreviousTrack: Bool

    /// The lock screen's scrubber, which needs a total to scrub through.
    let scrub: Bool

    /// What a source of this shape offers.
    static func of(skipUnit: SkipUnit, isScrubbable: Bool) -> TransportCommands {
        TransportCommands(
            play: true,
            pause: true,
            togglePlayPause: true,
            skipByTime: skipUnit == .time,
            skipBySentence: skipUnit == .sentence,
            nextPreviousTrack: true,
            scrub: isScrubbable
        )
    }
}

/// The facts the lock screen and a paired watch are told, as a value.
///
/// `MPNowPlayingInfoCenter` exists only on iOS, so the dictionary built from this is the one
/// part no host test reaches. **The rate is the speed while playing and zero while paused**,
/// which stops the system's clock; **the default rate is always the chosen speed**, so a
/// paused book still shows, and resumes at, 1.5x.
struct NowPlayingFields: Equatable {
    let title: String
    let detail: String?
    let elapsed: TimeInterval
    let total: TimeInterval?
    let rate: Double
    let defaultRate: Double

    /// Nil when nothing is playing.
    @MainActor
    static func of(_ centre: PlayerCentre) -> NowPlayingFields? {
        guard let label = centre.book?.label else { return nil }
        return NowPlayingFields(
            title: label.title,
            detail: label.detail,
            elapsed: centre.time.elapsed,
            total: centre.time.total,
            rate: centre.isPlaying ? centre.speed.rate : 0,
            defaultRate: centre.speed.rate
        )
    }
}
