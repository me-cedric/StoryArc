internal import AVFoundation
internal import Foundation

internal import ReadiumShared

internal import Formats
internal import Playback
internal import StoryArcCore

/// What ``ReadAloudCentre`` needs of whatever speaks: a player source that also reports the
/// passage it is on, and says when it has gone quiet. ``SpokenSource`` (the synthetic voice) and
/// ``OverlaySource`` (the recorded narration) are the two.
@MainActor
protocol SpokenVoiceSource: PlaybackSource {
    var onSentence: (@MainActor (Locator) -> Void)? { get set }
    var onSilence: (@MainActor () -> Void)? { get set }
}

extension SpokenSource: SpokenVoiceSource {}

/// A publication's narration: the clips in order, and a way to get one out of the container.
///
/// `ebook-reader`, *Narration from media overlays*. Found by reading the container itself rather
/// than asking Readium, so both platforms share one parser (see the design of
/// `epub-media-overlays`). Everything read is inside the publication: no network request.
struct Narration: Sendable {
    let track: MediaOverlayTrack
    let audio: @Sendable (String) async throws -> URL
    /// Deletes the copies made so far. Called when the session ends.
    let discard: @Sendable () -> Void

    /// The narration of the book at `url`, or `nil` when it has none that can be used.
    static func open(_ url: URL) async -> Narration? {
        guard let source = try? FileSource(url: url),
              let book = try? await EpubReader(source: source), book.hasMediaOverlay else { return nil }
        let track = await book.mediaOverlay()
        guard !track.isEmpty else { return nil }
        let directory = FileManager.default.temporaryDirectory.appending(path: "overlay-\(UUID().uuidString)")
        return Narration(
            track: track,
            audio: { try await book.overlayAudio($0, in: directory) },
            discard: { try? FileManager.default.removeItem(at: directory) }
        )
    }
}

/// The recorded narration, as one of the player's sources.
///
/// It sits beside ``SpokenSource`` and reports the same thing: a locator for the passage being
/// narrated. So the highlight, the page, the position record, the compact bar and the lock screen
/// are the existing ones, and no second player surface exists. Android's `NarrationController`
/// is the same design.
///
/// Its parts carry no duration, for the reason a voice's do not: the player's chapter bar would
/// have to span clips of many files, and a passage is the unit a listener moves by.
@MainActor
final class OverlaySource: NSObject, SpokenVoiceSource, AVAudioPlayerDelegate {

    var moved: (@MainActor () -> Void)?
    var ended: (@MainActor () -> Void)?
    var onSentence: (@MainActor (Locator) -> Void)?
    var onSilence: (@MainActor () -> Void)?

    let parts: [PlaybackPart]
    private(set) var place: PlaybackPlace
    let skipUnit: SkipUnit = .sentence
    let unreadablePartCount = 0
    private(set) var endedOnFailure = false

    private let narration: Narration
    private let publication: ReadiumShared.Publication
    private let hrefs: [String]
    private let links: [String: ReadiumShared.Link]
    private var index: Int
    private var player: AVAudioPlayer?
    private var playing: URL?
    private var rate: Float = 1
    private var gain: Float = 1
    private var started = false
    private var paused = false
    private var stopsAtClipEnd = false
    private var timer: Timer?
    /// Bumped on every move, so a clip still loading for an older one is ignored.
    private var generation = 0

    init(narration: Narration, in publication: ReadiumShared.Publication, from locator: Locator?) {
        self.narration = narration
        self.publication = publication
        hrefs = publication.readingOrder.map(\.href)
        links = Dictionary(
            publication.readingOrder.map { (Self.path($0.href), $0) },
            uniquingKeysWith: { first, _ in first }
        )
        parts = SpokenParts.of(
            readingOrder: hrefs,
            titledBy: SpokenSource.navigation(of: publication)
        )
        index = narration.track.start(
            resource: locator.map { Self.path($0.href.string) },
            fragment: locator?.locations.fragments.first
        )
        place = PlaybackPlace(partIndex: 0, offset: 0)
        super.init()
        place = PlaybackPlace(partIndex: part(of: index), offset: 0)
    }

    // MARK: - The transport

    func play() {
        cancelStopAtClipEnd()
        guard started else { return begin(at: index) }
        paused = false
        player.map { applyRate($0); $0.play() }
        startTimer()
    }

    func pause() {
        cancelStopAtClipEnd()
        paused = true
        timer?.invalidate()
        player?.pause()
    }

    func stop() {
        generation += 1
        timer?.invalidate()
        player?.stop()
        player = nil
        narration.discard()
        onSilence?()
    }

    func setSpeed(_ speed: PlaybackSpeed) {
        rate = Float(speed.rate)
        if let player, player.isPlaying { applyRate(player) }
    }

    func setVolume(_ gain: Double) {
        guard !stopsAtClipEnd else { return }
        self.gain = Float(gain)
        player?.volume = self.gain
    }

