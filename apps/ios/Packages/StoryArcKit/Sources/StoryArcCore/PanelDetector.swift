public import CoreGraphics

/// A panel as a rectangle of the detector's input pixels, right and bottom exclusive.
public struct PanelRect: Equatable, Sendable {
    public let left: Int
    public let top: Int
    public let right: Int
    public let bottom: Int

    public init(left: Int, top: Int, right: Int, bottom: Int) {
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
    }

    /// The same rectangle as fractions of an input `width` by `height`, so it fits any size of the page.
    public func within(width: Int, height: Int) -> CGRect {
        CGRect(
            x: Double(left) / Double(width),
            y: Double(top) / Double(height),
            width: Double(right - left) / Double(width),
            height: Double(bottom - top) / Double(height)
        )
    }
}

/// Finds the panels of a comic page from a small greyscale copy of it.
///
/// `comic-reader` / *Panel-by-panel view*. Gutters are rows and columns near the page's border
/// colour; the page is cut at them, recursively, and the pieces are ordered by reading
/// direction. No model, no dependency. Android's `PanelDetector` is the same algorithm.
public enum PanelDetector {
    public static let minSide = 8
    public static let maxSide = 512

    private static let tolerance = 24
    private static let minGutter = 2
    private static let maxPanels = 32
    /// A row or column with at most this share (percent) of non-background pixels is a gutter.
    private static let noisePercent = 2
    private static let minPanelPercent = 8

    /// - Parameter grey: row-major 8-bit greyscale, `width * height` bytes.
    /// - Returns: the panels in reading order; empty for blank pages and for bad input.
    public static func detect(width: Int, height: Int, grey: [UInt8], rightToLeft: Bool) -> [PanelRect] {
        guard (minSide...maxSide).contains(width), (minSide...maxSide).contains(height),
              grey.count == width * height else { return [] }
        var cutter = Cutter(
            width: width, height: height,
            background: background(width: width, height: height, grey: grey),
            rightToLeft: rightToLeft
        )
        return cutter.run()
    }

    /// Which pixels are within tolerance of the colour most common on the outer ring.
    private static func background(width: Int, height: Int, grey: [UInt8]) -> [Bool] {
        var buckets = [Int](repeating: 0, count: 32)
        func ring(_ x: Int, _ y: Int) { buckets[Int(grey[y * width + x]) / 8] += 1 }
        for x in 0..<width { ring(x, 0); ring(x, height - 1) }
        if height > 2 { for y in 1..<(height - 1) { ring(0, y); ring(width - 1, y) } }
        var best = 0
        for bucket in 1..<buckets.count where buckets[bucket] > buckets[best] { best = bucket }
        let border = best * 8 + 4
        return grey.map { abs(Int($0) - border) <= tolerance }
    }

    private struct Cutter {
        let width: Int
        let height: Int
        let background: [Bool]
        let rightToLeft: Bool
        var panels: [PanelRect] = []

        init(width: Int, height: Int, background: [Bool], rightToLeft: Bool) {
            self.width = width
            self.height = height
            self.background = background
            self.rightToLeft = rightToLeft
        }

        mutating func run() -> [PanelRect] {
            cut(PanelRect(left: 0, top: 0, right: width, bottom: height))
            return panels
        }

        func rowIsGutter(_ y: Int, _ x0: Int, _ x1: Int) -> Bool {
            var ink = 0
            for x in x0..<x1 where !background[y * width + x] { ink += 1 }
            return ink * 100 <= PanelDetector.noisePercent * (x1 - x0)
        }

        func columnIsGutter(_ x: Int, _ y0: Int, _ y1: Int) -> Bool {
            var ink = 0
            for y in y0..<y1 where !background[y * width + x] { ink += 1 }
            return ink * 100 <= PanelDetector.noisePercent * (y1 - y0)
        }

        /// The region without the gutter lines on its four sides, or `nil` when nothing is left.
        func trimmed(_ region: PanelRect) -> PanelRect? {
            var (x0, y0, x1, y1) = (region.left, region.top, region.right, region.bottom)
            while y0 < y1, rowIsGutter(y0, x0, x1) { y0 += 1 }
            while y1 > y0, rowIsGutter(y1 - 1, x0, x1) { y1 -= 1 }
            while x0 < x1, columnIsGutter(x0, y0, y1) { x0 += 1 }
            while x1 > x0, columnIsGutter(x1 - 1, y0, y1) { x1 -= 1 }
            return x0 < x1 && y0 < y1 ? PanelRect(left: x0, top: y0, right: x1, bottom: y1) : nil
        }

        /// The first run of at least `minGutter` gutter lines in `from..<to`, as start and end.
        func firstRun(_ from: Int, _ to: Int, _ isGutter: (Int) -> Bool) -> (Int, Int)? {
            var line = from
            while line < to {
                if !isGutter(line) { line += 1; continue }
                var end = line
                while end < to, isGutter(end) { end += 1 }
                if end - line >= PanelDetector.minGutter { return (line, end) }
                line = end
            }
            return nil
        }

        mutating func cut(_ region: PanelRect) {
            if panels.count >= PanelDetector.maxPanels { return }
            guard let box = trimmed(region) else { return }
            if let rows = firstRun(box.top, box.bottom, { rowIsGutter($0, box.left, box.right) }) {
                cut(PanelRect(left: box.left, top: box.top, right: box.right, bottom: rows.0))
                cut(PanelRect(left: box.left, top: rows.1, right: box.right, bottom: box.bottom))
                return
            }
            if let columns = firstRun(box.left, box.right, { columnIsGutter($0, box.top, box.bottom) }) {
                let before = PanelRect(left: box.left, top: box.top, right: columns.0, bottom: box.bottom)
                let after = PanelRect(left: columns.1, top: box.top, right: box.right, bottom: box.bottom)
                if rightToLeft { cut(after); cut(before) } else { cut(before); cut(after) }
                return
            }
            // A sliver is noise: a speech balloon's tail or a page number, not a panel.
            if (box.right - box.left) * 100 >= width * PanelDetector.minPanelPercent,
               (box.bottom - box.top) * 100 >= height * PanelDetector.minPanelPercent {
                panels.append(box)
            }
        }
    }
}
