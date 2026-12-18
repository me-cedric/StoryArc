import Foundation
import Testing

@testable import StoryArcCore

/// `comic-reader` / *Panel-by-panel view*, the stepping rules. Android's `PanelWalkTest` is the same.
struct PanelWalkTests {
    @Test("Under two panels the walk is inert")
    func inert() {
        for count in [0, 1] {
            let walk = PanelWalk.opening(count: count, forward: true)
            #expect(walk.next() == nil)
            #expect(walk.previous() == nil)
        }
    }

    @Test("Forward visits each panel and then hands the turn to the page")
    func forward() throws {
        var walk = PanelWalk.opening(count: 3, forward: true)
        #expect(walk.index == 0)
        walk = try #require(walk.next())
        #expect(walk.index == 1)
        walk = try #require(walk.next())
        #expect(walk.index == 2)
        #expect(walk.next() == nil)
    }

    @Test("Back visits each panel and then hands the turn to the page")
    func back() throws {
        var walk = PanelWalk.opening(count: 3, forward: false)
        #expect(walk.index == 2)
        walk = try #require(walk.previous())
        walk = try #require(walk.previous())
        #expect(walk.index == 0)
        #expect(walk.previous() == nil)
    }
}

struct PanelSettingTests {
    @Test("The setting is off by default, and an older stored file reads off")
    func offByDefault() throws {
        #expect(!AppSettings.defaults.panelByPanel)
        let older = #"{"appearance":"system"}"#
        #expect(try !JSONDecoder().decode(AppSettings.self, from: Data(older.utf8)).panelByPanel)
    }
}