    /// The sleep timer: the clip being played is finished and the next one is not begun.
    func stopAtSentenceEnd() {
        guard started else { return pause() }
        stopsAtClipEnd = true
    }

    private func cancelStopAtClipEnd() {
        guard stopsAtClipEnd else { return }
        stopsAtClipEnd = false
        gain = 1
        player?.volume = 1
    }

    /// A chapter row: the first narrated passage at or after that resource.
    func seek(toPart partIndex: Int, offset: TimeInterval) {
        let resources = hrefs.map(Self.path)
        guard resources.indices.contains(partIndex),
              let target = resources[partIndex...].lazy.compactMap({ self.narration.track.first(inResource: $0) }).first
        else { return }
        begin(at: target)
    }

    /// One passage, in either direction. The interval is ignored: see ``skipUnit``.
    func skip(_ direction: SkipDirection, by interval: TimeInterval) {
        guard started else { return begin(at: index) }
        let track = narration.track
        switch direction {
        case .forward:
            if let next = track.next(after: index) { begin(at: next) } else { finish() }
        case .back:
            begin(at: track.previous(before: index) ?? index)
        }
    }

    // MARK: - The clips

    private func begin(at target: Int) {
        guard narration.track.passages.indices.contains(target) else { return finish() }
        started = true
        paused = false
        index = target
        generation += 1
        timer?.invalidate()
        let mine = generation
        let clip = narration.track.passages[target]
        Task { [weak self] in
            guard let self else { return }
            let url: URL
            do { url = try await self.narration.audio(clip.audio) } catch { return self.fail(mine) }
            self.load(url, for: clip, generation: mine)
        }
    }

    private func load(_ url: URL, for clip: OverlayPassage, generation mine: Int) {
        guard mine == generation, !paused else { return }
        if playing != url || player == nil {
            guard let fresh = try? AVAudioPlayer(contentsOf: url) else { return fail(mine) }
            fresh.enableRate = true
            fresh.delegate = self
            fresh.prepareToPlay()
            player?.stop()
            player = fresh
            playing = url
        }
        guard let player else { return }
        // Clips that run on in one file stay one stretch of audio: no seek, so no gap.
        if !player.isPlaying || abs(player.currentTime - clip.begin) > 0.15 { player.currentTime = clip.begin }
        player.volume = gain
        applyRate(player)
        player.play()
        reached(clip)
        startTimer()
    }

    private func applyRate(_ player: AVAudioPlayer) { player.rate = rate }

    private func startTimer() {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.04, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
    }

    private func tick() {
        guard let player, let end = narration.track.passages[safe: index]?.end,
              player.currentTime >= end else { return }
        clipFinished()
    }

    private func clipFinished() {
        timer?.invalidate()
        guard !paused else { return }
        if stopsAtClipEnd {
            pause()
            return
        }
        if let next = narration.track.next(after: index) { begin(at: next) } else { finish() }
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in self.clipFinished() }
    }

    private func fail(_ mine: Int) {
        guard mine == generation else { return }
        endedOnFailure = true
        finish()
    }

    /// The narration ran out, or could not go on. The player withdraws the controls.
    private func finish() {
        timer?.invalidate()
        player?.stop()
        player = nil
        narration.discard()
        ended?()
    }

    // MARK: - What it reports

    private func reached(_ clip: OverlayPassage) {
        onSentence?(locator(for: clip))
        let next = PlaybackPlace(partIndex: part(of: index), offset: 0)
        guard next != place else { return }
        place = next
        moved?()
    }

    /// The passage as the page and the position record know it: a text locator.
    ///
    /// The element is named by a `cssSelector`, which is what Readium draws a decoration from and
    /// moves the page to. An id with a quote or a backslash in it is not put in a selector.
    private func locator(for clip: OverlayPassage) -> Locator {
        let link = links[clip.resource] ?? publication.readingOrder[0]
        let inResource = narration.track.passages.filter { $0.resource == clip.resource }
        let at = inResource.firstIndex(of: clip) ?? 0
        var other: [String: JSONValue] = [:]
        if let fragment = clip.fragment, !fragment.contains("\""), !fragment.contains("\\") {
            other["cssSelector"] = .string("[id=\"\(fragment)\"]")
        }
        return Locator(
            href: link.url().removingFragment(),
            mediaType: link.mediaType ?? .xhtml,
            title: link.title,
            locations: Locator.Locations(
                fragments: clip.fragment.map { [$0] } ?? [],
                progression: inResource.isEmpty ? 0 : Double(at) / Double(inResource.count),
                otherLocations: other
            )
        )
    }

    private func part(of passage: Int) -> Int {
        let resource = narration.track.passages[passage].resource
        return max(0, hrefs.firstIndex { Self.path($0) == resource } ?? 0)
    }

    /// A reading-order href as a container path: no leading slash, no percent-encoding.
    private static func path(_ href: String) -> String {
        let trimmed = href.hasPrefix("/") ? String(href.dropFirst()) : href
        return trimmed.removingPercentEncoding ?? trimmed
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}
