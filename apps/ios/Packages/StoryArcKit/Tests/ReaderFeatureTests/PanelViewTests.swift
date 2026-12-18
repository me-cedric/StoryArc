import CoreGraphics
import Testing

@testable import ReaderFeature
@testable import StoryArcCore

/// `comic-reader` / *Panel-by-panel view*, the view's rules. Android's `PanelReadingTest` and
/// `PageZoomTest` hold the same cases.
struct PanelViewTests {
    private let upper = CGRect(x: 0, y: 0, width: 1, height: 0.5)
    private let lower = CGRect(x: 0, y: 0.5, width: 1, height: 0.5)

    @Test("A forward turn visits each panel, then leaves the page")
    func forwardVisitsEachPanel() {
        var page = PanelPage()
        page.detected([upper, lower], page: 0)
        #expect(page.focus(page: 0) == upper)
        let steppedOn = page.step(page: 0, forward: true)
        #expect(steppedOn)
        #expect(page.focus(page: 0) == lower)
        let leftThePage = page.step(page: 0, forward: true)
        #expect(!leftThePage)
    }

    @Test("After leaving backward the next page opens on its last panel")
    func backwardOpensOnTheLastPanel() {
        var page = PanelPage()
        page.detected([upper, lower], page: 1)
        let leftBackward = page.step(page: 1, forward: false)
        #expect(!leftBackward)
        page.detected([upper, lower], page: 0)
        #expect(page.focus(page: 0) == lower)
    }

    @Test("A page with fewer than two panels shows whole and turns at once")
    func fewPanelsShowWhole() {
        var page = PanelPage()
        page.detected([], page: 0)
        #expect(page.focus(page: 0) == nil)
        let leftThePage = page.step(page: 0, forward: true)
        #expect(!leftThePage)
        let unknownPage = page.step(page: 7, forward: true)
        #expect(!unknownPage)
    }

    @Test("A panel is mapped into the fitted page")
    func zoomRect() {
        // A 1000 x 1500 image on a 1000 x 2000 screen is fitted 1000 x 1500, centred vertically.
        let rect = panelZoomRect(
            CGRect(x: 0, y: 0, width: 0.5, height: 0.5),
            image: CGSize(width: 1000, height: 1500),
            viewport: CGSize(width: 1000, height: 2000)
        )
        #expect(rect == CGRect(x: 0, y: 250, width: 500, height: 750))
    }

    @Test("A drawn page is read down to a grid of four panels")
    func greyscaleCopyFindsTheGrid() async throws {
        let context = try #require(CGContext(
            data: nil, width: 400, height: 560, bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
        ))
        context.setFillColor(gray: 1, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: 400, height: 560))
        context.setFillColor(gray: 0.2, alpha: 1)
        for (x, y) in [(24, 24), (212, 24), (24, 292), (212, 292)] {
            context.fill(CGRect(x: x, y: y, width: 164, height: 244))
        }
        let image = try #require(context.makeImage())
        let found = await PanelBitmap.regions(of: image, rightToLeft: false)
        #expect(found.count == 4)
        // Left to right, top to bottom.
        #expect(found[0].minX < found[1].minX && found[1].minY < found[2].minY)
    }
}
