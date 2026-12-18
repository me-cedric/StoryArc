public import SwiftUI

internal import StoryArcCore

#if os(iOS)
internal import CoreGraphics
#endif

extension EnvironmentValues {
    /// Whether the comic reader moves through the panels of a page (`AppSettings.panelByPanel`).
    ///
    /// An environment value for the reason `turnPagesByTappingTheEdges` is one: the setting lives
    /// at the app layer and the reader is a module that does not read the settings store.
    @Entry public var panelByPanel: Bool = false
}

/// The panels of the page in front of the reader, and which one is showing.
///
/// `comic-reader` / *Panel-by-panel view*. One page at a time: a turn asks ``step(page:forward:)``
/// first, and `true` means the panel moved and the page stays. Android's `PanelReading` is the same.
struct PanelPage: Equatable {
    private var page = -1
    private var regions: [CGRect] = []
    private var walk: PanelWalk?
    private var lastForward = true

    /// Detection finished for `page`: open it on the panel the last turn arrives at.
    mutating func detected(_ regions: [CGRect], page: Int) {
        self.page = page
        self.regions = regions
        walk = PanelWalk.opening(count: regions.count, forward: lastForward)
    }

    /// The panel to show on `page`, as fractions of it, or `nil` to show it whole.
    func focus(page: Int) -> CGRect? {
        guard page == self.page, let walk, walk.count >= 2, regions.indices.contains(walk.index) else {
            return nil
        }
        return regions[walk.index]
    }

    /// A page change the pager made on its own, by a swipe: the page it opens on is read from here.
    mutating func arrive(forward: Bool) { lastForward = forward }

    /// Moves to the next or previous panel. `false` when the page has none left.
    mutating func step(page: Int, forward: Bool) -> Bool {
        guard page == self.page,
              let moved = forward ? walk?.next() : walk?.previous() else {
            lastForward = forward
            return false
        }
        walk = moved
        return true
    }
}

/// Where a panel is in the viewport once the page is fitted, for `UIScrollView.zoom(to:)`.
func panelZoomRect(_ region: CGRect, image: CGSize, viewport: CGSize) -> CGRect {
    let size = fitted(image, in: viewport)
    let origin = CGPoint(x: (viewport.width - size.width) / 2, y: (viewport.height - size.height) / 2)
    return CGRect(
        x: origin.x + region.minX * size.width,
        y: origin.y + region.minY * size.height,
        width: region.width * size.width,
        height: region.height * size.height
    )
}

/// The panels of an image, from a copy no longer than ``side`` pixels on a side.
enum PanelBitmap {
    static let side = 160

    /// The panels as fractions of the page, or none when there are fewer than two or the copy fails.
    ///
    /// The work and the memory depend on ``side`` and not on the page, which the decoder has
    /// already bounded.
    static func regions(of image: CGImage, rightToLeft: Bool) async -> [CGRect] {
        await Task.detached(priority: .userInitiated) {
            let scale = min(1, Double(side) / Double(max(image.width, image.height, 1)))
            let width = max(1, Int((Double(image.width) * scale).rounded()))
            let height = max(1, Int((Double(image.height) * scale).rounded()))
            var grey = [UInt8](repeating: 0, count: width * height)
            let drawn = grey.withUnsafeMutableBytes { buffer -> Bool in
                guard let context = CGContext(
                    data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8,
                    bytesPerRow: width, space: CGColorSpaceCreateDeviceGray(),
                    bitmapInfo: CGImageAlphaInfo.none.rawValue
                ) else { return false }
                context.interpolationQuality = .medium
                context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
                return true
            }
            guard drawn else { return [] }
            let found = PanelDetector.detect(width: width, height: height, grey: grey, rightToLeft: rightToLeft)
            return found.count >= 2 ? found.map { $0.within(width: width, height: height) } : []
        }.value
    }
}

extension ReaderView {
    /// Whether this reader shows panels: the setting is on and the mode shows one whole page at a time.
    var showsPanels: Bool {
        panelSetting && pdfText == nil && layout.hasPairs == false
            && transitions.effective.scrollAxis == nil && transitions.effective != .pageCurl
    }

    /// Whether panel view applies to the page at `index`: the page in front of the reader, in a mode that shows it whole.
    func isPanelPage(_ index: Int) -> Bool { showsPanels && model.currentIndex == index }

    /// A step between panels, or `false` to go on and turn the page.
    func stepPanel(by step: Int) -> Bool {
        showsPanels && abs(step) == 1
            && panels.step(page: model.currentIndex, forward: readingOrderStep(step, isRightToLeft: isRightToLeft) > 0)
    }
}
