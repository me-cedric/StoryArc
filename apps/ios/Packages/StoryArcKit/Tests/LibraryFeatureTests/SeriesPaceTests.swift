import Foundation
import Testing

@testable import Kavita
@testable import LibraryFeature

/// `source-lifecycle`: a Kavita page reads four series at a time, in the page's own order, and
/// a 429 lowers the width to one for the rest of that read. Twin of Android's `SeriesPaceTest`.
@Suite("A Kavita page reads its series four at a time")
struct SeriesPaceTests {
    private actor Gauge {
        private var now = 0
        private(set) var highest = 0
        func hold() async {
            now += 1
            highest = max(highest, now)
            try? await Task.sleep(for: .milliseconds(15))
            now -= 1
        }
    }

    @Test("No more than four series are read at once")
    func width() async {
        let gauge = Gauge()
        _ = await SeriesPace().map(Array(1...12)) { _ in await gauge.hold() }
        #expect(await gauge.highest == SeriesPace.width)
    }

    @Test("Answers come back in the page's order")
    func order() async {
        let order = await SeriesPace().map(Array(1...12)) { each in
            try? await Task.sleep(for: .milliseconds((13 - each) * 3))
            return each
        }
        #expect(order == Array(1...12))
    }

    @Test("A 429 lowers the width to one for the rest of the read")
    func throttle() async {
        let pace = SeriesPace()
        let later = Gauge()
        _ = await pace.map(Array(1...12)) { each in
            if each == 1 {
                _ = try? await pace.watch { throw KavitaError.http(status: 429) }
            } else if each > SeriesPace.width {
                // Started after the 429 was seen, so it is held to the lowered width.
                await later.hold()
            } else {
                try? await Task.sleep(for: .milliseconds(15))
            }
        }
        #expect(await pace.throttled)
        #expect(await later.highest == 1)
    }

    @Test("Any other failure leaves the width alone")
    func otherFailure() async {
        let pace = SeriesPace()
        _ = try? await pace.watch { throw KavitaError.http(status: 500) }
        #expect(await !pace.throttled)
    }
}
