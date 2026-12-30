import Foundation
import Testing

@testable import Kavita

/// `background-activity`: a chapter fetched to be opened reports the bytes received and the size
/// the server stated. Android's `KavitaChapterProgressTest` is the twin.
struct KavitaChapterProgressTests {
    private final class Seen: @unchecked Sendable {
        private let lock = NSLock()
        private var values: [(Int64, Int64)] = []
        func add(_ received: Int64, _ total: Int64) { lock.lock(); values.append((received, total)); lock.unlock() }
        var all: [(Int64, Int64)] { lock.lock(); defer { lock.unlock() }; return values }
    }

    @Test("The callback sees the bytes received, and the file is whole")
    func reportsBytes() async throws {
        let host = "\(UUID().uuidString).example"
        let body = Data(repeating: 7, count: 200_000)
        let configuration = KavitaStub.session(host: host) { request in
            if request.url?.path().contains("authenticate") == true {
                return .response(status: 200, body: Data(#"{"username":"ada","token":"t"}"#.utf8))
            }
            return .response(status: 200, body: body)
        }
        let address = try #require(KavitaAddress.from(base: "https://\(host)", apiKey: "key"))
        let client = KavitaClient(address: address, configuration: configuration)
        let destination = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: destination) }
        let seen = Seen()

        _ = try await client.chapterToFile(7, to: destination) { received, total in seen.add(received, total) }

        #expect(try Data(contentsOf: destination).count == body.count)
        #expect(seen.all.last?.0 == Int64(body.count))
    }
}
