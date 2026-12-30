import Foundation
import Testing

@testable import LibraryFeature
@testable import StoryArcCore

/// `source-lifecycle`: a first read that fails once is asked again on the backoff schedule,
/// without a trigger from the network or the foreground. Twin of Android's `SourceRetryTest`.
@Suite("A failed first read is retried")
struct SourceRetryTests {
    private func run(_ answers: [Bool]) async -> (waits: [TimeInterval], reads: Int) {
        let waits = Box<[TimeInterval]>([])
        let reads = Box(0)
        await ReadRetry.whileFailing(
            wait: { waits.value.append($0) },
            read: {
                defer { reads.value += 1 }
                return reads.value < answers.count ? answers[reads.value] : false
            }
        )
        return (waits.value, reads.value)
    }

    @Test("A failure is read again after the first backoff delay")
    func firstDelay() async {
        let result = await run([false])
        #expect(result.waits == [SourceProbe.delay(afterFailures: 1)])
        #expect(result.reads == 1)
    }

    @Test("It keeps asking on the probe schedule until a read has nothing left to retry")
    func schedule() async {
        let result = await run([true, true, false])
        #expect(result.waits == [1, 2, 3].map { SourceProbe.delay(afterFailures: $0) })
        #expect(result.reads == 3)
    }

    @Test("It gives up after the attempts and leaves the rest to Try again")
    func bounded() async {
        let result = await run(Array(repeating: true, count: 20))
        #expect(result.reads == ReadRetry.attempts)
        #expect(result.waits == (1...ReadRetry.attempts).map { SourceProbe.delay(afterFailures: $0) })
    }

    @Test("A read that retries is wired from readServers")
    func wired() {
        let retry = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ReadRetry.swift")
        let read = LibraryFeatureSource.code(of: "Sources/LibraryFeature/ServerLibrary.swift")
        #expect(retry.contains("ReadRetry.whileFailing"))
        #expect(read.contains("reading.failed.values.contains { $0.retries }"))
    }
}

private final class Box<Value>: @unchecked Sendable {
    var value: Value
    init(_ value: Value) { self.value = value }
}
