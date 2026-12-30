import Foundation

internal import Kavita

/// How many of a Kavita page's series are read at once.
///
/// A page costs one request per series for its volumes and one for its status, up to sixty
/// series, and used to run them one after the other. Up to ``width`` series now run together,
/// and the results come back in the order the page listed them, so the shelf's sort never
/// depends on which request answered first.
///
/// A server that answers 429 is saying it is being asked too fast. From then on the rest of
/// this read goes one request at a time. Each read makes its own `SeriesPace`: the next read
/// starts wide again. Android's `SeriesPace` is the same rule.
actor SeriesPace {
    static let width = 4

    private(set) var throttled = false

    /// Runs `request`, notes a 429 from the server, then passes the answer or error on.
    func watch<Result: Sendable>(_ request: @Sendable () async throws -> Result) async throws -> Result {
        do {
            return try await request()
        } catch KavitaError.http(status: 429) {
            throttled = true
            throw KavitaError.http(status: 429)
        }
    }

    /// `transform` over every item, at most ``width`` at once, in the order given.
    func map<Item: Sendable, Output: Sendable>(
        _ items: [Item],
        _ transform: @escaping @Sendable (Item) async -> Output
    ) async -> [Output] {
        var results = [Output?](repeating: nil, count: items.count)
        await withTaskGroup(of: (Int, Output).self) { group in
            var next = 0
            var running = 0
            while next < items.count || running > 0 {
                let limit = throttled ? 1 : Self.width
                while next < items.count && running < limit {
                    let index = next
                    let item = items[index]
                    group.addTask { (index, await transform(item)) }
                    next += 1
                    running += 1
                }
                if let (index, output) = await group.next() {
                    results[index] = output
                    running -= 1
                }
            }
        }
        return results.compactMap { $0 }
    }
}
