/// Where the reader is among the panels of one page, for `comic-reader` / *Panel-by-panel view*.
///
/// A page with fewer than two panels shows whole, so its walk is inert: ``next()`` and
/// ``previous()`` return `nil` and the caller turns the page. Android's `PanelWalk` is the same rule.
public struct PanelWalk: Equatable, Sendable {
    public let count: Int
    public let index: Int

    public init(count: Int, index: Int) {
        self.count = count
        self.index = index
    }

    /// Starts on the first panel when the reader arrived forward, on the last when back.
    public static func opening(count: Int, forward: Bool) -> PanelWalk {
        PanelWalk(count: count, index: forward ? 0 : max(0, count - 1))
    }

    /// The walk one panel on, or `nil` at the last panel, where the next page is due.
    public func next() -> PanelWalk? {
        count >= 2 && index + 1 < count ? PanelWalk(count: count, index: index + 1) : nil
    }

    /// The walk one panel back, or `nil` at the first panel, where the previous page is due.
    public func previous() -> PanelWalk? {
        count >= 2 && index > 0 ? PanelWalk(count: count, index: index - 1) : nil
    }
}
