import Foundation
import Testing

@testable import Playback

/// What the lock screen, and an Apple Watch's Now Playing app, are told about a session.
///
/// `watch-remote`: a watch controls any iPhone app that publishes these facts, so what is
/// published is the contract. `MPNowPlayingInfoCenter` is iOS-only; the facts are a value so a
/// host test can read them.
@MainActor
struct NowPlayingFieldsTests {

    private func centre(_ kind: SourceKind) -> PlayerCentre {
        let centre = PlayerCentre()
        centre.begin(.stub(id: "sea-room", title: "Sea Room"), source: PlaybackSourceDouble(kind))
        return centre
    }

    @Test("A narrated book states its title, the chapter length and the elapsed time")
    func narrated() throws {
        let fields = try #require(NowPlayingFields.of(centre(.narrated)))
        #expect(fields.title == "Sea Room")
        #expect(fields.total == 120)  // the chapter in progress
        #expect(fields.elapsed == 0)
    }

    @Test("A voice states no total, so the watch draws no scrubber")
    func voiceHasNoTotal() throws {
        let fields = try #require(NowPlayingFields.of(centre(.spoken)))
        #expect(fields.total == nil)
    }

    @Test("Playing states the speed as the rate")
    func playingRate() throws {
        let centre = centre(.narrated)
        centre.setSpeed(try #require(PlaybackSpeed.stops.first { $0.rate == 1.5 }))
        let fields = try #require(NowPlayingFields.of(centre))
        #expect(fields.rate == 1.5)
        #expect(fields.defaultRate == 1.5)
    }

    @Test("Paused states rate zero and keeps the speed as the default")
    func pausedKeepsTheSpeed() throws {
        let centre = centre(.narrated)
        centre.setSpeed(try #require(PlaybackSpeed.stops.first { $0.rate == 1.5 }))
        centre.pause()
        let fields = try #require(NowPlayingFields.of(centre))
        #expect(fields.rate == 0)
        #expect(fields.defaultRate == 1.5)
    }

    @Test("With no session there is nothing to state")
    func nothingPlaying() {
        #expect(NowPlayingFields.of(PlayerCentre()) == nil)
    }
}
