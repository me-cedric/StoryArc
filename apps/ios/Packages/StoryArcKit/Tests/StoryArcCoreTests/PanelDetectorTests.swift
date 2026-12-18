import Testing

@testable import StoryArcCore

/// `comic-reader` / *Panel-by-panel view*. Android's `PanelDetectorTest` is the same cases.
struct PanelDetectorTests {
    private let width = 100
    private let height = 140

    /// A white page with dark rectangles.
    private func page(_ panels: PanelRect...) -> [UInt8] {
        var grey = [UInt8](repeating: 255, count: width * height)
        for panel in panels {
            for row in panel.top..<panel.bottom {
                for column in panel.left..<panel.right { grey[row * width + column] = 60 }
            }
        }
        return grey
    }

    private func detect(_ grey: [UInt8], rightToLeft: Bool = false) -> [PanelRect] {
        PanelDetector.detect(width: width, height: height, grey: grey, rightToLeft: rightToLeft)
    }

    private let topLeft = PanelRect(left: 6, top: 6, right: 47, bottom: 67)
    private let topRight = PanelRect(left: 53, top: 6, right: 94, bottom: 67)
    private let bottomLeft = PanelRect(left: 6, top: 73, right: 47, bottom: 134)
    private let bottomRight = PanelRect(left: 53, top: 73, right: 94, bottom: 134)

    @Test("A two by two grid reads left to right, top to bottom")
    func grid() {
        let grid = page(topLeft, topRight, bottomLeft, bottomRight)
        #expect(detect(grid) == [topLeft, topRight, bottomLeft, bottomRight])
    }

    @Test("A right to left page reads each row from the right")
    func rightToLeft() {
        let grid = page(topLeft, topRight, bottomLeft, bottomRight)
        #expect(detect(grid, rightToLeft: true) == [topRight, topLeft, bottomRight, bottomLeft])
    }

    @Test("A splash page is one panel")
    func splash() {
        let splash = PanelRect(left: 6, top: 6, right: 94, bottom: 134)
        #expect(detect(page(splash)) == [splash])
    }

    @Test("A wide panel over two narrow ones")
    func wideOverNarrow() {
        let wide = PanelRect(left: 6, top: 6, right: 94, bottom: 60)
        let left = PanelRect(left: 6, top: 66, right: 47, bottom: 134)
        let right = PanelRect(left: 53, top: 66, right: 94, bottom: 134)
        let grey = page(wide, left, right)
        #expect(detect(grey) == [wide, left, right])
        #expect(detect(grey, rightToLeft: true) == [wide, right, left])
    }

    @Test("A page with no gutters is not split")
    func noGutters() {
        let noise = (0..<(width * height)).map { UInt8(((($0 % width) * 37 + ($0 / width) * 91) % 200) + 20) }
        #expect(detect(noise).count < 2)
    }

    @Test("A one pixel gap is not a gutter")
    func thinGap() {
        let narrow = PanelRect(left: 6, top: 6, right: 49, bottom: 134)
        let other = PanelRect(left: 50, top: 6, right: 94, bottom: 134)
        #expect(detect(page(narrow, other)).count == 1)
    }

    @Test("A blank page finds nothing")
    func blank() {
        #expect(detect([UInt8](repeating: 255, count: width * height)).isEmpty)
    }

    @Test("Bad input finds nothing")
    func badInput() {
        #expect(PanelDetector.detect(width: width, height: height, grey: [0], rightToLeft: false).isEmpty)
        let tiny = [UInt8](repeating: 0, count: 16)
        let wide = [UInt8](repeating: 0, count: 6000)
        #expect(PanelDetector.detect(width: 4, height: 4, grey: tiny, rightToLeft: false).isEmpty)
        #expect(PanelDetector.detect(width: 600, height: 10, grey: wide, rightToLeft: false).isEmpty)
    }

    @Test("A rectangle is reported in the unit square")
    func unitSquare() {
        let unit = topRight.within(width: width, height: height)
        #expect(abs(unit.minX - 0.53) < 0.0001)
        #expect(abs(unit.maxX - 0.94) < 0.0001)
        #expect(abs(unit.minY - 6.0 / 140.0) < 0.0001)
    }
}
