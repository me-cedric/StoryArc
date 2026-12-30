import Foundation
internal import StoryArcCore

/// What a server read hands over after each slice of series: the rows, the series done, the total.
typealias SliceHandler = @Sendable (_ rows: [Publication], _ done: Int, _ total: Int) async -> Void

/// What the library hands a server read, which names the source each slice came through.
typealias SliceSink = @Sendable (_ source: Source, _ rows: [Publication], _ done: Int, _ total: Int) async -> Void

enum Slices {
    /// The handler for one source, or `nil` when nobody is listening.
    static func bound(to source: Source, _ sink: SliceSink?) -> SliceHandler? {
        guard let sink else { return nil }
        return { rows, done, total in await sink(source, rows, done, total) }
    }
}

extension Array {
    /// Consecutive groups of at most `size` elements.
    func chunked(by size: Int) -> [[Element]] {
        stride(from: 0, to: count, by: size).map { Array(self[$0..<Swift.min($0 + size, count)]) }
    }
}

extension LibraryModel {
    /// Puts one slice of a server's series on the shelf as soon as it is read, and moves the
    /// source's job from "reading" to a count. The shelf is arranged by the library's own sort on
    /// every ``rebuild()``, so a row's place never depends on which slice brought it.
    func adoptSlice(of source: Source, rows: [Publication], done: Int, total: Int) {
        activity.update(SourceReadJob.id(source), progress: .count(done: done, of: total))
        guard !rows.isEmpty else { return }
        for publication in rows { _ = adopt(publication, from: source.id) }
        rebuild()
    }
}
